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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.model.ChatThread
import com.example.model.ContactEntry
import com.example.model.PublicProfile
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatsTabScreen(
    chatsState: UiState<List<ChatThread>>,
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>,
    currentUserId: String,
    blockedUids: List<String>,
    onOpenChat: (ChatThread) -> Unit,
    onCreateDirectChat: (PublicProfile) -> Unit,
    onCreateGroupChat: (String, List<String>, String) -> Unit,
    onTogglePin: (ChatThread) -> Unit,
    onToggleArchive: (ChatThread) -> Unit,
    onNavigateToContacts: () -> Unit,
    onOpenAiAssistant: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, GROUPS, ARCHIVED
    var showNewGroupDialog by remember { mutableStateOf(false) }

    if (showNewGroupDialog) {
        NewGroupChatDialog(
            contacts = contacts,
            directoryUsers = directoryUsers.filter { it.userId != currentUserId },
            onCreateGroup = { title, uids, summary ->
                showNewGroupDialog = false
                onCreateGroupChat(title, uids, summary)
            },
            onDismiss = { showNewGroupDialog = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Chats",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Text(
                        text = "End-to-end encrypted rooms & shared live presence",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { showNewGroupDialog = true },
                    modifier = Modifier.testTag("new_group_icon_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.GroupAdd,
                        contentDescription = "Create group room",
                        tint = AquaTeal
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search conversations...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chats_search_input")
            )

            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = filterMode == "ALL",
                    onClick = { filterMode = "ALL" },
                    label = { Text("Active") },
                    modifier = Modifier.testTag("chats_filter_active")
                )
                FilterChip(
                    selected = filterMode == "GROUPS",
                    onClick = { filterMode = "GROUPS" },
                    label = { Text("Groups") },
                    modifier = Modifier.testTag("chats_filter_groups")
                )
                FilterChip(
                    selected = filterMode == "ARCHIVED",
                    onClick = { filterMode = "ARCHIVED" },
                    label = { Text("Archived") },
                    modifier = Modifier.testTag("chats_filter_archived")
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // In-Chat AI Assistant Entry (Req 14 — kept inside Chat, separate from private peer chats)
            GlassCard(
                accentBorder = ElectricIndigo.copy(alpha = 0.55f),
                onClick = onOpenAiAssistant,
                modifier = Modifier.testTag("chat_ai_assistant_card")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PresenceAvatar("AI", "#8B5CF6", true, 40.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("TOGETHER AI Assistant", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Private AI chat inside Chat • Separate from peer conversations",
                            style = MaterialTheme.typography.labelSmall,
                            color = AquaTeal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text("Ask", color = ElectricIndigo, style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            when (chatsState) {
                UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    GlassCard(accentBorder = MaterialTheme.colorScheme.error) {
                        Text(
                            text = chatsState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                is UiState.Success -> {
                    val filtered = remember(chatsState.data, searchQuery, filterMode, blockedUids) {
                        chatsState.data.filter { chat ->
                            val isArchived = currentUserId in chat.archivedByUids
                            val hasBlockedDirectPeer = chat.chatType == "DIRECT" &&
                                chat.memberUids.any { it != currentUserId && it in blockedUids }
                            val matchesFilter = when (filterMode) {
                                "ARCHIVED" -> isArchived
                                "GROUPS" -> !isArchived && chat.chatType == "GROUP"
                                else -> !isArchived
                            }
                            val matchesQuery = searchQuery.isBlank() ||
                                chat.title.contains(searchQuery, ignoreCase = true) ||
                                chat.lastMessageText.contains(searchQuery, ignoreCase = true)
                            matchesFilter && matchesQuery && !hasBlockedDirectPeer
                        }
                    }

                    if (filtered.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChatBubbleOutline,
                                contentDescription = null,
                                tint = ElectricIndigo,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (filterMode == "ARCHIVED") "No archived chats" else "Start your first TOGETHER conversation",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Find friends globally by @username or phone number, or start a group room.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onNavigateToContacts,
                                    modifier = Modifier.testTag("empty_find_people_button")
                                ) {
                                    Text("Find People")
                                }
                                Button(
                                    onClick = { showNewGroupDialog = true },
                                    modifier = Modifier.testTag("empty_new_group_button")
                                ) {
                                    Text("New Group")
                                }
                            }

                            val suggested = directoryUsers.filter { it.userId != currentUserId && it.userId !in blockedUids }.take(5)
                            if (suggested.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "People on TOGETHER",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AquaTeal,
                                    modifier = Modifier.align(Alignment.Start)
                                )
                                suggested.forEach { profile ->
                                    GlassCard(onClick = { onCreateDirectChat(profile) }) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            PresenceAvatar(profile.displayName, profile.avatarColorHex, profile.online, 42.dp)
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(profile.displayName, style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    "@${profile.username} • ${profile.statusText}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text("Chat", color = ElectricIndigo, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id }) { chat ->
                                ChatThreadCard(
                                    chat = chat,
                                    currentUserId = currentUserId,
                                    onClick = { onOpenChat(chat) },
                                    onTogglePin = { onTogglePin(chat) },
                                    onToggleArchive = { onToggleArchive(chat) }
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onNavigateToContacts,
            containerColor = ElectricIndigo,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("new_chat_fab")
        ) {
            Icon(Icons.Default.AddComment, contentDescription = "Start new chat")
        }
    }
}

@Composable
private fun ChatThreadCard(
    chat: ChatThread,
    currentUserId: String,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit
) {
    val isPinned = currentUserId in chat.pinnedByUids
    val isArchived = currentUserId in chat.archivedByUids
    val timeText = remember(chat.updatedAt) {
        chat.updatedAt?.toDate()?.let {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(it)
        } ?: "Now"
    }

    GlassCard(
        accentBorder = if (isPinned) ElectricIndigo.copy(alpha = 0.6f) else null,
        onClick = onClick,
        modifier = Modifier.testTag("chat_card_${chat.id}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PresenceAvatar(
                name = chat.title,
                colorHex = if (chat.chatType == "GROUP") "#14B8A6" else "#6366F1",
                online = true,
                size = 48.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = chat.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (chat.e2eeEnabled) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Encrypted",
                            tint = AquaTeal,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    if (isPinned) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = "Pinned",
                            tint = ElectricIndigo,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                val typingOthers = chat.typingUids.filter { it != currentUserId }
                Text(
                    text = if (typingOthers.isNotEmpty()) "Typing..." else chat.lastMessageText.ifBlank { "Tap to collaborate" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (typingOthers.isNotEmpty()) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (chat.unreadCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AquaTeal
                        ) {
                            Text(
                                text = chat.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row {
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = if (isPinned) "Unpin chat" else "Pin chat",
                            tint = if (isPinned) ElectricIndigo else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onToggleArchive) {
                        Icon(
                            imageVector = if (isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                            contentDescription = if (isArchived) "Unarchive chat" else "Archive chat",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NewGroupChatDialog(
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>,
    onCreateGroup: (String, List<String>, String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    val selectedUids = remember { mutableStateListOf<String>() }
    val candidates = remember(contacts, directoryUsers) {
        val fromContacts = contacts.map { it.contactUid to it.displayName }
        val fromDir = directoryUsers.map { it.userId to it.displayName }
        (fromContacts + fromDir).distinctBy { it.first }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Group / Collaboration Room") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Room or Group Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_title_input")
                )
                Text(
                    text = "Select participants (optional for solo staging room):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(modifier = Modifier.height(180.dp)) {
                    items(candidates, key = { it.first }) { (uid, name) ->
                        val checked = uid in selectedUids
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedUids.remove(uid) else selectedUids.add(uid)
                                }
                            )
                            Text(name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val roomName = title.trim().ifBlank { "Together Room" }
                    val names = candidates.filter { it.first in selectedUids }.joinToString(", ") { it.second }
                    onCreateGroup(roomName, selectedUids.toList(), names.ifBlank { "Private Room" })
                },
                modifier = Modifier.testTag("confirm_create_group_button")
            ) {
                Text("Create Room")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
