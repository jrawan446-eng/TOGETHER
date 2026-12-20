package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.LocationManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.core.UiState
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.example.model.ContactEntry
import com.example.screenshare.AudioCallHardwareManager
import com.example.ui.components.ChatDoodleBackground
import com.example.ui.components.PresenceAvatar
import com.example.ui.components.SafetyFingerprintDialog
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.VioletPulse
import com.example.viewmodel.DecryptedChatMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ChatDetailScreen(
    chat: ChatThread,
    allChats: List<ChatThread>,
    contacts: List<ContactEntry>,
    messagesState: UiState<List<DecryptedChatMessage>>,
    replyTarget: DecryptedChatMessage?,
    editingTarget: DecryptedChatMessage?,
    searchQuery: String,
    currentUserId: String,
    currentUserName: String,
    hardwareManager: AudioCallHardwareManager,
    aiEnabled: Boolean,
    aiThinking: Boolean,
    transferProgress: Map<String, Float>,
    onBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSendMessage: (String, String, String, String) -> Unit,
    onSendAiInChat: (String, Boolean) -> Unit,
    onRetryMessage: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onOpenAiSettings: () -> Unit,
    onSetReply: (DecryptedChatMessage?) -> Unit,
    onSetEdit: (DecryptedChatMessage?) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onReactMessage: (ChatMessage, String) -> Unit,
    onForwardMessage: (ChatThread, DecryptedChatMessage) -> Unit,
    onUpdatePrivacy: (Long, Boolean) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    onStartVoiceCall: () -> Unit,
    onStartVideoCall: () -> Unit,
    onStartScreenShare: () -> Unit,
    onStartDualScreen: () -> Unit,
    onLaunchWatchRoom: () -> Unit,
    onLaunchWorkspace: () -> Unit,
    onLaunchSharedAi: (String) -> Unit,
    wallpaperPreset: String = "OBSIDIAN",
    myProducts: List<com.example.data.local.BusinessProductEntity> = emptyList(),
    onOpenProductId: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var draftText by remember { mutableStateOf("") }
    var aiPrivateMode by remember { mutableStateOf(false) }
    var showAiScopeChips by remember { mutableStateOf(false) }
    var showAiDisabledDialog by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showAttachBar by remember { mutableStateOf(false) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var showDisappearingDialog by remember { mutableStateOf(false) }
    var showContactShareDialog by remember { mutableStateOf(false) }
    var showProductShareDialog by remember { mutableStateOf(false) }
    var forwardCandidate by remember { mutableStateOf<DecryptedChatMessage?>(null) }
    val voiceRecState by hardwareManager.voiceRecordingState.collectAsStateWithLifecycle()
    val voicePlayState by hardwareManager.voicePlaybackState.collectAsStateWithLifecycle()

    LaunchedEffect(editingTarget) {
        if (editingTarget != null) {
            draftText = editingTarget.displayBody
        }
    }

    var wasTyping by remember(chat.id) { mutableStateOf(false) }

    LaunchedEffect(draftText) {
        val isTypingNow = draftText.isNotBlank()
        if (isTypingNow) {
            if (!wasTyping) {
                wasTyping = true
                onTypingChange(true)
            }
            kotlinx.coroutines.delay(2_500L)
            if (wasTyping) {
                wasTyping = false
                onTypingChange(false)
            }
        } else if (wasTyping) {
            wasTyping = false
            onTypingChange(false)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val name = resolveDisplayName(context, uri) ?: "photo_${System.currentTimeMillis()}.jpg"
            onSendMessage("IMAGE", "Shared photo: $name", name, uri.toString())
            showAttachBar = false
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val name = resolveDisplayName(context, uri) ?: "video_${System.currentTimeMillis()}.mp4"
            onSendMessage("VIDEO", "Shared video: $name", name, uri.toString())
            showAttachBar = false
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = resolveDisplayName(context, uri) ?: "document_${System.currentTimeMillis()}.pdf"
            onSendMessage("FILE", "Shared file: $name", name, uri.toString())
            showAttachBar = false
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            hardwareManager.startVoiceNoteRecording()
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val locText = readCoarseLocationSummary(context)
            onSendMessage("LOCATION", locText, "Current Area", locText)
            showAttachBar = false
        }
    }

    if (showAiDisabledDialog) {
        AlertDialog(
            onDismissRequest = { showAiDisabledDialog = false },
            icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = VioletPulse) },
            title = { Text("AI Disabled (Zero-Cost Protection)") },
            text = {
                Text(
                    "To prevent unexpected cloud/API charges, AI is disabled by default. Enable Firebase AI Logic or enter your own Gemini API key in Settings to use AI Chat inside this conversation."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showAiDisabledDialog = false
                    onOpenAiSettings()
                }) {
                    Text("Open AI Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiDisabledDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSafetyDialog) {
        SafetyFingerprintDialog(
            chatTitle = chat.title,
            fingerprint = chat.e2eeFingerprint,
            e2eeEnabled = chat.e2eeEnabled,
            onToggleE2ee = {
                onUpdatePrivacy(chat.disappearingHours, !chat.e2eeEnabled)
                showSafetyDialog = false
            },
            onDismiss = { showSafetyDialog = false }
        )
    }

    if (showDisappearingDialog) {
        AlertDialog(
            onDismissRequest = { showDisappearingDialog = false },
            title = { Text("Disappearing Messages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "Off", 24L to "24 Hours", 168L to "7 Days").forEach { (hours, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdatePrivacy(hours, chat.e2eeEnabled)
                                    showDisappearingDialog = false
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label)
                            if (chat.disappearingHours == hours) {
                                Text("Active", color = AquaTeal)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDisappearingDialog = false }) { Text("Close") }
            }
        )
    }

    if (showContactShareDialog) {
        AlertDialog(
            onDismissRequest = { showContactShareDialog = false },
            title = { Text("Share Contact") },
            text = {
                LazyColumn(modifier = Modifier.height(220.dp)) {
                    if (contacts.isEmpty()) {
                        item { Text("No saved contacts yet.") }
                    } else {
                        items(contacts, key = { it.contactUid }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSendMessage(
                                            "CONTACT",
                                            "${contact.displayName} (@${contact.username})",
                                            contact.displayName,
                                            contact.phoneLabel
                                        )
                                        showContactShareDialog = false
                                        showAttachBar = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PresenceAvatar(contact.displayName, contact.avatarColorHex, false, 36.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(contact.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text("@${contact.username}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showContactShareDialog = false }) { Text("Close") }
            }
        )
    }

    if (forwardCandidate != null) {
        val candidate = forwardCandidate!!
        AlertDialog(
            onDismissRequest = { forwardCandidate = null },
            title = { Text("Forward Message To") },
            text = {
                LazyColumn(modifier = Modifier.height(220.dp)) {
                    items(allChats.filter { it.id != chat.id }, key = { it.id }) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onForwardMessage(target, candidate)
                                    forwardCandidate = null
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PresenceAvatar(target.title, "#6366F1", true, 36.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(target.title, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardCandidate = null }) { Text("Cancel") }
            }
        )
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeOpen = imeBottomPx > 0
    var lastSeenMessageCount by remember(chat.id) { mutableIntStateOf(0) }
    var unreadBelowCount by remember(chat.id) { mutableIntStateOf(0) }

    val currentMessages = (messagesState as? UiState.Success)?.data.orEmpty()
    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }

    LaunchedEffect(currentMessages.size) {
        val count = currentMessages.size
        if (count == 0) {
            lastSeenMessageCount = 0
            unreadBelowCount = 0
            return@LaunchedEffect
        }
        val lastMsg = currentMessages.last()
        val isMineLast = lastMsg.raw.senderId == currentUserId
        if (lastSeenMessageCount == 0) {
            listState.scrollToItem(count - 1)
            unreadBelowCount = 0
        } else if (count > lastSeenMessageCount) {
            if (isMineLast || isNearBottom) {
                listState.animateScrollToItem(count - 1)
                unreadBelowCount = 0
            } else {
                unreadBelowCount += (count - lastSeenMessageCount)
            }
        }
        lastSeenMessageCount = count
    }

    LaunchedEffect(isNearBottom) {
        if (isNearBottom) unreadBelowCount = 0
    }

    // Keep the newest message visible directly above the input bar when the keyboard opens
    // (only when the user was already near the bottom — never yank users reading older history).
    LaunchedEffect(isImeOpen) {
        if (isImeOpen && isNearBottom && currentMessages.isNotEmpty()) {
            listState.animateScrollToItem(currentMessages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chats")
                    }
                    PresenceAvatar(
                        name = chat.title,
                        colorHex = if (chat.chatType == "GROUP") "#14B8A6" else "#6366F1",
                        online = true,
                        size = 40.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showSafetyDialog = true }
                    ) {
                        Text(
                            text = chat.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = AquaTeal,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            val typing = chat.typingUids.any { it != currentUserId }
                            Text(
                                text = when {
                                    typing -> "Typing..."
                                    chat.disappearingHours > 0 -> "On-Device E2EE • ${chat.disappearingHours}h"
                                    else -> "On-Device E2EE Verified"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (typing) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onStartVoiceCall, modifier = Modifier.testTag("chat_voice_call_button")) {
                        Icon(Icons.Default.Call, contentDescription = "Voice call", tint = AquaTeal)
                    }
                    IconButton(onClick = onStartVideoCall, modifier = Modifier.testTag("chat_video_call_button")) {
                        Icon(Icons.Default.Videocam, contentDescription = "Video call", tint = ElectricIndigo)
                    }
                    IconButton(onClick = { showSearchBar = !showSearchBar }) {
                        Icon(Icons.Default.Search, contentDescription = "Search messages")
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        QuickActionPill(Icons.Default.ScreenShare, "Share Screen", AquaTeal, onStartScreenShare, "chat_screen_share_button")
                    }
                    item {
                        QuickActionPill(Icons.Default.Devices, "Dual Screen", ElectricIndigo, onStartDualScreen, "chat_dual_screen_button")
                    }
                    item {
                        QuickActionPill(Icons.Default.Movie, "Watch Together", AmberGold, onLaunchWatchRoom, "chat_watch_button")
                    }
                    item {
                        QuickActionPill(Icons.Default.AutoAwesome, "Shared AI", VioletPulse, {
                            if (!aiEnabled) {
                                showAiDisabledDialog = true
                            } else {
                                val excerpt = (messagesState as? UiState.Success)?.data
                                    ?.takeLast(6)
                                    ?.joinToString("\n") { "${it.raw.senderName}: ${it.displayBody}" }
                                    .orEmpty()
                                onLaunchSharedAi(excerpt)
                            }
                        }, "chat_shared_ai_button")
                    }
                    item {
                        QuickActionPill(Icons.Default.Workspaces, "Workspace", EmeraldLive, onLaunchWorkspace, "chat_workspace_button")
                    }
                    item {
                        QuickActionPill(Icons.Default.Timer, "Timer", MaterialTheme.colorScheme.onSurfaceVariant, { showDisappearingDialog = true }, "chat_timer_button")
                    }
                }

                AnimatedVisibility(visible = showSearchBar) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Search in conversation...") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = {
                                onSearchChange("")
                                showSearchBar = false
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Close search")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            ChatDoodleBackground(wallpaperPreset = wallpaperPreset)
            when (messagesState) {
                UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(messagesState.message, color = MaterialTheme.colorScheme.error)
                    }
                }
                is UiState.Success -> {
                    val itemsToShow = remember(messagesState.data, searchQuery) {
                        if (searchQuery.isBlank()) messagesState.data
                        else messagesState.data.filter {
                            it.displayBody.contains(searchQuery, ignoreCase = true) ||
                                it.raw.mediaName.contains(searchQuery, ignoreCase = true)
                        }
                    }

                    if (itemsToShow.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = "Send an encrypted message or start a Watch Party above.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("chat_messages_list")
                        ) {
                            items(itemsToShow, key = { it.raw.id }) { msg ->
                                MessageBubbleItem(
                                    message = msg,
                                    isMine = msg.raw.senderId == currentUserId,
                                    voicePlaybackState = voicePlayState,
                                    transferProgress = transferProgress[msg.raw.id],
                                    onToggleVoicePlayPause = { path ->
                                        if (voicePlayState.playingMessageId == msg.raw.id) {
                                            if (voicePlayState.isPlaying) {
                                                hardwareManager.pauseAudioPlayback()
                                            } else if (voicePlayState.isPaused) {
                                                hardwareManager.resumeAudioPlayback()
                                            } else {
                                                hardwareManager.playAudioFile(path, msg.raw.id)
                                            }
                                        } else {
                                            hardwareManager.playAudioFile(path, msg.raw.id)
                                        }
                                    },
                                    onSeekVoice = { posMs -> hardwareManager.seekAudioPlayback(posMs) },
                                    onOpenMediaFile = { path -> openLocalMediaFile(context, path) },
                                    onCancelTransfer = { onCancelTransfer(msg.raw.id) },
                                    onRetry = { onRetryMessage(msg.raw.id) },
                                    onCopy = { clipboard.setText(AnnotatedString(msg.displayBody)) },
                                    onReply = { onSetReply(msg) },
                                    onEdit = { onSetEdit(msg) },
                                    onDelete = { onDeleteMessage(msg.raw.id) },
                                    onReact = { emoji -> onReactMessage(msg.raw, emoji) },
                                    onForward = { forwardCandidate = msg }
                                )
                            }
                        }

                        // Floating "Jump to Latest / X new messages" indicator when scrolled up
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isNearBottom && itemsToShow.isNotEmpty(),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 12.dp)
                        ) {
                            Surface(
                                onClick = {
                                    unreadBelowCount = 0
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(itemsToShow.lastIndex)
                                    }
                                },
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shadowElevation = 4.dp,
                                modifier = Modifier.testTag("chat_scroll_to_bottom_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (unreadBelowCount > 0) {
                                        Surface(shape = CircleShape, color = AquaTeal) {
                                            Text(
                                                text = "$unreadBelowCount",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.Black,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Jump to latest message",
                                        tint = AquaTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = aiThinking) {
            Surface(color = VioletPulse.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = VioletPulse)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("TOGETHER AI is generating reply...", style = MaterialTheme.typography.labelMedium, color = VioletPulse)
                }
            }
        }

        AnimatedVisibility(visible = replyTarget != null || editingTarget != null) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (editingTarget != null) Icons.Default.Edit else Icons.Default.Reply,
                        contentDescription = null,
                        tint = AquaTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (editingTarget != null) {
                            "Editing: ${editingTarget.displayBody}"
                        } else {
                            "Replying to ${replyTarget?.raw?.senderName}: ${replyTarget?.displayBody}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        onSetReply(null)
                        onSetEdit(null)
                        draftText = ""
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel reply or edit")
                    }
                }
            }
        }

        AnimatedVisibility(visible = showAttachBar) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachOption(Icons.Default.Image, "Photo") {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    AttachOption(Icons.Default.Movie, "Video") {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                    AttachOption(Icons.Default.AttachFile, "Document") {
                        docPicker.launch(arrayOf("*/*"))
                    }
                    AttachOption(Icons.Default.LocationOn, "Location") {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            val loc = readCoarseLocationSummary(context)
                            onSendMessage("LOCATION", loc, "Current Area", loc)
                            showAttachBar = false
                        } else {
                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    }
                    AttachOption(Icons.Default.Person, "Contact") {
                        showContactShareDialog = true
                    }
                    if (myProducts.isNotEmpty()) {
                        AttachOption(Icons.Default.Devices, "Product") {
                            showProductShareDialog = true
                        }
                    }
                }
            }
        }

        if (showProductShareDialog) {
            AlertDialog(
                onDismissRequest = { showProductShareDialog = false },
                title = { Text("Share Catalog Product") },
                text = {
                    LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(myProducts, key = { it.productId }) { p ->
                            Surface(
                                onClick = {
                                    val payloadJson = com.example.data.ProductChatPayload.fromProduct(p, "Shared from catalog").toJson()
                                    onSendMessage("PRODUCT", payloadJson, p.name, p.productId)
                                    showProductShareDialog = false
                                    showAttachBar = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(p.name, fontWeight = FontWeight.Bold)
                                    Text(
                                        com.example.data.CatalogJsonCodec.formatPrice(p.price, p.currency) + " • " + p.stockStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldLive
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showProductShareDialog = false }) { Text("Close") }
                }
            )
        }

        // Dual Send Composer + Live Voice Recorder Bar
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (aiEnabled && draftText.isNotBlank() && showAiScopeChips) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !aiPrivateMode,
                            onClick = { aiPrivateMode = false },
                            label = { Text("AI: Shared in Chat") }
                        )
                        FilterChip(
                            selected = aiPrivateMode,
                            onClick = { aiPrivateMode = true },
                            label = { Text("AI: Private Only Me") }
                        )
                    }
                }

                if (voiceRecState.isRecording) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { hardwareManager.cancelVoiceNoteRecording() },
                            modifier = Modifier.testTag("chat_voice_cancel_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Cancel voice note", tint = CoralRose)
                        }

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (voiceRecState.isPaused) AmberGold else CoralRose)
                                )
                                val mins = voiceRecState.elapsedSeconds / 60
                                val secs = voiceRecState.elapsedSeconds % 60
                                Text(
                                    text = "%02d:%02d".format(mins, secs),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (voiceRecState.isPaused) AmberGold else MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(24.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    val bars = if (voiceRecState.amplitudes.isEmpty()) List(14) { 0.25f } else voiceRecState.amplitudes.takeLast(18)
                                    bars.forEach { amp ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height((6 + (amp * 18f)).dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(AquaTeal)
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                if (voiceRecState.isPaused) {
                                    hardwareManager.resumeVoiceNoteRecording()
                                } else {
                                    hardwareManager.pauseVoiceNoteRecording()
                                }
                            },
                            modifier = Modifier.testTag("chat_voice_pause_button")
                        ) {
                            Icon(
                                imageVector = if (voiceRecState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (voiceRecState.isPaused) "Resume recording" else "Pause recording",
                                tint = AmberGold
                            )
                        }

                        IconButton(
                            onClick = {
                                val (file, secs) = hardwareManager.stopVoiceNoteRecording()
                                if (file != null) {
                                    onSendMessage(
                                        "VOICE",
                                        "Voice note (${secs}s)",
                                        file.name,
                                        "${file.absolutePath}|${secs}s"
                                    )
                                }
                            },
                            modifier = Modifier.testTag("chat_voice_send_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(AquaTeal),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send voice message",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showAttachBar = !showAttachBar },
                            modifier = Modifier.testTag("chat_attach_button")
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Attachments")
                        }

                        OutlinedTextField(
                            value = draftText,
                            onValueChange = { draftText = it },
                            placeholder = { Text(if (aiEnabled) "Message or ask AI..." else "Message...") },
                            maxLines = 4,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input")
                        )

                        Spacer(modifier = Modifier.width(4.dp))

                        if (draftText.isNotBlank()) {
                            if (aiEnabled) {
                                IconButton(
                                    onClick = {
                                        if (!showAiScopeChips) {
                                            showAiScopeChips = true
                                        }
                                        onSendAiInChat(draftText, aiPrivateMode)
                                        draftText = ""
                                    },
                                    modifier = Modifier.testTag("chat_send_ai_button")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(VioletPulse),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = if (aiPrivateMode) "Ask AI (Private)" else "Ask AI (Shared)",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = {
                                    onSendMessage("TEXT", draftText, "", "")
                                    draftText = ""
                                },
                                modifier = Modifier.testTag("chat_send_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(ElectricIndigo),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send to peer or group",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    val micGranted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (micGranted) {
                                        hardwareManager.startVoiceNoteRecording()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.testTag("chat_voice_record_button")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(AquaTeal),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Record voice message",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
        }
    }
}

@Composable
private fun AttachOption(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = ElectricIndigo.copy(alpha = 0.18f),
            modifier = Modifier.size(46.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = ElectricIndigo)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MessageBubbleItem(
    message: DecryptedChatMessage,
    isMine: Boolean,
    voicePlaybackState: com.example.screenshare.VoicePlaybackUiState,
    transferProgress: Float?,
    onToggleVoicePlayPause: (String) -> Unit,
    onSeekVoice: (Int) -> Unit,
    onOpenMediaFile: (String) -> Unit,
    onCancelTransfer: () -> Unit,
    onRetry: () -> Unit,
    onCopy: () -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReact: (String) -> Unit,
    onForward: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val timeText = remember(message.raw.createdAt) {
        message.raw.createdAt?.toDate()?.let {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(it)
        } ?: ""
    }

    val bubbleColor = when {
        message.isAiGenerated -> Color(0xFF281A45)
        isMine -> ElectricIndigo
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine && !message.isAiGenerated) Alignment.End else Alignment.Start
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (isMine && !message.isAiGenerated) 18.dp else 4.dp,
                    bottomEnd = if (isMine && !message.isAiGenerated) 4.dp else 18.dp
                ),
                color = bubbleColor,
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clickable { showMenu = true }
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (message.isAiGenerated) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = VioletPulse, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (message.aiVisibility == "PRIVATE") "TOGETHER AI • Private Only You" else "TOGETHER AI • Shared",
                                style = MaterialTheme.typography.labelMedium,
                                color = VioletPulse,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (!isMine) {
                        Text(
                            text = message.raw.senderName,
                            style = MaterialTheme.typography.labelMedium,
                            color = AquaTeal,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (message.raw.replyPreview.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.18f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = message.raw.replyPreview,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(6.dp)
                            )
                        }
                    }

                    if (message.raw.messageType == "VOICE" && !message.raw.deleted) {
                        val filePath = message.localMediaPath.ifBlank { message.raw.mediaMeta.substringBefore("|") }
                        val fallbackDuration = message.raw.mediaMeta.substringAfter("|", "Voice")
                        val isThisTrack = voicePlaybackState.playingMessageId == message.raw.id
                        val isCurrentlyPlaying = isThisTrack && voicePlaybackState.isPlaying
                        val posMs = if (isThisTrack) voicePlaybackState.positionMs else 0
                        val durMs = if (isThisTrack && voicePlaybackState.durationMs > 0) voicePlaybackState.durationMs else 1
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            IconButton(
                                onClick = { if (filePath.isNotBlank()) onToggleVoicePlayPause(filePath) },
                                enabled = filePath.isNotBlank()
                            ) {
                                Icon(
                                    imageVector = if (isCurrentlyPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isCurrentlyPlaying) "Pause voice note" else "Play voice note",
                                    tint = if (isMine) Color.White else AquaTeal
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                if (filePath.isBlank()) {
                                    Text(
                                        text = "Voice message downloading...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    Slider(
                                        value = if (isThisTrack) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f,
                                        onValueChange = { fraction ->
                                            if (isThisTrack) onSeekVoice((fraction * durMs).toInt())
                                        },
                                        colors = SliderDefaults.colors(
                                            thumbColor = if (isMine) Color.White else AquaTeal,
                                            activeTrackColor = if (isMine) Color.White else AquaTeal
                                        ),
                                        modifier = Modifier.height(26.dp)
                                    )
                                    val timeLabel = if (isThisTrack) {
                                        "%d:%02d / %d:%02d".format(
                                            (posMs / 1000) / 60, (posMs / 1000) % 60,
                                            (durMs / 1000) / 60, (durMs / 1000) % 60
                                        )
                                    } else {
                                        "Voice note • $fallbackDuration"
                                    }
                                    Text(
                                        text = timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMine) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else if (message.raw.messageType == "IMAGE" && !message.raw.deleted) {
                        val bitmap = remember(message.localMediaPath) {
                            if (message.localMediaPath.isNotBlank() && File(message.localMediaPath).exists()) {
                                BitmapFactory.decodeFile(message.localMediaPath)
                            } else null
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = message.raw.mediaName.ifBlank { "Shared image" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenMediaFile(message.localMediaPath) }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text(
                            text = message.displayBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                    } else if ((message.raw.messageType == "FILE" || message.raw.messageType == "VIDEO") && !message.raw.deleted) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.2f))
                                .clickable(enabled = message.localMediaPath.isNotBlank()) {
                                    onOpenMediaFile(message.localMediaPath)
                                }
                                .padding(8.dp)
                        ) {
                            Icon(
                                imageVector = if (message.raw.messageType == "VIDEO") Icons.Default.Movie else Icons.Default.Description,
                                contentDescription = null,
                                tint = AquaTeal
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.raw.mediaName.ifBlank { message.displayBody },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (message.localMediaPath.isNotBlank()) "Saved on device • Tap to open" else "Transferring over P2P...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AquaTeal
                                )
                            }
                        }
                    } else if (message.raw.messageType == "PRODUCT" && !message.raw.deleted) {
                        val payload = remember(message.displayBody) {
                            com.example.data.ProductChatPayload.fromJson(message.displayBody)
                        }
                        if (payload != null) {
                            val bmp = remember(payload.thumbnailBase64) {
                                decodeBase64Bitmap(payload.thumbnailBase64)
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Black.copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = payload.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(120.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                    }
                                    Text(
                                        text = payload.businessName.ifBlank { "Business Catalog" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AquaTeal,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = payload.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = com.example.data.CatalogJsonCodec.formatPrice(payload.price, payload.currency),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = EmeraldLive,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = payload.stockStatus.replace("_", " "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (payload.stockStatus == "OUT_OF_STOCK") CoralRose else AmberGold
                                        )
                                    }
                                    if (payload.note.isNotBlank()) {
                                        Text(
                                            text = payload.note,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.9f)
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = message.raw.mediaName.ifBlank { message.displayBody },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = message.displayBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (message.raw.deleted) {
                                Color.White.copy(alpha = 0.65f)
                            } else if (isMine || message.isAiGenerated) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }

                    if (transferProgress != null && transferProgress < 0.99f) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(
                                progress = { transferProgress },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(onClick = onCancelTransfer) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel transfer", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (message.raw.reactionSummary.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.22f)
                            ) {
                                Text(
                                    text = message.raw.reactionSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (message.raw.edited) {
                            Text(
                                text = "edited",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isMine) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val statusColor = when (message.raw.deliveryStatus) {
                            "READ" -> AquaTeal
                            "FAILED" -> CoralRose
                            else -> if (isMine || message.isAiGenerated) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isMine || message.isAiGenerated) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isMine) {
                            val tickIcon = when (message.raw.deliveryStatus) {
                                "READ" -> Icons.Default.DoneAll
                                "DELIVERED" -> Icons.Default.DoneAll
                                "SENT" -> Icons.Default.Done
                                "FAILED" -> Icons.Default.ErrorOutline
                                else -> Icons.Default.Schedule
                            }
                            Icon(
                                imageVector = tickIcon,
                                contentDescription = "Delivery status: ${message.raw.deliveryStatus}",
                                tint = statusColor,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (isMine && (message.raw.deliveryStatus == "FAILED" || message.raw.deliveryStatus == "PENDING")) {
                            IconButton(
                                onClick = onRetry,
                                modifier = Modifier.testTag("retry_message_${message.raw.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Retry sending message",
                                    tint = CoralRose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    listOf("❤️", "👍", "😂", "🔥", "🎉").forEach { emoji ->
                        TextButton(onClick = {
                            onReact(emoji)
                            showMenu = false
                        }) {
                            Text(emoji)
                        }
                    }
                }
                DropdownMenuItem(
                    text = { Text("Copy") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    onClick = { onCopy(); showMenu = false }
                )
                DropdownMenuItem(
                    text = { Text("Reply") },
                    leadingIcon = { Icon(Icons.Default.Reply, contentDescription = null) },
                    onClick = { onReply(); showMenu = false }
                )
                DropdownMenuItem(
                    text = { Text("Forward") },
                    leadingIcon = { Icon(Icons.Default.Forward, contentDescription = null) },
                    onClick = { onForward(); showMenu = false }
                )
                if (isMine && (message.raw.deliveryStatus == "FAILED" || message.raw.deliveryStatus == "PENDING")) {
                    DropdownMenuItem(
                        text = { Text("Retry Send") },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                        onClick = { onRetry(); showMenu = false }
                    )
                }
                if (isMine && !message.raw.deleted) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = { onEdit(); showMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = { onDelete(); showMenu = false }
                    )
                }
            }
        }
    }
}

private fun openLocalMediaFile(context: Context, path: String) {
    try {
        val file = File(path)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "jpg", "jpeg", "png", "webp" -> "image/*"
            "mp4", "mkv", "mov" -> "video/*"
            "m4a", "mp3", "aac" -> "audio/*"
            "pdf" -> "application/pdf"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open attachment"))
    } catch (_: Exception) {
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }
}

@SuppressLint("MissingPermission")
private fun readCoarseLocationSummary(context: Context): String {
    return try {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        if (loc != null) {
            "Location: ${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)}"
        } else {
            "Location shared (GPS signal acquiring)"
        }
    } catch (_: Exception) {
        "Location shared"
    }
}
