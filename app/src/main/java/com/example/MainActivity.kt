package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.UiState
import com.example.core.configureAppCheck
import com.example.data.AuthRepository
import com.example.data.GeminiAiRepository
import com.example.data.local.TogetherDatabase
import com.example.model.ChatThread
import com.example.p2p.PeerIdentityCard
import com.example.p2p.TogetherP2pEngine
import com.example.screenshare.AudioCallHardwareManager
import com.example.screenshare.ScreenShareStateHolder
import com.example.ui.components.ActiveSessionFloatingBar
import com.example.ui.components.TogetherBottomBar
import com.example.ui.components.TogetherTab
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.AiTabScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CallsTabScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsTabScreen
import com.example.ui.screens.ContactsTabScreen
import com.example.ui.screens.ProfileRegistrationDialog
import com.example.ui.screens.QrDiscoveryScreen
import com.example.ui.screens.SettingsHubScreen
import com.example.ui.screens.SettingsSection
import com.example.ui.screens.StatusPrivacyDialog
import com.example.ui.screens.StatusTabScreen
import com.example.ui.screens.StatusViewerOverlay
import com.example.ui.screens.TogetherTabScreen
import com.example.ui.screens.UploadStatusDialog
import com.example.ui.screens.WatchRoomScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.screens.groupStatusesByAuthor
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.TogetherTheme
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VideoLibrary
import com.example.core.TogetherNumberEngine
import com.example.ui.components.PresenceAvatar
import com.example.ui.screens.AdminDashboardScreen
import com.example.ui.screens.BusinessHubScreen
import com.example.ui.screens.SocialFeedScreen
import com.example.ui.screens.TogetherNumberMarketplaceScreen
import com.example.ui.screens.TogetherStreamScreen
import com.example.ui.screens.WorkDocumentEditorScreen
import com.example.ui.screens.WorkHubScreen
import com.example.ui.screens.WorkSpreadsheetEditorScreen
import com.example.viewmodel.AiAssistantViewModel
import com.example.viewmodel.ChatViewModel
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.PlatformViewModel
import com.example.viewmodel.SocialAndBusinessViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TogetherRoot()
        }
        val appContext = applicationContext
        val launchIntent = intent
        lifecycleScope.launch(Dispatchers.IO) {
            configureAppCheck(appContext, launchIntent)
        }
    }
}

@Composable
private fun TogetherRoot() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val scope = rememberCoroutineScope()

    var database by remember { mutableStateOf<TogetherDatabase?>(null) }
    var authRepository by remember { mutableStateOf<AuthRepository?>(null) }
    var activeUid by rememberSaveable { mutableStateOf<String?>(null) }
    var restoringSession by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val (db, repo, restoredUid) = withContext(Dispatchers.IO) {
            val dbInstance = TogetherDatabase.getInstance(appContext)
            val repoInstance = AuthRepository(
                context = appContext,
                accountDao = dbInstance.accountDao(),
                settingsDao = dbInstance.settingsDao(),
                securityDao = dbInstance.securityDao(),
                marketplaceDao = dbInstance.numberMarketplaceDao()
            )
            val uid = repoInstance.restoreActiveSessionUid()
            Triple(dbInstance, repoInstance, uid)
        }
        database = db
        authRepository = repo
        activeUid = restoredUid
        restoringSession = false

        // Seed Free Normal + Paid Premium catalog & pricing config in background without blocking first screen.
        withContext(Dispatchers.IO) {
            com.example.data.TogetherNumberRepository(
                accountDao = db.accountDao(),
                marketplaceDao = db.numberMarketplaceDao(),
                context = appContext
            ).ensureSeededCatalog()
        }
    }

    val db = database
    val repo = authRepository
    if (restoringSession || db == null || repo == null) {
        TogetherTheme(darkTheme = true) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
    } else if (activeUid == null) {
        TogetherTheme(darkTheme = true) {
            UnauthenticatedAuthHost(
                database = db,
                authRepository = repo,
                onAuthSuccess = { uid -> activeUid = uid }
            )
        }
    } else {
        val uid = activeUid!!
        key(uid) {
            AuthenticatedTogetherApp(
                uid = uid,
                database = db,
                authRepository = repo,
                onSignOut = {
                    scope.launch {
                        repo.logout(uid)
                        activeUid = null
                    }
                },
                onAccountDeleted = {
                    activeUid = null
                }
            )
        }
    }
}

@Composable
private fun UnauthenticatedAuthHost(
    database: TogetherDatabase,
    authRepository: AuthRepository,
    onAuthSuccess: (String) -> Unit
) {
    val savedAccounts by database.accountDao().observeAllAccounts().collectAsStateWithLifecycle(initialValue = emptyList())
    val marketplaceListings by database.numberMarketplaceDao().observeAllListings().collectAsStateWithLifecycle(initialValue = emptyList())
    val pricingConfigs by database.numberMarketplaceDao().observePricing().collectAsStateWithLifecycle(initialValue = emptyList())

    AuthScreen(
        authRepository = authRepository,
        savedAccounts = savedAccounts,
        marketplaceListings = marketplaceListings,
        pricingConfigs = pricingConfigs,
        onAuthSuccess = onAuthSuccess
    )
}

@Composable
private fun AuthenticatedTogetherApp(
    uid: String,
    database: TogetherDatabase,
    authRepository: AuthRepository,
    onSignOut: () -> Unit,
    onAccountDeleted: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    var engine by remember(uid) { mutableStateOf<TogetherP2pEngine?>(null) }

    LaunchedEffect(uid) {
        val created = withContext(Dispatchers.IO) {
            TogetherP2pEngine(appContext)
        }
        engine = created
        withContext(Dispatchers.IO) {
            created.startForUser(uid)
        }
    }

    val readyEngine = engine
    if (readyEngine == null) {
        TogetherTheme(darkTheme = true) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "TOGETHER",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = ElectricIndigo
                )
            }
        }
        return
    }

    DisposableEffect(uid, readyEngine) {
        onDispose {
            readyEngine.stop()
        }
    }

    AuthenticatedTogetherAppContent(
        uid = uid,
        engine = readyEngine,
        database = database,
        authRepository = authRepository,
        onSignOut = onSignOut,
        onAccountDeleted = onAccountDeleted
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedTogetherAppContent(
    uid: String,
    engine: TogetherP2pEngine,
    database: TogetherDatabase,
    authRepository: AuthRepository,
    onSignOut: () -> Unit,
    onAccountDeleted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val geminiRepository = remember { GeminiAiRepository() }

    val mainViewModel: MainViewModel = viewModel(
        key = "main_$uid",
        factory = viewModelFactory {
            initializer { MainViewModel(engine, uid) }
        }
    )
    val chatViewModel: ChatViewModel = viewModel(
        key = "chat_$uid",
        factory = viewModelFactory {
            initializer { ChatViewModel(engine, geminiRepository, uid) }
        }
    )
    val aiViewModel: AiAssistantViewModel = viewModel(
        key = "ai_$uid",
        factory = viewModelFactory {
            initializer { AiAssistantViewModel(geminiRepository, engine, uid) }
        }
    )
    val platformViewModel: PlatformViewModel = viewModel(
        key = "platform_$uid",
        factory = viewModelFactory {
            initializer { PlatformViewModel(engine, uid) }
        }
    )
    val socialBizVm: SocialAndBusinessViewModel = viewModel(
        key = "socialbiz_$uid",
        factory = viewModelFactory {
            initializer {
                SocialAndBusinessViewModel(
                    context = context.applicationContext,
                    socialPostDao = database.socialPostDao(),
                    businessCatalogDao = database.businessCatalogDao(),
                    workDao = database.workDao(),
                    currentUserId = uid
                )
            }
        }
    )

    val hardwareManager = remember(uid) { AudioCallHardwareManager(context) }
    DisposableEffect(uid) {
        onDispose { hardwareManager.release() }
    }

    val appSettings by mainViewModel.appSettings.collectAsStateWithLifecycle()
    val usageHistory by mainViewModel.usageHistory.collectAsStateWithLifecycle()
    val myAccount by mainViewModel.myAccount.collectAsStateWithLifecycle()
    val recoveryCodes by authRepository.observeRecoveryCodes(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val activeSessions by authRepository.observeActiveSessions(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val loginActivity by authRepository.observeLoginActivity(uid).collectAsStateWithLifecycle(initialValue = emptyList())
    val myProfileState by mainViewModel.myProfile.collectAsStateWithLifecycle()
    val contactsState by mainViewModel.contacts.collectAsStateWithLifecycle()
    val directoryState by mainViewModel.directoryUsers.collectAsStateWithLifecycle()
    val incomingFriendRequests by mainViewModel.incomingFriendRequests.collectAsStateWithLifecycle()
    val outgoingFriendRequests by mainViewModel.outgoingFriendRequests.collectAsStateWithLifecycle()
    val searchResults by mainViewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by mainViewModel.isSearching.collectAsStateWithLifecycle()
    val deviceContacts by mainViewModel.deviceContacts.collectAsStateWithLifecycle()
    val chatsState by mainViewModel.chats.collectAsStateWithLifecycle()
    val statusesState by mainViewModel.statuses.collectAsStateWithLifecycle()
    val callLogsState by mainViewModel.callLogs.collectAsStateWithLifecycle()
    val callSessionsState by mainViewModel.callSessions.collectAsStateWithLifecycle()
    val watchRoomsState by mainViewModel.watchRooms.collectAsStateWithLifecycle()
    val workspacesState by mainViewModel.workspaces.collectAsStateWithLifecycle()
    val activeCall by mainViewModel.activeCallSession.collectAsStateWithLifecycle()
    val incomingCallInvite by mainViewModel.incomingCallInvite.collectAsStateWithLifecycle()
    val isCallMinimized by mainViewModel.isCallMinimized.collectAsStateWithLifecycle()
    val activeWatchRoomId by mainViewModel.activeWatchRoomId.collectAsStateWithLifecycle()
    val activeWorkspaceId by mainViewModel.activeWorkspaceId.collectAsStateWithLifecycle()
    val activeCallAnnotations by mainViewModel.activeCallAnnotations.collectAsStateWithLifecycle()
    val activeWorkspaceTasks by mainViewModel.activeWorkspaceTasks.collectAsStateWithLifecycle()
    val activeWorkspaceStrokes by mainViewModel.activeWorkspaceStrokes.collectAsStateWithLifecycle()
    val activeWorkspaceCanRedo by mainViewModel.activeWorkspaceCanRedo.collectAsStateWithLifecycle()
    val webRtcState by mainViewModel.webRtcState.collectAsStateWithLifecycle()
    val quotaSummary by mainViewModel.quotaSummary.collectAsStateWithLifecycle()
    val relayConnected by mainViewModel.relayConnected.collectAsStateWithLifecycle()
    val nearbyLanPeers by mainViewModel.nearbyLanPeers.collectAsStateWithLifecycle()
    val bannerMessage by mainViewModel.bannerMessage.collectAsStateWithLifecycle()

    val marketplaceListings by platformViewModel.listings.collectAsStateWithLifecycle()
    val myOrders by platformViewModel.myOrders.collectAsStateWithLifecycle()
    val allOrders by platformViewModel.allOrders.collectAsStateWithLifecycle()
    val pricingConfigs by platformViewModel.pricingConfigs.collectAsStateWithLifecycle()
    val businessProfile by platformViewModel.businessProfile.collectAsStateWithLifecycle()
    val workDocuments by platformViewModel.documents.collectAsStateWithLifecycle()
    val workSpreadsheets by platformViewModel.spreadsheets.collectAsStateWithLifecycle()
    val workspaceFiles by platformViewModel.workspaceFiles.collectAsStateWithLifecycle()
    val abuseReports by platformViewModel.abuseReports.collectAsStateWithLifecycle()
    val allLocalAccounts by platformViewModel.allLocalAccounts.collectAsStateWithLifecycle()
    val activeDocumentId by platformViewModel.activeDocumentId.collectAsStateWithLifecycle()
    val activeSpreadsheetId by platformViewModel.activeSpreadsheetId.collectAsStateWithLifecycle()
    val activeDocVersions by platformViewModel.activeDocVersions.collectAsStateWithLifecycle()
    val activeSheetVersions by platformViewModel.activeSheetVersions.collectAsStateWithLifecycle()
    val activeWatchChatMessages by platformViewModel.activeWatchChatMessages.collectAsStateWithLifecycle()
    val platformMessage by platformViewModel.platformMessage.collectAsStateWithLifecycle()

    val socialPosts by socialBizVm.allPosts.collectAsStateWithLifecycle()
    val mySocialPosts by socialBizVm.myPosts.collectAsStateWithLifecycle()
    val socialComments by socialBizVm.activeComments.collectAsStateWithLifecycle()
    val socialUploadState by socialBizVm.uploadState.collectAsStateWithLifecycle()
    val socialHasMore by socialBizVm.hasMorePosts.collectAsStateWithLifecycle()
    val socialLoadingMore by socialBizVm.loadingMorePosts.collectAsStateWithLifecycle()
    val publicBusinesses by socialBizVm.publicBusinesses.collectAsStateWithLifecycle()
    val myBusinessProfile by socialBizVm.myBusinessProfile.collectAsStateWithLifecycle()
    val myCatalogProducts by socialBizVm.myCatalogProducts.collectAsStateWithLifecycle()
    val storefrontProducts by socialBizVm.publishedStorefrontProducts.collectAsStateWithLifecycle()
    val socialBizMessage by socialBizVm.statusMessage.collectAsStateWithLifecycle()
    val googleAccessToken by socialBizVm.googleAccessToken.collectAsStateWithLifecycle()
    val googleSyncBusy by socialBizVm.googleBusy.collectAsStateWithLifecycle()

    val selectedChat by chatViewModel.selectedChat.collectAsStateWithLifecycle()
    val messagesState by chatViewModel.messagesState.collectAsStateWithLifecycle()
    val replyTarget by chatViewModel.replyTarget.collectAsStateWithLifecycle()
    val editingTarget by chatViewModel.editingTarget.collectAsStateWithLifecycle()
    val searchQuery by chatViewModel.searchQuery.collectAsStateWithLifecycle()
    val chatError by chatViewModel.chatError.collectAsStateWithLifecycle()
    val aiThinking by chatViewModel.aiThinking.collectAsStateWithLifecycle()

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
    val currentUserName = myProfile?.displayName?.ifBlank { myProfile.username } ?: "Member"

    val contactsList = (contactsState as? UiState.Success)?.data.orEmpty()
    val directoryList = (directoryState as? UiState.Success)?.data.orEmpty()
    val chatList = (chatsState as? UiState.Success)?.data.orEmpty()
    val watchRooms = (watchRoomsState as? UiState.Success)?.data.orEmpty()
    val workspaces = (workspacesState as? UiState.Success)?.data.orEmpty()

    var currentTab by rememberSaveable { mutableStateOf(TogetherTab.CHAT) }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var activeSettingsSection by remember { mutableStateOf<SettingsSection?>(null) }
    var qrScreenOpen by remember { mutableStateOf(false) }
    var profileHubOpen by remember { mutableStateOf(false) }
    var statusHubOpen by remember { mutableStateOf(false) }
    var socialHubOpen by remember { mutableStateOf(false) }
    var streamHubOpen by remember { mutableStateOf(false) }
    var marketplaceOpen by remember { mutableStateOf(false) }
    var adminPanelOpen by remember { mutableStateOf(false) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showUploadStatusDialog by remember { mutableStateOf(false) }
    var uploadStatusInitialMode by remember { mutableStateOf("TEXT") }
    var showStatusPrivacyDialog by remember { mutableStateOf(false) }
    var activeStatusAuthorUid by remember { mutableStateOf<String?>(null) }
    var sharedAiOverlayOpen by remember { mutableStateOf(false) }
    var sharedChatContextExcerpt by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeWatchRoomId) {
        platformViewModel.setActiveWatchChatRoom(activeWatchRoomId)
    }

    val friendUidsSet = remember(contactsList) { contactsList.map { it.contactUid }.toSet() }
    val blockedUidsSet = remember(myProfile?.blockedUids) { myProfile?.blockedUids.orEmpty().toSet() }

    LaunchedEffect(uid, friendUidsSet.size, blockedUidsSet.size) {
        socialBizVm.startCloudSync(friendUidsSet, blockedUidsSet)
    }

    val myIdentityCard by produceState<PeerIdentityCard?>(initialValue = null, myAccount, nearbyLanPeers) {
        value = mainViewModel.getMyIdentityCard()
    }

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

    LaunchedEffect(bannerMessage, chatError, platformMessage, socialBizMessage) {
        val msg = bannerMessage ?: chatError ?: platformMessage ?: socialBizMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearBanner()
            chatViewModel.clearError()
            platformViewModel.clearMessage()
            socialBizVm.clearMessage()
        }
    }

    val activeWatchRoom = watchRooms.firstOrNull { it.id == activeWatchRoomId }
    val activeWorkspace = workspaces.firstOrNull { it.id == activeWorkspaceId }
    val activeDocument = workDocuments.firstOrNull { it.id == activeDocumentId }
    val activeSpreadsheet = workSpreadsheets.firstOrNull { it.id == activeSpreadsheetId }
    val syncedSelectedChat = selectedChat?.let { sel -> chatList.firstOrNull { it.id == sel.id } ?: sel }

    TogetherTheme(darkTheme = darkTheme) {
        // Incoming Real WebRTC Call Invitation Dialog
        incomingCallInvite?.let { invite ->
            AlertDialog(
                onDismissRequest = {},
                icon = { Icon(Icons.Default.Call, contentDescription = null, tint = EmeraldLive) },
                title = { Text("Incoming ${invite.callType} Call") },
                text = { Text("${invite.callerName} is calling you on TOGETHER (Direct P2P).") },
                confirmButton = {
                    Button(
                        onClick = { mainViewModel.acceptIncomingCall(invite) },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Accept")
                    }
                },
                dismissButton = {
                    Button(
                        onClick = { mainViewModel.rejectIncomingCall(invite) },
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRose)
                    ) {
                        Icon(Icons.Default.CallEnd, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Decline")
                    }
                }
            )
        }

        if (showEditProfileDialog) {
            ProfileRegistrationDialog(
                initialProfile = myProfile,
                isDismissible = true,
                onSave = { displayName, username, status, photoUri ->
                    mainViewModel.saveUserProfile(
                        displayName = displayName,
                        username = username,
                        countryCode = "",
                        phoneNumber = "",
                        phoneVerified = false,
                        statusText = status,
                        lastSeenVisibility = myProfile?.lastSeenVisibility ?: "EVERYONE",
                        whoCanMessage = myProfile?.whoCanMessage ?: "EVERYONE",
                        readReceiptsEnabled = myProfile?.readReceiptsEnabled ?: true,
                        darkThemeEnabled = myProfile?.darkThemeEnabled ?: true,
                        discoverableByPhone = false,
                        avatarColorHex = myProfile?.avatarColorHex ?: "#6366F1",
                        photoUri = photoUri ?: myProfile?.photoUri,
                        onSuccess = { showEditProfileDialog = false }
                    )
                },
                onDismiss = { showEditProfileDialog = false }
            )
        }

        if (showUploadStatusDialog) {
            var statusUploading by remember { mutableStateOf(false) }
            var statusUploadError by remember { mutableStateOf<String?>(null) }
            UploadStatusDialog(
                initialMediaMode = uploadStatusInitialMode,
                defaultVisibility = myProfile?.statusPrivacyMode ?: "CONTACTS",
                defaultExcludedUids = myProfile?.statusExcludedUids.orEmpty(),
                defaultAllowedUids = myProfile?.statusAllowedUids.orEmpty(),
                contacts = contactsList,
                isUploading = statusUploading,
                uploadError = statusUploadError,
                onPost = { idempotencyKey, caption, mediaType, imageBase64, videoUri, videoDurationMs, bgColorHex, visibility, allowedUids, excludedUids ->
                    if (statusUploading) return@UploadStatusDialog
                    statusUploading = true
                    statusUploadError = null
                    mainViewModel.postStatus(
                        caption = caption,
                        mediaType = mediaType,
                        imageBase64 = imageBase64,
                        videoUri = videoUri,
                        videoDurationMs = videoDurationMs,
                        bgColorHex = bgColorHex,
                        visibility = visibility,
                        allowedUids = allowedUids,
                        excludedUids = excludedUids,
                        idempotencyKey = idempotencyKey,
                        onError = { err ->
                            statusUploading = false
                            statusUploadError = err
                        },
                        onSuccess = {
                            statusUploading = false
                            statusUploadError = null
                            showUploadStatusDialog = false
                            currentTab = TogetherTab.STATUS
                        }
                    )
                },
                onDismiss = {
                    if (!statusUploading) {
                        statusUploadError = null
                        showUploadStatusDialog = false
                    }
                }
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
            // 1. Primary 5-Item Shell (Chat, Call, TOGETHER, Status, Contacts) + Special Top Menu
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
                            ),
                            navigationIcon = {
                                // Top-Left Profile Access (Req 10)
                                IconButton(
                                    onClick = { profileHubOpen = true },
                                    modifier = Modifier.testTag("top_profile_button")
                                ) {
                                    PresenceAvatar(
                                        name = currentUserName,
                                        colorHex = myProfile?.avatarColorHex ?: "#6366F1",
                                        online = true,
                                        size = 32.dp
                                    )
                                }
                            },
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "TOGETHER",
                                        fontWeight = FontWeight.Bold,
                                        color = ElectricIndigo,
                                        maxLines = 1
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (quotaSummary.isOnline) AquaTeal.copy(alpha = 0.16f) else AmberGold.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = if (nearbyLanPeers.isNotEmpty()) {
                                                "LAN (${nearbyLanPeers.size})"
                                            } else if (relayConnected) {
                                                "P2P"
                                            } else if (quotaSummary.isOnline) {
                                                "Ready"
                                            } else {
                                                "Queue"
                                            },
                                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                            color = if (quotaSummary.isOnline) AquaTeal else AmberGold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            },
                            actions = {
                                // Top-Right Social & Shorts Feed Access (Sections 27-30)
                                IconButton(
                                    onClick = { socialHubOpen = true },
                                    modifier = Modifier.testTag("top_social_button")
                                ) {
                                    Icon(Icons.Default.VideoLibrary, contentDescription = "Social Posts & Shorts", tint = ElectricIndigo)
                                }
                                // Top-Right Stream & Watch Access (moved out of bottom bar for Status/Business tabs)
                                IconButton(
                                    onClick = { streamHubOpen = true },
                                    modifier = Modifier.testTag("top_stream_button")
                                ) {
                                    Icon(Icons.Default.PlayCircle, contentDescription = "Stream & Watch Together", tint = AmberGold)
                                }
                                IconButton(
                                    onClick = { qrScreenOpen = true },
                                    modifier = Modifier.testTag("top_qr_button")
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = "QR Identity & Scanner", tint = AquaTeal)
                                }
                                Box {
                                    IconButton(
                                        onClick = { topMenuExpanded = true },
                                        modifier = Modifier.testTag("top_menu_button")
                                    ) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "TOGETHER menu")
                                    }
                                    DropdownMenu(
                                        expanded = topMenuExpanded,
                                        onDismissRequest = { topMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Social & Shorts") },
                                            leadingIcon = { Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = ElectricIndigo) },
                                            onClick = {
                                                topMenuExpanded = false
                                                socialHubOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Stream & Watch Rooms") },
                                            leadingIcon = { Icon(Icons.Default.PlayCircle, contentDescription = null, tint = AmberGold) },
                                            onClick = {
                                                topMenuExpanded = false
                                                streamHubOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Contacts & People") },
                                            leadingIcon = { Icon(Icons.Default.Contacts, contentDescription = null, tint = AquaTeal) },
                                            onClick = {
                                                topMenuExpanded = false
                                                profileHubOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Together Numbers Market") },
                                            leadingIcon = { Icon(Icons.Default.Diamond, contentDescription = null, tint = AmberGold) },
                                            onClick = {
                                                topMenuExpanded = false
                                                marketplaceOpen = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Admin Console") },
                                            leadingIcon = { Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = AmberGold) },
                                            onClick = {
                                                topMenuExpanded = false
                                                adminPanelOpen = true
                                            }
                                        )
                                        HorizontalDivider()
                                        val menuItems = listOf(
                                            SettingsSection.SETTINGS to Icons.Default.Settings,
                                            SettingsSection.ACCOUNT to Icons.Default.AccountCircle,
                                            SettingsSection.PRIVACY to Icons.Default.PrivacyTip,
                                            SettingsSection.SECURITY to Icons.Default.Security,
                                            SettingsSection.MESSAGES to Icons.AutoMirrored.Filled.Message,
                                            SettingsSection.CUSTOMIZATION to Icons.Default.Palette,
                                            SettingsSection.SUPPORT to Icons.Default.SupportAgent,
                                            SettingsSection.HELP to Icons.AutoMirrored.Filled.Help
                                        )
                                        menuItems.forEach { (sec, icon) ->
                                            DropdownMenuItem(
                                                text = { Text(sec.title) },
                                                leadingIcon = { Icon(icon, contentDescription = null) },
                                                onClick = {
                                                    topMenuExpanded = false
                                                    activeSettingsSection = sec
                                                }
                                            )
                                        }
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sign_out), color = CoralRose) },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = CoralRose) },
                                            onClick = {
                                                topMenuExpanded = false
                                                onSignOut()
                                            }
                                        )
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!useRail) {
                            Column {
                                if (activeCall != null && isCallMinimized) {
                                    ActiveSessionFloatingBar(
                                        title = activeCall!!.title,
                                        subtitle = if (screenShareState.active) "Live Screen Share Active • Tap to return" else "Ongoing Call • Tap to return",
                                        screenSharingActive = screenShareState.active,
                                        onExpand = { mainViewModel.setCallMinimized(false) },
                                        onEnd = { mainViewModel.endActiveCall(activeCall!!, 0L) }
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
                            if (quotaSummary.warningMessage != null) {
                                Surface(
                                    color = AmberGold.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Warning, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = quotaSummary.warningMessage.orEmpty(),
                                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                                color = AmberGold
                                            )
                                        }
                                        TextButton(onClick = { activeSettingsSection = SettingsSection.SETTINGS }) {
                                            Text("Monitor")
                                        }
                                    }
                                }
                            }

                            if (useRail && activeCall != null && isCallMinimized) {
                                ActiveSessionFloatingBar(
                                    title = activeCall!!.title,
                                    subtitle = if (screenShareState.active) "Live Screen Share Active" else "Ongoing Call",
                                    screenSharingActive = screenShareState.active,
                                    onExpand = { mainViewModel.setCallMinimized(false) },
                                    onEnd = { mainViewModel.endActiveCall(activeCall!!, 0L) }
                                )
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                                when (currentTab) {
                                    TogetherTab.CHAT -> ChatsTabScreen(
                                        chatsState = chatsState,
                                        contacts = contactsList,
                                        directoryUsers = directoryList,
                                        currentUserId = uid,
                                        blockedUids = myProfile?.blockedUids.orEmpty(),
                                        onOpenChat = { chat -> chatViewModel.selectChat(chat) },
                                        onCreateDirectChat = { profile ->
                                            mainViewModel.addContactAndOpenChat(profile) { chatId ->
                                                val match = chatList.firstOrNull { it.id == chatId }
                                                chatViewModel.selectChat(
                                                    match ?: ChatThread(
                                                        id = chatId,
                                                        chatType = "DIRECT",
                                                        title = profile.displayName,
                                                        memberUids = listOf(uid, profile.userId)
                                                    )
                                                )
                                            }
                                        },
                                        onCreateGroupChat = { title, memberUids, summary ->
                                            mainViewModel.createGroupChat(title, memberUids, summary) { chatId ->
                                                chatViewModel.selectChat(
                                                    ChatThread(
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
                                        onNavigateToContacts = { profileHubOpen = true },
                                        onOpenAiAssistant = {
                                            aiViewModel.createOrOpenSession(
                                                title = "TOGETHER AI Chat",
                                                mode = "ASSISTANT",
                                                memberUids = listOf(uid),
                                                contextConsentGranted = false
                                            ) {
                                                sharedAiOverlayOpen = true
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
                                        onOpenCall = { callId -> mainViewModel.openCall(callId) },
                                        onNoContactsPrompt = {
                                            mainViewModel.showBanner("Add a contact or scan a QR code first to start a P2P call.")
                                            profileHubOpen = true
                                        }
                                    )

                                    TogetherTab.TOGETHER -> TogetherTabScreen(
                                        watchRoomsState = watchRoomsState,
                                        workspacesState = workspacesState,
                                        contacts = contactsList,
                                        onStartDualScreen = {
                                            val first = contactsList.firstOrNull()
                                            if (first == null) {
                                                mainViewModel.showBanner("Add a contact or scan a QR code first to launch Dual Screen.")
                                                profileHubOpen = true
                                            } else {
                                                mainViewModel.startCall(
                                                    title = "Dual Screen: ${first.displayName}",
                                                    callType = "DUAL_SCREEN",
                                                    memberUids = listOf(first.contactUid),
                                                    screenShareInitial = true
                                                )
                                            }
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

                                    TogetherTab.WORK -> BusinessHubScreen(
                                        currentUserId = uid,
                                        myTogetherNumber = myProfile?.togetherNumber.orEmpty(),
                                        myCountryIso = myProfile?.togetherCountryIso ?: "PK",
                                        businessProfile = myBusinessProfile ?: businessProfile,
                                        publicBusinesses = publicBusinesses,
                                        myProducts = myCatalogProducts,
                                        storefrontProducts = storefrontProducts,
                                        chats = chatList,
                                        socialPostCount = mySocialPosts.size,
                                        documents = workDocuments,
                                        spreadsheets = workSpreadsheets,
                                        files = workspaceFiles,
                                        workspacesState = workspacesState,
                                        contacts = contactsList,
                                        onSaveBusinessProfile = { prof -> socialBizVm.saveBusinessProfile(prof) },
                                        onSaveProduct = { prod -> socialBizVm.saveProduct(prod) },
                                        onDeleteProduct = { prod -> socialBizVm.deleteProduct(prod) },
                                        onTogglePublished = { prod, pub -> socialBizVm.setProductPublished(prod, pub) },
                                        onMoveProduct = { prod, delta -> socialBizVm.moveProduct(prod, delta) },
                                        onAskAboutProduct = { prod, note ->
                                            val biz = publicBusinesses.firstOrNull { it.ownerUid == prod.businessOwnerUid }
                                            val targetProfile = com.example.model.PublicProfile(
                                                userId = prod.businessOwnerUid,
                                                displayName = biz?.companyName?.ifBlank { prod.businessName } ?: prod.businessName.ifBlank { "Business" },
                                                username = biz?.companyName?.lowercase()?.replace(" ", "_")?.take(24) ?: "business",
                                                usernameLower = biz?.companyName?.lowercase()?.replace(" ", "_")?.take(24) ?: "business",
                                                togetherNumber = biz?.togetherNumber.orEmpty(),
                                                togetherCountryIso = biz?.togetherCountryIso ?: "PK"
                                            )
                                            socialBizVm.recordProductInquiry(prod.productId)
                                            mainViewModel.addContactAndOpenChat(targetProfile) { chatId ->
                                                val thread = chatList.firstOrNull { it.id == chatId }
                                                    ?: ChatThread(
                                                        id = chatId,
                                                        chatType = "DIRECT",
                                                        title = targetProfile.displayName,
                                                        memberUids = listOf(uid, prod.businessOwnerUid)
                                                    )
                                                chatViewModel.selectChat(thread)
                                                val payloadJson = socialBizVm.buildProductMessageJson(prod, note)
                                                chatViewModel.sendTextOrMediaMessage(
                                                    context = context,
                                                    chat = thread,
                                                    messageType = "PRODUCT",
                                                    plainBody = payloadJson,
                                                    mediaName = prod.name,
                                                    mediaMeta = prod.productId
                                                )
                                            }
                                        },
                                        onShareProductToChat = { prod, chat ->
                                            val payloadJson = socialBizVm.buildProductMessageJson(prod, "Shared from catalog")
                                            chatViewModel.selectChat(chat)
                                            chatViewModel.sendTextOrMediaMessage(
                                                context = context,
                                                chat = chat,
                                                messageType = "PRODUCT",
                                                plainBody = payloadJson,
                                                mediaName = prod.name,
                                                mediaMeta = prod.productId
                                            )
                                        },
                                        onOpenChat = { chat -> chatViewModel.selectChat(chat) },
                                        onCreateDocument = { title -> platformViewModel.createWordDocument(title) },
                                        onOpenDocument = { id -> platformViewModel.openDocument(id) },
                                        onDeleteDocument = { id -> platformViewModel.deleteWordDocument(id) },
                                        onCreateSpreadsheet = { title -> platformViewModel.createSpreadsheet(title) },
                                        onOpenSpreadsheet = { id -> platformViewModel.openSpreadsheet(id) },
                                        onDeleteSpreadsheet = { id -> platformViewModel.deleteSpreadsheet(id) },
                                        onUploadFile = { uri, folder -> platformViewModel.importWorkspaceFile(context, uri, folder) },
                                        onRenameFile = { file, newName -> platformViewModel.renameWorkspaceFile(file, newName) },
                                        onDeleteFile = { file -> platformViewModel.deleteWorkspaceFile(file) },
                                        onCreateWorkspace = { title, members -> mainViewModel.createWorkspace(title, members) {} },
                                        onOpenWorkspace = { id -> mainViewModel.openWorkspace(id) },
                                        onStartTeamMeeting = {
                                            val members = contactsList.take(4).map { it.contactUid }
                                            if (members.isEmpty()) {
                                                mainViewModel.showBanner("Add team contacts first to start a video meeting.")
                                                profileHubOpen = true
                                            } else {
                                                mainViewModel.startCall("Work Meeting", "VIDEO", members, false)
                                            }
                                        }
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
                                }
                            }
                        }
                    }
                }
            }

            // 2. Full-Screen Chat Detail Overlay (with In-Chat Peer & AI Send)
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
                    aiEnabled = appSettings.aiEnabled && appSettings.aiProvider != "NONE",
                    aiThinking = aiThinking,
                    transferProgress = webRtcState.lastTransferProgress,
                    wallpaperPreset = appSettings.wallpaperPreset,
                    myProducts = myCatalogProducts,
                    onBack = { chatViewModel.selectChat(null) },
                    onSearchChange = { chatViewModel.updateSearchQuery(it) },
                    onSendMessage = { type, body, mediaName, mediaMeta ->
                        chatViewModel.sendTextOrMediaMessage(
                            context = context,
                            chat = syncedSelectedChat,
                            messageType = type,
                            plainBody = body,
                            mediaName = mediaName,
                            mediaMeta = mediaMeta
                        )
                    },
                    onSendAiInChat = { prompt, isPrivate ->
                        chatViewModel.sendAiMessageInsideChat(syncedSelectedChat, prompt, isPrivate)
                    },
                    onRetryMessage = { msgId -> chatViewModel.retryMessage(msgId) },
                    onCancelTransfer = { msgId -> chatViewModel.cancelMediaTransfer(msgId) },
                    onOpenAiSettings = { activeSettingsSection = SettingsSection.SETTINGS },
                    onSetReply = { chatViewModel.setReplyTarget(it) },
                    onSetEdit = { chatViewModel.setEditingTarget(it) },
                    onDeleteMessage = { msgId -> chatViewModel.deleteMessage(syncedSelectedChat.id, msgId) },
                    onReactMessage = { msg, emoji -> chatViewModel.toggleReaction(syncedSelectedChat.id, msg, emoji) },
                    onForwardMessage = { target, msg -> chatViewModel.forwardMessage(target, msg) },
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
                            memberUids = syncedSelectedChat.memberUids,
                            conversationId = syncedSelectedChat.id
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

            // 3. Collaborative Workspace Overlay
            if (activeWorkspace != null) {
                val syncLabel = buildString {
                    append("${activeWorkspace.memberUids.size} collaborator(s) • ")
                    append(
                        when {
                            nearbyLanPeers.isNotEmpty() -> "LAN Direct P2P + E2EE Relay"
                            relayConnected -> "E2EE P2P Relay Connected"
                            else -> "Offline Local CRDT (Queued)"
                        }
                    )
                }
                WorkspaceScreen(
                    workspace = activeWorkspace,
                    tasks = activeWorkspaceTasks,
                    strokes = activeWorkspaceStrokes,
                    canRedo = activeWorkspaceCanRedo,
                    syncStatusText = syncLabel,
                    onBack = { mainViewModel.openWorkspace(null) },
                    onSaveNotes = { notes -> mainViewModel.saveWorkspaceNotes(activeWorkspace.id, notes) },
                    onSaveLinks = { links -> mainViewModel.saveWorkspaceLinks(activeWorkspace.id, links) },
                    onAddTask = { title, priority -> mainViewModel.addWorkspaceTask(activeWorkspace, title, priority) },
                    onToggleTask = { task -> mainViewModel.toggleWorkspaceTask(activeWorkspace.id, task) },
                    onAddStroke = { encoded, hex, width ->
                        mainViewModel.addWhiteboardStroke(activeWorkspace, encoded, hex, width)
                    },
                    onAddToolOp = { toolType, encoded, hex, width, textContent ->
                        mainViewModel.addWorkspaceOperation(activeWorkspace, toolType, encoded, hex, width, textContent)
                    },
                    onUndo = { mainViewModel.undoWorkspace(activeWorkspace.id) },
                    onRedo = { mainViewModel.redoWorkspace(activeWorkspace.id) },
                    onClearBoard = {
                        mainViewModel.clearWhiteboard(activeWorkspace.id, activeWorkspaceStrokes)
                    },
                    onSummarizeWithAi = { promptText ->
                        if (!appSettings.aiEnabled || appSettings.aiProvider == "NONE") {
                            activeSettingsSection = SettingsSection.SETTINGS
                            mainViewModel.showBanner("Enable AI in Settings first to summarize Workspace.")
                        } else {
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
                    }
                )
            }

            // 4. Watch Together Overlay (with live in-room text chat)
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
                    },
                    chatMessages = activeWatchChatMessages,
                    onSendChatMessage = { text ->
                        platformViewModel.sendWatchChat(activeWatchRoom.id, activeWatchRoom.memberUids, text)
                    }
                )
            }

            // 4a. Social Posts & Vertical Shorts Overlay (Sections 27-30)
            if (socialHubOpen) {
                SocialFeedScreen(
                    allPosts = socialPosts,
                    currentUserId = uid,
                    currentUserName = currentUserName,
                    friendUids = friendUidsSet,
                    blockedUids = blockedUidsSet,
                    activeComments = socialComments,
                    uploadState = socialUploadState,
                    hasMorePages = socialHasMore,
                    loadingMore = socialLoadingMore,
                    onBack = { socialHubOpen = false },
                    onLoadMore = { socialBizVm.loadMorePosts(friendUidsSet, blockedUidsSet) },
                    onResetUploadState = { socialBizVm.socialRepository.resetUploadState() },
                    onCreatePost = { type, caption, uris, videoUrl, audience ->
                        socialBizVm.createSocialPost(
                            authorName = currentUserName,
                            authorUsername = myProfile?.username.orEmpty(),
                            authorAvatarColorHex = myProfile?.avatarColorHex ?: "#6366F1",
                            authorTogetherNumber = myProfile?.togetherNumber.orEmpty(),
                            postType = type,
                            caption = caption,
                            selectedMediaUris = uris,
                            externalVideoUrl = videoUrl,
                            audience = audience,
                            onComplete = {}
                        )
                    },
                    onRetryUpload = { post -> socialBizVm.retryPostUpload(post) },
                    onToggleLike = { post -> socialBizVm.toggleLike(post) },
                    onOpenComments = { postId -> socialBizVm.openComments(postId) },
                    onAddComment = { post, text, parentId ->
                        socialBizVm.addComment(post, currentUserName, myProfile?.username.orEmpty(), text, parentId)
                    },
                    onSharePost = { post -> socialBizVm.recordShare(post) },
                    onDeletePost = { post -> socialBizVm.deletePost(post) },
                    onReport = { targetUid, postId, reason, details ->
                        socialBizVm.reportPostOrUser(targetUid, postId, reason, details)
                    }
                )
            }

            // 4b. Top-Right Dedicated Status Overlay (Req 10 & 17)
            if (statusHubOpen) {
                androidx.activity.compose.BackHandler { statusHubOpen = false }
                Surface(
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TopAppBar(
                            title = { Text("Status") },
                            navigationIcon = {
                                IconButton(onClick = { statusHubOpen = false }, modifier = Modifier.testTag("status_overlay_back")) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                            }
                        )
                        StatusTabScreen(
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
                    }
                }
            }

            // 4b-ii. Stream & Watch Together Overlay (accessible from top bar & overflow menu)
            if (streamHubOpen) {
                androidx.activity.compose.BackHandler { streamHubOpen = false }
                Surface(
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TopAppBar(
                            title = { Text("Stream & Watch Together") },
                            navigationIcon = {
                                IconButton(onClick = { streamHubOpen = false }, modifier = Modifier.testTag("stream_overlay_back")) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                            }
                        )
                        TogetherStreamScreen(
                            watchRoomsState = watchRoomsState,
                            contacts = contactsList,
                            onCreateWatchRoom = { title, videoTitle, videoId, mode, privacy, members ->
                                mainViewModel.createWatchRoom(title, videoTitle, videoId, mode, privacy, members) {}
                            },
                            onOpenWatchRoom = { roomId ->
                                streamHubOpen = false
                                mainViewModel.openWatchRoom(roomId)
                            },
                            onJoinByCode = { code ->
                                val match = watchRooms.firstOrNull { it.inviteCode == code }
                                if (match != null) {
                                    streamHubOpen = false
                                    mainViewModel.openWatchRoom(match.id)
                                } else {
                                    mainViewModel.showBanner("No local room matched code $code. Ask host to invite you via P2P.")
                                }
                            }
                        )
                    }
                }
            }

            // 4c. Top-Left Profile, Together Number & Contacts Hub Overlay (Req 4, 10, 18)
            if (profileHubOpen) {
                androidx.activity.compose.BackHandler { profileHubOpen = false }
                Surface(
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TopAppBar(
                            title = { Text("Profile & Contacts") },
                            navigationIcon = {
                                IconButton(onClick = { profileHubOpen = false }, modifier = Modifier.testTag("profile_overlay_back")) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back"
                                    )
                                }
                            },
                            actions = {
                                TextButton(onClick = {
                                    profileHubOpen = false
                                    marketplaceOpen = true
                                }, modifier = Modifier.testTag("profile_open_marketplace")) {
                                    Text("Numbers Market")
                                }
                            }
                        )
                        if (!myProfile?.togetherNumber.isNullOrBlank()) {
                            Surface(
                                color = ElectricIndigo.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text("Together Number", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = AquaTeal)
                                        Text(
                                            TogetherNumberEngine.formatDisplay(myProfile!!.togetherNumber),
                                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    TextButton(onClick = {
                                        profileHubOpen = false
                                        marketplaceOpen = true
                                    }) { Text("Upgrade", color = AmberGold) }
                                }
                            }
                        }
                        ContactsTabScreen(
                            myProfile = myProfile,
                            contactsState = contactsState,
                            directoryUsers = directoryList,
                            searchResults = searchResults,
                            isSearching = isSearching,
                            deviceContacts = deviceContacts,
                            lanPeersCount = nearbyLanPeers.size,
                            currentUserId = uid,
                            incomingRequests = incomingFriendRequests,
                            outgoingRequests = outgoingFriendRequests,
                            onSearchGlobal = { mainViewModel.searchGlobalUsers(it) },
                            onOpenQrDiscovery = {
                                profileHubOpen = false
                                qrScreenOpen = true
                            },
                            onOpenSettings = {
                                profileHubOpen = false
                                activeSettingsSection = SettingsSection.SETTINGS
                            },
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
                            onSendFriendRequest = { mainViewModel.sendFriendRequest(it) },
                            onAcceptFriendRequest = { mainViewModel.acceptFriendRequest(it) },
                            onRespondFriendRequest = { req, status -> mainViewModel.respondFriendRequest(req, status) },
                            onRemoveFriend = { fUid, name -> mainViewModel.removeFriend(fUid, name) },
                            onStartChat = { profile ->
                                profileHubOpen = false
                                mainViewModel.addContactAndOpenChat(profile) { chatId ->
                                    val match = chatList.firstOrNull { it.id == chatId }
                                    chatViewModel.selectChat(
                                        match ?: ChatThread(
                                            id = chatId,
                                            chatType = "DIRECT",
                                            title = profile.displayName,
                                            memberUids = listOf(uid, profile.userId)
                                        )
                                    )
                                }
                            },
                            onCallContact = { peerUid, name, isVideo ->
                                profileHubOpen = false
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
                            onSignOut = {
                                profileHubOpen = false
                                onSignOut()
                            }
                        )
                    }
                }
            }

            // 4d. Word Document Editor Overlay (Req 20, 23 & Part 3 Cloud Sync)
            if (activeDocument != null) {
                WorkDocumentEditorScreen(
                    document = activeDocument,
                    versions = activeDocVersions,
                    contacts = contactsList,
                    activeMeetingTitle = activeCall?.title,
                    onBack = { platformViewModel.openDocument(null) },
                    onSave = { title, blocks, snapshot ->
                        platformViewModel.saveWordDocument(activeDocument.id, title, blocks, snapshot)
                        val updatedDoc = activeDocument.copy(
                            title = title,
                            contentJson = com.example.core.DocumentCodec.encode(blocks),
                            updatedAtMs = System.currentTimeMillis()
                        )
                        socialBizVm.syncDocumentToCloud(updatedDoc)
                    },
                    onShareMembers = { members ->
                        platformViewModel.updateDocumentMembers(activeDocument.id, members)
                        socialBizVm.syncDocumentToCloud(activeDocument.copy(memberUidsCsv = members.joinToString(",")))
                    },
                    onReturnToMeeting = { mainViewModel.setCallMinimized(false) }
                )
            }

            // 4e. Excel Spreadsheet Editor Overlay (Req 21, 23 & Part 3 Cloud + Google Sheets API v4)
            if (activeSpreadsheet != null) {
                WorkSpreadsheetEditorScreen(
                    spreadsheet = activeSpreadsheet,
                    versions = activeSheetVersions,
                    contacts = contactsList,
                    activeMeetingTitle = activeCall?.title,
                    googleAccessToken = googleAccessToken,
                    googleSyncBusy = googleSyncBusy,
                    onBack = { platformViewModel.openSpreadsheet(null) },
                    onSave = { title, data, snapshot ->
                        platformViewModel.saveSpreadsheet(activeSpreadsheet.id, title, data, snapshot)
                        val updatedSheet = activeSpreadsheet.copy(
                            title = title,
                            sheetJson = data.toJsonString(),
                            updatedAtMs = System.currentTimeMillis()
                        )
                        socialBizVm.syncSpreadsheetToCloud(updatedSheet)
                    },
                    onShareMembers = { members ->
                        platformViewModel.updateSpreadsheetMembers(activeSpreadsheet.id, members)
                        socialBizVm.syncSpreadsheetToCloud(activeSpreadsheet.copy(memberUidsCsv = members.joinToString(",")))
                    },
                    onPullGoogleSheet = { gsId, gsRange, gsToken ->
                        socialBizVm.linkAndPullGoogleSheet(activeSpreadsheet, gsId, gsRange, gsToken)
                    },
                    onPushGoogleSheet = { curData, gsId, gsRange, gsToken ->
                        socialBizVm.pushToGoogleSheet(activeSpreadsheet, curData, gsId, gsRange, gsToken)
                    },
                    onReturnToMeeting = { mainViewModel.setCallMinimized(false) }
                )
            }

            // 4f. Together Number Marketplace Overlay (Req 5–8)
            if (marketplaceOpen) {
                TogetherNumberMarketplaceScreen(
                    myTogetherNumber = myProfile?.togetherNumber.orEmpty(),
                    myCategory = myProfile?.togetherNumberCategory ?: "FREE",
                    myCountryIso = myProfile?.togetherCountryIso ?: "PK",
                    myCountryDialCode = myProfile?.togetherCountryDialCode ?: "+92",
                    listings = marketplaceListings,
                    takenNumbers = allLocalAccounts.map { it.togetherQualifiedNumber }.filter { it.isNotBlank() }.toSet(),
                    pricingConfigs = pricingConfigs,
                    myOrders = myOrders,
                    onBack = { marketplaceOpen = false },
                    onCountryChanged = { iso -> platformViewModel.ensureCountryCatalog(iso) },
                    onRefreshCatalog = { iso -> platformViewModel.refreshNumberCatalog(iso) },
                    onCheckAvailability = { raw, iso -> platformViewModel.checkNumberAvailabilityDetailed(raw, iso) },
                    onClaimFreeNumber = { num, iso -> platformViewModel.claimFreeNormalNumber(num, iso) },
                    onPlaceOrder = { item -> platformViewModel.createNumberPurchaseOrder(item) }
                )
            }

            // 4g. Admin Console Overlay (Req 26)
            if (adminPanelOpen) {
                AdminDashboardScreen(
                    isServerVerifiedAdmin = myProfile?.isAdmin == true,
                    accounts = allLocalAccounts,
                    listings = marketplaceListings,
                    pricingConfigs = pricingConfigs,
                    orders = allOrders,
                    reports = abuseReports,
                    settings = appSettings,
                    lanPeersCount = nearbyLanPeers.size,
                    relayConnected = relayConnected,
                    onBack = { adminPanelOpen = false },
                    onAddPremiumNumber = { num, price -> platformViewModel.adminAddPremiumNumber(num, price) },
                    onRemovePremiumNumber = { num -> platformViewModel.adminRemovePremiumNumber(num) },
                    onUpdateCategoryPrice = { cat, price -> platformViewModel.adminUpdateCategoryPrice(cat, price) },
                    onUpdateReportStatus = { rpt, status -> platformViewModel.adminUpdateReportStatus(rpt, status) },
                    onTogglePlatformConfig = { ads, mkt -> platformViewModel.adminTogglePlatformConfig(ads, mkt) }
                )
            }

            // 5. Shared AI Overlay (opened directly from inside Chat, Call, or Workspace)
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

            // 6. Status Story Viewer Overlay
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

            // 7. QR Discovery & Identity Overlay (Personal + Business QR, Section 40)
            if (qrScreenOpen) {
                val activeBiz = myBusinessProfile ?: businessProfile
                val myBizQr = if (activeBiz != null && activeBiz.companyName.isNotBlank()) {
                    com.example.p2p.BusinessQrCard(
                        ownerUid = activeBiz.ownerUid.ifBlank { uid },
                        companyName = activeBiz.companyName,
                        category = activeBiz.category,
                        togetherNumber = activeBiz.togetherNumber.ifBlank { myProfile?.togetherNumber.orEmpty() },
                        countryIso = activeBiz.togetherCountryIso.ifBlank { myProfile?.togetherCountryIso ?: "PK" },
                        verifiedBadge = activeBiz.verifiedBadge
                    )
                } else null
                QrDiscoveryScreen(
                    myCard = myIdentityCard,
                    myBusinessCard = myBizQr,
                    onBack = { qrScreenOpen = false },
                    onImportPeer = { card, openChat ->
                        mainViewModel.importQrPeer(card, openChat) { thread ->
                            qrScreenOpen = false
                            if (openChat) {
                                chatViewModel.selectChat(thread)
                            }
                        }
                    },
                    onOpenBusiness = { biz, openChat ->
                        qrScreenOpen = false
                        if (openChat) {
                            val targetProfile = com.example.model.PublicProfile(
                                userId = biz.ownerUid,
                                displayName = biz.companyName,
                                username = biz.companyName.lowercase().replace(" ", "_").take(24).ifBlank { "business" },
                                usernameLower = biz.companyName.lowercase().replace(" ", "_").take(24).ifBlank { "business" },
                                togetherNumber = biz.togetherNumber,
                                togetherCountryIso = biz.countryIso
                            )
                            mainViewModel.addContactAndOpenChat(targetProfile) { chatId ->
                                val thread = chatList.firstOrNull { it.id == chatId }
                                    ?: ChatThread(
                                        id = chatId,
                                        chatType = "DIRECT",
                                        title = biz.companyName,
                                        memberUids = listOf(uid, biz.ownerUid)
                                    )
                                chatViewModel.selectChat(thread)
                            }
                        } else {
                            currentTab = TogetherTab.WORK
                        }
                    }
                )
            }

            // 8. Top Menu Settings Hub Overlay (8 Functional Sections)
            activeSettingsSection?.let { initialSec ->
                SettingsHubScreen(
                    initialSection = initialSec,
                    account = myAccount,
                    userProfile = myProfile,
                    settings = appSettings,
                    quotaSummary = quotaSummary,
                    relayConnected = relayConnected,
                    lanPeerCount = nearbyLanPeers.size,
                    usageHistory = usageHistory,
                    authRepository = authRepository,
                    recoveryCodes = recoveryCodes,
                    activeSessions = activeSessions,
                    loginActivity = loginActivity,
                    contacts = contactsList,
                    friendRequests = incomingFriendRequests + outgoingFriendRequests,
                    onBack = { activeSettingsSection = null },
                    onEditProfile = { showEditProfileDialog = true },
                    onOpenQrDiscovery = {
                        activeSettingsSection = null
                        qrScreenOpen = true
                    },
                    onSaveProfile = { updated ->
                        mainViewModel.saveUserProfile(
                            displayName = updated.displayName,
                            username = updated.username,
                            countryCode = updated.countryCode,
                            phoneNumber = updated.phoneNumber,
                            phoneVerified = true,
                            statusText = updated.statusText,
                            lastSeenVisibility = updated.lastSeenVisibility,
                            whoCanMessage = updated.whoCanMessage,
                            readReceiptsEnabled = updated.readReceiptsEnabled,
                            darkThemeEnabled = updated.darkThemeEnabled,
                            discoverableByPhone = updated.discoverableByPhone,
                            avatarColorHex = updated.avatarColorHex,
                            photoUri = updated.photoUri,
                            whoCanFriendRequest = updated.whoCanFriendRequest,
                            whoCanViewProfile = updated.whoCanViewProfile,
                            onlineStatusVisibility = updated.onlineStatusVisibility,
                            whoCanCall = updated.whoCanCall,
                            whoCanViewPosts = updated.whoCanViewPosts,
                            whoCanDiscoverAccount = updated.whoCanDiscoverAccount
                        )
                    },
                    onUpdateSettings = { transform -> mainViewModel.updateAppSettings(transform) },
                    onUnblockUser = { targetUid -> mainViewModel.toggleBlockUser(targetUid) },
                    onFlushOfflineQueue = {
                        scope.launch { engine.flushOfflineQueue() }
                    },
                    onLogout = {
                        activeSettingsSection = null
                        onSignOut()
                    },
                    onDeleteLocalAccount = {
                        mainViewModel.deleteLocalAccountAndData(context) {
                            activeSettingsSection = null
                            onAccountDeleted()
                        }
                    }
                )
            }

            // 9. Active WebRTC Call & Dual Screen Mode Overlay
            if (activeCall != null && !isCallMinimized) {
                ActiveCallScreen(
                    call = activeCall!!,
                    annotations = activeCallAnnotations,
                    currentUserId = uid,
                    hardwareManager = hardwareManager,
                    webRtcState = webRtcState,
                    eglBase = engine.webRtcManager.eglBase,
                    onStartWebRtcScreenShare = { intent -> mainViewModel.startWebRtcScreenShare(intent) },
                    onStopWebRtcScreenShare = { mainViewModel.stopWebRtcScreenShare() },
                    onSwitchCamera = { mainViewModel.switchCallCamera() },
                    onSetMicMuted = { muted -> mainViewModel.setCallMicMuted(muted) },
                    onSetVideoEnabled = { enabled -> mainViewModel.setCallVideoEnabled(enabled) },
                    onEnsureMedia = { audioGranted, videoGranted ->
                        mainViewModel.ensureCallMediaPermissions(audioGranted, videoGranted)
                    },
                    onMinimize = { mainViewModel.setCallMinimized(true) },
                    onEndCall = { duration -> mainViewModel.endActiveCall(activeCall!!, duration) },
                    onUpdateScreenShare = { mine, dual ->
                        mainViewModel.updateCallScreenShare(activeCall!!, mine, dual)
                    },
                    onUpdateLayoutAndBandwidth = { layout, bw ->
                        mainViewModel.updateCallLayoutAndBandwidth(activeCall!!.id, layout, bw)
                    },
                    onAddAnnotation = { kind, instruction, points ->
                        mainViewModel.addRemoteAnnotation(activeCall!!, kind, instruction, points)
                    },
                    onOpenWatchRoom = {
                        mainViewModel.setCallMinimized(true)
                        mainViewModel.createWatchRoom(
                            title = "Watch: ${activeCall!!.title}",
                            videoTitle = "Big Buck Bunny (Open Movie)",
                            youtubeVideoId = "aqz-KE-bpKQ",
                            watchMode = "SYNC_VIDEO",
                            privacy = "FRIENDS",
                            memberUids = activeCall!!.memberUids
                        ) {}
                    },
                    onOpenSharedAi = {
                        if (!appSettings.aiEnabled || appSettings.aiProvider == "NONE") {
                            mainViewModel.setCallMinimized(true)
                            activeSettingsSection = SettingsSection.SETTINGS
                            mainViewModel.showBanner("Enable AI in Settings first.")
                        } else {
                            mainViewModel.setCallMinimized(true)
                            aiViewModel.createOrOpenSession(
                                title = "Call AI: ${activeCall!!.title}",
                                mode = "ASSISTANT",
                                memberUids = activeCall!!.memberUids,
                                contextConsentGranted = false
                            ) {
                                sharedAiOverlayOpen = true
                            }
                        }
                    },
                    onOpenWorkDocs = {
                        mainViewModel.setCallMinimized(true)
                        currentTab = TogetherTab.WORK
                    }
                )
            }
        }
    }
}
