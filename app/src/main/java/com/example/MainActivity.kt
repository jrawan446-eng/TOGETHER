package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.UiState
import com.example.core.configureAppCheck
import com.example.data.ChatRepository
import com.example.data.GeminiAiRepository
import com.example.data.LiveSessionRepository
import com.example.data.UserRepository
import com.example.data.attemptAutoSignIn
import com.example.data.authStateFlow
import com.example.data.signOutUser
import com.example.screenshare.AudioCallHardwareManager
import com.example.screenshare.ScreenShareStateHolder
import com.example.ui.components.ActiveSessionFloatingBar
import com.example.ui.components.TogetherBottomBar
import com.example.ui.components.TogetherTab
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.AiChatHubScreen
import com.example.ui.screens.AiTabScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CallsTabScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ContactsTabScreen
import com.example.ui.screens.ProfileRegistrationDialog
import com.example.ui.screens.StatusPrivacyDialog
import com.example.ui.screens.StatusTabScreen
import com.example.ui.screens.StatusViewerOverlay
import com.example.ui.screens.TogetherTabScreen
import com.example.ui.screens.UploadStatusDialog
import com.example.ui.screens.WatchRoomScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.screens.groupStatusesByAuthor
import com.example.ui.theme.TogetherTheme
import com.example.viewmodel.AiAssistantViewModel
import com.example.viewmodel.ChatViewModel
import com.example.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.firestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        configureAppCheck(this, intent)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TogetherRoot()
        }
    }
}

@Composable
private fun TogetherRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val currentUser by Firebase.auth.authStateFlow().collectAsStateWithLifecycle(
        initialValue = Firebase.auth.currentUser
    )
    var checkingAutoSignIn by remember { mutableStateOf(Firebase.auth.currentUser == null) }

    LaunchedEffect(Unit) {
        if (Firebase.auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                scope = scope,
                onAuthSuccess = { checkingAutoSignIn = false },
                onUnauthenticated = { checkingAutoSignIn = false }
            )
        } else {
            checkingAutoSignIn = false
        }
    }

    if (currentUser == null) {
        TogetherTheme(darkTheme = true) {
            if (checkingAutoSignIn) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                AuthScreen(onAuthSuccess = { checkingAutoSignIn = false })
            }
        }
    } else {
        val user = currentUser!!
        key(user.uid) {
            AuthenticatedTogetherApp(
                uid = user.uid,
                googleDisplayName = user.displayName.orEmpty(),
                onSignOut = {
                    signOutUser(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedTogetherApp(
    uid: String,
    googleDisplayName: String,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val db = remember(context) {
        Firebase.firestore(context.getString(R.string.firestore_database_id))
    }
    val userRepository = remember(db) { UserRepository(db) }
    val chatRepository = remember(db) { ChatRepository(db) }
    val liveSessionRepository = remember(db) { LiveSessionRepository(db) }
    val geminiRepository = remember { GeminiAiRepository() }

    val mainViewModel: MainViewModel = viewModel(
        key = "main_$uid",
        factory = viewModelFactory {
            initializer {
                MainViewModel(userRepository, chatRepository, liveSessionRepository, uid)
            }
        }
    )
    val chatViewModel: ChatViewModel = viewModel(
        key = "chat_$uid",
        factory = viewModelFactory {
            initializer {
                ChatViewModel(chatRepository, uid)
            }
        }
    )
    val aiViewModel: AiAssistantViewModel = viewModel(
        key = "ai_$uid",
        factory = viewModelFactory {
            initializer {
                AiAssistantViewModel(geminiRepository, liveSessionRepository, uid)
            }
        }
    )

    val hardwareManager = remember(uid) { AudioCallHardwareManager(context) }
    DisposableEffect(uid) {
        onDispose { hardwareManager.release() }
    }

    val myProfileState by mainViewModel.myProfile.collectAsStateWithLifecycle()
    val contactsState by mainViewModel.contacts.collectAsStateWithLifecycle()
    val directoryState by mainViewModel.directoryUsers.collectAsStateWithLifecycle()
    val searchResults by mainViewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by mainViewModel.isSearching.collectAsStateWithLifecycle()
    val deviceContacts by mainViewModel.deviceContacts.collectAsStateWithLifecycle()
    val chatsState by mainViewModel.chats.collectAsStateWithLifecycle()
    val statusesState by mainViewModel.statuses.collectAsStateWithLifecycle()
    val callLogsState by mainViewModel.callLogs.collectAsStateWithLifecycle()
    val callSessionsState by mainViewModel.callSessions.collectAsStateWithLifecycle()
    val watchRoomsState by mainViewModel.watchRooms.collectAsStateWithLifecycle()
    val workspacesState by mainViewModel.workspaces.collectAsStateWithLifecycle()
    val activeCallId by mainViewModel.activeCallId.collectAsStateWithLifecycle()
    val isCallMinimized by mainViewModel.isCallMinimized.collectAsStateWithLifecycle()
    val activeWatchRoomId by mainViewModel.activeWatchRoomId.collectAsStateWithLifecycle()
    val activeWorkspaceId by mainViewModel.activeWorkspaceId.collectAsStateWithLifecycle()
    val activeCallAnnotations by mainViewModel.activeCallAnnotations.collectAsStateWithLifecycle()
    val activeWorkspaceTasks by mainViewModel.activeWorkspaceTasks.collectAsStateWithLifecycle()
    val activeWorkspaceStrokes by mainViewModel.activeWorkspaceStrokes.collectAsStateWithLifecycle()
    val bannerMessage by mainViewModel.bannerMessage.collectAsStateWithLifecycle()

    val selectedChat by chatViewModel.selectedChat.collectAsStateWithLifecycle()
    val messagesState by chatViewModel.messagesState.collectAsStateWithLifecycle()
    val replyTarget by chatViewModel.replyTarget.collectAsStateWithLifecycle()
    val editingTarget by chatViewModel.editingTarget.collectAsStateWithLifecycle()
    val searchQuery by chatViewModel.searchQuery.collectAsStateWithLifecycle()
    val chatError by chatViewModel.chatError.collectAsStateWithLifecycle()

    val aiSessionsState by aiViewModel.sessions.collectAsStateWithLifecycle()
    val selectedAiSessionId by aiViewModel.selectedSessionId.collectAsStateWithLifecycle()
    val aiTurns by aiViewModel.turns.collectAsStateWithLifecycle()
    val aiStreamState by aiViewModel.streamState.collectAsStateWithLifecycle()
    val entertainmentSuggestions by aiViewModel.entertainmentSuggestions.collectAsStateWithLifecycle()
    val attachedImage by aiViewModel.attachedImage.collectAsStateWithLifecycle()
    val ttsEnabled by aiViewModel.ttsEnabled.collectAsStateWithLifecycle()

    val screenShareState by ScreenShareStateHolder.state.collectAsStateWithLifecycle()

    val myProfile = (myProfileState as? UiState.Success)?.data
    val darkTheme = myProfile?.darkThemeEnabled ?: true
    val currentUserName = myProfile?.displayName?.ifBlank { myProfile.username }
        ?: googleDisplayName.ifBlank { "Member" }

    val contactsList = (contactsState as? UiState.Success)?.data.orEmpty()
    val directoryList = (directoryState as? UiState.Success)?.data.orEmpty()
    val chatList = (chatsState as? UiState.Success)?.data.orEmpty()
    val callSessions = (callSessionsState as? UiState.Success)?.data.orEmpty()
    val watchRooms = (watchRoomsState as? UiState.Success)?.data.orEmpty()
    val workspaces = (workspacesState as? UiState.Success)?.data.orEmpty()

    var currentTab by rememberSaveable { mutableStateOf(TogetherTab.AI_CHAT) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showUploadStatusDialog by remember { mutableStateOf(false) }
    var uploadStatusInitialMode by remember { mutableStateOf("TEXT") }
    var showStatusPrivacyDialog by remember { mutableStateOf(false) }
    var activeStatusAuthorUid by remember { mutableStateOf<String?>(null) }
    var sharedAiOverlayOpen by remember { mutableStateOf(false) }
    var sharedChatContextExcerpt by remember { mutableStateOf<String?>(null) }

    val statusGroups = remember(statusesState, contactsList, myProfile?.blockedUids, uid) {
        groupStatusesByAuthor(
            statuses = (statusesState as? UiState.Success)?.data.orEmpty(),
            currentUserId = uid,
            contactUids = contactsList.map { it.contactUid }.toSet(),
            blockedUids = myProfile?.blockedUids.orEmpty().toSet()
        )
    }
    val activeStatusGroup = remember(statusGroups, activeStatusAuthorUid) {
        activeStatusAuthorUid?.let { targetUid ->
            statusGroups.firstOrNull { it.authorUid == targetUid }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(bannerMessage, chatError) {
        val msg = bannerMessage ?: chatError
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearBanner()
            chatViewModel.clearError()
        }
    }

    val activeCall = callSessions.firstOrNull { it.id == activeCallId && it.status != "ENDED" }
    val activeWatchRoom = watchRooms.firstOrNull { it.id == activeWatchRoomId }
    val activeWorkspace = workspaces.firstOrNull { it.id == activeWorkspaceId }
    val syncedSelectedChat = selectedChat?.let { sel -> chatList.firstOrNull { it.id == sel.id } ?: sel }

    TogetherTheme(darkTheme = darkTheme) {
        if (myProfileState is UiState.Success && (myProfile == null || showEditProfileDialog)) {
            ProfileRegistrationDialog(
                initialProfile = myProfile,
                googleDisplayName = googleDisplayName,
                isDismissible = myProfile != null,
                onSave = { displayName, username, countryCode, phone, verified, status, discoverable ->
                    mainViewModel.saveUserProfile(
                        displayName = displayName,
                        username = username,
                        countryCode = countryCode,
                        phoneNumber = phone,
                        phoneVerified = verified,
                        statusText = status,
                        lastSeenVisibility = myProfile?.lastSeenVisibility ?: "EVERYONE",
                        whoCanMessage = myProfile?.whoCanMessage ?: "EVERYONE",
                        readReceiptsEnabled = myProfile?.readReceiptsEnabled ?: true,
                        darkThemeEnabled = myProfile?.darkThemeEnabled ?: true,
                        discoverableByPhone = discoverable,
                        avatarColorHex = myProfile?.avatarColorHex ?: "#6366F1",
                        photoUri = myProfile?.photoUri,
                        onSuccess = { showEditProfileDialog = false }
                    )
                },
                onDismiss = { showEditProfileDialog = false }
            )
        }

        if (showUploadStatusDialog) {
            UploadStatusDialog(
                initialMediaMode = uploadStatusInitialMode,
                defaultVisibility = myProfile?.statusPrivacyMode ?: "CONTACTS",
                defaultExcludedUids = myProfile?.statusExcludedUids.orEmpty(),
                defaultAllowedUids = myProfile?.statusAllowedUids.orEmpty(),
                contacts = contactsList,
                onPost = { caption, mediaType, imageBase64, videoUri, videoDurationMs, bgColorHex, visibility, allowedUids, excludedUids ->
                    mainViewModel.postStatus(
                        caption = caption,
                        mediaType = mediaType,
                        imageBase64 = imageBase64,
                        videoUri = videoUri,
                        videoDurationMs = videoDurationMs,
                        bgColorHex = bgColorHex,
                        visibility = visibility,
                        allowedUids = allowedUids,
                        excludedUids = excludedUids
                    ) {
                        showUploadStatusDialog = false
                    }
                },
                onDismiss = { showUploadStatusDialog = false }
            )
        }

        if (showStatusPrivacyDialog) {
            StatusPrivacyDialog(
                currentMode = myProfile?.statusPrivacyMode ?: "CONTACTS",
                currentExcludedUids = myProfile?.statusExcludedUids.orEmpty(),
                currentAllowedUids = myProfile?.statusAllowedUids.orEmpty(),
                contacts = contactsList,
                onSave = { mode, excludedUids, allowedUids ->
                    mainViewModel.updateStatusPrivacy(mode, excludedUids, allowedUids) {
                        showStatusPrivacyDialog = false
                    }
                },
                onDismiss = { showStatusPrivacyDialog = false }
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Primary 5-Item Shell with Elevated Center Together Action
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            Column {
                                if (activeCall != null && isCallMinimized) {
                                    ActiveSessionFloatingBar(
                                        title = activeCall.title,
                                        subtitle = if (screenShareState.active) "Live Screen Share Active • Tap to return" else "Ongoing Call • Tap to return",
                                        screenSharingActive = screenShareState.active,
                                        onExpand = { mainViewModel.setCallMinimized(false) },
                                        onEnd = { mainViewModel.endActiveCall(activeCall, 0L) }
                                    )
                                }
                                TogetherBottomBar(
                                    currentTab = currentTab,
                                    onSelectTab = { currentTab = it }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail(modifier = Modifier.fillMaxHeight()) {
                                TogetherTab.entries.forEach { tab ->
                                    val label = stringResource(tab.labelRes)
                                    NavigationRailItem(
                                        selected = currentTab == tab,
                                        onClick = { currentTab = tab },
                                        icon = { Icon(tab.icon, contentDescription = label) },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                            if (useRail && activeCall != null && isCallMinimized) {
                                ActiveSessionFloatingBar(
                                    title = activeCall.title,
                                    subtitle = if (screenShareState.active) "Live Screen Share Active" else "Ongoing Call",
                                    screenSharingActive = screenShareState.active,
                                    onExpand = { mainViewModel.setCallMinimized(false) },
                                    onEnd = { mainViewModel.endActiveCall(activeCall, 0L) }
                                )
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                when (currentTab) {
                                    TogetherTab.AI_CHAT -> AiChatHubScreen(
                                        chatsState = chatsState,
                                        contacts = contactsList,
                                        directoryUsers = directoryList,
                                        currentUserId = uid,
                                        blockedUids = myProfile?.blockedUids.orEmpty(),
                                        onOpenChat = { chat -> chatViewModel.selectChat(chat) },
                                        onCreateDirectChat = { profile ->
                                            mainViewModel.addContactAndOpenChat(profile) { chatId ->
                                                val match = chatList.firstOrNull { it.id == chatId }
                                                if (match != null) {
                                                    chatViewModel.selectChat(match)
                                                } else {
                                                    chatViewModel.selectChat(
                                                        com.example.model.ChatThread(
                                                            id = chatId,
                                                            chatType = "DIRECT",
                                                            title = profile.displayName,
                                                            memberUids = listOf(uid, profile.userId)
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        onCreateGroupChat = { title, memberUids, summary ->
                                            mainViewModel.createGroupChat(title, memberUids, summary) { chatId ->
                                                chatViewModel.selectChat(
                                                    com.example.model.ChatThread(
                                                        id = chatId,
                                                        chatType = "GROUP",
                                                        title = title,
                                                        memberUids = (listOf(uid) + memberUids).distinct(),
                                                        participantSummary = summary
                                                    )
                                                )
                                            }
                                        },
                                        onTogglePin = { mainViewModel.togglePinChat(it) },
                                        onToggleArchive = { mainViewModel.toggleArchiveChat(it) },
                                        onNavigateToContacts = { currentTab = TogetherTab.CONTACTS },
                                        sessionsState = aiSessionsState,
                                        selectedSessionId = selectedAiSessionId,
                                        turns = aiTurns,
                                        streamState = aiStreamState,
                                        entertainmentSuggestions = entertainmentSuggestions,
                                        attachedImage = attachedImage,
                                        ttsEnabled = ttsEnabled,
                                        currentUserName = currentUserName,
                                        onSelectAiSession = { aiViewModel.selectSession(it) },
                                        onCreateAiSession = { title, mode, members, consent ->
                                            aiViewModel.createOrOpenSession(title, mode, members, "", consent)
                                        },
                                        onUpdateAiSessionSettings = { session, mode, consent ->
                                            aiViewModel.updateSessionModeAndConsent(session, mode, consent)
                                        },
                                        onAttachAiImage = { aiViewModel.setAttachedImage(it) },
                                        onToggleAiTts = { aiViewModel.toggleTts() },
                                        onSendAiPrompt = { session, prompt, ctx, onFinished ->
                                            aiViewModel.sendPrompt(session, currentUserName, prompt, ctx, onFinished)
                                        },
                                        onClearAiError = { aiViewModel.clearError() },
                                        onLaunchWatchFromSuggestion = { suggestion, memberUids ->
                                            val videoId = suggestion.suggestedVideoId.ifBlank { "aqz-KE-bpKQ" }
                                            mainViewModel.createWatchRoom(
                                                title = "Watch: ${suggestion.title.take(30)}",
                                                videoTitle = suggestion.title,
                                                youtubeVideoId = videoId,
                                                watchMode = "SYNC_VIDEO",
                                                privacy = "FRIENDS",
                                                memberUids = memberUids.filter { it != uid }
                                            ) {
                                                currentTab = TogetherTab.TOGETHER
                                            }
                                        }
                                    )

                                    TogetherTab.CALLS -> CallsTabScreen(
                                        callLogsState = callLogsState,
                                        callSessionsState = callSessionsState,
                                        contacts = contactsList,
                                        onStartCall = { title, type, members, shareInit ->
                                            mainViewModel.startCall(title, type, members, shareInit)
                                        },
                                        onOpenCall = { callId -> mainViewModel.openCall(callId) }
                                    )

                                    TogetherTab.TOGETHER -> TogetherTabScreen(
                                        watchRoomsState = watchRoomsState,
                                        workspacesState = workspacesState,
                                        contacts = contactsList,
                                        onStartDualScreen = {
                                            val first = contactsList.firstOrNull()
                                            mainViewModel.startCall(
                                                title = "Dual Screen: ${first?.displayName ?: "Live Session"}",
                                                callType = "DUAL_SCREEN",
                                                memberUids = listOfNotNull(first?.contactUid),
                                                screenShareInitial = true
                                            )
                                        },
                                        onCreateWatchRoom = { title, videoTitle, videoId, mode, privacy, members ->
                                            mainViewModel.createWatchRoom(title, videoTitle, videoId, mode, privacy, members) {}
                                        },
                                        onOpenWatchRoom = { roomId -> mainViewModel.openWatchRoom(roomId) },
                                        onCreateWorkspace = { title, members ->
                                            mainViewModel.createWorkspace(title, members) {}
                                        },
                                        onOpenWorkspace = { wsId -> mainViewModel.openWorkspace(wsId) }
                                    )

                                    TogetherTab.STATUS -> StatusTabScreen(
                                        statusesState = statusesState,
                                        myProfile = myProfile,
                                        contacts = contactsList,
                                        directoryUsers = directoryList,
                                        currentUserId = uid,
                                        myDisplayName = currentUserName,
                                        onOpenUpload = { mode ->
                                            uploadStatusInitialMode = mode
                                            showUploadStatusDialog = true
                                        },
                                        onOpenGroup = { group -> activeStatusAuthorUid = group.authorUid },
                                        onOpenPrivacy = { showStatusPrivacyDialog = true },
                                        onDeleteStatus = { statusId -> mainViewModel.deleteStatus(statusId) }
                                    )

                                    TogetherTab.CONTACTS -> ContactsTabScreen(
                                        myProfile = myProfile,
                                        contactsState = contactsState,
                                        directoryUsers = directoryList,
                                        searchResults = searchResults,
                                        isSearching = isSearching,
                                        deviceContacts = deviceContacts,
                                        currentUserId = uid,
                                        onSearchGlobal = { mainViewModel.searchGlobalUsers(it) },
                                        onEditProfile = { showEditProfileDialog = true },
                                        onToggleTheme = { mainViewModel.toggleDarkTheme(it) },
                                        onUpdatePrivacy = { lastSeen, whoMsg ->
                                            myProfile?.let { cur ->
                                                mainViewModel.saveUserProfile(
                                                    displayName = cur.displayName,
                                                    username = cur.username,
                                                    countryCode = cur.countryCode,
                                                    phoneNumber = cur.phoneNumber,
                                                    phoneVerified = cur.phoneVerified,
                                                    statusText = cur.statusText,
                                                    lastSeenVisibility = lastSeen,
                                                    whoCanMessage = whoMsg,
                                                    readReceiptsEnabled = cur.readReceiptsEnabled,
                                                    darkThemeEnabled = cur.darkThemeEnabled,
                                                    discoverableByPhone = cur.discoverableByPhone,
                                                    avatarColorHex = cur.avatarColorHex,
                                                    photoUri = cur.photoUri
                                                )
                                            }
                                        },
                                        onAddContact = { mainViewModel.addContactOnly(it) },
                                        onStartChat = { profile ->
                                            mainViewModel.addContactAndOpenChat(profile) { chatId ->
                                                val match = chatList.firstOrNull { it.id == chatId }
                                                if (match != null) {
                                                    chatViewModel.selectChat(match)
                                                } else {
                                                    chatViewModel.selectChat(
                                                        com.example.model.ChatThread(
                                                            id = chatId,
                                                            chatType = "DIRECT",
                                                            title = profile.displayName,
                                                            memberUids = listOf(uid, profile.userId)
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        onCallContact = { peerUid, name, isVideo ->
                                            mainViewModel.startCall(
                                                title = name,
                                                callType = if (isVideo) "VIDEO" else "VOICE",
                                                memberUids = listOf(peerUid),
                                                screenShareInitial = false
                                            )
                                        },
                                        onToggleFavorite = { mainViewModel.toggleFavoriteContact(it) },
                                        onToggleBlock = { mainViewModel.toggleBlockUser(it) },
                                        onSubmitReport = { targetUid, reason, details ->
                                            mainViewModel.submitAbuseReport(targetUid, reason, details)
                                        },
                                        onSyncDeviceContacts = { mainViewModel.loadDeviceContacts(context) },
                                        onSignOut = onSignOut
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Full-Screen Chat Detail Overlay
            if (syncedSelectedChat != null) {
                ChatDetailScreen(
                    chat = syncedSelectedChat,
                    allChats = chatList,
                    contacts = contactsList,
                    messagesState = messagesState,
                    replyTarget = replyTarget,
                    editingTarget = editingTarget,
                    searchQuery = searchQuery,
                    currentUserId = uid,
                    currentUserName = currentUserName,
                    hardwareManager = hardwareManager,
                    onBack = { chatViewModel.selectChat(null) },
                    onSearchChange = { chatViewModel.updateSearchQuery(it) },
                    onSendMessage = { type, body, mediaName, mediaMeta ->
                        chatViewModel.sendTextOrMediaMessage(
                            chat = syncedSelectedChat,
                            senderName = currentUserName,
                            messageType = type,
                            plainBody = body,
                            mediaName = mediaName,
                            mediaMeta = mediaMeta
                        )
                    },
                    onSetReply = { chatViewModel.setReplyTarget(it) },
                    onSetEdit = { chatViewModel.setEditingTarget(it) },
                    onDeleteMessage = { msgId -> chatViewModel.deleteMessage(syncedSelectedChat.id, msgId) },
                    onReactMessage = { msg, emoji -> chatViewModel.toggleReaction(syncedSelectedChat.id, msg, emoji) },
                    onForwardMessage = { target, msg -> chatViewModel.forwardMessage(target, currentUserName, msg) },
                    onUpdatePrivacy = { hours, e2ee -> chatViewModel.updateChatPrivacySettings(syncedSelectedChat, hours, e2ee) },
                    onTypingChange = { typing -> chatViewModel.setTyping(syncedSelectedChat, typing) },
                    onStartVoiceCall = {
                        mainViewModel.startCall(syncedSelectedChat.title, "VOICE", syncedSelectedChat.memberUids, false)
                    },
                    onStartVideoCall = {
                        mainViewModel.startCall(syncedSelectedChat.title, "VIDEO", syncedSelectedChat.memberUids, false)
                    },
                    onStartScreenShare = {
                        mainViewModel.startCall(syncedSelectedChat.title, "SCREEN_SHARE", syncedSelectedChat.memberUids, true)
                    },
                    onStartDualScreen = {
                        mainViewModel.startCall("Dual Screen: ${syncedSelectedChat.title}", "DUAL_SCREEN", syncedSelectedChat.memberUids, true)
                    },
                    onLaunchWatchRoom = {
                        mainViewModel.createWatchRoom(
                            title = "Watch: ${syncedSelectedChat.title}",
                            videoTitle = "Big Buck Bunny (Open Movie)",
                            youtubeVideoId = "aqz-KE-bpKQ",
                            watchMode = "SYNC_VIDEO",
                            privacy = "FRIENDS",
                            memberUids = syncedSelectedChat.memberUids
                        ) {}
                    },
                    onLaunchWorkspace = {
                        mainViewModel.createWorkspace(
                            title = "Studio: ${syncedSelectedChat.title}",
                            memberUids = syncedSelectedChat.memberUids
                        ) {}
                    },
                    onLaunchSharedAi = { excerpt ->
                        sharedChatContextExcerpt = excerpt
                        aiViewModel.createOrOpenSession(
                            title = "AI: ${syncedSelectedChat.title}",
                            mode = "ASSISTANT",
                            memberUids = syncedSelectedChat.memberUids,
                            linkedChatId = syncedSelectedChat.id,
                            contextConsentGranted = false
                        ) {
                            sharedAiOverlayOpen = true
                        }
                    }
                )
            }

            // 3. Full-Screen Collaborative Workspace Overlay
            if (activeWorkspace != null) {
                WorkspaceScreen(
                    workspace = activeWorkspace,
                    tasks = activeWorkspaceTasks,
                    strokes = activeWorkspaceStrokes,
                    onBack = { mainViewModel.openWorkspace(null) },
                    onSaveNotes = { notes -> mainViewModel.saveWorkspaceNotes(activeWorkspace.id, notes) },
                    onSaveLinks = { links -> mainViewModel.saveWorkspaceLinks(activeWorkspace.id, links) },
                    onAddTask = { title, priority -> mainViewModel.addWorkspaceTask(activeWorkspace, title, priority) },
                    onToggleTask = { task -> mainViewModel.toggleWorkspaceTask(activeWorkspace.id, task) },
                    onAddStroke = { encoded, hex, width ->
                        mainViewModel.addWhiteboardStroke(activeWorkspace, encoded, hex, width)
                    },
                    onClearBoard = {
                        mainViewModel.clearWhiteboard(activeWorkspace.id, activeWorkspaceStrokes)
                    },
                    onSummarizeWithAi = { promptText ->
                        sharedChatContextExcerpt = promptText
                        aiViewModel.createOrOpenSession(
                            title = "AI Brief: ${activeWorkspace.title}",
                            mode = "BRAINSTORM",
                            memberUids = activeWorkspace.memberUids,
                            contextConsentGranted = true
                        ) { session ->
                            sharedAiOverlayOpen = true
                            aiViewModel.sendPrompt(session, currentUserName, promptText, null)
                        }
                    }
                )
            }

            // 4. Full-Screen Together Watch Room Overlay
            if (activeWatchRoom != null) {
                WatchRoomScreen(
                    room = activeWatchRoom,
                    currentUserId = uid,
                    onBack = { mainViewModel.openWatchRoom(null) },
                    onSyncPlayback = { state, pos, vidId, vidTitle, mode ->
                        mainViewModel.syncWatchPlayback(activeWatchRoom, state, pos, vidId, vidTitle, mode)
                    },
                    onToggleHostLock = { mainViewModel.toggleWatchHostLock(activeWatchRoom) },
                    onSendReaction = { emoji -> mainViewModel.sendWatchReaction(activeWatchRoom.id, emoji) },
                    onStartVoiceCall = {
                        mainViewModel.startCall("Watch Voice: ${activeWatchRoom.title}", "VOICE", activeWatchRoom.memberUids, false)
                    }
                )
            }

            // 5. Shared AI Overlay (launched from Chat, Call, or Workspace)
            if (sharedAiOverlayOpen) {
                AiTabScreen(
                    sessionsState = aiSessionsState,
                    selectedSessionId = selectedAiSessionId,
                    turns = aiTurns,
                    streamState = aiStreamState,
                    entertainmentSuggestions = entertainmentSuggestions,
                    attachedImage = attachedImage,
                    ttsEnabled = ttsEnabled,
                    contacts = contactsList,
                    currentUserName = currentUserName,
                    sharedChatContextExcerpt = sharedChatContextExcerpt,
                    isOverlay = true,
                    onBack = { sharedAiOverlayOpen = false },
                    onSelectSession = { aiViewModel.selectSession(it) },
                    onCreateSession = { title, mode, members, consent ->
                        aiViewModel.createOrOpenSession(title, mode, members, "", consent)
                    },
                    onUpdateSessionSettings = { session, mode, consent ->
                        aiViewModel.updateSessionModeAndConsent(session, mode, consent)
                    },
                    onAttachImage = { aiViewModel.setAttachedImage(it) },
                    onToggleTts = { aiViewModel.toggleTts() },
                    onSendPrompt = { session, prompt, ctx, onFinished ->
                        aiViewModel.sendPrompt(session, currentUserName, prompt, ctx, onFinished)
                    },
                    onClearError = { aiViewModel.clearError() },
                    onLaunchWatchFromSuggestion = { suggestion, memberUids ->
                        val videoId = suggestion.suggestedVideoId.ifBlank { "aqz-KE-bpKQ" }
                        sharedAiOverlayOpen = false
                        mainViewModel.createWatchRoom(
                            title = "Watch: ${suggestion.title.take(30)}",
                            videoTitle = suggestion.title,
                            youtubeVideoId = videoId,
                            watchMode = "SYNC_VIDEO",
                            privacy = "FRIENDS",
                            memberUids = memberUids.filter { it != uid }
                        ) {}
                    }
                )
            }

            // 6. Full-Screen Status Story Viewer Overlay
            if (activeStatusGroup != null) {
                StatusViewerOverlay(
                    group = activeStatusGroup,
                    currentUserId = uid,
                    contacts = contactsList,
                    directoryUsers = directoryList,
                    onDismiss = { activeStatusAuthorUid = null },
                    onMarkViewed = { status -> mainViewModel.markStatusViewed(status) },
                    onReact = { status, emoji -> mainViewModel.reactToStatus(status, emoji) },
                    onDelete = { statusId -> mainViewModel.deleteStatus(statusId) }
                )
            }

            // 7. Active Call & Dual Screen Mode Overlay (topmost when not minimized)
            if (activeCall != null && !isCallMinimized) {
                ActiveCallScreen(
                    call = activeCall,
                    annotations = activeCallAnnotations,
                    currentUserId = uid,
                    hardwareManager = hardwareManager,
                    onMinimize = { mainViewModel.setCallMinimized(true) },
                    onEndCall = { duration -> mainViewModel.endActiveCall(activeCall, duration) },
                    onUpdateScreenShare = { mine, dual ->
                        mainViewModel.updateCallScreenShare(activeCall, mine, dual)
                    },
                    onUpdateLayoutAndBandwidth = { layout, bw ->
                        mainViewModel.updateCallLayoutAndBandwidth(activeCall.id, layout, bw)
                    },
                    onAddAnnotation = { kind, instruction, points ->
                        mainViewModel.addRemoteAnnotation(activeCall, kind, instruction, points)
                    },
                    onOpenWatchRoom = {
                        mainViewModel.setCallMinimized(true)
                        mainViewModel.createWatchRoom(
                            title = "Watch: ${activeCall.title}",
                            videoTitle = "Big Buck Bunny (Open Movie)",
                            youtubeVideoId = "aqz-KE-bpKQ",
                            watchMode = "SYNC_VIDEO",
                            privacy = "FRIENDS",
                            memberUids = activeCall.memberUids
                        ) {}
                    },
                    onOpenSharedAi = {
                        mainViewModel.setCallMinimized(true)
                        aiViewModel.createOrOpenSession(
                            title = "Call AI: ${activeCall.title}",
                            mode = "ASSISTANT",
                            memberUids = activeCall.memberUids,
                            contextConsentGranted = false
                        ) {
                            sharedAiOverlayOpen = true
                        }
                    }
                )
            }
        }
    }
}
