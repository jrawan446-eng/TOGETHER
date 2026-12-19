package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.model.CallLog
import com.example.model.CallSession
import com.example.model.ContactEntry
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CallsTabScreen(
    callLogsState: UiState<List<CallLog>>,
    callSessionsState: UiState<List<CallSession>>,
    contacts: List<ContactEntry>,
    onStartCall: (title: String, callType: String, memberUids: List<String>, screenShareInitial: Boolean) -> Unit,
    onOpenCall: (String) -> Unit,
    onNoContactsPrompt: () -> Unit = {}
) {
    var filter by remember { mutableStateOf("ALL") }
    var pendingCallMode by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun launchWithPeerChoice(callType: String, screenShareInitial: Boolean) {
        when {
            contacts.isEmpty() -> onNoContactsPrompt()
            callType == "GROUP_VIDEO" -> {
                onStartCall("Group Video Lounge", "GROUP_VIDEO", contacts.take(5).map { it.contactUid }, false)
            }
            contacts.size == 1 -> {
                val peer = contacts.first()
                val title = if (callType == "DUAL_SCREEN") "Dual Screen: ${peer.displayName}" else peer.displayName
                onStartCall(title, callType, listOf(peer.contactUid), screenShareInitial)
            }
            else -> {
                pendingCallMode = callType to screenShareInitial
            }
        }
    }

    pendingCallMode?.let { (callType, shareInitial) ->
        AlertDialog(
            onDismissRequest = { pendingCallMode = null },
            title = {
                Text(
                    when (callType) {
                        "VOICE" -> "Start Voice Call"
                        "DUAL_SCREEN" -> "Launch Dual Screen"
                        else -> "Start Video Call"
                    }
                )
            },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(contacts, key = { it.contactUid }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pendingCallMode = null
                                    val title = if (callType == "DUAL_SCREEN") {
                                        "Dual Screen: ${contact.displayName}"
                                    } else {
                                        contact.displayName
                                    }
                                    onStartCall(title, callType, listOf(contact.contactUid), shareInitial)
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                                .testTag("call_pick_peer_${contact.contactUid}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PresenceAvatar(contact.displayName, contact.avatarColorHex, true, 38.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(contact.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "@${contact.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingCallMode = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column {
                Text("Calls & Screen Share", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "WebRTC HD audio/video, live MediaProjection, and Dual Screen Mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Quick Launch Studio
        item {
            GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.6f)) {
                Text("Start Live Session", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CallQuickButton(
                        icon = Icons.Default.Call,
                        label = "Voice",
                        tint = AquaTeal,
                        modifier = Modifier.weight(1f).testTag("quick_voice_call_button"),
                        onClick = { launchWithPeerChoice("VOICE", false) }
                    )
                    CallQuickButton(
                        icon = Icons.Default.Videocam,
                        label = "Video",
                        tint = ElectricIndigo,
                        modifier = Modifier.weight(1f).testTag("quick_video_call_button"),
                        onClick = { launchWithPeerChoice("VIDEO", false) }
                    )
                    CallQuickButton(
                        icon = Icons.Default.Groups,
                        label = "Group",
                        tint = Color(0xFFA855F7),
                        modifier = Modifier.weight(1f).testTag("quick_group_call_button"),
                        onClick = { launchWithPeerChoice("GROUP_VIDEO", false) }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { launchWithPeerChoice("DUAL_SCREEN", true) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AquaTeal, contentColor = Color.Black),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("launch_dual_screen_button")
                ) {
                    Icon(Icons.Default.Devices, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Launch Dual Screen Mode", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Active Call Rooms
        val activeSessions = (callSessionsState as? UiState.Success)?.data?.filter { it.status != "ENDED" }.orEmpty()
        if (activeSessions.isNotEmpty()) {
            item {
                Text("Active Call Rooms", style = MaterialTheme.typography.titleMedium, color = EmeraldLive)
            }
            items(activeSessions, key = { "act_${it.id}" }) { session ->
                GlassCard(
                    accentBorder = EmeraldLive,
                    onClick = { onOpenCall(session.id) }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (session.callType == "DUAL_SCREEN") Icons.Default.Devices else Icons.Default.ScreenShare,
                            contentDescription = null,
                            tint = EmeraldLive
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${session.callType} • ${session.memberUids.size} participants",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Join", color = EmeraldLive, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Call History Filter & List
        item {
            Column {
                Text("Call History", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("ALL" to "All", "MISSED" to "Missed", "DUAL_SCREEN" to "Dual Screen").forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        when (callLogsState) {
            UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> item {
                Text(callLogsState.message, color = MaterialTheme.colorScheme.error)
            }
            is UiState.Success -> {
                val filtered = callLogsState.data.filter { log ->
                    when (filter) {
                        "MISSED" -> log.direction == "MISSED"
                        "DUAL_SCREEN" -> log.callMode == "DUAL_SCREEN"
                        else -> true
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        GlassCard {
                            Text(
                                text = "No calls logged yet. Start a voice, video, or Dual Screen session above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { log ->
                        val dateText = log.createdAt?.toDate()?.let {
                            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(it)
                        } ?: "Just now"
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PresenceAvatar(log.peerName, "#6366F1", false, 42.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(log.peerName, style = MaterialTheme.typography.titleSmall)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = when (log.direction) {
                                                "MISSED" -> Icons.Default.CallMissed
                                                "INCOMING" -> Icons.Default.CallReceived
                                                else -> Icons.Default.CallMade
                                            },
                                            contentDescription = null,
                                            tint = if (log.direction == "MISSED") CoralRose else AquaTeal,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${log.callMode} • $dateText • ${log.durationSeconds}s",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = {
                                    onStartCall(log.peerName, log.callMode, listOf(log.peerUid), log.callMode == "DUAL_SCREEN")
                                }) {
                                    Icon(
                                        imageVector = if (log.callMode == "VOICE") Icons.Default.Call else Icons.Default.Videocam,
                                        contentDescription = "Call again",
                                        tint = ElectricIndigo
                                    )
                                }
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
private fun CallQuickButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.14f),
        modifier = modifier.heightIn(min = 64.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint)
            Spacer(modifier = Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
