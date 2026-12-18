package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.UiState
import com.example.model.ContactEntry
import com.example.model.DevicePhoneContact
import com.example.model.PublicProfile
import com.example.model.UserPrivate
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactsTabScreen(
    myProfile: UserPrivate?,
    contactsState: UiState<List<ContactEntry>>,
    directoryUsers: List<PublicProfile>,
    searchResults: List<PublicProfile>,
    isSearching: Boolean,
    deviceContacts: List<DevicePhoneContact>,
    lanPeersCount: Int,
    currentUserId: String,
    onSearchGlobal: (String) -> Unit,
    onOpenQrDiscovery: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditProfile: () -> Unit,
    onToggleTheme: (UserPrivate) -> Unit,
    onUpdatePrivacy: (String, String) -> Unit,
    onAddContact: (PublicProfile) -> Unit,
    onStartChat: (PublicProfile) -> Unit,
    onCallContact: (String, String, Boolean) -> Unit,
    onToggleFavorite: (ContactEntry) -> Unit,
    onToggleBlock: (String) -> Unit,
    onSubmitReport: (String, String, String) -> Unit,
    onSyncDeviceContacts: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reportReason by remember { mutableStateOf("Spam or Harassment") }
    var reportDetails by remember { mutableStateOf("") }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onSyncDeviceContacts()
    }

    if (reportTarget != null) {
        val (targetUid, targetName) = reportTarget!!
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("Report $targetName") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = reportReason,
                        onValueChange = { reportReason = it.take(80) },
                        label = { Text("Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = reportDetails,
                        onValueChange = { reportDetails = it.take(500) },
                        label = { Text("Details (optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSubmitReport(targetUid, reportReason, reportDetails)
                    reportTarget = null
                    reportDetails = ""
                }) { Text("Submit Report") }
            },
            dismissButton = {
                TextButton(onClick = { reportTarget = null }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Contacts & Identity", style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Nearby Wi-Fi LAN Peers: $lanPeersCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = AquaTeal
                        )
                    }
                }
                Row {
                    IconButton(onClick = onOpenQrDiscovery, modifier = Modifier.testTag("contacts_qr_button")) {
                        Icon(Icons.Default.QrCode2, contentDescription = "QR Identity & Scanner", tint = ElectricIndigo)
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("contacts_settings_button")) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                    IconButton(
                        onClick = onSignOut,
                        modifier = Modifier.testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Log out",
                            tint = CoralRose
                        )
                    }
                }
            }
        }

        // My Identity & Privacy Settings Card
        if (myProfile != null) {
            item {
                GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.55f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(
                            name = myProfile.displayName,
                            colorHex = myProfile.avatarColorHex,
                            online = true,
                            size = 54.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(myProfile.displayName, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "@${myProfile.username} • ${myProfile.e164Phone.ifBlank { "No phone set" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal
                            )
                            Text(
                                text = myProfile.statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onEditProfile,
                            modifier = Modifier.testTag("edit_profile_button")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit profile")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (myProfile.darkThemeEnabled) Icons.Default.DarkMode else Icons.Default.LightMode,
                                contentDescription = null,
                                tint = ElectricIndigo,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (myProfile.darkThemeEnabled) "Obsidian Dark Mode" else "Porcelain Light Mode",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Switch(
                            checked = myProfile.darkThemeEnabled,
                            onCheckedChange = { onToggleTheme(myProfile) },
                            modifier = Modifier.testTag("theme_toggle_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Last Seen Privacy", style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("EVERYONE", "CONTACTS", "NOBODY").forEach { mode ->
                            FilterChip(
                                selected = myProfile.lastSeenVisibility == mode,
                                onClick = { onUpdatePrivacy(mode, myProfile.whoCanMessage) },
                                label = { Text(mode.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                }
            }
        }

        // Global Search & Invite
        item {
            GlassCard {
                Text("Global Discovery", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search @username or +phone...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("global_contact_search_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onSearchGlobal(searchQuery) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("global_search_button")
                    ) {
                        Text("Find")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenQrDiscovery,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("scan_qr_button")
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("QR Scan", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) onSyncDeviceContacts()
                            else contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("sync_device_contacts_button")
                    ) {
                        Icon(Icons.Default.Contacts, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Contacts", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            val handle = myProfile?.username?.let { "@$it" } ?: "me"
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Join me on TOGETHER — P2P encrypted chat, Dual Screen Mode, and Watch Together. Find me as $handle!"
                                )
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Invite to TOGETHER"))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("invite_friends_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Invite", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (isSearching) {
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }

        if (searchResults.isNotEmpty()) {
            item {
                Text("Search Results", style = MaterialTheme.typography.titleSmall, color = AquaTeal)
            }
            items(searchResults, key = { "sr_${it.userId}" }) { profile ->
                DirectoryProfileRow(
                    profile = profile,
                    onAdd = { onAddContact(profile) },
                    onChat = { onStartChat(profile) }
                )
            }
        }

        // Saved Contacts
        item {
            Text("My Contacts", style = MaterialTheme.typography.titleMedium)
        }

        when (contactsState) {
            UiState.Loading -> item { CircularProgressIndicator() }
            is UiState.Error -> item {
                Text(contactsState.message, color = MaterialTheme.colorScheme.error)
            }
            is UiState.Success -> {
                val blocked = myProfile?.blockedUids.orEmpty()
                if (contactsState.data.isEmpty()) {
                    item {
                        Text(
                            text = "No saved contacts yet. Search globally above or tap anyone in the directory below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(contactsState.data, key = { it.contactUid }) { contact ->
                        val isBlocked = contact.contactUid in blocked
                        var menuOpen by remember { mutableStateOf(false) }
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PresenceAvatar(contact.displayName, contact.avatarColorHex, !isBlocked, 44.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "@${contact.username} ${if (isBlocked) "• Blocked" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isBlocked) CoralRose else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onToggleFavorite(contact) }) {
                                    Icon(
                                        imageVector = if (contact.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = "Favorite contact",
                                        tint = if (contact.favorite) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onCallContact(contact.contactUid, contact.displayName, false) }) {
                                    Icon(Icons.Default.Call, contentDescription = "Voice call", tint = AquaTeal)
                                }
                                IconButton(onClick = { onCallContact(contact.contactUid, contact.displayName, true) }) {
                                    Icon(Icons.Default.Videocam, contentDescription = "Video call", tint = ElectricIndigo)
                                }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "More contact actions")
                                    }
                                    DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(if (isBlocked) "Unblock User" else "Block User") },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Default.Block,
                                                    contentDescription = null,
                                                    tint = if (isBlocked) AquaTeal else CoralRose
                                                )
                                            },
                                            onClick = {
                                                menuOpen = false
                                                onToggleBlock(contact.contactUid)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Report User") },
                                            leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                reportTarget = contact.contactUid to contact.displayName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Device Contacts Synced
        if (deviceContacts.isNotEmpty()) {
            item {
                Text("Phone Book (${deviceContacts.size})", style = MaterialTheme.typography.titleSmall, color = AquaTeal)
            }
            items(deviceContacts.take(15), key = { it.normalizedE164 }) { dc ->
                val matched = directoryUsers.firstOrNull { it.phoneHash == dc.phoneHash && it.phoneHash.isNotBlank() }
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dc.name, style = MaterialTheme.typography.titleSmall)
                            Text(dc.normalizedE164, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (matched != null) {
                            Button(onClick = { onStartChat(matched) }) {
                                Text("Chat")
                            }
                        } else {
                            TextButton(onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "Hey ${dc.name}, join me on TOGETHER!")
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Invite ${dc.name}"))
                            }) {
                                Text("Invite")
                            }
                        }
                    }
                }
            }
        }

        // Global Directory Preview
        val others = directoryUsers.filter { it.userId != currentUserId }
        if (others.isNotEmpty()) {
            item {
                Text("Global TOGETHER Directory", style = MaterialTheme.typography.titleMedium)
            }
            items(others, key = { "dir_${it.userId}" }) { profile ->
                DirectoryProfileRow(
                    profile = profile,
                    onAdd = { onAddContact(profile) },
                    onChat = { onStartChat(profile) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

@Composable
private fun DirectoryProfileRow(
    profile: PublicProfile,
    onAdd: () -> Unit,
    onChat: () -> Unit
) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PresenceAvatar(profile.displayName, profile.avatarColorHex, profile.online, 44.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(profile.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "@${profile.username} ${if (profile.phoneMasked.isNotBlank()) "• ${profile.phoneMasked}" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onAdd) {
                Icon(Icons.Default.PersonAdd, contentDescription = "Add contact", tint = AquaTeal)
            }
            IconButton(onClick = onChat) {
                Icon(Icons.Default.Chat, contentDescription = "Open chat", tint = ElectricIndigo)
            }
        }
    }
}
