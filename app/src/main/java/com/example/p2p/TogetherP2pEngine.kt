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
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.PricingConfigEntity
import com.example.data.local.StatusEntity
import com.example.data.local.TogetherDatabase
import com.example.data.local.WatchChatMessageEntity
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import com.example.data.local.WorkspaceFileEntity
import com.example.core.DocumentCodec
import com.example.core.SpreadsheetData
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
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
import java.util.concurrent.ConcurrentHashMap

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
    val numberMarketplaceDao = db.numberMarketplaceDao()
    val numberRepository = com.example.data.TogetherNumberRepository(accountDao, numberMarketplaceDao, appContext)
    val workDao = db.workDao()
    val adminAndStreamDao = db.adminAndStreamDao()
    val friendRequestDao = db.friendRequestDao()
    val friendsAndPrivacyRepository = com.example.data.FriendsAndPrivacyRepository(
        appContext,
        accountDao,
        contactDao,
        friendRequestDao
    )
    private var watchRoomListener: com.google.firebase.firestore.ListenerRegistration? = null

    val networkMonitor = P2pNetworkMonitor(appContext, usageMetricDao)

    private var activeUid: String = ""

    private val lanServer = LanDiscoveryServer(appContext) { env ->
        handleIncomingEnvelope(env, viaDirectLan = true)
    }

    private val signalingService = P2pSignalingService(networkMonitor) { env ->
        handleIncomingEnvelope(env, viaDirectLan = false)
    }

    private val cloudSignalingService = CloudSignalingService(appContext) { env ->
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
    val cloudConnected: StateFlow<Boolean> = cloudSignalingService.cloudConnected
    val lastRelayError: StateFlow<String?> = signalingService.lastRelayError
    val quotaSummary: StateFlow<QuotaStatusSummary> = networkMonitor.quotaSummary
    val webRtcState: StateFlow<WebRtcSessionState> = webRtcManager.state

    private val discoveredPeerCards = ConcurrentHashMap<String, PeerIdentityCard>()
    private val lastTypingSent = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    private val _lastDeliveryError = MutableStateFlow<String?>(null)
    val lastDeliveryError: StateFlow<String?> = _lastDeliveryError.asStateFlow()

    private val _activeCallSession = MutableStateFlow<CallSession?>(null)
    val activeCallSession: StateFlow<CallSession?> = _activeCallSession.asStateFlow()

    private val _incomingCallInvite = MutableStateFlow<IncomingCallInvite?>(null)
    val incomingCallInvite: StateFlow<IncomingCallInvite?> = _incomingCallInvite.asStateFlow()

    private val _callAnnotations = MutableStateFlow<List<RemoteAnnotation>>(emptyList())
    val callAnnotations: StateFlow<List<RemoteAnnotation>> = _callAnnotations.asStateFlow()

    private var queueFlushStarted = false

    @androidx.annotation.VisibleForTesting
    internal fun setActiveUidForTest(uid: String) {
        activeUid = uid
    }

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
            val myPriv = KeystoreCryptoManager.unsealWithKeystore(account.ecdhPrivateKeyEnc)
            cloudSignalingService.start(
                localUid = account.uid,
                card = updatedCard,
                myPrivateKeyBase64 = myPriv
            )
            signalingService.start(
                myCard = updatedCard,
                usernameLookupKey = account.usernameLower,
                phoneHashLookupKey = if (account.discoverableByPhone) account.phoneHash else null,
                customSignalingUrl = if (settings.signalingMode == "CUSTOM_WSS") settings.customSignalingUrl else "",
                myPrivateKeyBase64 = myPriv
            )

            statusDao.purgeExpired()
            ensureSeededMarketplaceAndPricing(account.togetherCountryIso)
            friendsAndPrivacyRepository.startRealtimeSync(account.uid)
            flushOfflineQueue()
            startPeriodicQueueMonitor()
        }
    }

    suspend fun ensureSeededMarketplaceAndPricing(primaryCountryIso: String = "PK") {
        numberRepository.ensureSeededCatalog(primaryCountryIso)
    }

    private fun startPeriodicQueueMonitor() {
        if (queueFlushStarted) return
        queueFlushStarted = true
        scope.launch {
            networkMonitor.isOnline.collect { online ->
                if (online && activeUid.isNotBlank()) {
                    flushOfflineQueue()
                    webRtcManager.restartIceIfActive()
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
        online = account.onlineStatus,
        togetherNumber = account.togetherNumber,
        togetherNumberCategory = account.togetherNumberCategory,
        togetherCountryIso = account.togetherCountryIso,
        togetherCountryDialCode = account.togetherCountryDialCode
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

        // 1. Authoritative global cloud directory lookup (works across countries & networks)
        cloudSignalingService.searchGlobalDirectory(q).forEach { card ->
            discoveredPeerCards[card.uid] = card
            results[card.uid] = card
        }

        // 2. Local accounts, contacts & LAN NSD peers (Together Number & username — no mobile numbers)
        val parsedQualified = CountryCodes.parseQualifiedInput(q)
        val cleanDigits = q.filter { it.isDigit() }
        if (parsedQualified != null) {
            accountDao.getByQualifiedTogetherNumber(parsedQualified.registryKey)?.let { acc ->
                results[acc.uid] = buildIdentityCard(acc)
            }
        } else if (cleanDigits.length == 10 && q.none { it.isLetter() }) {
            accountDao.getByTogetherNumber(cleanDigits)?.let { acc ->
                results[acc.uid] = PeerIdentityCard(
                    uid = acc.uid,
                    username = acc.username,
                    displayName = acc.displayName,
                    phoneHash = "",
                    phoneMasked = CountryCodes.formatQualified(acc.togetherCountryIso, acc.togetherCountryDialCode, acc.togetherNumber),
                    bio = acc.bio,
                    avatarColorHex = acc.avatarColorHex,
                    ecdhPublicKey = acc.ecdhPublicKey,
                    online = acc.onlineStatus,
                    togetherNumber = acc.togetherNumber,
                    togetherNumberCategory = acc.togetherNumberCategory,
                    togetherCountryIso = acc.togetherCountryIso,
                    togetherCountryDialCode = acc.togetherCountryDialCode
                )
            }
        }
        contactDao.searchContacts(activeUid, q.removePrefix("@").removePrefix("#")).forEach { c ->
            results[c.contactUid] = PeerIdentityCard(
                uid = c.contactUid,
                username = c.username,
                displayName = c.displayName,
                phoneHash = "",
                phoneMasked = c.phoneMasked,
                bio = c.bio,
                avatarColorHex = c.avatarColorHex,
                ecdhPublicKey = c.ecdhPublicKey,
                lanIp = c.peerIp,
                lanPort = c.peerPort,
                online = c.online,
                togetherNumber = c.phoneMasked
            )
        }
        nearbyLanPeers.value.values.forEach { card ->
            discoveredPeerCards[card.uid] = card
            if (card.username.contains(q.removePrefix("@"), ignoreCase = true) ||
                card.displayName.contains(q, ignoreCase = true) ||
                (cleanDigits.isNotBlank() && card.togetherNumber.contains(cleanDigits))
            ) {
                results[card.uid] = card
            }
        }

        // 2. Remote relay bucket discovery by @username or Together Number hash
        if (cleanDigits.length == 10 && q.none { it.isLetter() }) {
            val tnHash = CryptoManager.sha256Hex("TN:$cleanDigits")
            signalingService.queryRemotePeerByPhoneHash(myCard, tnHash)?.let { card ->
                discoveredPeerCards[card.uid] = card
                results[card.uid] = card
            }
        } else {
            val cleanUser = q.removePrefix("@").lowercase().filter { it.isLetterOrDigit() || it == '_' }
            if (cleanUser.length >= 3) {
                signalingService.queryRemotePeerByUsername(myCard, cleanUser)?.let { card ->
                    discoveredPeerCards[card.uid] = card
                    results[card.uid] = card
                }
            }
        }

        return results.values
            .filter { it.uid != activeUid }
            .map { card ->
                discoveredPeerCards[card.uid] = card
                card.toPublicProfile()
            }
    }

    suspend fun importPeerCard(card: PeerIdentityCard): ContactEntity {
        discoveredPeerCards[card.uid] = card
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
            if (sharedKeyHex.isNotBlank() && (chat.sharedKeyHex != sharedKeyHex || chat.e2eeFingerprint != fingerprint)) {
                chatDao.upsertChat(chat.copy(sharedKeyHex = sharedKeyHex, e2eeFingerprint = fingerprint))
            }
        }
        return entity
    }

    suspend fun addContactFromProfile(profile: PublicProfile): ContactEntity {
        val existingContact = contactDao.getContact(activeUid, profile.userId)
        val cachedCard = discoveredPeerCards[profile.userId] ?: nearbyLanPeers.value[profile.userId]
        val card = PeerIdentityCard(
            uid = profile.userId,
            username = profile.username.ifBlank { cachedCard?.username.orEmpty() },
            displayName = profile.displayName.ifBlank { cachedCard?.displayName.orEmpty() },
            phoneHash = profile.phoneHash.ifBlank { cachedCard?.phoneHash.orEmpty() },
            phoneMasked = profile.phoneMasked.ifBlank { cachedCard?.phoneMasked.orEmpty() },
            bio = profile.statusText.ifBlank { cachedCard?.bio.orEmpty() },
            avatarColorHex = profile.avatarColorHex.ifBlank { cachedCard?.avatarColorHex ?: "#14B8A6" },
            ecdhPublicKey = cachedCard?.ecdhPublicKey?.ifBlank { null } ?: existingContact?.ecdhPublicKey.orEmpty(),
            lanIp = cachedCard?.lanIp?.ifBlank { null } ?: existingContact?.peerIp.orEmpty(),
            lanPort = cachedCard?.lanPort?.takeIf { it > 0 } ?: (existingContact?.peerPort ?: 0),
            online = profile.online
        )
        return importPeerCard(card)
    }

    fun buildDirectChatId(uidA: String, uidB: String): String =
        listOf(uidA, uidB).sorted().joinToString("_")

    suspend fun createOrOpenDirectChat(profile: PublicProfile): ChatThreadEntity {
        val myAcc = accountDao.getAccount(activeUid)
        val savedContact = addContactFromProfile(profile)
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
        val initialStatus = if (isLocalOnly) "SENT" else "SENDING"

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

        val finalStatus = if (!isLocalOnly) {
            transmitMessageEntity(chat, entity, localFile)
        } else {
            initialStatus
        }
        return entity.copy(deliveryStatus = finalStatus)
    }

    private suspend fun transmitMessageEntity(chat: ChatThreadEntity, msg: MessageEntity, localFile: File? = null): String {
        val account = accountDao.getAccount(activeUid) ?: return "FAILED"
        val targets = chat.memberUidsCsv.fromCsv().filter { it != activeUid }
        if (targets.isEmpty()) {
            chatDao.updateDeliveryStatus(activeUid, msg.id, "SENT")
            return "SENT"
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
                    // Establish WebRTC DataChannel if needed to stream larger file/voice chunks P2P (with relay fallback)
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
        return nextStatus
    }

    suspend fun retryFailedOrPendingMessage(msg: MessageEntity, resetRetries: Boolean = false) {
        val chat = chatDao.getChat(activeUid, msg.chatId) ?: return
        val file = msg.mediaLocalPath.takeIf { it.isNotBlank() }?.let { File(it) }
        val updated = if (resetRetries) msg.copy(retryCount = 0, deliveryStatus = "SENDING") else msg.copy(deliveryStatus = "SENDING")
        chatDao.upsertMessage(updated)
        transmitMessageEntity(chat, updated, file)
    }

    suspend fun flushOfflineQueue() {
        if (activeUid.isBlank()) return
        signalingService.catchUpNow()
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
        val now = System.currentTimeMillis()
        val prev = lastTypingSent[chat.id]
        if (prev != null) {
            if (!typing && !prev.first) return
            if (typing && prev.first && (now - prev.second) < 4_000L) return
        } else if (!typing) {
            return
        }
        lastTypingSent[chat.id] = typing to now

        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().put("typing", typing).toString()
        chat.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            val env = P2pEnvelope(
                packetId = "typing_${activeUid}_${now}_$peerUid",
                type = P2pPacketTypes.TYPING,
                senderUid = activeUid,
                senderName = account.displayName,
                targetUid = peerUid,
                chatId = chat.id,
                payloadJson = payload
            )
            // Send typing over direct WebRTC/LAN first, only use relay if online
            if (webRtcManager.sendOverDataChannel(peerUid, env)) {
                return@forEach
            }
            val peer = discoveredPeerCards[peerUid] ?: nearbyLanPeers.value[peerUid]
            val contact = contactDao.getContact(activeUid, peerUid)
            val ip = peer?.lanIp?.ifBlank { null } ?: contact?.peerIp?.ifBlank { null }
            val port = peer?.lanPort?.takeIf { it > 0 } ?: (contact?.peerPort?.takeIf { it > 0 } ?: 0)
            if (!ip.isNullOrBlank() && port > 0 && lanServer.sendDirectLanEnvelope(ip, port, env)) {
                return@forEach
            }
            if (networkMonitor.isOnline.value) {
                val peerPubKey = peer?.ecdhPublicKey?.ifBlank { null } ?: contact?.ecdhPublicKey.orEmpty()
                signalingService.sendEnvelopeToPeer(peerUid, env, peerPubKey)
            }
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
        val updated = cur.copy(
            screenShareUids = (cur.screenShareUids + activeUid).distinct(),
            callType = if (cur.callType == "DUAL_SCREEN") "DUAL_SCREEN" else "SCREEN_SHARE"
        )
        _activeCallSession.value = updated
        sendCallStateSync(updated)
    }

    fun stopWebRtcScreenShare() {
        webRtcManager.stopScreenShareTrack()
        val cur = _activeCallSession.value ?: return
        val updated = cur.copy(
            screenShareUids = cur.screenShareUids.filter { it != activeUid }
        )
        _activeCallSession.value = updated
        sendCallStateSync(updated)
    }

    fun updateCallLayoutAndBandwidth(callId: String, layout: String, bandwidth: String) {
        val cur = _activeCallSession.value ?: return
        if (cur.id != callId) return
        val updated = cur.copy(dualLayout = layout, bandwidthMode = bandwidth)
        _activeCallSession.value = updated
        sendCallStateSync(updated)
    }

    fun updateCallDualPeerMode(callId: String, dualPeerEnabled: Boolean) {
        val cur = _activeCallSession.value ?: return
        if (cur.id != callId) return
        val updated = cur.copy(
            callType = if (dualPeerEnabled) "DUAL_SCREEN" else if (cur.screenShareUids.isNotEmpty()) "SCREEN_SHARE" else "VIDEO"
        )
        _activeCallSession.value = updated
        sendCallStateSync(updated)
    }

    private fun sendCallStateSync(session: CallSession) {
        scope.launch {
            val account = accountDao.getAccount(activeUid) ?: return@launch
            val payload = JSONObject()
                .put("callId", session.id)
                .put("callType", session.callType)
                .put("dualLayout", session.dualLayout)
                .put("bandwidthMode", session.bandwidthMode)
                .put("screenShareUids", JSONArray(session.screenShareUids))
                .toString()
            session.memberUids.filter { it != activeUid }.forEach { peer ->
                dispatchEnvelope(
                    peer,
                    P2pEnvelope(
                        packetId = "cstate_${session.id}_${System.currentTimeMillis()}_$peer",
                        type = P2pPacketTypes.CALL_STATE_SYNC,
                        senderUid = activeUid,
                        senderName = account.displayName,
                        targetUid = peer,
                        payloadJson = payload
                    ),
                    allowQueue = false
                )
            }
        }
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
            put("conversationId", room.conversationId)
            put("mediaUrl", room.mediaUrl)
            put("sessionActive", room.sessionActive)
            put("updatedAtMs", room.updatedAtMs)
        }.toString()

        // Mirror WATCH rooms to the authoritative named Firestore database for cross-network sync.
        if (room.roomType == "WATCH") {
            syncWatchRoomToFirestore(room)
        }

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

    private fun namedFirestore(): com.google.firebase.firestore.FirebaseFirestore? {
        val dbId = runCatching { appContext.getString(com.example.R.string.firestore_database_id) }.getOrNull().orEmpty()
        if (dbId.isBlank()) return null
        return runCatching { com.google.firebase.firestore.FirebaseFirestore.getInstance(dbId) }.getOrNull()
    }

    private suspend fun syncWatchRoomToFirestore(room: ExperienceRoomEntity) {
        val fbUid = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        val firestore = namedFirestore() ?: return
        val members = (listOf(fbUid) + room.memberUidsCsv.fromCsv()).distinct().take(25)
        runCatching {
            val docRef = firestore.collection("watch_rooms").document(room.id)
            val data = hashMapOf<String, Any>(
                "hostUid" to room.hostUid.ifBlank { fbUid },
                "memberUids" to members,
                "title" to room.title.ifBlank { "Watch Together" }.take(80),
                "privacy" to (if (room.privacy in listOf("FRIENDS", "INVITE_ONLY")) room.privacy else "FRIENDS"),
                "watchMode" to (if (room.watchMode in listOf("SYNC_VIDEO", "SCREEN_SHARE")) room.watchMode else "SYNC_VIDEO"),
                "videoTitle" to room.videoTitle.ifBlank { "Shared Media" }.take(120),
                "youtubeVideoId" to room.youtubeVideoId.take(32),
                "playbackState" to (if (room.playbackState == "PLAYING") "PLAYING" else "PAUSED"),
                "positionMs" to room.positionMs.coerceIn(0L, 86400000L),
                "hostLocked" to room.hostLocked,
                "inviteCode" to room.inviteCode.ifBlank { "100000" }.take(16),
                "latestReaction" to room.latestReaction.take(32),
                "conversationId" to room.conversationId.take(128),
                "mediaUrl" to room.mediaUrl.take(500),
                "sessionActive" to room.sessionActive,
                "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
            )
            val existingSnap = runCatching { com.google.android.gms.tasks.Tasks.await(docRef.get()) }.getOrNull()
            if (existingSnap == null || !existingSnap.exists()) {
                data["createdAt"] = com.google.firebase.firestore.FieldValue.serverTimestamp()
            }
            docRef.set(data, com.google.firebase.firestore.SetOptions.merge())
        }.onFailure {
            Log.w(TAG, "Watch room Firestore sync skipped: ${it.message}")
        }
    }

    fun startWatchRoomListener(roomId: String?) {
        watchRoomListener?.remove()
        watchRoomListener = null
        if (roomId.isNullOrBlank()) return
        val fbUid = runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return
        val firestore = namedFirestore() ?: return
        watchRoomListener = firestore.collection("watch_rooms").document(roomId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null || !snap.exists()) return@addSnapshotListener
                val members = (snap.get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                if (fbUid !in members && snap.getString("hostUid") != fbUid) return@addSnapshotListener
                val now = System.currentTimeMillis()
                scope.launch {
                    val existing = experienceRoomDao.getRoom(activeUid, roomId)
                    experienceRoomDao.upsert(
                        ExperienceRoomEntity(
                            id = roomId,
                            ownerUid = activeUid,
                            roomType = "WATCH",
                            title = snap.getString("title") ?: existing?.title ?: "Watch Together",
                            hostUid = snap.getString("hostUid") ?: existing?.hostUid ?: fbUid,
                            memberUidsCsv = if (members.isNotEmpty()) members.toCsv() else existing?.memberUidsCsv.orEmpty(),
                            inviteCode = snap.getString("inviteCode") ?: existing?.inviteCode.orEmpty(),
                            privacy = snap.getString("privacy") ?: existing?.privacy ?: "FRIENDS",
                            watchMode = snap.getString("watchMode") ?: existing?.watchMode ?: "SYNC_VIDEO",
                            videoTitle = snap.getString("videoTitle") ?: existing?.videoTitle.orEmpty(),
                            youtubeVideoId = snap.getString("youtubeVideoId") ?: existing?.youtubeVideoId.orEmpty(),
                            playbackState = snap.getString("playbackState") ?: existing?.playbackState ?: "PAUSED",
                            positionMs = snap.getLong("positionMs") ?: existing?.positionMs ?: 0L,
                            hostLocked = snap.getBoolean("hostLocked") ?: existing?.hostLocked ?: false,
                            latestReaction = snap.getString("latestReaction") ?: existing?.latestReaction.orEmpty(),
                            conversationId = snap.getString("conversationId") ?: existing?.conversationId.orEmpty(),
                            mediaUrl = snap.getString("mediaUrl") ?: existing?.mediaUrl.orEmpty(),
                            sessionActive = snap.getBoolean("sessionActive") ?: existing?.sessionActive ?: true,
                            updatedAtMs = now
                        )
                    )
                }
            }
    }

    suspend fun broadcastStatus(status: StatusEntity, targetUids: List<String>) {
        statusDao.upsert(status)
        val account = accountDao.getAccount(activeUid) ?: return
        val senderUid = activeUid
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

        val recipients = targetUids.filter { it != senderUid }.distinct()
        if (recipients.isNotEmpty()) {
            scope.launch {
                recipients.forEach { peerUid ->
                    runCatching {
                        dispatchEnvelope(
                            peerUid,
                            P2pEnvelope(
                                packetId = "st_${status.id}_$peerUid",
                                type = P2pPacketTypes.STATUS_POST,
                                senderUid = senderUid,
                                senderName = account.displayName,
                                targetUid = peerUid,
                                payloadJson = payload
                            ),
                            allowQueue = true
                        )
                    }
                }
            }
        }
    }

    suspend fun recordAndSendStatusView(statusId: String) {
        val cur = statusDao.getStatus(activeUid, statusId) ?: return
        val acc = accountDao.getAccount(activeUid) ?: return
        val viewedAt = System.currentTimeMillis()
        val viewers = cur.viewerUidsCsv.fromCsv().toMutableList()
        val alreadyViewed = activeUid in viewers
        if (!alreadyViewed) {
            viewers.add(activeUid)
            val entry = "$activeUid|${acc.displayName}|$viewedAt"
            val entries = (cur.viewerEntriesCsv.fromCsv().filterNot { it.startsWith("$activeUid|") } + entry).distinct()
            statusDao.upsert(cur.copy(viewerUidsCsv = viewers.toCsv(), viewerEntriesCsv = entries.toCsv()))
        }
        if (cur.authorUid != activeUid && !alreadyViewed) {
            val payload = JSONObject()
                .put("statusId", cur.id)
                .put("viewerUid", activeUid)
                .put("viewerName", acc.displayName)
                .put("viewerUsername", acc.username)
                .put("viewedAtMs", viewedAt)
                .toString()
            dispatchEnvelope(
                targetUid = cur.authorUid,
                envelope = P2pEnvelope(
                    packetId = "sv_${cur.id}_$activeUid",
                    type = P2pPacketTypes.STATUS_VIEW,
                    senderUid = activeUid,
                    senderName = acc.displayName,
                    senderUsername = acc.username,
                    senderPublicKey = acc.ecdhPublicKey,
                    targetUid = cur.authorUid,
                    payloadJson = payload
                ),
                allowQueue = true
            )
        }
    }

    suspend fun reactAndSendStatusReaction(statusId: String, emoji: String) {
        val cur = statusDao.getStatus(activeUid, statusId) ?: return
        val acc = accountDao.getAccount(activeUid) ?: return
        val label = "$emoji (${acc.displayName})"
        val tokens = cur.reactionSummary.split(" • ").filter { it.isNotBlank() }.toMutableList()
        tokens.removeAll { it.endsWith("(${acc.displayName})") }
        tokens.add(label)
        val updatedSummary = tokens.joinToString(" • ")
        statusDao.upsert(cur.copy(reactionSummary = updatedSummary))

        val targets = if (cur.authorUid != activeUid) listOf(cur.authorUid) else emptyList()
        targets.forEach { targetUid ->
            val payload = JSONObject()
                .put("statusId", cur.id)
                .put("reactorUid", activeUid)
                .put("reactorName", acc.displayName)
                .put("emoji", emoji)
                .toString()
            dispatchEnvelope(
                targetUid = targetUid,
                envelope = P2pEnvelope(
                    packetId = "sr_${cur.id}_${activeUid}_${System.currentTimeMillis()}",
                    type = P2pPacketTypes.STATUS_REACT,
                    senderUid = activeUid,
                    senderName = acc.displayName,
                    senderPublicKey = acc.ecdhPublicKey,
                    targetUid = targetUid,
                    payloadJson = payload
                ),
                allowQueue = true
            )
        }
    }

    suspend fun broadcastWorkspaceOp(room: ExperienceRoomEntity, opType: String, strokeObj: JSONObject? = null, targetId: String = "", erased: Boolean = false, clearTimestampMs: Long = 0L) {
        experienceRoomDao.upsert(room)
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().apply {
            put("roomId", room.id)
            put("op", opType)
            if (strokeObj != null) put("stroke", strokeObj)
            if (targetId.isNotBlank()) put("strokeId", targetId)
            put("erased", erased)
            if (clearTimestampMs > 0L) put("clearTimestampMs", clearTimestampMs)
            put("updatedAtMs", room.updatedAtMs)
        }.toString()
        room.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "wsop_${room.id}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
                    type = P2pPacketTypes.WORKSPACE_OP,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    payloadJson = payload
                ),
                allowQueue = true
            )
        }
    }

    // --- Together Work & Stream Real-Time P2P Sync ---

    suspend fun syncWorkDocument(doc: WorkDocumentEntity) {
        workDao.upsertDocument(doc)
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().apply {
            put("id", doc.id)
            put("workspaceId", doc.workspaceId)
            put("title", doc.title)
            put("contentJson", doc.contentJson)
            put("memberUidsCsv", doc.memberUidsCsv)
            put("roleMapJson", doc.roleMapJson)
            put("versionNumber", doc.versionNumber)
            put("updatedAtMs", doc.updatedAtMs)
        }.toString()
        doc.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "doc_${doc.id}_${doc.updatedAtMs}",
                    type = P2pPacketTypes.DOC_SYNC,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    payloadJson = payload
                ),
                allowQueue = true
            )
        }
    }

    suspend fun syncWorkSpreadsheet(sheet: WorkSpreadsheetEntity) {
        workDao.upsertSpreadsheet(sheet)
        val account = accountDao.getAccount(activeUid) ?: return
        val payload = JSONObject().apply {
            put("id", sheet.id)
            put("workspaceId", sheet.workspaceId)
            put("title", sheet.title)
            put("sheetJson", sheet.sheetJson)
            put("memberUidsCsv", sheet.memberUidsCsv)
            put("roleMapJson", sheet.roleMapJson)
            put("versionNumber", sheet.versionNumber)
            put("updatedAtMs", sheet.updatedAtMs)
        }.toString()
        sheet.memberUidsCsv.fromCsv().filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "sheet_${sheet.id}_${sheet.updatedAtMs}",
                    type = P2pPacketTypes.SHEET_SYNC,
                    senderUid = activeUid,
                    senderName = account.displayName,
                    targetUid = peerUid,
                    payloadJson = payload
                ),
                allowQueue = true
            )
        }
    }

    suspend fun sendWatchChatMessage(roomId: String, memberUids: List<String>, text: String) {
        val account = accountDao.getAccount(activeUid) ?: return
        val clean = text.trim()
        if (clean.isBlank()) return
        val msg = WatchChatMessageEntity(
            id = "wc_${UUID.randomUUID().toString().take(10)}",
            roomId = roomId,
            senderUid = activeUid,
            senderName = account.displayName,
            text = clean,
            createdAtMs = System.currentTimeMillis()
        )
        adminAndStreamDao.insertWatchChat(msg)
        val payload = JSONObject()
            .put("id", msg.id)
            .put("roomId", roomId)
            .put("senderName", msg.senderName)
            .put("text", msg.text)
            .put("createdAtMs", msg.createdAtMs)
            .toString()
        memberUids.filter { it != activeUid }.forEach { peerUid ->
            dispatchEnvelope(
                peerUid,
                P2pEnvelope(
                    packetId = "wchat_${msg.id}",
                    type = P2pPacketTypes.WATCH_CHAT,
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
            _lastDeliveryError.value = null
            networkMonitor.recordMessageSent(viaP2pDirect = true, bytes = envelope.toJsonString().length.toLong())
            return true
        }
        // 2. Try direct LAN IP/port socket
        val peer = discoveredPeerCards[targetUid] ?: nearbyLanPeers.value[targetUid]
        val contact = contactDao.getContact(activeUid, targetUid)
        val ip = peer?.lanIp?.ifBlank { null } ?: contact?.peerIp?.ifBlank { null }
        val port = peer?.lanPort?.takeIf { it > 0 } ?: (contact?.peerPort?.takeIf { it > 0 } ?: 0)
        if (!ip.isNullOrBlank() && port > 0) {
            if (lanServer.sendDirectLanEnvelope(ip, port, envelope)) {
                _lastDeliveryError.value = null
                networkMonitor.recordMessageSent(viaP2pDirect = true, bytes = envelope.toJsonString().length.toLong())
                return true
            }
        }
        // 3. Global cloud signaling/delivery (Firestore cloud_inbox — works across countries & cellular NATs)
        val peerPubKey = peer?.ecdhPublicKey?.ifBlank { null } ?: contact?.ecdhPublicKey.orEmpty()
        val cloudDelivered = cloudSignalingService.sendEnvelopeToPeer(targetUid, envelope, peerPubKey)
        if (cloudDelivered) {
            _lastDeliveryError.value = null
            networkMonitor.recordMessageSent(viaP2pDirect = false, bytes = envelope.toJsonString().length.toLong())
            return true
        }
        // 4. Secondary ECDH/E2EE relay fallback (ntfy.sh / custom WSS)
        val relayed = signalingService.sendEnvelopeToPeer(targetUid, envelope, peerPubKey)
        if (relayed) {
            _lastDeliveryError.value = null
            networkMonitor.recordMessageSent(viaP2pDirect = false, bytes = envelope.toJsonString().length.toLong())
        } else {
            _lastDeliveryError.value = cloudSignalingService.lastCloudError.value
                ?: signalingService.lastRelayError.value
                ?: if (allowQueue) "Cloud & relay unreachable. Message queued for retry." else "Unable to reach peer."
        }
        return relayed
    }

    internal suspend fun handleIncomingEnvelope(env: P2pEnvelope, viaDirectLan: Boolean) {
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
            P2pPacketTypes.DISCOVERY_BEACON -> {
                val beaconCard = PeerIdentityCard.fromJson(env.payloadJson) ?: return
                importPeerCard(beaconCard)
            }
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
            P2pPacketTypes.CALL_STATE_SYNC -> {
                val cur = _activeCallSession.value
                val callId = obj.optString("callId")
                if (cur != null && cur.id == callId) {
                    val shareArr = obj.optJSONArray("screenShareUids")?.toStringList().orEmpty()
                    _activeCallSession.value = cur.copy(
                        callType = obj.optString("callType", cur.callType),
                        dualLayout = obj.optString("dualLayout", cur.dualLayout),
                        bandwidthMode = obj.optString("bandwidthMode", cur.bandwidthMode),
                        screenShareUids = shareArr
                    )
                }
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
                    val activeCall = _activeCallSession.value
                    val incomingInvite = _incomingCallInvite.value
                    val callType = activeCall?.callType ?: (incomingInvite?.callType ?: "VIDEO")
                    webRtcManager.handleIncomingOffer(
                        senderUid = env.senderUid,
                        sdpText = sdp,
                        enableAudio = activeCall != null || incomingInvite?.callerUid == env.senderUid,
                        enableVideo = activeCall != null && callType != "VOICE"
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
            P2pPacketTypes.MEDIA_CHUNK -> {
                webRtcManager.handleIncomingMediaChunk(env)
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
                val roomId = obj.optString("id")
                if (roomId.isBlank()) return
                val existing = experienceRoomDao.getRoom(activeUid, roomId)
                val incomingUpdatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                // Reject stale WATCH_SYNC packets so old playback positions/URLs never overwrite newer state.
                if (existing != null && env.type == P2pPacketTypes.WATCH_SYNC && incomingUpdatedAtMs < existing.updatedAtMs) {
                    return
                }
                val incomingStrokes = obj.optString("strokesJson", "[]")
                val mergedStrokes = if (existing != null && env.type == P2pPacketTypes.WORKSPACE_SYNC) {
                    mergeStrokesJson(existing.strokesJson, incomingStrokes)
                } else incomingStrokes
                val room = ExperienceRoomEntity(
                    id = roomId,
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
                    strokesJson = mergedStrokes,
                    conversationId = obj.optString("conversationId", existing?.conversationId.orEmpty()),
                    mediaUrl = obj.optString("mediaUrl", existing?.mediaUrl.orEmpty()),
                    sessionActive = obj.optBoolean("sessionActive", existing?.sessionActive ?: true),
                    updatedAtMs = maxOf(existing?.updatedAtMs ?: 0L, obj.optLong("updatedAtMs", System.currentTimeMillis()))
                )
                experienceRoomDao.upsert(room)
            }
            P2pPacketTypes.WORKSPACE_OP -> {
                val roomId = obj.optString("roomId")
                val cur = experienceRoomDao.getRoom(activeUid, roomId) ?: return
                val op = obj.optString("op")
                val updatedJson = applyWorkspaceOp(
                    currentStrokesJson = cur.strokesJson,
                    op = op,
                    strokeObj = obj.optJSONObject("stroke"),
                    strokeId = obj.optString("strokeId"),
                    erased = obj.optBoolean("erased", false),
                    clearTimestampMs = obj.optLong("clearTimestampMs", 0L)
                )
                experienceRoomDao.upsert(cur.copy(strokesJson = updatedJson, updatedAtMs = System.currentTimeMillis()))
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
            P2pPacketTypes.STATUS_VIEW -> {
                val statusId = obj.optString("statusId")
                val viewerUid = obj.optString("viewerUid", env.senderUid)
                val viewerName = obj.optString("viewerName", env.senderName)
                val viewedAtMs = obj.optLong("viewedAtMs", System.currentTimeMillis())
                if (statusId.isBlank() || viewerUid.isBlank()) return
                val cur = statusDao.getStatus(activeUid, statusId) ?: return
                val viewers = cur.viewerUidsCsv.fromCsv().toMutableList()
                val newEntry = "$viewerUid|$viewerName|$viewedAtMs"
                if (viewerUid !in viewers) viewers.add(viewerUid)
                val entries = (cur.viewerEntriesCsv.fromCsv().filterNot { it.startsWith("$viewerUid|") } + newEntry).distinct()
                statusDao.upsert(cur.copy(viewerUidsCsv = viewers.toCsv(), viewerEntriesCsv = entries.toCsv()))
            }
            P2pPacketTypes.STATUS_REACT -> {
                val statusId = obj.optString("statusId")
                val reactorName = obj.optString("reactorName", env.senderName)
                val emoji = obj.optString("emoji")
                if (statusId.isBlank() || emoji.isBlank()) return
                val cur = statusDao.getStatus(activeUid, statusId) ?: return
                val tokens = cur.reactionSummary.split(" • ").filter { it.isNotBlank() }.toMutableList()
                tokens.removeAll { it.endsWith("($reactorName)") }
                tokens.add("$emoji ($reactorName)")
                statusDao.upsert(cur.copy(reactionSummary = tokens.joinToString(" • ")))
            }
            P2pPacketTypes.DOC_SYNC -> {
                val id = obj.optString("id")
                if (id.isBlank()) return
                val existing = workDao.getDocument(activeUid, id)
                val incomingBlocks = DocumentCodec.decode(obj.optString("contentJson", "[]"))
                val mergedBlocks = if (existing != null) {
                    DocumentCodec.mergeBlocks(DocumentCodec.decode(existing.contentJson), incomingBlocks)
                } else incomingBlocks
                workDao.upsertDocument(
                    WorkDocumentEntity(
                        id = id,
                        ownerUid = activeUid,
                        workspaceId = obj.optString("workspaceId", ""),
                        title = obj.optString("title", existing?.title ?: "Shared Document"),
                        contentJson = DocumentCodec.encode(mergedBlocks),
                        memberUidsCsv = obj.optString("memberUidsCsv", listOf(activeUid, env.senderUid).toCsv()),
                        roleMapJson = obj.optString("roleMapJson", "{}"),
                        syncStatus = "SYNCED_P2P",
                        versionNumber = maxOf(existing?.versionNumber ?: 1, obj.optInt("versionNumber", 1)),
                        updatedAtMs = maxOf(existing?.updatedAtMs ?: 0L, obj.optLong("updatedAtMs", System.currentTimeMillis()))
                    )
                )
            }
            P2pPacketTypes.SHEET_SYNC -> {
                val id = obj.optString("id")
                if (id.isBlank()) return
                val existing = workDao.getSpreadsheet(activeUid, id)
                val incomingUpdatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                val incomingSheet = SpreadsheetData.fromJson(obj.optString("sheetJson", "{}"))
                val merged = if (existing != null) {
                    SpreadsheetData.mergeLww(SpreadsheetData.fromJson(existing.sheetJson), incomingSheet)
                } else incomingSheet
                val resolvedTitle = if (existing != null && incomingUpdatedAtMs < existing.updatedAtMs) {
                    existing.title
                } else {
                    obj.optString("title", existing?.title ?: "Shared Spreadsheet")
                }
                workDao.upsertSpreadsheet(
                    WorkSpreadsheetEntity(
                        id = id,
                        ownerUid = activeUid,
                        workspaceId = obj.optString("workspaceId", existing?.workspaceId ?: ""),
                        title = resolvedTitle,
                        sheetJson = merged.toJsonString(),
                        memberUidsCsv = obj.optString("memberUidsCsv", listOf(activeUid, env.senderUid).toCsv()),
                        roleMapJson = obj.optString("roleMapJson", existing?.roleMapJson ?: "{}"),
                        syncStatus = "SYNCED_P2P",
                        versionNumber = maxOf(existing?.versionNumber ?: 1, obj.optInt("versionNumber", 1)),
                        updatedAtMs = maxOf(existing?.updatedAtMs ?: 0L, incomingUpdatedAtMs)
                    )
                )
            }
            P2pPacketTypes.WATCH_CHAT -> {
                val id = obj.optString("id").ifBlank { "wc_${UUID.randomUUID().toString().take(8)}" }
                val roomId = obj.optString("roomId")
                val text = obj.optString("text")
                if (roomId.isNotBlank() && text.isNotBlank()) {
                    adminAndStreamDao.insertWatchChat(
                        WatchChatMessageEntity(
                            id = id,
                            roomId = roomId,
                            senderUid = env.senderUid,
                            senderName = obj.optString("senderName", env.senderName),
                            text = text.take(500),
                            createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
            P2pPacketTypes.FILE_META -> {
                val id = obj.optString("id")
                val fileName = obj.optString("fileName")
                if (id.isNotBlank() && fileName.isNotBlank()) {
                    workDao.upsertFile(
                        WorkspaceFileEntity(
                            id = id,
                            ownerUid = activeUid,
                            workspaceId = obj.optString("workspaceId", ""),
                            fileName = fileName,
                            mimeType = obj.optString("mimeType", "application/octet-stream"),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            folderName = obj.optString("folderName", "Shared"),
                            uploaderUid = env.senderUid,
                            memberUidsCsv = obj.optString("memberUidsCsv", listOf(activeUid, env.senderUid).toCsv()),
                            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                        )
                    )
                }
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
        val resolvedUsername = env.senderUsername.ifBlank { existing?.username ?: env.senderUid.take(8) }
        val resolvedName = env.senderName.ifBlank { existing?.displayName ?: "Peer" }
        discoveredPeerCards[env.senderUid] = PeerIdentityCard(
            uid = env.senderUid,
            username = resolvedUsername,
            displayName = resolvedName,
            phoneHash = existing?.phoneHash.orEmpty(),
            phoneMasked = existing?.phoneMasked.orEmpty(),
            bio = existing?.bio.orEmpty(),
            avatarColorHex = existing?.avatarColorHex ?: "#14B8A6",
            ecdhPublicKey = pubKey,
            lanIp = ip,
            lanPort = port,
            online = true
        )
        contactDao.upsert(
            ContactEntity(
                ownerUid = activeUid,
                contactUid = env.senderUid,
                username = resolvedUsername,
                displayName = resolvedName,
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
                if (sharedKeyHex.isNotBlank() && (chat.sharedKeyHex != sharedKeyHex || chat.e2eeFingerprint != fp)) {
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
                val mediaDir = if (mediaType == "VOICE") {
                    File(appContext.filesDir, "media/voice")
                } else {
                    File(appContext.filesDir, "media")
                }.apply { mkdirs() }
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
                senderUsername = myAcc.username,
                senderPublicKey = myAcc.ecdhPublicKey,
                senderLanIp = lanServer.getLocalIpv4Address(),
                senderLanPort = lanServer.currentPort,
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
        watchRoomListener?.remove()
        watchRoomListener = null
        friendsAndPrivacyRepository.stopRealtimeSync()
        lanServer.stop()
        cloudSignalingService.stop()
        signalingService.stop()
        webRtcManager.closeSession()
        networkMonitor.release()
    }
}

fun mergeStrokesJson(existingJson: String, incomingJson: String): String {
    val map = linkedMapOf<String, JSONObject>()
    listOf(existingJson, incomingJson).forEach { raw ->
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            val prev = map[id]
            if (prev == null) {
                map[id] = item
            } else {
                val mergedErased = prev.optBoolean("erased", false) || item.optBoolean("erased", false)
                val ts = maxOf(prev.optLong("timestampMs", 0L), item.optLong("timestampMs", 0L))
                map[id] = JSONObject(item.toString()).put("erased", mergedErased).put("timestampMs", ts)
            }
        }
    }
    val sorted = map.values.sortedWith(compareBy<JSONObject> { it.optLong("timestampMs", 0L) }.thenBy { it.optString("id") })
    return JSONArray(sorted).toString()
}

fun applyWorkspaceOp(
    currentStrokesJson: String,
    op: String,
    strokeObj: JSONObject? = null,
    strokeId: String = "",
    erased: Boolean = false,
    clearTimestampMs: Long = 0L
): String {
    val arr = try { JSONArray(currentStrokesJson) } catch (_: Exception) { JSONArray() }
    val map = linkedMapOf<String, JSONObject>()
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val id = item.optString("id")
        if (id.isNotBlank()) map[id] = item
    }
    when (op) {
        "UPSERT" -> if (strokeObj != null) {
            val id = strokeObj.optString("id")
            if (id.isNotBlank()) map[id] = strokeObj
        }
        "SET_ERASED" -> if (strokeId.isNotBlank()) {
            map[strokeId]?.put("erased", erased)
        }
        "CLEAR" -> {
            val cutoff = if (clearTimestampMs > 0L) clearTimestampMs else System.currentTimeMillis()
            map.values.forEach { obj ->
                if (obj.optLong("timestampMs", 0L) <= cutoff) {
                    obj.put("erased", true)
                }
            }
        }
    }
    val sorted = map.values.sortedWith(compareBy<JSONObject> { it.optLong("timestampMs", 0L) }.thenBy { it.optString("id") })
    return JSONArray(sorted).toString()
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
    discoverableByPhone = phoneHash.isNotBlank(),
    togetherNumber = togetherNumber,
    togetherNumberCategory = togetherNumberCategory
)
