package com.example.viewmodel

import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import com.example.core.CountryCodes
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.core.UiState
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CallLogEntity
import com.example.data.local.ChatThreadEntity
import com.example.data.local.ContactEntity
import com.example.data.local.ExperienceRoomEntity
import com.example.data.local.FriendRequestEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.StatusEntity
import com.example.data.local.UsageMetricEntity
import com.example.model.CallLog
import com.example.model.CallSession
import com.example.model.ChatThread
import com.example.model.ContactEntry
import com.example.model.DevicePhoneContact
import com.example.model.PublicProfile
import com.example.model.RemoteAnnotation
import com.example.model.StatusUpdate
import com.example.model.UserPrivate
import com.example.model.WatchRoom
import com.example.model.WorkspaceRoom
import com.example.model.WorkspaceStroke
import com.example.model.WorkspaceTask
import com.example.p2p.IncomingCallInvite
import com.example.p2p.PeerIdentityCard
import com.example.p2p.QuotaStatusSummary
import com.example.p2p.TogetherP2pEngine
import com.example.p2p.WebRtcSessionState
import com.example.p2p.fromCsv
import com.example.p2p.toCsv
import com.example.p2p.toPublicProfile
import com.google.firebase.Timestamp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val engine: TogetherP2pEngine,
    val currentUserId: String
) : ViewModel() {

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PublicProfile>>(emptyList())
    val searchResults: StateFlow<List<PublicProfile>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _deviceContacts = MutableStateFlow<List<DevicePhoneContact>>(emptyList())
    val deviceContacts: StateFlow<List<DevicePhoneContact>> = _deviceContacts.asStateFlow()

    private val _isCallMinimized = MutableStateFlow(false)
    val isCallMinimized: StateFlow<Boolean> = _isCallMinimized.asStateFlow()

    private val _activeWatchRoomId = MutableStateFlow<String?>(null)
    val activeWatchRoomId: StateFlow<String?> = _activeWatchRoomId.asStateFlow()

    private val _activeWorkspaceId = MutableStateFlow<String?>(null)
    val activeWorkspaceId: StateFlow<String?> = _activeWorkspaceId.asStateFlow()

    val appSettings: StateFlow<AppSettingsEntity> =
        engine.settingsDao.observeSettings()
            .map { it ?: AppSettingsEntity() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppSettingsEntity())

    val usageHistory: StateFlow<List<UsageMetricEntity>> =
        engine.usageMetricDao.observeRecentMetrics()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val myAccount: StateFlow<LocalAccountEntity?> =
        engine.accountDao.observeAccount(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val myProfile: StateFlow<UiState<UserPrivate?>> =
        engine.accountDao.observeAccount(currentUserId)
            .map<LocalAccountEntity?, UiState<UserPrivate?>> { acc ->
                UiState.Success(acc?.toUserPrivate())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val contacts: StateFlow<UiState<List<ContactEntry>>> =
        engine.contactDao.observeContacts(currentUserId)
            .map<List<ContactEntity>, UiState<List<ContactEntry>>> { list ->
                UiState.Success(list.map { it.toContactEntry() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val incomingFriendRequests: StateFlow<List<FriendRequestEntity>> =
        engine.friendsAndPrivacyRepository.observeIncomingPending(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val outgoingFriendRequests: StateFlow<List<FriendRequestEntity>> =
        engine.friendsAndPrivacyRepository.observeOutgoingPending(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val directoryUsers: StateFlow<UiState<List<PublicProfile>>> =
        combine(
            engine.nearbyLanPeers,
            engine.contactDao.observeContacts(currentUserId)
        ) { lanMap, contactList ->
            val merged = linkedMapOf<String, PublicProfile>()
            lanMap.values.filter { it.uid != currentUserId }.forEach { card ->
                merged[card.uid] = card.toPublicProfile()
            }
            contactList.filter { !it.blocked }.forEach { c ->
                if (c.contactUid !in merged) {
                    merged[c.contactUid] = PublicProfile(
                        id = c.contactUid,
                        userId = c.contactUid,
                        username = c.username,
                        usernameLower = c.username.lowercase(),
                        displayName = c.displayName,
                        statusText = c.bio,
                        online = c.online,
                        avatarColorHex = c.avatarColorHex,
                        phoneHash = c.phoneHash,
                        phoneMasked = c.phoneMasked,
                        discoverableByPhone = c.phoneHash.isNotBlank()
                    )
                }
            }
            UiState.Success(merged.values.toList()) as UiState<List<PublicProfile>>
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val chats: StateFlow<UiState<List<ChatThread>>> =
        engine.chatDao.observeChats(currentUserId)
            .map<List<ChatThreadEntity>, UiState<List<ChatThread>>> { list ->
                UiState.Success(list.map { it.toChatThread() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val callLogs: StateFlow<UiState<List<CallLog>>> =
        engine.callLogDao.observeCallLogs(currentUserId)
            .map<List<CallLogEntity>, UiState<List<CallLog>>> { list ->
                UiState.Success(list.map { it.toCallLog() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeCallSession: StateFlow<CallSession?> = engine.activeCallSession
    val incomingCallInvite: StateFlow<IncomingCallInvite?> = engine.incomingCallInvite
    val activeCallAnnotations: StateFlow<List<RemoteAnnotation>> = engine.callAnnotations
    val webRtcState: StateFlow<WebRtcSessionState> = engine.webRtcState
    val quotaSummary: StateFlow<QuotaStatusSummary> = engine.quotaSummary
    val relayConnected: StateFlow<Boolean> = engine.relayConnected
    val nearbyLanPeers: StateFlow<Map<String, PeerIdentityCard>> = engine.nearbyLanPeers

    val callSessions: StateFlow<UiState<List<CallSession>>> =
        activeCallSession
            .map { active -> UiState.Success(listOfNotNull(active)) as UiState<List<CallSession>> }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Success(emptyList()))

    val watchRooms: StateFlow<UiState<List<WatchRoom>>> =
        engine.experienceRoomDao.observeRooms(currentUserId, "WATCH")
            .map<List<ExperienceRoomEntity>, UiState<List<WatchRoom>>> { list ->
                UiState.Success(list.map { it.toWatchRoom() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val workspaces: StateFlow<UiState<List<WorkspaceRoom>>> =
        engine.experienceRoomDao.observeRooms(currentUserId, "WORKSPACE")
            .map<List<ExperienceRoomEntity>, UiState<List<WorkspaceRoom>>> { list ->
                UiState.Success(list.map { it.toWorkspaceRoom() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val statuses: StateFlow<UiState<List<StatusUpdate>>> =
        engine.statusDao.observeActiveStatuses(currentUserId)
            .map<List<StatusEntity>, UiState<List<StatusUpdate>>> { list ->
                UiState.Success(list.map { it.toStatusUpdate() })
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeWorkspaceTasks: StateFlow<List<WorkspaceTask>> =
        combine(_activeWorkspaceId, engine.experienceRoomDao.observeRooms(currentUserId, "WORKSPACE")) { wsId, list ->
            val room = list.firstOrNull { it.id == wsId } ?: return@combine emptyList()
            parseTasks(room)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeWorkspaceStrokes: StateFlow<List<WorkspaceStroke>> =
        combine(_activeWorkspaceId, engine.experienceRoomDao.observeRooms(currentUserId, "WORKSPACE")) { wsId, list ->
            val room = list.firstOrNull { it.id == wsId } ?: return@combine emptyList()
            parseStrokes(room)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun showBanner(message: String) {
        _bannerMessage.value = message
    }

    suspend fun getMyIdentityCard(): PeerIdentityCard? = engine.getMyIdentityCard()

    fun saveUserProfile(
        displayName: String,
        username: String,
        countryCode: String,
        phoneNumber: String,
        phoneVerified: Boolean,
        statusText: String,
        lastSeenVisibility: String,
        whoCanMessage: String,
        readReceiptsEnabled: Boolean,
        darkThemeEnabled: Boolean,
        discoverableByPhone: Boolean,
        avatarColorHex: String,
        photoUri: String?,
        whoCanFriendRequest: String? = null,
        whoCanViewProfile: String? = null,
        onlineStatusVisibility: String? = null,
        whoCanCall: String? = null,
        whoCanViewPosts: String? = null,
        whoCanDiscoverAccount: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val existing = engine.accountDao.getAccount(currentUserId) ?: return@launch
            val cleanUser = username.trim().removePrefix("@").lowercase().filter { it.isLetterOrDigit() || it == '_' }
                .ifBlank { existing.usernameLower }
            val digits = CountryCodes.normalizeDigits(phoneNumber).ifBlank { existing.phoneNumber }
            val e164 = CountryCodes.toE164(countryCode, digits).ifBlank { existing.e164Phone }
            val updated = existing.copy(
                displayName = displayName.trim().ifBlank { existing.displayName },
                username = cleanUser,
                usernameLower = cleanUser,
                countryCode = countryCode,
                phoneNumber = digits,
                e164Phone = e164,
                phoneHash = CryptoManager.sha256Hex(e164),
                bio = statusText.trim().take(140),
                lastSeenVisibility = lastSeenVisibility,
                whoCanMessage = whoCanMessage,
                whoCanFriendRequest = whoCanFriendRequest ?: existing.whoCanFriendRequest,
                whoCanViewProfile = whoCanViewProfile ?: existing.whoCanViewProfile,
                onlineStatusVisibility = onlineStatusVisibility ?: existing.onlineStatusVisibility,
                whoCanCall = whoCanCall ?: existing.whoCanCall,
                whoCanViewPosts = whoCanViewPosts ?: existing.whoCanViewPosts,
                whoCanDiscoverAccount = whoCanDiscoverAccount ?: existing.whoCanDiscoverAccount,
                readReceiptsEnabled = readReceiptsEnabled,
                darkThemeEnabled = darkThemeEnabled,
                discoverableByPhone = discoverableByPhone,
                avatarColorHex = avatarColorHex,
                photoUri = photoUri,
                updatedAtMs = System.currentTimeMillis()
            )
            engine.accountDao.upsert(updated)
            engine.friendsAndPrivacyRepository.syncPrivacySettingsToBackend(updated)
            engine.startForUser(currentUserId)
            _bannerMessage.value = "Profile & privacy settings saved and synced"
            onSuccess()
        }
    }

    fun toggleDarkTheme(current: UserPrivate) {
        saveUserProfile(
            displayName = current.displayName,
            username = current.username,
            countryCode = current.countryCode,
            phoneNumber = current.phoneNumber,
            phoneVerified = current.phoneVerified,
            statusText = current.statusText,
            lastSeenVisibility = current.lastSeenVisibility,
            whoCanMessage = current.whoCanMessage,
            readReceiptsEnabled = current.readReceiptsEnabled,
            darkThemeEnabled = !current.darkThemeEnabled,
            discoverableByPhone = current.discoverableByPhone,
            avatarColorHex = current.avatarColorHex,
            photoUri = current.photoUri
        )
    }

    fun updateAppSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            val cur = engine.settingsDao.getSettings() ?: AppSettingsEntity()
            val next = transform(cur)
            engine.settingsDao.upsert(next)
            engine.startForUser(currentUserId)
            _bannerMessage.value = "Settings saved"
        }
    }

    fun searchGlobalUsers(query: String) {
        viewModelScope.launch {
            _isSearching.value = true
            _searchResults.value = engine.searchGlobalAndLanPeers(query)
            _isSearching.value = false
            if (_searchResults.value.isEmpty()) {
                _bannerMessage.value = "No peer found for \"$query\". Scan their QR code or connect on the same Wi-Fi."
            }
        }
    }

    fun importQrPeer(card: PeerIdentityCard, openChat: Boolean, onChatReady: (ChatThread) -> Unit) {
        viewModelScope.launch {
            if (card.uid == currentUserId) {
                _bannerMessage.value = "That is your own TOGETHER QR code."
                return@launch
            }
            val profile = card.toPublicProfile()
            val thread = engine.createOrOpenDirectChat(profile)
            _bannerMessage.value = "Connected with @${card.username} (E2EE key verified)"
            if (openChat) {
                onChatReady(thread.toChatThread())
            }
        }
    }

    fun addContactAndOpenChat(profile: PublicProfile, onChatCreated: (String) -> Unit) {
        viewModelScope.launch {
            val thread = engine.createOrOpenDirectChat(profile)
            onChatCreated(thread.id)
        }
    }

    fun addContactOnly(profile: PublicProfile) {
        viewModelScope.launch {
            engine.addContactFromProfile(profile)
            _bannerMessage.value = "Added ${profile.displayName} to local contacts"
        }
    }

    fun createGroupChat(title: String, memberUids: List<String>, memberNames: String, chatType: String = "GROUP", onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val thread = engine.createGroupChat(title, memberUids, memberNames, chatType)
            onCreated(thread.id)
        }
    }

    fun toggleFavoriteContact(contact: ContactEntry) {
        viewModelScope.launch {
            engine.contactDao.getContact(currentUserId, contact.contactUid)?.let { cur ->
                engine.contactDao.upsert(cur.copy(favorite = !cur.favorite))
            }
        }
    }

    fun sendFriendRequest(profile: PublicProfile) {
        viewModelScope.launch {
            val res = engine.friendsAndPrivacyRepository.sendFriendRequest(currentUserId, profile)
            _bannerMessage.value = res.fold(
                onSuccess = { "Friend request sent to ${profile.displayName}!" },
                onFailure = { it.localizedMessage ?: "Could not send friend request." }
            )
        }
    }

    fun acceptFriendRequest(request: FriendRequestEntity) {
        viewModelScope.launch {
            val res = engine.friendsAndPrivacyRepository.acceptFriendRequest(currentUserId, request)
            _bannerMessage.value = res.fold(
                onSuccess = { "${request.senderName} is now your friend!" },
                onFailure = { it.localizedMessage ?: "Could not accept friend request." }
            )
        }
    }

    fun respondFriendRequest(request: FriendRequestEntity, newStatus: String) {
        viewModelScope.launch {
            engine.friendsAndPrivacyRepository.respondToFriendRequest(currentUserId, request, newStatus)
            _bannerMessage.value = when (newStatus) {
                "REJECTED" -> "Friend request declined"
                "IGNORED" -> "Friend request ignored"
                "BLOCKED" -> "User blocked"
                "CANCELLED" -> "Friend request cancelled"
                else -> "Request updated"
            }
        }
    }

    fun removeFriend(friendUid: String, displayName: String) {
        viewModelScope.launch {
            engine.friendsAndPrivacyRepository.removeFriend(currentUserId, friendUid)
            _bannerMessage.value = "Removed $displayName from friends"
        }
    }

    fun toggleBlockUser(targetUid: String) {
        viewModelScope.launch {
            val curAccount = engine.accountDao.getAccount(currentUserId) ?: return@launch
            val nowBlocked = targetUid !in curAccount.blockedUidsCsv.fromCsv()
            engine.friendsAndPrivacyRepository.setBlockedState(currentUserId, targetUid, nowBlocked)
            _bannerMessage.value = if (nowBlocked) "User blocked & synced" else "User unblocked & synced"
        }
    }

    fun submitAbuseReport(reportedUid: String, reason: String, details: String) {
        viewModelScope.launch {
            val curAccount = engine.accountDao.getAccount(currentUserId) ?: return@launch
            val blocked = (curAccount.blockedUidsCsv.fromCsv() + reportedUid).distinct()
            engine.accountDao.upsert(curAccount.copy(blockedUidsCsv = blocked.toCsv()))
            engine.contactDao.getContact(currentUserId, reportedUid)?.let { c ->
                engine.contactDao.upsert(c.copy(blocked = true))
            }
            engine.adminAndStreamDao.upsertReport(
                com.example.data.local.AbuseReportEntity(
                    id = "rpt_${UUID.randomUUID().toString().take(10)}",
                    reporterUid = currentUserId,
                    reportedUid = reportedUid,
                    reason = reason.take(80),
                    details = details.take(400),
                    status = "OPEN"
                )
            )
            _bannerMessage.value = "User blocked and safety report recorded ($reason)"
        }
    }

    fun loadDeviceContacts(context: Context) {
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                val list = mutableListOf<DevicePhoneContact>()
                try {
                    context.contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                        ),
                        null,
                        null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
                    )?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        val seen = hashSetOf<String>()
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(nameIdx) ?: continue
                            val raw = cursor.getString(numIdx) ?: continue
                            val digits = CountryCodes.normalizeDigits(raw)
                            if (digits.length < 7) continue
                            val e164 = if (raw.trim().startsWith("+")) "+$digits" else CountryCodes.toE164("+1", digits)
                            if (seen.add(e164)) {
                                list.add(
                                    DevicePhoneContact(
                                        name = name,
                                        rawPhone = raw,
                                        normalizedE164 = e164,
                                        phoneHash = CryptoManager.sha256Hex(e164)
                                    )
                                )
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                list
            }
            _deviceContacts.value = found
            _bannerMessage.value = if (found.isEmpty()) "No phone contacts found" else "Synced ${found.size} device contacts"
        }
    }

    // --- Calls, Screen Share & Remote Assistance ---

    fun startCall(title: String, callType: String, memberUids: List<String>, screenShareInitial: Boolean = false) {
        engine.startCall(title, callType, memberUids, screenShareInitial)
        _isCallMinimized.value = false
    }

    fun acceptIncomingCall(invite: IncomingCallInvite) {
        engine.acceptIncomingCall(invite)
        _isCallMinimized.value = false
    }

    fun rejectIncomingCall(invite: IncomingCallInvite) {
        engine.rejectIncomingCall(invite)
    }

    fun openCall(callId: String) {
        _isCallMinimized.value = false
    }

    fun setCallMinimized(minimized: Boolean) {
        _isCallMinimized.value = minimized
    }

    fun startWebRtcScreenShare(projectionResult: Intent) {
        engine.startWebRtcScreenShare(projectionResult)
    }

    fun stopWebRtcScreenShare() {
        engine.stopWebRtcScreenShare()
    }

    fun switchCallCamera() {
        engine.webRtcManager.switchCamera()
    }

    fun setCallMicMuted(muted: Boolean) {
        engine.webRtcManager.setMicMuted(muted)
    }

    fun setCallVideoEnabled(enabled: Boolean) {
        engine.webRtcManager.setVideoEnabled(enabled)
    }

    fun ensureCallMediaPermissions(enableAudio: Boolean, enableVideo: Boolean) {
        engine.webRtcManager.ensureLocalMediaAfterPermission(enableAudio, enableVideo)
    }

    fun updateCallScreenShare(call: CallSession, sharingActive: Boolean, dualPeerEnabled: Boolean) {
        if (!sharingActive) engine.stopWebRtcScreenShare()
        engine.updateCallDualPeerMode(call.id, dualPeerEnabled)
    }

    fun updateCallLayoutAndBandwidth(callId: String, layout: String, bandwidth: String) {
        engine.updateCallLayoutAndBandwidth(callId, layout, bandwidth)
    }

    fun addRemoteAnnotation(call: CallSession, kind: String, instruction: String, pointsEncoded: String) {
        val name = myAccount.value?.displayName ?: "Me"
        engine.sendRemoteAnnotation(call, name, kind, instruction, pointsEncoded)
    }

    fun endActiveCall(call: CallSession, durationSeconds: Long) {
        engine.endActiveCall(durationSeconds)
        _isCallMinimized.value = false
    }

    // --- Watch Rooms & Collaborative Workspaces ---

    fun createWatchRoom(
        title: String,
        videoTitle: String,
        youtubeVideoId: String,
        watchMode: String,
        privacy: String,
        memberUids: List<String>,
        conversationId: String = "",
        mediaUrl: String = "",
        onOpened: (String) -> Unit
    ) {
        viewModelScope.launch {
            val id = "wr_${UUID.randomUUID().toString().take(10)}"
            val room = ExperienceRoomEntity(
                id = id,
                ownerUid = currentUserId,
                roomType = "WATCH",
                title = title,
                hostUid = currentUserId,
                memberUidsCsv = (listOf(currentUserId) + memberUids).distinct().toCsv(),
                inviteCode = (100000..999999).random().toString(),
                privacy = privacy,
                watchMode = watchMode,
                videoTitle = videoTitle,
                youtubeVideoId = youtubeVideoId,
                conversationId = conversationId,
                mediaUrl = mediaUrl,
                sessionActive = true
            )
            engine.syncExperienceRoom(room)
            _activeWatchRoomId.value = id
            engine.startWatchRoomListener(id)
            onOpened(id)
        }
    }

    fun openWatchRoom(roomId: String?) {
        _activeWatchRoomId.value = roomId
        engine.startWatchRoomListener(roomId)
    }

    fun endWatchRoom(room: WatchRoom) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, room.id) ?: return@launch
            engine.syncExperienceRoom(
                existing.copy(
                    playbackState = "PAUSED",
                    sessionActive = false,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            _activeWatchRoomId.value = null
            engine.startWatchRoomListener(null)
            _bannerMessage.value = "Watch session ended"
        }
    }

    fun syncWatchPlayback(
        room: WatchRoom,
        playbackState: String,
        positionMs: Long,
        youtubeVideoId: String = room.youtubeVideoId,
        videoTitle: String = room.videoTitle,
        watchMode: String = room.watchMode
    ) {
        if (room.hostLocked && room.hostUid != currentUserId) {
            _bannerMessage.value = "Host locked playback controls"
            return
        }
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, room.id) ?: return@launch
            engine.syncExperienceRoom(
                existing.copy(
                    playbackState = playbackState,
                    positionMs = positionMs,
                    youtubeVideoId = youtubeVideoId,
                    videoTitle = videoTitle,
                    watchMode = watchMode,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun toggleWatchHostLock(room: WatchRoom) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, room.id) ?: return@launch
            engine.syncExperienceRoom(
                existing.copy(hostLocked = !existing.hostLocked, updatedAtMs = System.currentTimeMillis())
            )
        }
    }

    fun sendWatchReaction(roomId: String, emoji: String) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, roomId) ?: return@launch
            engine.syncExperienceRoom(
                existing.copy(latestReaction = "$emoji:${System.currentTimeMillis()}", updatedAtMs = System.currentTimeMillis())
            )
        }
    }

    fun createWorkspace(title: String, memberUids: List<String>, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            val id = "ws_${UUID.randomUUID().toString().take(10)}"
            val room = ExperienceRoomEntity(
                id = id,
                ownerUid = currentUserId,
                roomType = "WORKSPACE",
                title = title,
                hostUid = currentUserId,
                memberUidsCsv = (listOf(currentUserId) + memberUids).toCsv()
            )
            engine.syncExperienceRoom(room)
            _activeWorkspaceId.value = id
            onOpened(id)
        }
    }

    fun openWorkspace(wsId: String?) {
        _activeWorkspaceId.value = wsId
    }

    fun saveWorkspaceNotes(wsId: String, notes: String) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, wsId) ?: return@launch
            engine.syncExperienceRoom(existing.copy(sharedNotes = notes, updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun saveWorkspaceLinks(wsId: String, links: String) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, wsId) ?: return@launch
            engine.syncExperienceRoom(existing.copy(sharedLinks = links, updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun addWorkspaceTask(workspace: WorkspaceRoom, title: String, priority: String) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspace.id) ?: return@launch
            val arr = try { JSONArray(existing.tasksJson) } catch (_: Exception) { JSONArray() }
            arr.put(
                JSONObject()
                    .put("id", "t_${UUID.randomUUID().toString().take(8)}")
                    .put("title", title)
                    .put("assignee", myAccount.value?.displayName ?: "Me")
                    .put("completed", false)
                    .put("priority", priority)
            )
            engine.syncExperienceRoom(existing.copy(tasksJson = arr.toString(), updatedAtMs = System.currentTimeMillis()))
        }
    }

    fun toggleWorkspaceTask(workspaceId: String, task: WorkspaceTask) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspaceId) ?: return@launch
            val arr = try { JSONArray(existing.tasksJson) } catch (_: Exception) { JSONArray() }
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optString("id") == task.id) {
                    obj.put("completed", !task.completed)
                }
            }
            engine.syncExperienceRoom(existing.copy(tasksJson = arr.toString(), updatedAtMs = System.currentTimeMillis()))
        }
    }

    private val workspaceRedoStacks = mutableMapOf<String, MutableList<String>>()
    private val _redoCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val activeWorkspaceCanRedo: StateFlow<Boolean> =
        combine(_activeWorkspaceId, _redoCounts) { wsId, counts ->
            wsId != null && (counts[wsId] ?: 0) > 0
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    fun addWhiteboardStroke(workspace: WorkspaceRoom, pointsEncoded: String, colorHex: String, strokeWidth: Double) {
        addWorkspaceOperation(
            workspace = workspace,
            toolType = "PEN",
            pointsEncoded = pointsEncoded,
            colorHex = colorHex,
            strokeWidth = strokeWidth
        )
    }

    fun addWorkspaceOperation(
        workspace: WorkspaceRoom,
        toolType: String,
        pointsEncoded: String,
        colorHex: String,
        strokeWidth: Double,
        textContent: String = ""
    ) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspace.id) ?: return@launch
            val now = System.currentTimeMillis()
            val strokeId = "s_${UUID.randomUUID().toString().take(8)}"
            val strokeObj = JSONObject()
                .put("id", strokeId)
                .put("authorUid", currentUserId)
                .put("toolType", toolType)
                .put("textContent", textContent)
                .put("pointsEncoded", pointsEncoded)
                .put("colorHex", colorHex)
                .put("strokeWidth", strokeWidth)
                .put("timestampMs", now)
                .put("erased", false)
            val updatedJson = com.example.p2p.applyWorkspaceOp(
                currentStrokesJson = existing.strokesJson,
                op = "UPSERT",
                strokeObj = strokeObj
            )
            workspaceRedoStacks[workspace.id]?.clear()
            _redoCounts.value = _redoCounts.value + (workspace.id to 0)
            engine.broadcastWorkspaceOp(
                room = existing.copy(strokesJson = updatedJson, updatedAtMs = now),
                opType = "UPSERT",
                strokeObj = strokeObj
            )
        }
    }

    fun undoWorkspace(workspaceId: String) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspaceId) ?: return@launch
            val lastActive = parseStrokes(existing, includeErased = false).lastOrNull() ?: return@launch
            val updatedJson = com.example.p2p.applyWorkspaceOp(
                currentStrokesJson = existing.strokesJson,
                op = "SET_ERASED",
                strokeId = lastActive.id,
                erased = true
            )
            val stack = workspaceRedoStacks.getOrPut(workspaceId) { mutableListOf() }
            stack.add(lastActive.id)
            _redoCounts.value = _redoCounts.value + (workspaceId to stack.size)
            engine.broadcastWorkspaceOp(
                room = existing.copy(strokesJson = updatedJson, updatedAtMs = System.currentTimeMillis()),
                opType = "SET_ERASED",
                targetId = lastActive.id,
                erased = true
            )
        }
    }

    fun redoWorkspace(workspaceId: String) {
        viewModelScope.launch {
            val stack = workspaceRedoStacks[workspaceId] ?: return@launch
            if (stack.isEmpty()) return@launch
            val targetId = stack.removeAt(stack.lastIndex)
            _redoCounts.value = _redoCounts.value + (workspaceId to stack.size)
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspaceId) ?: return@launch
            val updatedJson = com.example.p2p.applyWorkspaceOp(
                currentStrokesJson = existing.strokesJson,
                op = "SET_ERASED",
                strokeId = targetId,
                erased = false
            )
            engine.broadcastWorkspaceOp(
                room = existing.copy(strokesJson = updatedJson, updatedAtMs = System.currentTimeMillis()),
                opType = "SET_ERASED",
                targetId = targetId,
                erased = false
            )
        }
    }

    fun clearWhiteboard(workspaceId: String, strokes: List<WorkspaceStroke>) {
        viewModelScope.launch {
            val existing = engine.experienceRoomDao.getRoom(currentUserId, workspaceId) ?: return@launch
            val cutoff = System.currentTimeMillis()
            val updatedJson = com.example.p2p.applyWorkspaceOp(
                currentStrokesJson = existing.strokesJson,
                op = "CLEAR",
                clearTimestampMs = cutoff
            )
            workspaceRedoStacks[workspaceId]?.clear()
            _redoCounts.value = _redoCounts.value + (workspaceId to 0)
            engine.broadcastWorkspaceOp(
                room = existing.copy(strokesJson = updatedJson, updatedAtMs = cutoff),
                opType = "CLEAR",
                clearTimestampMs = cutoff
            )
        }
    }

    fun togglePinChat(chat: ChatThread) {
        viewModelScope.launch {
            val existing = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            engine.chatDao.upsertChat(existing.copy(pinned = !existing.pinned))
        }
    }

    fun toggleArchiveChat(chat: ChatThread) {
        viewModelScope.launch {
            val existing = engine.chatDao.getChat(currentUserId, chat.id) ?: return@launch
            engine.chatDao.upsertChat(existing.copy(archived = !existing.archived))
        }
    }

    // --- Status Updates ---

    private var isPostingStatusInFlight = false

    fun postStatus(
        caption: String,
        mediaType: String,
        imageBase64: String,
        videoUri: String = "",
        videoDurationMs: Long = 0L,
        bgColorHex: String,
        visibility: String,
        allowedUids: List<String> = emptyList(),
        excludedUids: List<String> = emptyList(),
        idempotencyKey: String = "",
        onError: (String) -> Unit = {},
        onSuccess: () -> Unit = {}
    ) {
        if (isPostingStatusInFlight) return
        isPostingStatusInFlight = true
        viewModelScope.launch {
            try {
                val acc = myAccount.value ?: throw IllegalStateException("Profile not loaded yet. Please retry.")
                val contactsList = engine.contactDao.getContacts(currentUserId).filter { !it.blocked }
                val stableId = idempotencyKey.trim().takeIf { it.isNotBlank() }
                    ?: "st_${UUID.randomUUID().toString().replace("-", "").take(14)}"
                val entity = StatusEntity(
                    id = stableId,
                    ownerUid = currentUserId,
                    authorUid = currentUserId,
                    authorName = acc.displayName,
                    authorUsername = acc.username,
                    authorAvatarColorHex = acc.avatarColorHex,
                    mediaType = mediaType,
                    caption = caption,
                    imageBase64 = imageBase64,
                    videoUri = videoUri,
                    videoDurationMs = videoDurationMs,
                    bgColorHex = bgColorHex,
                    visibility = visibility,
                    allowedUidsCsv = allowedUids.toCsv(),
                    excludedUidsCsv = excludedUids.toCsv()
                )
                val targets = when (visibility) {
                    "ONLY_SHARE_WITH" -> allowedUids
                    "CONTACTS_EXCEPT" -> contactsList.map { it.contactUid }.filter { it !in excludedUids }
                    else -> contactsList.map { it.contactUid }
                }
                engine.broadcastStatus(entity, targets)
                _bannerMessage.value = "Status posted successfully!"
                onSuccess()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to upload status. Please try again.")
            } finally {
                isPostingStatusInFlight = false
            }
        }
    }

    fun updateStatusPrivacy(mode: String, excludedUids: List<String>, allowedUids: List<String>, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val cur = engine.accountDao.getAccount(currentUserId) ?: return@launch
            engine.accountDao.upsert(
                cur.copy(
                    statusPrivacyMode = mode,
                    statusExcludedUidsCsv = excludedUids.toCsv(),
                    statusAllowedUidsCsv = allowedUids.toCsv()
                )
            )
            _bannerMessage.value = "Status privacy updated"
            onSuccess()
        }
    }

    fun markStatusViewed(status: StatusUpdate) {
        viewModelScope.launch {
            engine.recordAndSendStatusView(status.id)
        }
    }

    fun reactToStatus(status: StatusUpdate, emoji: String) {
        viewModelScope.launch {
            engine.reactAndSendStatusReaction(status.id, emoji)
        }
    }

    fun deleteStatus(statusId: String) {
        viewModelScope.launch {
            engine.statusDao.delete(currentUserId, statusId)
            _bannerMessage.value = "Status deleted"
        }
    }

    fun deleteLocalAccountAndData(context: Context, onDeleted: () -> Unit) {
        viewModelScope.launch {
            engine.chatDao.deleteAllMessagesForOwner(currentUserId)
            engine.chatDao.deleteAllChatsForOwner(currentUserId)
            engine.contactDao.deleteAllForOwner(currentUserId)
            engine.callLogDao.deleteAllForOwner(currentUserId)
            engine.statusDao.deleteAllForOwner(currentUserId)
            engine.experienceRoomDao.deleteAllForOwner(currentUserId)
            engine.accountDao.deleteByUid(currentUserId)
            val curSettings = engine.settingsDao.getSettings() ?: AppSettingsEntity()
            engine.settingsDao.upsert(curSettings.copy(activeUserId = null))
            KeystoreCryptoManager.clearEncryptedSession(context.applicationContext)
            onDeleted()
        }
    }
}

// --- Local Entity -> UI Model Mappers ---

fun LocalAccountEntity.toUserPrivate(): UserPrivate = UserPrivate(
    id = uid,
    userId = uid,
    email = email,
    displayName = displayName,
    username = username,
    countryCode = countryCode,
    phoneNumber = phoneNumber,
    e164Phone = e164Phone,
    phoneVerified = false,
    statusText = bio,
    lastSeenVisibility = lastSeenVisibility,
    whoCanMessage = whoCanMessage,
    whoCanFriendRequest = whoCanFriendRequest,
    whoCanViewProfile = whoCanViewProfile,
    onlineStatusVisibility = onlineStatusVisibility,
    whoCanCall = whoCanCall,
    whoCanViewPosts = whoCanViewPosts,
    whoCanDiscoverAccount = whoCanDiscoverAccount,
    readReceiptsEnabled = readReceiptsEnabled,
    darkThemeEnabled = darkThemeEnabled,
    discoverableByPhone = false,
    avatarColorHex = avatarColorHex,
    photoUri = photoUri,
    blockedUids = blockedUidsCsv.fromCsv(),
    statusPrivacyMode = statusPrivacyMode,
    statusExcludedUids = statusExcludedUidsCsv.fromCsv(),
    statusAllowedUids = statusAllowedUidsCsv.fromCsv(),
    togetherNumber = togetherNumber,
    togetherNumberCategory = togetherNumberCategory,
    togetherCountryIso = togetherCountryIso,
    togetherCountryDialCode = togetherCountryDialCode,
    togetherQualifiedNumber = togetherQualifiedNumber,
    isAdmin = isAdmin,
    twoFactorEnabled = totpEnabled,
    createdAt = Timestamp(Date(createdAtMs)),
    updatedAt = Timestamp(Date(updatedAtMs))
)

fun ContactEntity.toContactEntry(): ContactEntry = ContactEntry(
    id = "${ownerUid}_$contactUid",
    userId = ownerUid,
    contactUid = contactUid,
    displayName = displayName,
    username = username,
    phoneLabel = phoneMasked,
    avatarColorHex = avatarColorHex,
    favorite = favorite,
    togetherNumber = togetherNumber,
    togetherCountryIso = togetherCountryIso,
    togetherCountryDialCode = togetherCountryDialCode,
    togetherQualifiedNumber = togetherQualifiedNumber,
    friendshipStatus = friendshipStatus,
    updatedAt = Timestamp(Date(updatedAtMs))
)

fun ChatThreadEntity.toChatThread(): ChatThread = ChatThread(
    id = id,
    chatType = chatType,
    title = title,
    createdBy = createdBy,
    memberUids = memberUidsCsv.fromCsv(),
    participantSummary = participantSummary,
    lastMessageText = lastMessageText,
    lastMessageSenderId = lastMessageSenderId,
    e2eeEnabled = e2eeEnabled,
    e2eeFingerprint = e2eeFingerprint,
    disappearingHours = disappearingHours,
    pinnedByUids = if (pinned) listOf(ownerUid) else emptyList(),
    archivedByUids = if (archived) listOf(ownerUid) else emptyList(),
    typingUids = typingUidsCsv.fromCsv(),
    unreadCount = unreadCount,
    activeActivityType = activeActivityType,
    activeSessionId = activeSessionId,
    createdAt = Timestamp(Date(createdAtMs)),
    updatedAt = Timestamp(Date(updatedAtMs))
)

fun CallLogEntity.toCallLog(): CallLog = CallLog(
    id = id,
    userId = ownerUid,
    peerUid = peerUid,
    peerName = peerName,
    callMode = callMode,
    direction = direction,
    durationSeconds = durationSeconds,
    createdAt = Timestamp(Date(createdAtMs))
)

fun StatusEntity.toStatusUpdate(): StatusUpdate = StatusUpdate(
    id = id,
    authorUid = authorUid,
    authorName = authorName,
    authorUsername = authorUsername,
    authorAvatarColorHex = authorAvatarColorHex,
    mediaType = mediaType,
    caption = caption,
    imageBase64 = imageBase64,
    videoUri = videoUri,
    videoDurationMs = videoDurationMs,
    bgColorHex = bgColorHex,
    visibility = visibility,
    allowedUids = allowedUidsCsv.fromCsv(),
    excludedUids = excludedUidsCsv.fromCsv(),
    viewerUids = viewerUidsCsv.fromCsv(),
    viewerEntries = viewerEntriesCsv.fromCsv(),
    reactionSummary = reactionSummary,
    expiresAtMs = expiresAtMs,
    createdAt = Timestamp(Date(createdAtMs))
)

fun ExperienceRoomEntity.toWatchRoom(): WatchRoom = WatchRoom(
    id = id,
    hostUid = hostUid,
    memberUids = memberUidsCsv.fromCsv(),
    title = title,
    privacy = privacy,
    watchMode = watchMode,
    videoTitle = videoTitle,
    youtubeVideoId = youtubeVideoId,
    playbackState = playbackState,
    positionMs = positionMs,
    hostLocked = hostLocked,
    inviteCode = inviteCode,
    latestReaction = latestReaction,
    createdAt = Timestamp(Date(createdAtMs)),
    updatedAt = Timestamp(Date(updatedAtMs))
)

fun ExperienceRoomEntity.toWorkspaceRoom(): WorkspaceRoom = WorkspaceRoom(
    id = id,
    ownerUid = ownerUid,
    memberUids = memberUidsCsv.fromCsv(),
    title = title,
    sharedNotes = sharedNotes,
    sharedLinks = sharedLinks,
    createdAt = Timestamp(Date(createdAtMs)),
    updatedAt = Timestamp(Date(updatedAtMs))
)

private fun parseTasks(room: ExperienceRoomEntity): List<WorkspaceTask> {
    return try {
        val arr = JSONArray(room.tasksJson)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            WorkspaceTask(
                id = obj.optString("id"),
                workspaceId = room.id,
                authorUid = room.hostUid,
                title = obj.optString("title"),
                assigneeName = obj.optString("assignee"),
                completed = obj.optBoolean("completed", false),
                priority = obj.optString("priority", "MEDIUM")
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun parseStrokes(room: ExperienceRoomEntity, includeErased: Boolean = false): List<WorkspaceStroke> {
    return try {
        val arr = JSONArray(room.strokesJson)
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.getJSONObject(i)
            val erased = obj.optBoolean("erased", false)
            if (!includeErased && erased) return@mapNotNull null
            WorkspaceStroke(
                id = obj.optString("id"),
                workspaceId = room.id,
                authorUid = obj.optString("authorUid", room.hostUid),
                toolType = obj.optString("toolType", "PEN"),
                textContent = obj.optString("textContent", ""),
                pointsEncoded = obj.optString("pointsEncoded"),
                colorHex = obj.optString("colorHex", "#6366F1"),
                strokeWidth = obj.optDouble("strokeWidth", 6.0),
                timestampMs = obj.optLong("timestampMs", 0L),
                erased = erased
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}
