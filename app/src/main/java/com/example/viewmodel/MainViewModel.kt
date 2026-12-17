package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.data.ChatRepository
import com.example.data.LiveSessionRepository
import com.example.data.UserRepository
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
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val userRepository: UserRepository,
    private val chatRepository: ChatRepository,
    private val liveSessionRepository: LiveSessionRepository,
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

    private val _activeCallId = MutableStateFlow<String?>(null)
    val activeCallId: StateFlow<String?> = _activeCallId.asStateFlow()

    private val _isCallMinimized = MutableStateFlow(false)
    val isCallMinimized: StateFlow<Boolean> = _isCallMinimized.asStateFlow()

    private val _activeWatchRoomId = MutableStateFlow<String?>(null)
    val activeWatchRoomId: StateFlow<String?> = _activeWatchRoomId.asStateFlow()

    private val _activeWorkspaceId = MutableStateFlow<String?>(null)
    val activeWorkspaceId: StateFlow<String?> = _activeWorkspaceId.asStateFlow()

    val myProfile: StateFlow<UiState<UserPrivate?>> =
        userRepository.observeMyProfile(currentUserId)
            .toUiStateFlow("Failed to load profile")

    val contacts: StateFlow<UiState<List<ContactEntry>>> =
        userRepository.observeContacts(currentUserId)
            .toUiStateFlow("Failed to load contacts")

    val directoryUsers: StateFlow<UiState<List<PublicProfile>>> =
        userRepository.observePublicDirectory(25L)
            .toUiStateFlow("Failed to load global directory")

    val chats: StateFlow<UiState<List<ChatThread>>> =
        chatRepository.observeChats(currentUserId)
            .toUiStateFlow("Failed to load chats")

    val callLogs: StateFlow<UiState<List<CallLog>>> =
        userRepository.observeCallLogs(currentUserId)
            .toUiStateFlow("Failed to load call logs")

    val callSessions: StateFlow<UiState<List<CallSession>>> =
        liveSessionRepository.observeCalls(currentUserId)
            .toUiStateFlow("Failed to load calls")

    val watchRooms: StateFlow<UiState<List<WatchRoom>>> =
        liveSessionRepository.observeWatchRooms(currentUserId)
            .toUiStateFlow("Failed to load watch rooms")

    val workspaces: StateFlow<UiState<List<WorkspaceRoom>>> =
        liveSessionRepository.observeWorkspaces(currentUserId)
            .toUiStateFlow("Failed to load workspaces")

    val statuses: StateFlow<UiState<List<StatusUpdate>>> =
        liveSessionRepository.observeStatuses()
            .toUiStateFlow("Failed to load status updates")

    val activeCallAnnotations: StateFlow<List<RemoteAnnotation>> =
        _activeCallId.flatMapLatest { callId ->
            if (callId.isNullOrBlank()) flowOf(emptyList())
            else liveSessionRepository.observeAnnotations(callId, currentUserId)
                .catch { error ->
                    unwrapOrThrowCancellation(error, "annotations")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeWorkspaceTasks: StateFlow<List<WorkspaceTask>> =
        _activeWorkspaceId.flatMapLatest { wsId ->
            if (wsId.isNullOrBlank()) flowOf(emptyList())
            else liveSessionRepository.observeWorkspaceTasks(wsId, currentUserId)
                .catch { error ->
                    unwrapOrThrowCancellation(error, "workspace tasks")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeWorkspaceStrokes: StateFlow<List<WorkspaceStroke>> =
        _activeWorkspaceId.flatMapLatest { wsId ->
            if (wsId.isNullOrBlank()) flowOf(emptyList())
            else liveSessionRepository.observeWorkspaceStrokes(wsId, currentUserId)
                .catch { error ->
                    unwrapOrThrowCancellation(error, "workspace strokes")
                    emit(emptyList())
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun showBanner(message: String) {
        _bannerMessage.value = message
    }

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
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val existingCreated = (myProfile.value as? UiState.Success)?.data?.createdAt != null
            userRepository.saveProfile(
                displayName = displayName,
                username = username,
                countryCode = countryCode,
                phoneNumber = phoneNumber,
                phoneVerified = phoneVerified,
                statusText = statusText,
                lastSeenVisibility = lastSeenVisibility,
                whoCanMessage = whoCanMessage,
                readReceiptsEnabled = readReceiptsEnabled,
                darkThemeEnabled = darkThemeEnabled,
                discoverableByPhone = discoverableByPhone,
                avatarColorHex = avatarColorHex,
                photoUri = photoUri,
                existingCreatedAtExists = existingCreated
            ).onSuccess {
                _bannerMessage.value = "Profile saved"
                onSuccess()
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to save profile"
            }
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

    fun searchGlobalUsers(query: String) {
        viewModelScope.launch {
            _isSearching.value = true
            userRepository.searchGlobalUsers(query)
                .onSuccess { list -> _searchResults.value = list.filter { it.userId != currentUserId } }
                .onFailure { err -> _bannerMessage.value = err.localizedMessage ?: "Search failed" }
            _isSearching.value = false
        }
    }

    fun addContactAndOpenChat(profile: PublicProfile, onChatCreated: (String) -> Unit) {
        viewModelScope.launch {
            userRepository.addContact(profile)
            chatRepository.createOrOpenChat(
                chatType = "DIRECT",
                title = profile.displayName.ifBlank { profile.username },
                memberUids = listOf(profile.userId),
                participantSummary = "${myProfileName()}, ${profile.displayName}"
            ).onSuccess { chatId ->
                onChatCreated(chatId)
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Unable to start chat"
            }
        }
    }

    fun addContactOnly(profile: PublicProfile) {
        viewModelScope.launch {
            userRepository.addContact(profile)
                .onSuccess { _bannerMessage.value = "Added ${profile.displayName} to contacts" }
                .onFailure { err -> _bannerMessage.value = err.localizedMessage ?: "Failed to add contact" }
        }
    }

    fun createGroupChat(title: String, memberUids: List<String>, memberNames: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            chatRepository.createOrOpenChat(
                chatType = "GROUP",
                title = title,
                memberUids = memberUids,
                participantSummary = memberNames
            ).onSuccess { chatId ->
                onCreated(chatId)
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to create group"
            }
        }
    }

    fun toggleFavoriteContact(contact: ContactEntry) {
        viewModelScope.launch {
            userRepository.toggleFavoriteContact(contact.contactUid, contact.favorite)
        }
    }

    fun toggleBlockUser(targetUid: String) {
        val currentBlocked = (myProfile.value as? UiState.Success)?.data?.blockedUids.orEmpty()
        viewModelScope.launch {
            userRepository.toggleBlockUser(targetUid, currentBlocked)
                .onSuccess {
                    val nowBlocked = targetUid !in currentBlocked
                    _bannerMessage.value = if (nowBlocked) "User blocked" else "User unblocked"
                }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to update block list"
                }
        }
    }

    fun submitAbuseReport(reportedUid: String, reason: String, details: String) {
        viewModelScope.launch {
            userRepository.submitAbuseReport(reportedUid, reason, details)
                .onSuccess { _bannerMessage.value = "Report submitted securely" }
                .onFailure { err -> _bannerMessage.value = err.localizedMessage ?: "Failed to submit report" }
        }
    }

    fun loadDeviceContacts(context: Context) {
        viewModelScope.launch {
            val found = userRepository.readDevicePhoneContacts(context)
            _deviceContacts.value = found
            _bannerMessage.value = if (found.isEmpty()) "No phone contacts found" else "Synced ${found.size} device contacts"
        }
    }

    // --- Calls, Screen Sharing & Dual Screen ---
    fun startCall(
        title: String,
        callType: String,
        memberUids: List<String>,
        screenShareInitial: Boolean = false
    ) {
        viewModelScope.launch {
            liveSessionRepository.startCallSession(title, callType, memberUids, screenShareInitial)
                .onSuccess { session ->
                    _activeCallId.value = session.id
                    _isCallMinimized.value = false
                    val peer = memberUids.firstOrNull { it != currentUserId } ?: currentUserId
                    userRepository.logCall(
                        peerUid = peer,
                        peerName = title,
                        callMode = when (callType) {
                            "VOICE" -> "VOICE"
                            "GROUP_VIDEO" -> "GROUP_VIDEO"
                            "DUAL_SCREEN" -> "DUAL_SCREEN"
                            else -> "VIDEO"
                        },
                        direction = "OUTGOING",
                        durationSeconds = 0L
                    )
                }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to start call"
                }
        }
    }

    fun openCall(callId: String) {
        _activeCallId.value = callId
        _isCallMinimized.value = false
    }

    fun setCallMinimized(minimized: Boolean) {
        _isCallMinimized.value = minimized
    }

    fun updateCallScreenShare(call: CallSession, sharingActive: Boolean, dualPeerSimulated: Boolean) {
        viewModelScope.launch {
            val updated = buildList {
                if (sharingActive) add(currentUserId)
                if (dualPeerSimulated) add("peer_stream_preview")
            }
            val nextType = if (updated.size >= 2) "DUAL_SCREEN" else if (updated.size == 1) "SCREEN_SHARE" else "VIDEO"
            liveSessionRepository.updateCallScreenShare(call.id, updated, nextType)
        }
    }

    fun updateCallLayoutAndBandwidth(callId: String, layout: String, bandwidth: String) {
        viewModelScope.launch {
            liveSessionRepository.updateCallLayoutAndBandwidth(callId, layout, bandwidth)
        }
    }

    fun addRemoteAnnotation(call: CallSession, kind: String, instruction: String, pointsEncoded: String) {
        viewModelScope.launch {
            liveSessionRepository.addRemoteAnnotation(
                call = call,
                authorName = myProfileName(),
                kind = kind,
                instruction = instruction,
                pointsEncoded = pointsEncoded
            )
        }
    }

    fun endActiveCall(call: CallSession, durationSeconds: Long) {
        viewModelScope.launch {
            liveSessionRepository.endCallSession(call.id)
            val peer = call.memberUids.firstOrNull { it != currentUserId } ?: currentUserId
            userRepository.logCall(
                peerUid = peer,
                peerName = call.title,
                callMode = if (call.callType == "DUAL_SCREEN") "DUAL_SCREEN" else if (call.callType == "VOICE") "VOICE" else "VIDEO",
                direction = "OUTGOING",
                durationSeconds = durationSeconds
            )
            _activeCallId.value = null
            _isCallMinimized.value = false
        }
    }

    // --- Watch Rooms ---
    fun createWatchRoom(
        title: String,
        videoTitle: String,
        youtubeVideoId: String,
        watchMode: String,
        privacy: String,
        memberUids: List<String>,
        onOpened: (String) -> Unit
    ) {
        viewModelScope.launch {
            liveSessionRepository.createWatchRoom(title, videoTitle, youtubeVideoId, watchMode, privacy, memberUids)
                .onSuccess { room ->
                    _activeWatchRoomId.value = room.id
                    onOpened(room.id)
                }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to create Watch Room"
                }
        }
    }

    fun openWatchRoom(roomId: String?) {
        _activeWatchRoomId.value = roomId
    }

    fun syncWatchPlayback(
        room: WatchRoom,
        playbackState: String,
        positionMs: Long,
        youtubeVideoId: String = room.youtubeVideoId,
        videoTitle: String = room.videoTitle,
        watchMode: String = room.watchMode
    ) {
        viewModelScope.launch {
            liveSessionRepository.syncWatchPlayback(room, playbackState, positionMs, youtubeVideoId, videoTitle, watchMode)
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Host locked playback controls"
                }
        }
    }

    fun toggleWatchHostLock(room: WatchRoom) {
        viewModelScope.launch {
            liveSessionRepository.toggleWatchHostLock(room)
        }
    }

    fun sendWatchReaction(roomId: String, emoji: String) {
        viewModelScope.launch {
            liveSessionRepository.sendWatchReaction(roomId, emoji)
        }
    }

    // --- Collaborative Workspaces ---
    fun createWorkspace(title: String, memberUids: List<String>, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            liveSessionRepository.createWorkspace(title, memberUids)
                .onSuccess { ws ->
                    _activeWorkspaceId.value = ws.id
                    onOpened(ws.id)
                }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to create workspace"
                }
        }
    }

    fun openWorkspace(wsId: String?) {
        _activeWorkspaceId.value = wsId
    }

    fun saveWorkspaceNotes(wsId: String, notes: String) {
        viewModelScope.launch {
            liveSessionRepository.updateWorkspaceNotes(wsId, notes)
        }
    }

    fun saveWorkspaceLinks(wsId: String, links: String) {
        viewModelScope.launch {
            liveSessionRepository.updateWorkspaceLinks(wsId, links)
        }
    }

    fun addWorkspaceTask(workspace: WorkspaceRoom, title: String, priority: String) {
        viewModelScope.launch {
            liveSessionRepository.addWorkspaceTask(workspace, title, myProfileName(), priority)
        }
    }

    fun toggleWorkspaceTask(workspaceId: String, task: WorkspaceTask) {
        viewModelScope.launch {
            liveSessionRepository.toggleWorkspaceTask(workspaceId, task)
        }
    }

    fun addWhiteboardStroke(workspace: WorkspaceRoom, pointsEncoded: String, colorHex: String, strokeWidth: Double) {
        viewModelScope.launch {
            liveSessionRepository.addWhiteboardStroke(workspace, pointsEncoded, colorHex, strokeWidth)
        }
    }

    fun clearWhiteboard(workspaceId: String, strokes: List<WorkspaceStroke>) {
        viewModelScope.launch {
            liveSessionRepository.clearWhiteboardStrokes(workspaceId, strokes.map { it.id })
        }
    }

    fun togglePinChat(chat: ChatThread) {
        viewModelScope.launch { chatRepository.togglePinChat(chat) }
    }

    fun toggleArchiveChat(chat: ChatThread) {
        viewModelScope.launch { chatRepository.toggleArchiveChat(chat) }
    }

    // --- Status Updates ---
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
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val profile = (myProfile.value as? UiState.Success)?.data
            liveSessionRepository.postStatus(
                authorName = profile?.displayName?.ifBlank { profile.username } ?: "Member",
                authorUsername = profile?.username.orEmpty(),
                authorAvatarColorHex = profile?.avatarColorHex ?: "#6366F1",
                mediaType = mediaType,
                caption = caption,
                imageBase64 = imageBase64,
                videoUri = videoUri,
                videoDurationMs = videoDurationMs,
                bgColorHex = bgColorHex,
                visibility = visibility,
                allowedUids = allowedUids,
                excludedUids = excludedUids
            ).onSuccess {
                _bannerMessage.value = "Status uploaded"
                onSuccess()
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to upload status"
            }
        }
    }

    fun updateStatusPrivacy(
        mode: String,
        excludedUids: List<String>,
        allowedUids: List<String>,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            userRepository.updateStatusPrivacy(mode, excludedUids, allowedUids)
                .onSuccess {
                    _bannerMessage.value = "Status privacy updated"
                    onSuccess()
                }
                .onFailure { err ->
                    _bannerMessage.value = err.localizedMessage ?: "Failed to update status privacy"
                }
        }
    }

    fun markStatusViewed(status: StatusUpdate) {
        viewModelScope.launch {
            liveSessionRepository.markStatusViewed(status, myProfileName())
        }
    }

    fun reactToStatus(status: StatusUpdate, emoji: String) {
        viewModelScope.launch {
            liveSessionRepository.reactToStatus(status, emoji)
        }
    }

    fun deleteStatus(statusId: String) {
        viewModelScope.launch {
            liveSessionRepository.deleteStatus(statusId)
                .onSuccess { _bannerMessage.value = "Status deleted" }
                .onFailure { err -> _bannerMessage.value = err.localizedMessage ?: "Failed to delete status" }
        }
    }

    private fun myProfileName(): String {
        val profile = (myProfile.value as? UiState.Success)?.data
        return profile?.displayName?.ifBlank { profile.username } ?: "Me"
    }

    private fun <T> Flow<T>.toUiStateFlow(errorFallback: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapOrThrowCancellation(error, errorFallback)
                emit(UiState.Error(firestoreError.message ?: errorFallback))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    private fun unwrapOrThrowCancellation(error: Throwable, contextLabel: String): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing $contextLabel", rootError)
        return rootError
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
