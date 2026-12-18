package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.UiState
import com.example.model.ContactEntry
import com.example.model.WatchRoom
import com.example.model.WorkspaceRoom
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep

private data class CuratedWatchPick(
    val title: String,
    val videoId: String,
    val category: String
)

private val CURATED_WATCH_PICKS = listOf(
    CuratedWatchPick("Big Buck Bunny (Open Movie)", "aqz-KE-bpKQ", "Animation"),
    CuratedWatchPick("Sintel (Blender Open Film)", "eRsGyueVLvQ", "Fantasy Short"),
    CuratedWatchPick("Tears of Steel (Sci-Fi)", "R6MlUcmOul8", "Sci-Fi"),
    CuratedWatchPick("Cosmos Laundromat", "Y-rmzh0PI3c", "Short Film")
)

@Composable
fun TogetherTabScreen(
    watchRoomsState: UiState<List<WatchRoom>>,
    workspacesState: UiState<List<WorkspaceRoom>>,
    contacts: List<ContactEntry>,
    onStartDualScreen: () -> Unit,
    onCreateWatchRoom: (
        title: String,
        videoTitle: String,
        youtubeVideoId: String,
        watchMode: String,
        privacy: String,
        memberUids: List<String>
    ) -> Unit,
    onOpenWatchRoom: (String) -> Unit,
    onCreateWorkspace: (title: String, memberUids: List<String>) -> Unit,
    onOpenWorkspace: (String) -> Unit
) {
    var showCreateWatchDialog by remember { mutableStateOf(false) }
    var showCreateWorkspaceDialog by remember { mutableStateOf(false) }

    if (showCreateWatchDialog) {
        CreateWatchRoomDialog(
            contacts = contacts,
            onCreate = { title, videoTitle, videoId, mode, privacy, members ->
                showCreateWatchDialog = false
                onCreateWatchRoom(title, videoTitle, videoId, mode, privacy, members)
            },
            onDismiss = { showCreateWatchDialog = false }
        )
    }

    if (showCreateWorkspaceDialog) {
        CreateWorkspaceDialog(
            contacts = contacts,
            onCreate = { title, members ->
                showCreateWorkspaceDialog = false
                onCreateWorkspace(title, members)
            },
            onDismiss = { showCreateWorkspaceDialog = false }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column {
                Text("Experience Together", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "Watch in sync, sketch on live whiteboards, and co-share mobile screens",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Cinema & Collaboration Hero Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_watch_cinema),
                    contentDescription = "Together Watch and Collaboration Theater",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.20f),
                                    ObsidianDeep.copy(alpha = 0.88f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "TOGETHER Watch & Studio",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Host synchronized watch parties, share screens, or build projects with real-time whiteboards & tasks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }

        // Quick Launchers Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TogetherQuickTile(
                    icon = Icons.Default.Movie,
                    title = "Watch Room",
                    subtitle = "Sync video or screen",
                    accent = AmberGold,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("together_new_watch_button"),
                    onClick = { showCreateWatchDialog = true }
                )
                TogetherQuickTile(
                    icon = Icons.Default.Workspaces,
                    title = "Workspace",
                    subtitle = "Board, notes, tasks",
                    accent = EmeraldLive,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("together_new_workspace_button"),
                    onClick = { showCreateWorkspaceDialog = true }
                )
                TogetherQuickTile(
                    icon = Icons.Default.Devices,
                    title = "Dual Screen",
                    subtitle = "Two screens live",
                    accent = AquaTeal,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("together_dual_screen_button"),
                    onClick = onStartDualScreen
                )
            }
        }

        // Watch Rooms Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Together Watch Rooms", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = { showCreateWatchDialog = true },
                    modifier = Modifier.testTag("watch_rooms_add_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Host")
                }
            }
        }

        when (watchRoomsState) {
            UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> item {
                Text(watchRoomsState.message, color = MaterialTheme.colorScheme.error)
            }
            is UiState.Success -> {
                if (watchRoomsState.data.isEmpty()) {
                    item {
                        GlassCard(onClick = { showCreateWatchDialog = true }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlayCircle, contentDescription = null, tint = AmberGold, modifier = Modifier.size(34.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Host a Watch Party", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Watch YouTube streams in real-time sync or share your screen with friends.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("Create", color = AmberGold, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                } else {
                    items(watchRoomsState.data, key = { "wr_${it.id}" }) { room ->
                        GlassCard(
                            accentBorder = if (room.playbackState == "PLAYING") AmberGold else null,
                            onClick = { onOpenWatchRoom(room.id) },
                            modifier = Modifier.testTag("watch_room_card_${room.id}")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (room.watchMode == "SCREEN_SHARE") Icons.Default.ScreenShare else Icons.Default.Movie,
                                    contentDescription = null,
                                    tint = AmberGold,
                                    modifier = Modifier.size(30.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = room.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (room.hostLocked) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Icon(Icons.Default.Lock, contentDescription = "Host locked", tint = AquaTeal, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                    Text(
                                        text = "${room.videoTitle} • ${room.playbackState} • Code ${room.inviteCode}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AmberGold.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "Open",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AmberGold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Workspaces Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Collaboration Workspaces", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = { showCreateWorkspaceDialog = true },
                    modifier = Modifier.testTag("workspaces_add_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        when (workspacesState) {
            UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> item {
                Text(workspacesState.message, color = MaterialTheme.colorScheme.error)
            }
            is UiState.Success -> {
                if (workspacesState.data.isEmpty()) {
                    item {
                        GlassCard(onClick = { showCreateWorkspaceDialog = true }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Draw, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(34.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Start a Project Studio", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Draw on a shared whiteboard, co-edit notes, track tasks, and summarize with AI.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("Create", color = EmeraldLive, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                } else {
                    items(workspacesState.data, key = { "ws_${it.id}" }) { ws ->
                        GlassCard(
                            accentBorder = ElectricIndigo.copy(alpha = 0.45f),
                            onClick = { onOpenWorkspace(ws.id) },
                            modifier = Modifier.testTag("workspace_card_${ws.id}")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Workspaces, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(30.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ws.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${ws.memberUids.size} collaborator(s) • Whiteboard, Notes & Tasks",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text("Open", color = EmeraldLive, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun TogetherQuickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = accent.copy(alpha = 0.13f),
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(24.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CreateWatchRoomDialog(
    contacts: List<ContactEntry>,
    onCreate: (String, String, String, String, String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("Movie Night") }
    var selectedPick by remember { mutableStateOf(CURATED_WATCH_PICKS.first()) }
    var customVideoUrl by remember { mutableStateOf("") }
    var watchMode by remember { mutableStateOf("SYNC_VIDEO") }
    var privacy by remember { mutableStateOf("FRIENDS") }
    val selectedMembers = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Watch Room") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Room Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("watch_room_title_input")
                )

                Text("Watch Mode", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = watchMode == "SYNC_VIDEO",
                        onClick = { watchMode = "SYNC_VIDEO" },
                        label = { Text("Sync Video") }
                    )
                    FilterChip(
                        selected = watchMode == "SCREEN_SHARE",
                        onClick = { watchMode = "SCREEN_SHARE" },
                        label = { Text("Screen Share") }
                    )
                }

                if (watchMode == "SYNC_VIDEO") {
                    Text("Featured Open Cinema & Streams", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CURATED_WATCH_PICKS) { pick ->
                            FilterChip(
                                selected = selectedPick == pick && customVideoUrl.isBlank(),
                                onClick = {
                                    selectedPick = pick
                                    customVideoUrl = ""
                                },
                                label = { Text(pick.title.substringBefore(" (")) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = customVideoUrl,
                        onValueChange = { customVideoUrl = it.take(120) },
                        label = { Text("Or paste YouTube URL / Video ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("Room Privacy", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = privacy == "FRIENDS",
                        onClick = { privacy = "FRIENDS" },
                        label = { Text("Friends") }
                    )
                    FilterChip(
                        selected = privacy == "INVITE_ONLY",
                        onClick = { privacy = "INVITE_ONLY" },
                        label = { Text("Invite Only") }
                    )
                }

                if (contacts.isNotEmpty()) {
                    Text("Invite Contacts", style = MaterialTheme.typography.labelLarge)
                    contacts.take(8).forEach { contact ->
                        val checked = contact.contactUid in selectedMembers
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedMembers.remove(contact.contactUid)
                                    else selectedMembers.add(contact.contactUid)
                                }
                            )
                            Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val extractedId = extractYouTubeVideoId(customVideoUrl) ?: selectedPick.videoId
                    val vTitle = if (customVideoUrl.isNotBlank()) "YouTube Stream ($extractedId)" else selectedPick.title
                    onCreate(
                        title.ifBlank { "Together Cinema" },
                        vTitle,
                        extractedId,
                        watchMode,
                        privacy,
                        selectedMembers.toList()
                    )
                },
                modifier = Modifier.testTag("confirm_create_watch_room_button")
            ) {
                Text("Launch Room")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CreateWorkspaceDialog(
    contacts: List<ContactEntry>,
    onCreate: (String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("Product & Design Sprint") }
    val selectedMembers = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Collaborative Workspace") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Workspace Title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("workspace_title_input")
                )
                if (contacts.isNotEmpty()) {
                    Text("Collaborators", style = MaterialTheme.typography.labelLarge)
                    contacts.take(8).forEach { contact ->
                        val checked = contact.contactUid in selectedMembers
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedMembers.remove(contact.contactUid)
                                    else selectedMembers.add(contact.contactUid)
                                }
                            )
                            Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(title.ifBlank { "Project Studio" }, selectedMembers.toList())
                },
                modifier = Modifier.testTag("confirm_create_workspace_button")
            ) {
                Text("Open Studio")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

internal fun extractYouTubeVideoId(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val patterns = listOf(
        Regex("[?&]v=([A-Za-z0-9_-]{11})"),
        Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
        Regex("youtube\\.com/embed/([A-Za-z0-9_-]{11})"),
        Regex("youtube\\.com/shorts/([A-Za-z0-9_-]{11})"),
        Regex("^([A-Za-z0-9_-]{11})$")
    )
    for (pattern in patterns) {
        val match = pattern.find(trimmed)
        if (match != null) return match.groupValues[1]
    }
    return null
}
