package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.KeystoreCryptoManager
import com.example.data.AuthRepository
import com.example.data.local.AppSettingsEntity
import com.example.data.local.FriendRequestEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.LoginActivityEntity
import com.example.data.local.RecoveryCodeEntity
import com.example.data.local.UsageMetricEntity
import com.example.data.local.UserSessionEntity
import com.example.model.ContactEntry
import com.example.model.UserPrivate
import com.example.p2p.QuotaStatusSummary
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

enum class SettingsSection(val title: String, val icon: ImageVector) {
    SETTINGS("Settings & Zero-Cost", Icons.Default.Settings),
    ACCOUNT("Account Management", Icons.Default.AccountCircle),
    PRIVACY("Privacy", Icons.Default.PrivacyTip),
    SECURITY("Security", Icons.Default.Security),
    MESSAGES("Message Settings", Icons.AutoMirrored.Filled.Message),
    CUSTOMIZATION("Customization", Icons.Default.Palette),
    SUPPORT("Customer Support", Icons.Default.SupportAgent),
    HELP("Help & About", Icons.AutoMirrored.Filled.Help)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsHubScreen(
    initialSection: SettingsSection,
    account: LocalAccountEntity?,
    userProfile: UserPrivate?,
    settings: AppSettingsEntity,
    quotaSummary: QuotaStatusSummary,
    relayConnected: Boolean,
    lanPeerCount: Int,
    usageHistory: List<UsageMetricEntity>,
    authRepository: AuthRepository,
    recoveryCodes: List<RecoveryCodeEntity>,
    activeSessions: List<UserSessionEntity>,
    loginActivity: List<LoginActivityEntity>,
    contacts: List<ContactEntry> = emptyList(),
    friendRequests: List<FriendRequestEntity> = emptyList(),
    onBack: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenQrDiscovery: () -> Unit,
    onSaveProfile: (UserPrivate) -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUnblockUser: (String) -> Unit,
    onFlushOfflineQueue: () -> Unit,
    onLogout: () -> Unit,
    onDeleteLocalAccount: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var section by remember(initialSection) { mutableStateOf(initialSection) }
    var geminiKeyDraft by remember(settings.customGeminiApiKeyEnc) {
        mutableStateOf(KeystoreCryptoManager.unsealWithKeystore(settings.customGeminiApiKeyEnc))
    }
    var customSignalingDraft by remember(settings.customSignalingUrl) {
        mutableStateOf(settings.customSignalingUrl)
    }
    var turnUrlDraft by remember(settings.turnUrl) { mutableStateOf(settings.turnUrl) }
    var turnUserDraft by remember(settings.turnUsername) { mutableStateOf(settings.turnUsername) }
    var turnCredDraft by remember(settings.turnCredentialEnc) {
        mutableStateOf(KeystoreCryptoManager.unsealWithKeystore(settings.turnCredentialEnc))
    }
    var confirmDeleteDialog by remember { mutableStateOf(false) }
    var localStatusBanner by remember { mutableStateOf<String?>(null) }

    if (confirmDeleteDialog) {
        AlertDialog(
            onDismissRequest = { confirmDeleteDialog = false },
            title = { Text("Delete Local Account & All Data?") },
            text = {
                Text("This permanently erases your local Room messages, contacts, status history, call logs, and E2EE keypair from this device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteDialog = false
                        onDeleteLocalAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralRose)
                ) {
                    Text("Delete Everything")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text(section.title, style = MaterialTheme.typography.titleLarge)
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(SettingsSection.entries) { item ->
                        FilterChip(
                            selected = section == item,
                            onClick = { section = item },
                            leadingIcon = { Icon(item.icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(item.title) }
                        )
                    }
                }
            }
        }

        if (!localStatusBanner.isNullOrBlank()) {
            Surface(
                color = AquaTeal.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = localStatusBanner.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = AquaTeal,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            when (section) {
                SettingsSection.SETTINGS -> {
                    // Network & Zero-Cost Monitor
                    item {
                        GlassCard(accentBorder = if (quotaSummary.warningMessage != null) AmberGold else AquaTeal) {
                            Text("Zero-Cost Architecture & Quota Monitor", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Transport: ${quotaSummary.transportLabel} • Relay: ${if (relayConnected) "Connected" else "Standby"} • LAN Peers: $lanPeerCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            val ratio = (quotaSummary.todayRelayRequests.toFloat() / quotaSummary.dailyRelaySoftLimit.coerceAtLeast(1)).coerceIn(0f, 1f)
                            Text(
                                "Daily Signaling Relay Requests: ${quotaSummary.todayRelayRequests} / ${quotaSummary.dailyRelaySoftLimit}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Direct P2P Traffic: ${formatBytes(quotaSummary.todayP2pBytes)} | Relay: ${formatBytes(quotaSummary.todayRelayBytes)} | On-Device Media: ${formatBytes(quotaSummary.localMediaBytes)} | AI Requests Today: ${quotaSummary.todayAiRequests}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (quotaSummary.warningMessage != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Surface(color = AmberGold.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp)) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = AmberGold)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(quotaSummary.warningMessage!!, style = MaterialTheme.typography.bodySmall, color = AmberGold)
                                    }
                                }
                            }
                            if (usageHistory.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                val totalSent = usageHistory.sumOf { it.messagesSent }
                                val totalRx = usageHistory.sumOf { it.messagesReceived }
                                Text(
                                    text = "7-Day History: $totalSent sent / $totalRx received (stored 100% locally in Room SQLite)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // AI Opt-In & Zero-Cost Guard
                    item {
                        GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.55f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ElectricIndigo, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("AI Chat Integration", style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text(
                                        text = "Disabled by default so no API charges occur without your approval.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.aiEnabled,
                                    onCheckedChange = { enabled ->
                                        onUpdateSettings {
                                            it.copy(
                                                aiEnabled = enabled,
                                                aiProvider = if (!enabled) "NONE" else if (it.aiProvider == "NONE") "FIREBASE_AI_LOGIC" else it.aiProvider
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("settings_ai_toggle")
                                )
                            }
                            if (settings.aiEnabled) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("Select AI Provider:", style = MaterialTheme.typography.labelMedium)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilterChip(
                                        selected = settings.aiProvider == "FIREBASE_AI_LOGIC",
                                        onClick = { onUpdateSettings { it.copy(aiProvider = "FIREBASE_AI_LOGIC") } },
                                        label = { Text("Firebase AI Logic") }
                                    )
                                    FilterChip(
                                        selected = settings.aiProvider == "GEMINI_API_KEY",
                                        onClick = { onUpdateSettings { it.copy(aiProvider = "GEMINI_API_KEY") } },
                                        label = { Text("My Gemini API Key") }
                                    )
                                }
                                if (settings.aiProvider == "GEMINI_API_KEY") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = geminiKeyDraft,
                                        onValueChange = { geminiKeyDraft = it.trim() },
                                        label = { Text("Gemini API Key (Keystore-Sealed)") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Button(onClick = {
                                        val sealed = KeystoreCryptoManager.sealWithKeystore(geminiKeyDraft)
                                        onUpdateSettings { it.copy(customGeminiApiKeyEnc = sealed) }
                                        localStatusBanner = "Gemini API key sealed inside Android Keystore."
                                    }) {
                                        Text("Save Key Securely")
                                    }
                                }
                            }
                        }
                    }

                    // Signaling & TURN Zero-Cost Controls
                    item {
                        GlassCard {
                            Text("P2P Signaling & Optional TURN Relay", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "By default, TOGETHER uses local LAN NSD + direct STUN WebRTC + free E2EE signaling relay. TURN is OFF until you explicitly enter your own TURN server.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = settings.signalingMode == "FREE_NTFY_AND_LAN",
                                    onClick = { onUpdateSettings { it.copy(signalingMode = "FREE_NTFY_AND_LAN") } },
                                    label = { Text("Free LAN + E2EE Relay") }
                                )
                                FilterChip(
                                    selected = settings.signalingMode == "CUSTOM_WSS",
                                    onClick = { onUpdateSettings { it.copy(signalingMode = "CUSTOM_WSS") } },
                                    label = { Text("Self-Hosted URL") }
                                )
                            }
                            if (settings.signalingMode == "CUSTOM_WSS") {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = customSignalingDraft,
                                    onValueChange = { customSignalingDraft = it.trim() },
                                    label = { Text("Custom Signaling Relay URL (https:// or wss://)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Enable Custom TURN Server (Strict Symmetric NAT)", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.turnEnabled,
                                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(turnEnabled = enabled) } }
                                )
                            }
                            if (settings.turnEnabled) {
                                OutlinedTextField(
                                    value = turnUrlDraft,
                                    onValueChange = { turnUrlDraft = it.trim() },
                                    label = { Text("TURN URL (turn:host:3478)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = turnUserDraft,
                                    onValueChange = { turnUserDraft = it.trim() },
                                    label = { Text("TURN Username") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = turnCredDraft,
                                    onValueChange = { turnCredDraft = it },
                                    label = { Text("TURN Credential") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = {
                                val sealedTurn = KeystoreCryptoManager.sealWithKeystore(turnCredDraft)
                                onUpdateSettings {
                                    it.copy(
                                        customSignalingUrl = customSignalingDraft,
                                        turnUrl = turnUrlDraft,
                                        turnUsername = turnUserDraft,
                                        turnCredentialEnc = sealedTurn
                                    )
                                }
                                localStatusBanner = "Network & P2P configuration saved."
                            }) {
                                Text("Apply Network Config")
                            }
                        }
                    }
                }

                SettingsSection.ACCOUNT -> {
                    item {
                        GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.55f)) {
                            if (account != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PresenceAvatar(account.displayName, account.avatarColorHex, true, 56.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(account.displayName, style = MaterialTheme.typography.titleLarge)
                                        Text(
                                            "@${account.username} • #${account.togetherNumber.ifBlank { "Pending" }} (${account.togetherNumberCategory})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AquaTeal
                                        )
                                        Text(
                                            account.email.ifBlank { "Google Account linked" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    "2FA Status: ${if (account.totpEnabled) "Enabled (Google Authenticator)" else "Disabled (Optional)"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (account.totpEnabled) EmeraldLive else AmberGold
                                )
                                Text("Global User ID: ${account.uid}", style = MaterialTheme.typography.bodySmall)
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        clipboard.setText(AnnotatedString(account.togetherNumber.ifBlank { account.uid }))
                                        localStatusBanner = "Copied Together Number."
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Copy #")
                                    }
                                    Button(onClick = onOpenQrDiscovery, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("My QR")
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { section = SettingsSection.SECURITY },
                                    modifier = Modifier.fillMaxWidth().testTag("account_open_security_button")
                                ) {
                                    Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Two-Step Verification & Security Settings")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(onClick = onEditProfile, modifier = Modifier.fillMaxWidth()) {
                                    Text("Edit Profile, Username & Photo")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = CoralRose)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Log Out / Switch Account", color = CoralRose)
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { confirmDeleteDialog = true }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.DeleteForever, contentDescription = null, tint = CoralRose)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Delete Local Account & Data", color = CoralRose)
                                }
                            }
                        }
                    }
                }

                SettingsSection.PRIVACY -> {
                    item {
                        userProfile?.let { cur ->
                            val standardOptions = listOf("EVERYONE", "FRIENDS_ONLY", "NOBODY")
                            val contactOptions = listOf("EVERYONE", "CONTACTS", "NOBODY")
                            GlassCard {
                                Text("Complete Privacy Controls", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Enforced on backend security rules and P2P checks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AquaTeal
                                )
                                Spacer(modifier = Modifier.height(10.dp))

                                PrivacyChipGroup(
                                    label = "Who Can Send Friend Requests",
                                    options = standardOptions,
                                    selected = cur.whoCanFriendRequest,
                                    onSelect = { onSaveProfile(cur.copy(whoCanFriendRequest = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can See My Profile",
                                    options = standardOptions,
                                    selected = cur.whoCanViewProfile,
                                    onSelect = { onSaveProfile(cur.copy(whoCanViewProfile = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can See Online Status",
                                    options = standardOptions,
                                    selected = cur.onlineStatusVisibility,
                                    onSelect = { onSaveProfile(cur.copy(onlineStatusVisibility = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can See Last Seen",
                                    options = contactOptions,
                                    selected = cur.lastSeenVisibility,
                                    onSelect = { onSaveProfile(cur.copy(lastSeenVisibility = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can Call Me",
                                    options = standardOptions,
                                    selected = cur.whoCanCall,
                                    onSelect = { onSaveProfile(cur.copy(whoCanCall = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can Send Messages",
                                    options = contactOptions,
                                    selected = cur.whoCanMessage,
                                    onSelect = { onSaveProfile(cur.copy(whoCanMessage = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can View Social Posts & Status",
                                    options = standardOptions,
                                    selected = cur.whoCanViewPosts,
                                    onSelect = { onSaveProfile(cur.copy(whoCanViewPosts = it)) }
                                )
                                PrivacyChipGroup(
                                    label = "Who Can Discover My Account",
                                    options = standardOptions,
                                    selected = cur.whoCanDiscoverAccount,
                                    onSelect = { onSaveProfile(cur.copy(whoCanDiscoverAccount = it)) }
                                )

                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Read Receipts", style = MaterialTheme.typography.bodyMedium)
                                        Text("Send READ ACK only when you open a conversation and this is ON.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(
                                        checked = cur.readReceiptsEnabled,
                                        onCheckedChange = { onSaveProfile(cur.copy(readReceiptsEnabled = it)) },
                                        modifier = Modifier.testTag("privacy_read_receipts_switch")
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Identity uses your unique Together Number (#${cur.togetherNumber}) and @username. Mobile numbers are never used or shared.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AquaTeal
                                )
                            }
                        }
                    }
                    item {
                        GlassCard {
                            Text("Blocked Users (${userProfile?.blockedUids?.size ?: 0})", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            val blocked = userProfile?.blockedUids.orEmpty()
                            if (blocked.isEmpty()) {
                                Text("No blocked users.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                blocked.forEach { uid ->
                                    val contactMatch = contacts.firstOrNull { it.contactUid == uid }
                                    val reqMatch = friendRequests.firstOrNull { it.senderUid == uid || it.receiverUid == uid }
                                    val title = contactMatch?.displayName
                                        ?: reqMatch?.let { if (it.senderUid == uid) it.senderName else it.receiverName }
                                            ?.takeIf { it.isNotBlank() }
                                        ?: uid
                                    val subtitle = contactMatch?.let { c ->
                                        "@${c.username}" + (if (c.togetherNumber.isNotBlank()) " • #${c.togetherNumber}" else "")
                                    } ?: reqMatch?.let { r ->
                                        if (r.senderUid == uid) r.senderQualifiedDisplay else r.receiverQualifiedDisplay
                                    }.orEmpty()
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (subtitle.isNotBlank()) {
                                                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        TextButton(
                                            onClick = { onUnblockUser(uid) },
                                            modifier = Modifier.testTag("unblock_user_$uid")
                                        ) { Text("Unblock") }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSection.SECURITY -> {
                    if (account != null) {
                        item {
                            TwoFactorSecuritySection(
                                account = account,
                                authRepository = authRepository,
                                recoveryCodes = recoveryCodes,
                                activeSessions = activeSessions,
                                loginActivity = loginActivity,
                                onStatusMessage = { localStatusBanner = it }
                            )
                        }
                    }
                    item {
                        GlassCard(accentBorder = EmeraldLive) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = EmeraldLive)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("End-to-End Cryptography & Keystore", style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            val keystoreReady = remember { KeystoreCryptoManager.isAndroidKeystoreAvailable() }
                            Text(
                                "Android Keystore Hardware Sealing: ${if (keystoreReady) "Active ✓" else "Local AES-GCM Fallback"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldLive
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            val fp = account?.ecdhPublicKey?.let { KeystoreCryptoManager.formatPublicKeyFingerprint(it) } ?: "N/A"
                            Text("Your P-256 ECDH Fingerprint:\n$fp", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "• Password hashes use salted PBKDF2WithHmacSHA256 (65,536 iterations).\n" +
                                    "• Chat bodies, media, voice notes, and workspaces remain exclusively on-device.\n" +
                                    "• Transport packets are AES-256-GCM encrypted before leaving your phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    item {
                        GlassCard {
                            Text("Runtime Permissions Status", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            val perms = listOf(
                                "Camera" to Manifest.permission.CAMERA,
                                "Microphone" to Manifest.permission.RECORD_AUDIO,
                                "Contacts" to Manifest.permission.READ_CONTACTS,
                                "Location" to Manifest.permission.ACCESS_COARSE_LOCATION
                            ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                listOf("Notifications" to Manifest.permission.POST_NOTIFICATIONS)
                            } else emptyList()
                            perms.forEach { (label, perm) ->
                                val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(label, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        if (granted) "Granted" else "Not Requested / Denied",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (granted) EmeraldLive else AmberGold
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSection.MESSAGES -> {
                    item {
                        GlassCard {
                            Text("Messaging & Offline Queue", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Push Notifications", style = MaterialTheme.typography.bodyMedium)
                                    Text("Notify on incoming P2P messages & call invites", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(
                                    checked = settings.notificationsEnabled,
                                    onCheckedChange = { onUpdateSettings { s -> s.copy(notificationsEnabled = it) } }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-Download Media on Wi-Fi", style = MaterialTheme.typography.bodyMedium)
                                    Text("Keep large transfers off metered cellular data", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(
                                    checked = settings.autoDownloadMediaWifi,
                                    onCheckedChange = { onUpdateSettings { s -> s.copy(autoDownloadMediaWifi = it) } }
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(onClick = {
                                onFlushOfflineQueue()
                                localStatusBanner = "Flushed pending/failed message queue."
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("Flush & Retry Pending Messages")
                            }
                        }
                    }
                }

                SettingsSection.CUSTOMIZATION -> {
                    item {
                        userProfile?.let { cur ->
                            GlassCard {
                                Text("Theme, Font Scale & Wallpaper", style = MaterialTheme.typography.titleMedium)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Dark Theme (Obsidian)")
                                    Switch(
                                        checked = cur.darkThemeEnabled,
                                        onCheckedChange = { onSaveProfile(cur.copy(darkThemeEnabled = it)) }
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Chat Wallpaper Preset", style = MaterialTheme.typography.labelMedium)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("OBSIDIAN", "INDIGO_MIST", "AURORA_TEAL").forEach { preset ->
                                        FilterChip(
                                            selected = settings.wallpaperPreset == preset,
                                            onClick = { onUpdateSettings { s -> s.copy(wallpaperPreset = preset) } },
                                            label = { Text(preset.replace("_", " ").lowercase().replaceFirstChar(Char::uppercase)) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Message Font Density", style = MaterialTheme.typography.labelMedium)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("COMPACT", "STANDARD", "LARGE").forEach { scale ->
                                        FilterChip(
                                            selected = settings.fontScaleMode == scale,
                                            onClick = { onUpdateSettings { s -> s.copy(fontScaleMode = scale) } },
                                            label = { Text(scale.lowercase().replaceFirstChar(Char::uppercase)) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSection.SUPPORT -> {
                    item {
                        GlassCard {
                            Text("Diagnostics & Support", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            val diagnostics = remember(account, quotaSummary, relayConnected, lanPeerCount) {
                                buildString {
                                    appendLine("App: TOGETHER Global Presence Platform")
                                    appendLine("User ID: ${account?.uid ?: "none"}")
                                    appendLine("Username: @${account?.username ?: "none"}")
                                    appendLine("Transport: ${quotaSummary.transportLabel}")
                                    appendLine("Relay Connected: $relayConnected")
                                    appendLine("Nearby LAN Peers: $lanPeerCount")
                                    appendLine("Relay Requests Today: ${quotaSummary.todayRelayRequests}/${quotaSummary.dailyRelaySoftLimit}")
                                    appendLine("P2P Bytes: ${quotaSummary.todayP2pBytes}")
                                    appendLine("Keystore Available: ${KeystoreCryptoManager.isAndroidKeystoreAvailable()}")
                                }
                            }
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = RoundedCornerShape(10.dp)) {
                                Text(diagnostics, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = {
                                clipboard.setText(AnnotatedString(diagnostics))
                                localStatusBanner = "Diagnostics summary copied to clipboard."
                            }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Diagnostics")
                            }
                        }
                    }
                }

                SettingsSection.HELP -> {
                    item {
                        GlassCard {
                            Text("About TOGETHER", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "TOGETHER is a zero-budget peer-to-peer communication & shared-experience platform. All personal chats, voice notes, images, and collaboration states are encrypted and stored on-device.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Testing on Two Physical Android Phones:", style = MaterialTheme.typography.titleSmall, color = AquaTeal)
                            Text(
                                "1. Install the debug APK on Phone A and Phone B (Settings -> Security / Apps -> Install unknown apps -> Allow).\n" +
                                    "2. Register two separate accounts (Phone A & Phone B) using Testing Auth (Zero-OTP).\n" +
                                    "3. Open Contacts -> Scan QR (or Find @username, or connect on the same Wi-Fi for instant LAN discovery).\n" +
                                    "4. Send messages, voice notes, files, or tap Voice / Video / Dual Screen Share.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrivacyChipGroup(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(modifier = Modifier.padding(bottom = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { mode ->
                val pretty = mode.replace("_", " ").lowercase().replaceFirstChar(Char::uppercase)
                FilterChip(
                    selected = selected == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(pretty) }
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
