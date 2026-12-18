package com.example.p2p

import android.content.Context
import android.content.Intent
import android.util.Base64
import android.util.Log
import com.example.core.CountryCodes
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CallLogEntity
import com.example.data.local.ChatThreadEntity
import com.example.data.local.ContactEntity
import com.example.data.local.ExperienceRoomEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.MessageEntity
import com.example.data.local.StatusEntity
import com.example.data.local.TogetherDatabase
import com.example.model.CallSession
import com.example.model.PublicProfile
import com.example.model.RemoteAnnotation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "TogetherP2pEngine"

data class IncomingCallInvite(
    val callId: String,
    val callerUid: String,
    val callerName: String,
    val title: String,
    val callType: String,
    val receivedAtMs: Long = System.currentTimeMillis()
)

class TogetherP2pEngine(
    context: Context
) {
    private val appContext = context.applicationContext
    private val db = TogetherDatabase.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val accountDao = db.accountDao()
    val settingsDao = db.settingsDao()
    val contactDao = db.contactDao()
    val chatDao = db.chatDao()
    val callLogDao = db.callLogDao()
    val statusDao = db.statusDao()
    val experienceRoomDao = db.experienceRoomDao()
    val usageMetricDao = db.usageMetricDao()

    val networkMonitor = P2pNetworkMonitor(appContext, usageMetricDao)

    private var activeUid: String = ""

    private val lanServer = LanDiscoveryServer(appContext) { env ->
        handleIncomingEnvelope(env, viaDirectLan = true)
    }

    private val signalingService = P2pSignalingService(networkMonitor) { env ->
        handleIncomingEnvelope(env, viaDirectLan = false)
    }

    val webRtcManager = WebRtcManager(
        context = appContext,
        networkMonitor = networkMonitor,
        onSendSignalingEnvelope = { targetUid, env -> dispatchEnvelope(targetUid, env, allowQueue = false) },
        onDataEnvelopeReceived = { env -> handleIncomingEnvelope(env, viaDirectLan = true) },
        onBinaryFileReceived = { senderUid, chatId, messageId, fileName, mediaType, file, sha256 ->
            handleBinaryFileSaved(senderUid, chatId, messageId, fileName, mediaType, file, sha256)
        }
    )

    val nearbyLanPeers: StateFlow<Map<String, PeerIdentityCard>> = lanServer.nearbyPeers
    val relayConnected: StateFlow<Boolean> = signalingService.relayConnected
    val quotaSummary: StateFlow<QuotaStatusSummary> = networkMonitor.quotaSummary
    val webRtcState: StateFlow<WebRtcSessionState> = webRtcManager.state

    private val _activeCallSession = MutableStateFlow<CallSession?>(null)
    val activeCallSession: StateFlow<CallSession?> = _activeCallSession.asStateFlow()

    private val _incomingCallInvite = MutableStateFlow<IncomingCallInvite?>(null)
    val incomingCallInvite: StateFlow<IncomingCallInvite?> = _incomingCallInvite.asStateFlow()

    private val _callAnnotations = MutableStateFlow<List<RemoteAnnotation>>(emptyList())
    val callAnnotations: StateFlow<List<RemoteAnnotation>> = _callAnnotations.asStateFlow()

    private var queueFlushStarted = false

    fun startForUser(uid: String) {
        activeUid = uid
        scope.launch {
            val account = accountDao.getAccount(uid) ?: return@launch
            val settings = settingsDao.getSettings() ?: AppSettingsEntity()
            val turn = TurnConfig(
                enabled = settings.turnEnabled,
                url = settings.turnUrl,
                username = settings.turnUsername,
                credential = KeystoreCryptoManager.unsealWithKeystore(settings.turnCredentialEnc)
            )
            webRtcManager.configureIdentity(account.uid, account.displayName, turn)

            val card = buildIdentityCard(account)
            lanServer.start(card)
            // Small delay so server socket binds port before broadcasting LAN coordinates
            delay(250L)
            val updatedCard = buildIdentityCard(account)
            lanServer.updateIdentityCard(updatedCard)
            signalingService.start(
                myCard = updatedCard,
                usernameLookupKey = account.usernameLower,
                phoneHashLookupKey = if (account.discoverableByPhone) account.phoneHash else null,
                customSignalingUrl = if (settings.signalingMode == "CUSTOM_WSS") settings.customSignalingUrl else ""
            )

            statusDao.purgeExpired()
            flushOfflineQueue()
            startPeriodicQueueMonitor()
        }
    }

    private fun startPeriodicQueueMonitor() {
        if (queueFlushStarted) return
        queueFlushStarted = true
        scope.launch {
            networkMonitor.isOnline.collect { online ->
                if (online && activeUid.isNotBlank()) {
                    flushOfflineQueue()
                }
            }
        }
    }

    fun buildIdentityCard(account: LocalAccountEntity): PeerIdentityCard = PeerIdentityCard(
        uid = account.uid,
        username = account.username,
        displayName = account.displayName,
        phoneHash = account.phoneHash,
        phoneMasked = CountryCodes.maskE164(account.e164Phone, account.countryCode),
        bio = account.bio,
        avatarColorHex = account.avatarColorHex,
        ecdhPublicKey = account.ecdhPublicKey,
        lanIp = lanServer.getLocalIpv4Address(),
        lanPort = lanServer.currentPort,
        online = account.onlineStatus
    )

    suspend fun getMyIdentityCard(): PeerIdentityCard? {
        val account = accountDao.getAccount(activeUid) ?: return null
        return buildIdentityCard(account)
    }

    suspend fun searchGlobalAndLanPeers(query: String): List<PublicProfile> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val myCard = getMyIdentityCard() ?: return emptyList()
        val results = linkedMapOf<String, PeerIdentityCard>()

        // 1. Local contacts & LAN NSD peers
        contactDao.searchContacts(activeUid, q.removePrefix("@")).forEach { c ->
            results[c.contactUid] = PeerIdentityCard(
                uid = c.contactUid,
                username = c.username,
                displayName = c.displayName,
                phoneHash = c.phoneHash,
                phoneMasked = c.phoneMasked,
                bio = c.bio,
                avatarColorHex = c.avatarColorHex,
                ecdhPublicKey = c.ecdhPublicKey,
                lanIp = c.peerIp,
                lanPort = c.peerPort,
                online = c.online
            )
        }
        nearbyLanPeers.value.values.forEach { card ->
            if (card.username.contains(q.removePrefix("@"), ignoreCase = true) ||
                card.displayName.contains(q, ignoreCase = true)
            ) {
                results[card.uid] = card
            }
        }

        // 2. Remote relay bucket discovery by @username or +phone
        val digits = CountryCodes.normalizeDigits(q)
        if (q.startsWith("+") || (digits.length >= 7 && q.none { it.isLetter() })) {
            val normalized = if (q.startsWith("+")) "+$digits" else "+$digits"
            val phoneHash = CryptoManager.sha256Hex(normalized)
            signalingService.queryRemotePeerByPhoneHash(myCard, phoneHash)?.let { card ->
                results[card.uid] = card
            }
        } else {
            val cleanUser = q.removePrefix("@").lowercase().filter { it.isLetterOrDigit() || it == '_' }
            if (cleanUser.length >= 3) {
                signalingService.queryRemotePeerByUsername(myCard, cleanUser)?.let { card ->
                    results[card.uid] = card
                }
            }
        }

        return results.values
            .filter { it.uid != activeUid }
            .map { it.toPublicProfile() }
    }

    suspend fun importPeerCard(card: PeerIdentityCard): ContactEntity {
        val myAccount = accountDao.getAccount(activeUid)
        val myPriv = myAccount?.let { KeystoreCryptoManager.unsealWithKeystore(it.ecdhPrivateKeyEnc) }.orEmpty()
        val sharedKeyHex = KeystoreCryptoManager.deriveSharedSecretHex(myPriv, card.ecdhPublicKey).orEmpty()
        val fingerprint = if (card.ecdhPublicKey.isNotBlank()) {
            KeystoreCryptoManager.formatPublicKeyFingerprint(card.ecdhPublicKey)
        } else {
            CryptoManager.generateSafetyFingerprint("direct", listOf(activeUid, card.uid))
        }
        val existing = contactDao.getContact(activeUid, card.uid)
        val entity = ContactEntity(
            ownerUid = activeUid,
            contactUid = card.uid,
            username = card.username,
            displayName = card.displayName.ifBlank { card.username },
            e164Phone = existing?.e164Phone.orEmpty(),
            phoneMasked = card.phoneMasked.ifBlank { existing?.phoneMasked.orEmpty() },
            phoneHash = card.phoneHash.ifBlank { existing?.phoneHash.orEmpty() },
            avatarColorHex = card.avatarColorHex.ifBlank { "#14B8A6" },
            bio = card.bio.ifBlank { existing?.bio.orEmpty() },
            ecdhPublicKey = card.ecdhPublicKey.ifBlank { existing?.ecdhPublicKey.orEmpty() },
            peerIp = card.lanIp.ifBlank { existing?.peerIp.orEmpty() },
            peerPort = if (card.lanPort > 0) card.lanPort else (existing?.peerPort ?: 0),
            online = card.online,
            lastSeenMs = System.currentTimeMillis(),
            favorite = existing?.favorite ?: false,
            blocked = existing?.blocked ?: false,
            verifiedFingerprint = fingerprint,
            updatedAtMs = System.currentTimeMillis()
        )
        contactDao.upsert(entity)
        // Update shared key on any existing direct chat with this peer
        val directChatId = buildDirectChatId(activeUid, card.uid)
        chatDao.getChat(activeUid, directChatId)?.let { chat ->
            if (sharedKeyHex.isNotBlank() && chat.sharedKeyHex != sharedKeyHex) {
                chatDao.upsertChat(chat.copy(sharedKeyHex = sharedKeyHex, e2eeFingerprint = fingerprint))
            }
        }
        return entity
    }

    fun buildDirectChatId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    suspend fun createOrOpenDirectChat(profile: PublicProfile): ChatThreadEntity {
        val myAcc = accountDao.getAccount(activeUid)
        val existingContact = contactDao.getContact(activeUid, profile.userId)
        val peerLan = nearbyLanPeers.value[profile.userId]
        val card = PeerIdentityCard(
            uid = profile.userId,
            username = profile.username,
            displayName = profile.displayName,
            phoneHash = profile.phoneHash,
            phoneMasked = profile.phoneMasked,
            avatarColorHex = profile.avatarColorHex,
            ecdhPublicKey = peerLan?.ecdhPublicKey ?: existingContact?.ecdhPublicKey.orEmpty(),
            lanIp = peerLan?.lanIp ?: existingContact?.peerIp.orEmpty(),
            lanPort = peerLan?.lanPort ?: (existingContact?.peerPort ?: 0),
            online = profile.online
        )
        val savedContact = importPeerCard(card)
        val chatId = buildDirectChatId(activeUid, profile.userId)
        val existing = chatDao.getChat(activeUid, chatId)
        if (existing != null) return existing

        val myPriv = myAcc?.let { KeystoreCryptoManager.unsealWithKeystore(it.ecdhPrivateKeyEnc) }.orEmpty()
        val sharedKeyHex = KeystoreCryptoManager.deriveSharedSecretHex(myPriv, savedContact.ecdhPublicKey).orEmpty()
        val fingerprint = savedContact.verifiedFingerprint.ifBlank {
            CryptoManager.generateSafetyFingerprint(chatId, listOf(activeUid, profile.userId))
        }
        val thread = ChatThreadEntity(
            id = chatId,
            ownerUid = activeUid,
            chatType = "DIRECT",
            title = profile.displayName.ifBlank { profile.username },
            createdBy = activeUid,
            memberUidsCsv = listOf(activeUid, profile.userId).toCsv(),
            participantSummary = "${myAcc?.displayName ?: "Me"}, ${profile.displayName}",
            e2eeEnabled = true,
            e2eeFingerprint = fingerprint,
            sharedKeyHex = sharedKeyHex
        )
        chatDao.upsertChat(thread)
        return thread
    }

    suspend fun createGroupChat(title: String, memberUids: List<String>, summary: String, chatType: String = "GROUP"): ChatThreadEntity {
        val chatId = "${chatType.lowercase()}_${UUID.randomUUID().toString().take(12)}"
        val members = (listOf(activeUid) + memberUids).distinct()
        val fingerprint = CryptoManager.generateSafetyFingerprint(chatId, members)
        val thread = ChatThreadEntity(
            id = chatId,
            ownerUid = activeUid,
            chatType = chatType,
            title = title.ifBlank { "Together Group" },
            createdBy = activeUid,
            memberUidsCsv = members.toCsv(),
            participantSummary = summary,
            e2eeEnabled = true,
            e2eeFingerprint = fingerprint
        )
        chatDao.upsertChat(thread)
        return thread
    }

    suspend fun sendChatMessage(
        chat: ChatThreadEntity,
        messageType: String,
        plainBody: String,
        localFile: File? = null,
        mediaName: String = "",
        mediaMeta: String = "",
        replyToId: String = "",
        replyPreview: String = "",
        isAiGenerated: Boolean = false,
        aiVisibility: String = "SHARED"
    ): MessageEntity {
        val account = accountDao.getAccount(activeUid)
        val senderName = if (isAiGenerated) "TOGETHER AI" else (account?.displayName?.ifBlank { account.username } ?: "Me")
        val now = System.currentTimeMillis()
        val msgId = "msg_${UUID.randomUUID()}"
        val encryptedBody = if (chat.e2eeEnabled && plainBody.isNotBlank()) {
            CryptoManager.encryptMessage(plainBody, chat.id, chat.e2eeFingerprint, chat.sharedKeyHex)
        } else {
            plainBody
        }
        val fileSize = localFile?.length() ?: 0L
        val fileSha = if (localFile != null && localFile.exists()) KeystoreCryptoManager.sha256File(localFile) else ""

        // Private AI messages remain strictly on-device!
        val isLocalOnly = isAiGenerated && aiVisibility == "PRIVATE"
        val initialStatus = when {
            isLocalOnly -> "SENT"
            networkMonitor.isOnline.value -> "SENDING"
            else -> "PENDING"
        }

        val entity = MessageEntity(
            id = msgId,
            ownerUid = activeUid,
            chatId = chat.id,
            senderId = if (isAiGenerated) "together_ai" else activeUid,
            senderName = senderName,
            memberUidsCsv = chat.memberUidsCsv,
            messageType = messageType,
            body = encryptedBody,
            encrypted = chat.e2eeEnabled,
            mediaLocalPath = localFile?.absolutePath.orEmpty(),
            mediaName = mediaName.ifBlank { localFile?.name.orEmpty() },
            mediaSizeBytes = fileSize,
            mediaSha256 = fileSha,
            mediaMeta = mediaMeta,
            mediaDownloadState = "READY",
            isAiGenerated = isAiGenerated,
            aiVisibility = aiVisibility,
            replyToId = replyToId,
            replyPreview = replyPreview,
            deliveryStatus = initialStatus,
            createdAtMs = now,
            updatedAtMs = now
        )
        chatDao.upsertMessage(entity)

        val preview = when {
            isAiGenerated -> "AI: ${plainBody.take(55)}"
            messageType != "TEXT" -> "[$messageType] ${mediaName.ifBlank { plainBody }.take(45)}"
            else -> plainBody.take(60)
        }
        chatDao.upsertChat(
            chat.copy(
                lastMessageText = preview,
                lastMessageSenderId = entity.senderId,
                updatedAtMs = now
            )
        )

        if (!isLocalOnly) {
            transmitMessageEntity(chat, entity, localFile)
        }
        return entity
    }

    private suspend fun transmitMessageEntity(chat: ChatThreadEntity, msg: MessageEntity, localFile: File? = null) {
        val account = accountDao.getAccount(activeUid) ?: return
        val targets = chat.memberUidsCsv.fromCsv().filter { it != activeUid }
        if (targets.isEmpty()) {
            chatDao.updateDeliveryStatus(activeUid, msg.id, "SENT")
            return
        }

        val inlineSmallThumbnail = if (localFile != null && localFile.exists() && localFile.length() <= 40_000L) {
            Base64.encodeToString(localFile.readBytes(), Base64.NO_WRAP)
        } else ""

        val payload = JSONObject().apply {
            put("messageId", msg.id)
            put("chatId", chat.id)
            put("chatType", chat.chatType)
            put("chatTitle", account.displayName)
            put("memberUids", JSONArray(chat.memberUidsCsv.fromCsv()))
            put("senderName", msg.senderName)
            put("messageType", msg.messageType)
            put("body", msg.body)
            put("encrypted", msg.encrypted)
            put("e2eeFingerprint", chat.e2eeFingerprint)
            put("mediaName", msg.mediaName)
            put("mediaSizeBytes", msg.mediaSizeBytes)
            put("mediaSha256", msg.mediaSha256)
            put("mediaMeta", msg.mediaMeta)
            put("inlineBase64", inlineSmallThumbnail)
            put("isAiGenerated", msg.isAiGenerated)
            put("aiVisibility", msg.aiVisibility)
            put("replyToId", msg.replyToId)
            put("replyPreview", msg.replyPreview)
            put("disappearingHours", chat.disappearingHours)
            put("createdAtMs", msg.createdAtMs)
        }.toString()

        var anyDeliveredToNetwork = false
        for (peerUid in targets) {
            val env = P2pEnvelope(
                packetId = "chat_${msg.id}_$peerUid",
                type = P2pPacketTypes.CHAT_MESSAGE,
                senderUid = activeUid,
                senderName = account.displayName,
                senderUsername = account.username,
                senderPublicKey = account.ecdhPublicKey,
                senderLanIp = lanServer.getLocalIpv4Address(),
                senderLanPort = lanServer.currentPort,
                targetUid = peerUid,
                chatId = chat.id,
                payloadJson = payload,
                timestampMs = msg.createdAtMs
            )
            val sent = dispatchEnvelope(peerUid, env, allowQueue = true)
            if (sent) {
                anyDeliveredToNetwork = true
                if (localFile != null && localFile.exists() && inlineSmallThumbnail.isEmpty()) {
                    // Establish WebRTC DataChannel if needed to stream larger file chunks directly P2P
                    if (webRtcManager.state.value.activePeerUid != peerUid || !webRtcManager.state.value.dataChannelOpen) {
                        val contact = contactDao.getContact(activeUid, peerUid)
                        webRtcManager.startPeerSession(
                            peerUid = peerUid,
                            enableAudio = false,
                            enableVideo = false,
                            isInitiator = true,
                            peerLanIp = contact?.peerIp.orEmpty()
                        )
                    }
                    webRtcManager.sendFileOverDataChannel(peerUid, chat.id, msg.id, localFile, msg.messageType)
                }
            }
        }

        val nextStatus = if (anyDeliveredToNetwork) "SENT" else if (!networkMonitor.isOnline.value) "PENDING" else "FAILED"
        chatDao.updateDeliveryStatus(activeUid, msg.id, nextStatus)
    }

    suspend fun retryFailedOrPendingMessage(msg: MessageEntity) {
        val chat = chatDao.getChat(activeUid, msg.chatId) ?: return
        val file = msg.mediaLocalPath.takeIf { it.isNotBlank() }?.let { File(it) }
        chatDao.updateDeliveryStatus(activeUid, msg.id, "SENDING")
        transmitMessageEntity(chat, msg, file)
    }

    suspend fun flushOfflineQueue() {
        if (activeUid.isBlank() || !networkMonitor.isOnline.value) return
        val pending = chatDao.getPendingOutgoingMessages(activeUid)
        for (msg in pending) {
            if (msg.retryCount >= 6) continue
            chatDao.upsertMessage(msg.copy(retryCount = msg.retryCount + 1))
            retryFailedOrPendingMessage(msg)
        }
    }

    suspend fun onChatScreenOpened(chat: ChatThreadEntity) {
        chatDao.clearUnread(activeUid, chat.id)
        val account = accountDao.getAccount(activeUid) ?: return
        if (!account.readReceiptsEnabled) return
        val messages = chatDao.getMessagesForChat(activeUid, chat.id)
        val unreadIncoming = messages.filter { it.senderId != activeUid && it.senderId != "together_ai" && it.deliveryStatus != "READ" }
        if (unreadIncoming.isEmpty()) return
        chatDao.markIncomingRead(activeUid, chat.id)
        unreadIncoming.groupBy { it.senderId }.forEach { (senderUid, list) ->
            val ids = JSONArray(list.map { it.id })
            val payload = JSONObject().put("messageIds", ids).put("status", "READ").toString()
            dispatchEnvelope(
                targetUid = senderUid,
                envelope = P2pEnvelope(
                    packetId = "ack_read_${chat.id}_${System.currentTimeMillis()}",
                    type = P2pPacketTypes.DELIVERY_ACK,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = senderUid,
                    chatId = chat.id,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    suspend fun editChatMessage(chat: ChatThreadEntity, messageId: String, newPlainBody: String) {
        val existing = chatDao.getMessage(activeUid, messageId) ?: return
        val encrypted = if (chat.e2eeEnabled) {
            CryptoManager.encryptMessage(newPlainBody, chat.id, chat.e2eeFingerprint, chat.sharedKeyHex)
        } else newPlainBody
        val now = System.currentTimeMillis()
        chatDao.upsertMessage(existing.copy(body = encrypted, edited = true, updatedAtMs = now))
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().put("messageId", messageId).put("body", encrypted).toString()
        chat.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "edit_${messageId}_$now",
                    type = P2pPacketTypes.MSG_EDIT,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    chatId = chat.id,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    suspend fun deleteChatMessage(chat: ChatThreadEntity, messageId: String) {
        val existing = chatDao.getMessage(activeUid, messageId) ?: return
        val now = System.currentTimeMillis()
        chatDao.upsertMessage(existing.copy(body = "This message was deleted", deleted = true, encrypted = false, updatedAtMs = now))
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().put("messageId", messageId).toString()
        chat.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "del_${messageId}_$now",
                    type = P2pPacketTypes.MSG_DELETE,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    chatId = chat.id,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    suspend fun reactChatMessage(chat: ChatThreadEntity, msg: MessageEntity, emoji: String) {
        val current = msg.reactionSummary.split(" ").filter { it.isNotBlank() }.toMutableList()
        if (emoji in current) current.remove(emoji) else current.add(emoji)
        val updated = current.joinToString(" ")
        chatDao.upsertMessage(msg.copy(reactionSummary = updated, updatedAtMs = System.currentTimeMillis()))
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().put("messageId", msg.id).put("reactionSummary", updated).toString()
        chat.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "react_${msg.id}_${System.currentTimeMillis()}",
                    type = P2pPacketTypes.MSG_REACT,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    chatId = chat.id,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    suspend fun sendTypingIndicator(chat: ChatThreadEntity, typing: Boolean) {
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().put("typing", typing).toString()
        chat.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "typing_${activeUid}_${System.currentTimeMillis()}",
                    type = P2pPacketTypes.TYPING,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    chatId = chat.id,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    // --- Real Calling & Screen Sharing ---

    fun startCall(title: String, callType: String, memberUids: List<String>, screenShareInitial: Boolean): CallSession {
        val callId = "call_${UUID.randomUUID().toString().take(12)}"
        val members = (listOf(activeUid) + memberUids).distinct()
        val session = CallSession(
            id = callId,
            hostUid = activeUid,
            memberUids = members,
            title = title,
            callType = callType,
            status = "RINGING",
            screenShareUids = if (screenShareInitial) listOf(activeUid) else emptyList()
        )
        _activeCallSession.value = session
        _callAnnotations.value = emptyList()
        networkMonitor.recordCall()

        val peerUid = memberUids.firstOrNull { it != activeUid }
        if (peerUid != null) {
            scope.launch {
                val contact = contactDao.getContact(activeUid, peerUid)
                webRtcManager.startPeerSession(
                    peerUid = peerUid,
                    enableAudio = true,
                    enableVideo = callType != "VOICE",
                    isInitiator = true,
                    peerLanIp = contact?.peerIp.orEmpty()
                )
                val account = accountDao.getAccount(activeUid)
                val payload = JSONObject()
                    .put("callId", callId)
                    .put("title", account?.displayName ?: title)
                    .put("callType", callType)
                    .toString()
                dispatchEnvelope(
                    peerUid,
                    P2pEnvelope(
                        packetId = "call_inv_$callId",
                        type = P2pPacketTypes.CALL_INVITE,
                        senderUid = activeUid,
                        senderName = account?.displayName ?: "Caller",
                        senderPublicKey = account?.ecdhPublicKey.orEmpty(),
                        senderLanIp = lanServer.getLocalIpv4Address(),
                        senderLanPort = lanServer.currentPort,
                        targetUid = peerUid,
                        payloadJson = payload
                    ),
                    allowQueue = false
                )
            }
        }
        return session
    }

    fun acceptIncomingCall(invite: IncomingCallInvite) {
        _incomingCallInvite.value = null
        val session = CallSession(
            id = invite.callId,
            hostUid = invite.callerUid,
            memberUids = listOf(activeUid, invite.callerUid).distinct(),
            title = invite.callerName,
            callType = invite.callType,
            status = "ACTIVE"
        )
        _activeCallSession.value = session
        _callAnnotations.value = emptyList()
        networkMonitor.recordCall()

        scope.launch {
            val contact = contactDao.getContact(activeUid, invite.callerUid)
            webRtcManager.startPeerSession(
                peerUid = invite.callerUid,
                enableAudio = true,
                enableVideo = invite.callType != "VOICE",
                isInitiator = false,
                peerLanIp = contact?.peerIp.orEmpty()
            )
            val account = accountDao.getAccount(activeUid)
            dispatchEnvelope(
                invite.callerUid,
                P2pEnvelope(
                    packetId = "call_acc_${invite.callId}",
                    type = P2pPacketTypes.CALL_ACCEPT,
                    senderUid = activeUid,
                    senderName = account?.displayName ?: "Peer",
                    targetUid = invite.callerUid,
                    payloadJson = JSONObject().put("callId", invite.callId).toString()
                ),
                allowQueue = false
            )
        }
    }

    fun rejectIncomingCall(invite: IncomingCallInvite) {
        _incomingCallInvite.value = null
        scope.launch {
            val account = accountDao.getAccount(activeUid)
            callLogDao.insert(
                CallLogEntity(
                    id = "log_${UUID.randomUUID()}",
                    ownerUid = activeUid,
                    peerUid = invite.callerUid,
                    peerName = invite.callerName,
                    callMode = invite.callType,
                    direction = "MISSED",
                    connectionType = "Direct P2P",
                    durationSeconds = 0L
                )
            )
            dispatchEnvelope(
                invite.callerUid,
                P2pEnvelope(
                    packetId = "call_rej_${invite.callId}",
                    type = P2pPacketTypes.CALL_REJECT,
                    senderUid = activeUid,
                    senderName = account?.displayName ?: "Peer",
                    targetUid = invite.callerUid,
                    payloadJson = JSONObject().put("callId", invite.callId).toString()
                ),
                allowQueue = false
            )
        }
    }

    fun endActiveCall(durationSeconds: Long) {
        val current = _activeCallSession.value ?: return
        val transport = webRtcManager.state.value.transportMode
        webRtcManager.closeSession()
        _activeCallSession.value = null
        scope.launch {
            val peerUid = current.memberUids.firstOrNull { it != activeUid } ?: activeUid
            callLogDao.insert(
                CallLogEntity(
                    id = "log_${UUID.randomUUID()}",
                    ownerUid = activeUid,
                    peerUid = peerUid,
                    peerName = current.title,
                    callMode = current.callType,
                    direction = if (current.hostUid == activeUid) "OUTGOING" else "INCOMING",
                    connectionType = transport,
                    durationSeconds = durationSeconds
                )
            )
            val account = accountDao.getAccount(activeUid)
            current.memberUids.filter { it != activeUid }.forEach { peer ->
                dispatchEnvelope(
                    peer,
                    P2pEnvelope(
                        packetId = "call_end_${current.id}",
                        type = P2pPacketTypes.CALL_END,
                        senderUid = activeUid,
                        senderName = account?.displayName ?: "Peer",
                        targetUid = peer,
                        payloadJson = JSONObject().put("callId", current.id).toString()
                    ),
                    allowQueue = false
                )
            }
        }
    }

    fun startWebRtcScreenShare(projectionResultIntent: Intent) {
        webRtcManager.startScreenShareTrack(projectionResultIntent)
        val cur = _activeCallSession.value ?: return
        _activeCallSession.value = cur.copy(
            screenShareUids = (cur.screenShareUids + activeUid).distinct(),
            callType = if (cur.callType == "DUAL_SCREEN") "DUAL_SCREEN" else "SCREEN_SHARE"
        )
    }

    fun stopWebRtcScreenShare() {
        webRtcManager.stopScreenShareTrack()
        val cur = _activeCallSession.value ?: return
        _activeCallSession.value = cur.copy(
            screenShareUids = cur.screenShareUids.filter { it != activeUid }
        )
    }

    fun sendRemoteAnnotation(call: CallSession, authorName: String, kind: String, instruction: String, pointsEncoded: String) {
        val ann = RemoteAnnotation(
            id = "ann_${UUID.randomUUID()}",
            callId = call.id,
            authorUid = activeUid,
            authorName = authorName,
            memberUids = call.memberUids,
            kind = kind,
            instruction = instruction,
            pointsEncoded = pointsEncoded
        )
        _callAnnotations.value = _callAnnotations.value + ann
        scope.launch {
            val payload = JSONObject()
                .put("callId", call.id)
                .put("authorName", authorName)
                .put("kind", kind)
                .put("instruction", instruction)
                .put("pointsEncoded", pointsEncoded)
                .toString()
            call.memberUids.filter { it != activeUid }.forEach { peer ->
                dispatchEnvelope(
                    peer,
                    P2pEnvelope(
                        packetId = "ann_${UUID.randomUUID()}",
                        type = P2pPacketTypes.CALL_ANNOTATION,
                        senderUid = activeUid,
                        senderName = authorName,
                        targetUid = peer,
                        payloadJson = payload
                    ),
                    allowQueue = false
                )
            }
        }
    }

    // --- Watch Room & Collaborative Workspace P2P Sync ---

    suspend fun syncExperienceRoom(room: ExperienceRoomEntity) {
        experienceRoomDao.upsert(room)
        val account = accountDao.getAccount(activeUid) ?: return
        val packetType = if (room.roomType == "WATCH") P2pPacketTypes.WATCH_SYNC else P2pPacketTypes.WORKSPACE_SYNC
        val payload = JSONObject().apply {
            put("id", room.id)
            put("roomType", room.roomType)
            put("title", room.title)
            put("hostUid", room.hostUid)
            put("memberUidsCsv", room.memberUidsCsv)
            put("inviteCode", room.inviteCode)
            put("privacy", room.privacy)
            put("watchMode", room.watchMode)
            put("videoTitle", room.videoTitle)
            put("youtubeVideoId", room.youtubeVideoId)
            put("playbackState", room.playbackState)
            put("positionMs", room.positionMs)
            put("hostLocked", room.hostLocked)
            put("latestReaction", room.latestReaction)
            put("sharedNotes", room.sharedNotes)
            put("sharedLinks", room.sharedLinks)
            put("tasksJson", room.tasksJson)
            put("strokesJson", room.strokesJson)
            put("updatedAtMs", room.updatedAtMs)
        }.toString()

        room.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "room_${room.id}_${room.updatedAtMs}",
                    type = packetType,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    suspend fun broadcastStatus(status: StatusEntity, targetUids: List<String>) {
        statusDao.upsert(status)
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().apply {
            put("id", status.id)
            put("authorUid", status.authorUid)
            put("authorName", status.authorName)
            put("authorUsername", status.authorUsername)
            put("authorAvatarColorHex", status.authorAvatarColorHex)
            put("mediaType", status.mediaType)
            put("caption", status.caption)
            put("imageBase64", status.imageBase64)
            put("videoUri", status.videoUri)
            put("videoDurationMs", status.videoDurationMs)
            put("bgColorHex", status.bgColorHex)
            put("visibility", status.visibility)
            put("allowedUidsCsv", status.allowedUidsCsv)
            put("excludedUidsCsv", status.excludedUidsCsv)
            put("createdAtMs", status.createdAtMs)
            put("expiresAtMs", status.expiresAtMs)
        }.toString()

        targetUids.filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "st_${status.id}_$peerUid",
                    type = P2pPacketTypes.STATUS_POST,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    payloadJson = payload
                ),
                allowQueue = false
            )
        }
    }

    // --- Transport Dispatch & Incoming Envelope Routing ---

    private suspend fun dispatchEnvelope(targetUid: String, envelope: P2pEnvelope, allowQueue: Boolean): Boolean {
        // 1. Try open WebRTC DataChannel
        if (webRtcManager.sendOverDataChannel(targetUid, envelope)) {
            networkMonitor.recordMessageSent(viaP2pDirect = true, bytes = envelope.toJsonString().length.toLong())
            return true
        }
        // 2. Try direct LAN IP/port socket
        val peer = nearbyLanPeers.value[targetUid]
        val contact = contactDao.getContact(activeUid, targetUid)
        val ip = peer?.lanIp?.ifBlank { null } ?: contact?.peerIp?.ifBlank { null }
        val port = peer?.lanPort?.takeIf { it > 0 } ?: (contact?.peerPort?.takeIf { it > 0 } ?: 0)
        if (!ip.isNullOrBlank() && port > 0) {
            if (lanServer.sendDirectLanEnvelope(ip, port, envelope)) {
                networkMonitor.recordMessageSent(viaP2pDirect = true, bytes = envelope.toJsonString().length.toLong())
                return true
            }
        }
        // 3. Fallback to E2EE zero-storage relay (ntfy.sh / custom WSS)
        if (!networkMonitor.isOnline.value && allowQueue) {
            return false
        }
        val relayed = signalingService.sendEnvelopeToPeer(targetUid, envelope)
        if (relayed) {
            networkMonitor.recordMessageSent(viaP2pDirect = false, bytes = envelope.toJsonString().length.toLong())
        }
        return relayed
    }

    private suspend fun handleIncomingEnvelope(env: P2pEnvelope, viaDirectLan: Boolean) {
        if (activeUid.isBlank() || env.senderUid == activeUid) return
        if (!signalingService.markSeen(env.packetId) && viaDirectLan) {
            // Note: still allow WebRTC SDP/ICE even if packetId was seen via one transport; deduplication mainly protects chat inserts
            if (env.type !in setOf(P2pPacketTypes.RTC_OFFER, P2pPacketTypes.RTC_ANSWER, P2pPacketTypes.RTC_ICE)) return
        }

        // Auto-save or refresh sender contact card & ECDH public key
        upsertPeerFromEnvelope(env)
        val senderBlocked = contactDao.getContact(activeUid, env.senderUid)?.blocked == true
        if (senderBlocked) return

        val obj = try { JSONObject(env.payloadJson) } catch (_: Exception) { JSONObject() }

        when (env.type) {
            P2pPacketTypes.CHAT_MESSAGE -> handleIncomingChatMessage(env, obj)
            P2pPacketTypes.DELIVERY_ACK -> handleIncomingDeliveryAck(env, obj)
            P2pPacketTypes.MSG_EDIT -> {
                val msgId = obj.optString("messageId")
                val body = obj.optString("body")
                chatDao.getMessage(activeUid, msgId)?.let { cur ->
                    chatDao.upsertMessage(cur.copy(body = body, edited = true, updatedAtMs = System.currentTimeMillis()))
                }
            }
            P2pPacketTypes.MSG_DELETE -> {
                val msgId = obj.optString("messageId")
                chatDao.getMessage(activeUid, msgId)?.let { cur ->
                    chatDao.upsertMessage(cur.copy(body = "This message was deleted", deleted = true, encrypted = false, updatedAtMs = System.currentTimeMillis()))
                }
            }
            P2pPacketTypes.MSG_REACT -> {
                val msgId = obj.optString("messageId")
                val summary = obj.optString("reactionSummary")
                chatDao.getMessage(activeUid, msgId)?.let { cur ->
                    chatDao.upsertMessage(cur.copy(reactionSummary = summary, updatedAtMs = System.currentTimeMillis()))
                }
            }
            P2pPacketTypes.TYPING -> {
                val typing = obj.optBoolean("typing", false)
                chatDao.getChat(activeUid, env.chatId)?.let { chat ->
                    val current = chat.typingUidsCsv.fromCsv().toMutableList()
                    if (typing && env.senderUid !in current) current.add(env.senderUid)
                    else if (!typing) current.remove(env.senderUid)
                    chatDao.upsertChat(chat.copy(typingUidsCsv = current.toCsv()))
                }
            }
            P2pPacketTypes.CALL_INVITE -> {
                _incomingCallInvite.value = IncomingCallInvite(
                    callId = obj.optString("callId"),
                    callerUid = env.senderUid,
                    callerName = env.senderName,
                    title = obj.optString("title", env.senderName),
                    callType = obj.optString("callType", "VIDEO")
                )
            }
            P2pPacketTypes.CALL_ACCEPT -> {
                _activeCallSession.value = _activeCallSession.value?.copy(status = "ACTIVE")
            }
            P2pPacketTypes.CALL_REJECT, P2pPacketTypes.CALL_END -> {
                if (_incomingCallInvite.value?.callerUid == env.senderUid) {
                    _incomingCallInvite.value = null
                }
                if (_activeCallSession.value?.memberUids?.contains(env.senderUid) == true) {
                    webRtcManager.closeSession()
                    _activeCallSession.value = null
                }
            }
            P2pPacketTypes.RTC_OFFER -> {
                val sdp = obj.optString("sdp")
                if (sdp.isNotBlank()) {
                    val callType = _activeCallSession.value?.callType ?: "VIDEO"
                    webRtcManager.handleIncomingOffer(
                        senderUid = env.senderUid,
                        sdpText = sdp,
                        enableAudio = _activeCallSession.value != null,
                        enableVideo = _activeCallSession.value != null && callType != "VOICE"
                    )
                }
            }
            P2pPacketTypes.RTC_ANSWER -> {
                val sdp = obj.optString("sdp")
                if (sdp.isNotBlank()) webRtcManager.handleIncomingAnswer(sdp)
            }
            P2pPacketTypes.RTC_ICE -> {
                webRtcManager.handleIncomingIce(env.payloadJson)
            }
            P2pPacketTypes.CALL_ANNOTATION -> {
                val ann = RemoteAnnotation(
                    id = "ann_${UUID.randomUUID()}",
                    callId = obj.optString("callId"),
                    authorUid = env.senderUid,
                    authorName = obj.optString("authorName", env.senderName),
                    kind = obj.optString("kind", "POINTER"),
                    instruction = obj.optString("instruction", ""),
                    pointsEncoded = obj.optString("pointsEncoded", "")
                )
                _callAnnotations.value = _callAnnotations.value + ann
            }
            P2pPacketTypes.WATCH_SYNC, P2pPacketTypes.WORKSPACE_SYNC -> {
                val room = ExperienceRoomEntity(
                    id = obj.optString("id"),
                    ownerUid = activeUid,
                    roomType = obj.optString("roomType", if (env.type == P2pPacketTypes.WATCH_SYNC) "WATCH" else "WORKSPACE"),
                    title = obj.optString("title", "Shared Room"),
                    hostUid = obj.optString("hostUid", env.senderUid),
                    memberUidsCsv = obj.optString("memberUidsCsv", listOf(activeUid, env.senderUid).toCsv()),
                    inviteCode = obj.optString("inviteCode", ""),
                    privacy = obj.optString("privacy", "FRIENDS"),
                    watchMode = obj.optString("watchMode", "SYNC_VIDEO"),
                    videoTitle = obj.optString("videoTitle", ""),
                    youtubeVideoId = obj.optString("youtubeVideoId", ""),
                    playbackState = obj.optString("playbackState", "PAUSED"),
                    positionMs = obj.optLong("positionMs", 0L),
                    hostLocked = obj.optBoolean("hostLocked", false),
                    latestReaction = obj.optString("latestReaction", ""),
                    sharedNotes = obj.optString("sharedNotes", ""),
                    sharedLinks = obj.optString("sharedLinks", ""),
                    tasksJson = obj.optString("tasksJson", "[]"),
                    strokesJson = obj.optString("strokesJson", "[]"),
                    updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                )
                if (room.id.isNotBlank()) {
                    experienceRoomDao.upsert(room)
                }
            }
            P2pPacketTypes.STATUS_POST -> {
                val st = StatusEntity(
                    id = obj.optString("id"),
                    ownerUid = activeUid,
                    authorUid = obj.optString("authorUid", env.senderUid),
                    authorName = obj.optString("authorName", env.senderName),
                    authorUsername = obj.optString("authorUsername", env.senderUsername),
                    authorAvatarColorHex = obj.optString("authorAvatarColorHex", "#6366F1"),
                    mediaType = obj.optString("mediaType", "TEXT"),
                    caption = obj.optString("caption", ""),
                    imageBase64 = obj.optString("imageBase64", ""),
                    videoUri = obj.optString("videoUri", ""),
                    videoDurationMs = obj.optLong("videoDurationMs", 0L),
                    bgColorHex = obj.optString("bgColorHex", "#6366F1"),
                    visibility = obj.optString("visibility", "CONTACTS"),
                    allowedUidsCsv = obj.optString("allowedUidsCsv", ""),
                    excludedUidsCsv = obj.optString("excludedUidsCsv", ""),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    expiresAtMs = obj.optLong("expiresAtMs", System.currentTimeMillis() + 86_400_000L)
                )
                if (st.id.isNotBlank()) statusDao.upsert(st)
            }
        }
    }

    private suspend fun upsertPeerFromEnvelope(env: P2pEnvelope) {
        val myAcc = accountDao.getAccount(activeUid) ?: return
        val existing = contactDao.getContact(activeUid, env.senderUid)
        val pubKey = env.senderPublicKey.ifBlank { existing?.ecdhPublicKey.orEmpty() }
        val ip = env.senderLanIp.ifBlank { existing?.peerIp.orEmpty() }
        val port = if (env.senderLanPort > 0) env.senderLanPort else (existing?.peerPort ?: 0)
        val fp = if (pubKey.isNotBlank()) KeystoreCryptoManager.formatPublicKeyFingerprint(pubKey) else existing?.verifiedFingerprint.orEmpty()
        contactDao.upsert(
            ContactEntity(
                ownerUid = activeUid,
                contactUid = env.senderUid,
                username = env.senderUsername.ifBlank { existing?.username ?: env.senderUid.take(8) },
                displayName = env.senderName.ifBlank { existing?.displayName ?: "Peer" },
                e164Phone = existing?.e164Phone.orEmpty(),
                phoneMasked = existing?.phoneMasked.orEmpty(),
                phoneHash = existing?.phoneHash.orEmpty(),
                avatarColorHex = existing?.avatarColorHex ?: "#14B8A6",
                bio = existing?.bio.orEmpty(),
                ecdhPublicKey = pubKey,
                peerIp = ip,
                peerPort = port,
                online = true,
                lastSeenMs = System.currentTimeMillis(),
                favorite = existing?.favorite ?: false,
                blocked = existing?.blocked ?: false,
                verifiedFingerprint = fp,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        if (pubKey.isNotBlank()) {
            val myPriv = KeystoreCryptoManager.unsealWithKeystore(myAcc.ecdhPrivateKeyEnc)
            val sharedKeyHex = KeystoreCryptoManager.deriveSharedSecretHex(myPriv, pubKey).orEmpty()
            val directChatId = buildDirectChatId(activeUid, env.senderUid)
            chatDao.getChat(activeUid, directChatId)?.let { chat ->
                if (sharedKeyHex.isNotBlank() && chat.sharedKeyHex != sharedKeyHex) {
                    chatDao.upsertChat(chat.copy(sharedKeyHex = sharedKeyHex, e2eeFingerprint = fp))
                }
            }
        }
    }

    private suspend fun handleIncomingChatMessage(env: P2pEnvelope, obj: JSONObject) {
        val messageId = obj.optString("messageId")
        val chatId = obj.optString("chatId", buildDirectChatId(activeUid, env.senderUid))
        val chatType = obj.optString("chatType", "DIRECT")
        val memberList = obj.optJSONArray("memberUids")?.toStringList().orEmpty().ifEmpty {
            listOf(activeUid, env.senderUid)
        }
        val myAcc = accountDao.getAccount(activeUid) ?: return
        val contact = contactDao.getContact(activeUid, env.senderUid)
        val myPriv = KeystoreCryptoManager.unsealWithKeystore(myAcc.ecdhPrivateKeyEnc)
        val sharedKeyHex = if (chatType == "DIRECT" && contact?.ecdhPublicKey?.isNotBlank() == true) {
            KeystoreCryptoManager.deriveSharedSecretHex(myPriv, contact.ecdhPublicKey).orEmpty()
        } else ""

        val fingerprint = obj.optString("e2eeFingerprint").ifBlank {
            contact?.verifiedFingerprint?.ifBlank { CryptoManager.generateSafetyFingerprint(chatId, memberList) }
                ?: CryptoManager.generateSafetyFingerprint(chatId, memberList)
        }

        val existingChat = chatDao.getChat(activeUid, chatId)
        val encryptedBody = obj.optString("body")
        val encrypted = obj.optBoolean("encrypted", false)
        val previewPlain = if (encrypted) {
            CryptoManager.decryptMessage(encryptedBody, chatId, fingerprint, sharedKeyHex)
        } else encryptedBody

        val mediaType = obj.optString("messageType", "TEXT")
        val mediaName = obj.optString("mediaName", "")
        val mediaSizeBytes = obj.optLong("mediaSizeBytes", 0L)
        val mediaSha = obj.optString("mediaSha256", "")
        val inlineBase64 = obj.optString("inlineBase64", "")

        var localMediaPath = ""
        if (inlineBase64.isNotBlank()) {
            try {
                val mediaDir = File(appContext.filesDir, "media").apply { mkdirs() }
                val safeName = mediaName.ifBlank { "${messageId}.bin" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(mediaDir, "${messageId}_$safeName")
                dest.writeBytes(Base64.decode(inlineBase64, Base64.NO_WRAP))
                localMediaPath = dest.absolutePath
            } catch (_: Exception) {
            }
        }

        val entity = MessageEntity(
            id = messageId,
            ownerUid = activeUid,
            chatId = chatId,
            senderId = if (obj.optBoolean("isAiGenerated", false)) "together_ai" else env.senderUid,
            senderName = obj.optString("senderName", env.senderName),
            memberUidsCsv = memberList.toCsv(),
            messageType = mediaType,
            body = encryptedBody,
            encrypted = encrypted,
            mediaLocalPath = localMediaPath,
            mediaName = mediaName,
            mediaSizeBytes = mediaSizeBytes,
            mediaSha256 = mediaSha,
            mediaMeta = obj.optString("mediaMeta", ""),
            mediaDownloadState = if (localMediaPath.isNotBlank() || mediaSizeBytes == 0L) "READY" else "REMOTE_AVAILABLE",
            isAiGenerated = obj.optBoolean("isAiGenerated", false),
            aiVisibility = obj.optString("aiVisibility", "SHARED"),
            replyToId = obj.optString("replyToId", ""),
            replyPreview = obj.optString("replyPreview", ""),
            deliveryStatus = "DELIVERED",
            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
            updatedAtMs = System.currentTimeMillis()
        )

        val inserted = chatDao.insertMessageIfNew(entity)
        val threadTitle = if (chatType == "DIRECT") env.senderName else obj.optString("chatTitle", "Group Room")
        val updatedChat = (existingChat ?: ChatThreadEntity(
            id = chatId,
            ownerUid = activeUid,
            chatType = chatType,
            title = threadTitle,
            createdBy = env.senderUid,
            memberUidsCsv = memberList.toCsv(),
            participantSummary = env.senderName,
            e2eeEnabled = encrypted,
            e2eeFingerprint = fingerprint,
            sharedKeyHex = sharedKeyHex,
            disappearingHours = obj.optLong("disappearingHours", 0L)
        )).copy(
            lastMessageText = previewPlain.take(60),
            lastMessageSenderId = env.senderUid,
            unreadCount = (existingChat?.unreadCount ?: 0) + if (inserted != -1L) 1 else 0,
            sharedKeyHex = sharedKeyHex.ifBlank { existingChat?.sharedKeyHex.orEmpty() },
            typingUidsCsv = (existingChat?.typingUidsCsv?.fromCsv().orEmpty() - env.senderUid).toCsv(),
            updatedAtMs = System.currentTimeMillis()
        )
        chatDao.upsertChat(updatedChat)

        // Genuine delivery ACK sent ONLY AFTER saving locally in Room!
        val ackPayload = JSONObject()
            .put("messageIds", JSONArray().put(messageId))
            .put("status", "DELIVERED")
            .toString()
        dispatchEnvelope(
            targetUid = env.senderUid,
            envelope = P2pEnvelope(
                packetId = "ack_deliv_$messageId",
                type = P2pPacketTypes.DELIVERY_ACK,
                senderUid = activeUid,
                senderName = myAcc.displayName,
                targetUid = env.senderUid,
                chatId = chatId,
                payloadJson = ackPayload
            ),
            allowQueue = false
        )
    }

    private suspend fun handleIncomingDeliveryAck(env: P2pEnvelope, obj: JSONObject) {
        val status = obj.optString("status", "DELIVERED")
        val ids = obj.optJSONArray("messageIds")?.toStringList().orEmpty()
        ids.forEach { msgId ->
            val cur = chatDao.getMessage(activeUid, msgId)
            if (cur != null) {
                // Only promote PENDING/SENDING/SENT -> DELIVERED -> READ
                val shouldUpdate = when (status) {
                    "READ" -> true
                    "DELIVERED" -> cur.deliveryStatus != "READ"
                    else -> false
                }
                if (shouldUpdate) {
                    chatDao.updateDeliveryStatus(activeUid, msgId, status)
                }
            }
        }
    }

    private suspend fun handleBinaryFileSaved(
        senderUid: String,
        chatId: String,
        messageId: String,
        fileName: String,
        mediaType: String,
        file: File,
        sha256: String
    ) {
        val existing = chatDao.getMessage(activeUid, messageId)
        if (existing != null) {
            chatDao.upsertMessage(
                existing.copy(
                    mediaLocalPath = file.absolutePath,
                    mediaName = fileName,
                    mediaSizeBytes = file.length(),
                    mediaSha256 = sha256,
                    mediaMeta = if (mediaType == "VOICE") "${file.absolutePath}|Voice" else existing.mediaMeta,
                    mediaDownloadState = "READY",
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun stop() {
        lanServer.stop()
        signalingService.stop()
        webRtcManager.closeSession()
        networkMonitor.release()
    }
}

fun PeerIdentityCard.toPublicProfile(): PublicProfile = PublicProfile(
    id = uid,
    userId = uid,
    username = username,
    usernameLower = username.lowercase(),
    displayName = displayName,
    statusText = bio,
    online = online,
    avatarColorHex = avatarColorHex,
    phoneHash = phoneHash,
    phoneMasked = phoneMasked,
    discoverableByPhone = phoneHash.isNotBlank()
)
