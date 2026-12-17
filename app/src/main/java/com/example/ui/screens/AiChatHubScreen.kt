package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.model.ChatThread
import com.example.model.ContactEntry
import com.example.model.EntertainmentSuggestion
import com.example.model.PublicProfile
import com.example.model.SharedAiSession
import com.example.model.SharedAiTurn
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo
import com.example.viewmodel.AiStreamState

@Composable
fun AiChatHubScreen(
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
    // AI Assistant state & callbacks
    sessionsState: UiState<List<SharedAiSession>>,
    selectedSessionId: String?,
    turns: List<SharedAiTurn>,
    streamState: AiStreamState,
    entertainmentSuggestions: List<EntertainmentSuggestion>,
    attachedImage: Bitmap?,
    ttsEnabled: Boolean,
    currentUserName: String,
    onSelectAiSession: (String) -> Unit,
    onCreateAiSession: (String, String, List<String>, Boolean) -> Unit,
    onUpdateAiSessionSettings: (SharedAiSession, String, Boolean) -> Unit,
    onAttachAiImage: (Bitmap?) -> Unit,
    onToggleAiTts: () -> Unit,
    onSendAiPrompt: (SharedAiSession, String, String?, (String) -> Unit) -> Unit,
    onClearAiError: () -> Unit,
    onLaunchWatchFromSuggestion: (EntertainmentSuggestion, List<String>) -> Unit
) {
    var activeMode by rememberSaveable { mutableStateOf("MESSAGES") } // MESSAGES or AI

    Column(modifier = Modifier.fillMaxSize()) {
        // Unified AI Chat Hub Switcher
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HubTogglePill(
                    selected = activeMode == "MESSAGES",
                    icon = Icons.Default.ChatBubble,
                    label = "Messages",
                    onClick = { activeMode = "MESSAGES" },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_chat_mode_messages")
                )
                HubTogglePill(
                    selected = activeMode == "AI",
                    icon = Icons.Default.AutoAwesome,
                    label = "AI Assistant",
                    onClick = { activeMode = "AI" },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_chat_mode_ai")
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            if (activeMode == "MESSAGES") {
                ChatsTabScreen(
                    chatsState = chatsState,
                    contacts = contacts,
                    directoryUsers = directoryUsers,
                    currentUserId = currentUserId,
                    blockedUids = blockedUids,
                    onOpenChat = onOpenChat,
                    onCreateDirectChat = onCreateDirectChat,
                    onCreateGroupChat = onCreateGroupChat,
                    onTogglePin = onTogglePin,
                    onToggleArchive = onToggleArchive,
                    onNavigateToContacts = onNavigateToContacts
                )
            } else {
                AiTabScreen(
                    sessionsState = sessionsState,
                    selectedSessionId = selectedSessionId,
                    turns = turns,
                    streamState = streamState,
                    entertainmentSuggestions = entertainmentSuggestions,
                    attachedImage = attachedImage,
                    ttsEnabled = ttsEnabled,
                    contacts = contacts,
                    currentUserName = currentUserName,
                    sharedChatContextExcerpt = null,
                    isOverlay = false,
                    onBack = {},
                    onSelectSession = onSelectAiSession,
                    onCreateSession = onCreateAiSession,
                    onUpdateSessionSettings = onUpdateAiSessionSettings,
                    onAttachImage = onAttachAiImage,
                    onToggleTts = onToggleAiTts,
                    onSendPrompt = onSendAiPrompt,
                    onClearError = onClearAiError,
                    onLaunchWatchFromSuggestion = onLaunchWatchFromSuggestion
                )
            }
        }
    }
}

@Composable
private fun HubTogglePill(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.horizontalGradient(listOf(ElectricIndigo, AquaTeal))
                    )
                } else {
                    Modifier.background(Color.Transparent)
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
