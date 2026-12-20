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
import com.example.core.CountryCodes
import com.example.core.UiState
import com.example.data.local.FriendRequestEntity
import com.example.model.ContactEntry
import com.example.model.DevicePhoneContact
import com.example.model.PublicProfile
import com.example.model.UserPrivate
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

private enum class FriendsTabFilter { FRIENDS, INCOMING, SENT }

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
    incomingRequests: List<FriendRequestEntity> = emptyList(),
    outgoingRequests: List<FriendRequestEntity> = emptyList(),
    onSearchGlobal: (String) -> Unit,
    onOpenQrDiscovery: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditProfile: () -> Unit,
    onToggleTheme: (UserPrivate) -> Unit,
    onUpdatePrivacy: (String, String) -> Unit,
    onAddContact: (PublicProfile) -> Unit,
    onSendFriendRequest: (PublicProfile) -> Unit = {},
    onAcceptFriendRequest: (FriendRequestEntity) -> Unit = {},
    onRespondFriendRequest: (FriendRequestEntity, String) -> Unit = { _, _ -> },
    onRemoveFriend: (String, String) -> Unit = { _, _ -> },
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
    var friendFilterQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(FriendsTabFilter.FRIENDS) }
    var selectedFriendProfile by remember { mutableStateOf<ContactEntry?>(null) }
    var reportTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reportReason by remember { mutableStateOf("Spam or Harassment") }
    var reportDetails by remember { mutableStateOf("") }

    selectedFriendProfile?.let { friend ->
        val blocked = myProfile?.blockedUids.orEmpty()
        val isBlocked = friend.contactUid in blocked
        val displayNumber = formatContactNumber(friend)
        AlertDialog(
            onDismissRequest = { selectedFriendProfile = null },
            title = { Text(friend.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(friend.displayName, friend.avatarColorHex, !isBlocked, 52.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("@${friend.username}", style = MaterialTheme.typography.titleSmall, color = AquaTeal)
                            if (displayNumber.isNotBlank()) {
                                Text(displayNumber, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = if (isBlocked) "Blocked" else "Status: ${friend.friendshipStatus.ifBlank { "FRIEND" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isBlocked) CoralRose else EmeraldLive
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                selectedFriendProfile = null
                                onStartChat(
                                    PublicProfile(
                                        id = friend.contactUid,
                                        userId = friend.contactUid,
                                        username = friend.username,
                                        displayName = friend.displayName,
                                        avatarColorHex = friend.avatarColorHex,
                                        togetherNumber = friend.togetherNumber,
                                        togetherCountryIso = friend.togetherCountryIso,
                                        togetherCountryDialCode = friend.togetherCountryDialCode
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Chat") }
                        OutlinedButton(
                            onClick = {
                                selectedFriendProfile = null
                                onCallContact(friend.contactUid, friend.displayName, false)
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Audio") }
                        OutlinedButton(
                            onClick = {
                                selectedFriendProfile = null
                                onCallContact(friend.contactUid, friend.displayName, true)
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("Video") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val uid = friend.contactUid
                    val name = friend.displayName
                    selectedFriendProfile = null
                    onRemoveFriend(uid, name)
                }) { Text("Remove Friend", color = CoralRose) }
            },
            dismissButton = {
                TextButton(onClick = { selectedFriendProfile = null }) { Text("Close") }
            }
        )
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

    val allContacts = (contactsState as? UiState.Success)?.data.orEmpty()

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
                    Text("Friends & Identity", style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Nearby LAN: $lanPeersCount • Together # Identity",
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

        // My Identity & Privacy Quick Card
        if (myProfile != null) {
            item {
                val myQualified = if (myProfile.togetherNumber.length == 10) {
                    CountryCodes.formatQualified(
                        myProfile.togetherCountryIso,
                        myProfile.togetherCountryDialCode,
                        myProfile.togetherNumber
                    )
                } else "Pending"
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
                                text = "@${myProfile.username} • $myQualified",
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

                    Spacer(modifier = Modifier.height(10.dp))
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
                }
            }
        }

        // Global Together Number Search & Friend Request
        item {
            GlassCard {
                Text("Find by Together Number", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Search country-qualified Together Number (e.g. +92 1234567890) or @username — no mobile contacts required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Together # or @username...") },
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
                            val handle = myProfile?.username?.let { "@$it" } ?: "me"
                            val tn = myProfile?.togetherNumber?.takeIf { it.isNotBlank() }?.let { " (#$it)" }.orEmpty()
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Join me on TOGETHER — E2EE chat, Dual Screen Mode, and Watch Together. Find me as $handle$tn!"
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
                val isFriend = allContacts.any { it.contactUid == profile.userId }
                val isPendingOut = outgoingRequests.any { it.receiverUid == profile.userId }
                DirectoryProfileRow(
                    profile = profile,
                    isSelf = profile.userId == currentUserId,
                    isAlreadyFriend = isFriend,
                    isRequestSent = isPendingOut,
                    onSendRequest = { onSendFriendRequest(profile) },
                    onChat = { onStartChat(profile) }
                )
            }
        }

        // Friends / Incoming Requests / Sent Requests Tab Chips
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = activeFilter == FriendsTabFilter.FRIENDS,
                    onClick = { activeFilter = FriendsTabFilter.FRIENDS },
                    label = { Text("Friends (${allContacts.size})") },
                    modifier = Modifier.testTag("friends_filter_friends")
                )
                FilterChip(
                    selected = activeFilter == FriendsTabFilter.INCOMING,
                    onClick = { activeFilter = FriendsTabFilter.INCOMING },
                    label = {
                        Text(
                            text = if (incomingRequests.isNotEmpty()) "Incoming (${incomingRequests.size})" else "Incoming",
                            color = if (incomingRequests.isNotEmpty() && activeFilter != FriendsTabFilter.INCOMING) AmberGold else ColorUnspecifiedOrCurrent
                        )
                    },
                    modifier = Modifier.testTag("friends_filter_incoming")
                )
                FilterChip(
                    selected = activeFilter == FriendsTabFilter.SENT,
                    onClick = { activeFilter = FriendsTabFilter.SENT },
                    label = { Text("Sent (${outgoingRequests.size})") },
                    modifier = Modifier.testTag("friends_filter_sent")
                )
            }
        }

        when (activeFilter) {
            FriendsTabFilter.INCOMING -> {
                if (incomingRequests.isEmpty()) {
                    item {
                        GlassCard {
                            Text(
                                text = "No pending friend requests right now.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(incomingRequests, key = { "in_${it.requestId}" }) { req ->
                        GlassCard(accentBorder = AmberGold.copy(alpha = 0.5f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PresenceAvatar(req.senderName, req.senderAvatarColorHex, true, 46.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.senderName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = req.senderQualifiedDisplay.ifBlank { "@${req.senderUsername}" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AquaTeal
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = { onAcceptFriendRequest(req) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("accept_request_${req.requestId}")
                                ) { Text("Accept") }
                                OutlinedButton(
                                    onClick = { onRespondFriendRequest(req, "REJECTED") },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("reject_request_${req.requestId}")
                                ) { Text("Reject") }
                                TextButton(
                                    onClick = { onRespondFriendRequest(req, "IGNORED") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Ignore") }
                                TextButton(
                                    onClick = { onRespondFriendRequest(req, "BLOCKED") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Block", color = CoralRose) }
                            }
                        }
                    }
                }
            }

            FriendsTabFilter.SENT -> {
                if (outgoingRequests.isEmpty()) {
                    item {
                        GlassCard {
                            Text(
                                text = "No sent friend requests pending.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(outgoingRequests, key = { "out_${it.requestId}" }) { req ->
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PresenceAvatar(
                                    req.receiverName.ifBlank { req.receiverUsername },
                                    "#6366F1",
                                    false,
                                    44.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.receiverName.ifBlank { req.receiverUsername }, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${req.receiverQualifiedDisplay.ifBlank { "@${req.receiverUsername}" }} • Pending",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmberGold
                                    )
                                }
                                TextButton(
                                    onClick = { onRespondFriendRequest(req, "CANCELLED") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Cancel", color = CoralRose) }
                            }
                        }
                    }
                }
            }

            FriendsTabFilter.FRIENDS -> {
                if (allContacts.isNotEmpty()) {
                    item {
                        OutlinedTextField(
                            value = friendFilterQuery,
                            onValueChange = { friendFilterQuery = it },
                            placeholder = { Text("Filter friends by name, @handle, or #...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("friends_local_filter_input")
                        )
                    }
                }

                when (contactsState) {
                    UiState.Loading -> item { CircularProgressIndicator() }
                    is UiState.Error -> item {
                        Text(contactsState.message, color = MaterialTheme.colorScheme.error)
                    }
                    is UiState.Success -> {
                        val blocked = myProfile?.blockedUids.orEmpty()
                        val filtered = if (friendFilterQuery.isBlank()) {
                            contactsState.data
                        } else {
                            val q = friendFilterQuery.trim()
                            contactsState.data.filter { c ->
                                c.displayName.contains(q, ignoreCase = true) ||
                                    c.username.contains(q, ignoreCase = true) ||
                                    c.togetherNumber.contains(q) ||
                                    c.phoneLabel.contains(q, ignoreCase = true)
                            }
                        }
                        if (filtered.isEmpty()) {
                            item {
                                Text(
                                    text = if (friendFilterQuery.isBlank()) {
                                        "No friends yet. Search by Together Number above and send a friend request."
                                    } else {
                                        "No friends match \"$friendFilterQuery\"."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(filtered, key = { it.contactUid }) { contact ->
                                val isBlocked = contact.contactUid in blocked
                                var menuOpen by remember { mutableStateOf(false) }
                                val numLabel = formatContactNumber(contact)
                                GlassCard(
                                    modifier = Modifier.clickable { selectedFriendProfile = contact }
                                ) {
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
                                                text = "@${contact.username}" +
                                                    (if (numLabel.isNotBlank()) " • $numLabel" else "") +
                                                    (if (isBlocked) " • Blocked" else ""),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isBlocked) CoralRose else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { onToggleFavorite(contact) }) {
                                            Icon(
                                                imageVector = if (contact.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                                contentDescription = "Favorite friend",
                                                tint = if (contact.favorite) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onCallContact(contact.contactUid, contact.displayName, false) }) {
                                            Icon(Icons.Default.Call, contentDescription = "Audio call", tint = AquaTeal)
                                        }
                                        IconButton(onClick = { onCallContact(contact.contactUid, contact.displayName, true) }) {
                                            Icon(Icons.Default.Videocam, contentDescription = "Video call", tint = ElectricIndigo)
                                        }
                                        Box {
                                            IconButton(onClick = { menuOpen = true }) {
                                                Icon(Icons.Default.MoreVert, contentDescription = "More friend actions")
                                            }
                                            DropdownMenu(
                                                expanded = menuOpen,
                                                onDismissRequest = { menuOpen = false }
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("View Profile") },
                                                    leadingIcon = { Icon(Icons.Default.Contacts, contentDescription = null) },
                                                    onClick = {
                                                        menuOpen = false
                                                        selectedFriendProfile = contact
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Start Chat") },
                                                    leadingIcon = { Icon(Icons.Default.Chat, contentDescription = null, tint = ElectricIndigo) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onStartChat(
                                                            PublicProfile(
                                                                id = contact.contactUid,
                                                                userId = contact.contactUid,
                                                                username = contact.username,
                                                                displayName = contact.displayName,
                                                                avatarColorHex = contact.avatarColorHex,
                                                                togetherNumber = contact.togetherNumber,
                                                                togetherCountryIso = contact.togetherCountryIso,
                                                                togetherCountryDialCode = contact.togetherCountryDialCode
                                                            )
                                                        )
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Remove Friend") },
                                                    leadingIcon = { Icon(Icons.Default.Block, contentDescription = null, tint = AmberGold) },
                                                    onClick = {
                                                        menuOpen = false
                                                        onRemoveFriend(contact.contactUid, contact.displayName)
                                                    }
                                                )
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
            }
        }

        // Global Directory Preview (Together Number identity only — no phone book sync)
        val others = directoryUsers.filter { it.userId != currentUserId }
        if (others.isNotEmpty()) {
            item {
                Text("Global TOGETHER Directory", style = MaterialTheme.typography.titleMedium)
            }
            items(others, key = { "dir_${it.userId}" }) { profile ->
                val isFriend = allContacts.any { it.contactUid == profile.userId }
                val isPendingOut = outgoingRequests.any { it.receiverUid == profile.userId }
                DirectoryProfileRow(
                    profile = profile,
                    isSelf = false,
                    isAlreadyFriend = isFriend,
                    isRequestSent = isPendingOut,
                    onSendRequest = { onSendFriendRequest(profile) },
                    onChat = { onStartChat(profile) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

private val ColorUnspecifiedOrCurrent = androidx.compose.ui.graphics.Color.Unspecified

private fun formatContactNumber(contact: ContactEntry): String {
    return when {
        contact.togetherNumber.length == 10 ->
            CountryCodes.formatQualified(contact.togetherCountryIso, contact.togetherCountryDialCode, contact.togetherNumber)
        contact.phoneLabel.isNotBlank() -> contact.phoneLabel
        else -> ""
    }
}

@Composable
private fun DirectoryProfileRow(
    profile: PublicProfile,
    isSelf: Boolean,
    isAlreadyFriend: Boolean,
    isRequestSent: Boolean,
    onSendRequest: () -> Unit,
    onChat: () -> Unit
) {
    val qualifiedLabel = if (profile.togetherNumber.length == 10) {
        CountryCodes.formatQualified(
            profile.togetherCountryIso.ifBlank { "PK" },
            profile.togetherCountryDialCode.ifBlank { "+92" },
            profile.togetherNumber
        )
    } else ""

    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PresenceAvatar(profile.displayName, profile.avatarColorHex, profile.online, 44.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(profile.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "@${profile.username}" + (if (qualifiedLabel.isNotBlank()) " • $qualifiedLabel" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isSelf && !isAlreadyFriend) {
                Button(
                    onClick = onSendRequest,
                    enabled = !isRequestSent,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("send_friend_request_${profile.userId}")
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = "Send friend request", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isRequestSent) "Sent" else "Add Friend", style = MaterialTheme.typography.labelSmall)
                }
            }
            IconButton(onClick = onChat) {
                Icon(Icons.Default.Chat, contentDescription = "Open chat", tint = ElectricIndigo)
            }
        }
    }
}
