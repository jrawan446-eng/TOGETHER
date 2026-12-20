package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.UiState
import com.example.model.ContactEntry
import com.example.model.PublicProfile
import com.example.model.StatusUpdate
import com.example.model.UserPrivate
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.components.parseHexColorSafe
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.ObsidianDeep
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val STATUS_BG_COLORS = listOf(
    "#6366F1",
    "#14B8A6",
    "#F43F5E",
    "#F59E0B",
    "#8B5CF6",
    "#0F172A"
)

private val STATUS_REACTIONS = listOf("❤️", "🔥", "😂", "👏", "😮")

data class StatusAuthorGroup(
    val authorUid: String,
    val authorName: String,
    val authorUsername: String,
    val authorAvatarColorHex: String,
    val items: List<StatusUpdate>,
    val hasUnviewed: Boolean
)

data class StatusViewerInfo(
    val uid: String,
    val displayName: String,
    val subtitle: String
)

fun groupStatusesByAuthor(
    statuses: List<StatusUpdate>,
    currentUserId: String,
    contactUids: Set<String>,
    blockedUids: Set<String>
): List<StatusAuthorGroup> {
    val visible = statuses.filter { st ->
        when {
            st.authorUid == currentUserId -> true
            st.authorUid in blockedUids -> false
            st.visibility == "EVERYONE" -> true
            st.visibility == "CONTACTS" -> st.authorUid in contactUids
            st.visibility == "CONTACTS_EXCEPT" ->
                st.authorUid in contactUids && currentUserId !in st.excludedUids
            st.visibility == "ONLY_SHARE_WITH" ->
                currentUserId in st.allowedUids
            else -> st.authorUid in contactUids
        }
    }
    return visible.groupBy { it.authorUid }
        .map { (uid, list) ->
            val sorted = list.sortedBy { it.createdAt?.seconds ?: 0L }
            val latest = sorted.last()
            val unviewed = uid != currentUserId && sorted.any { currentUserId !in it.viewerUids }
            StatusAuthorGroup(
                authorUid = uid,
                authorName = latest.authorName.ifBlank { "Member" },
                authorUsername = latest.authorUsername,
                authorAvatarColorHex = latest.authorAvatarColorHex,
                items = sorted,
                hasUnviewed = unviewed
            )
        }
        .sortedWith(
            compareByDescending<StatusAuthorGroup> { it.authorUid == currentUserId }
                .thenByDescending { it.hasUnviewed }
                .thenByDescending { it.items.lastOrNull()?.createdAt?.seconds ?: 0L }
        )
}

fun resolveStatusViewers(
    status: StatusUpdate,
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>
): List<StatusViewerInfo> {
    val contactByUid = contacts.associateBy { it.contactUid }
    val dirByUid = directoryUsers.associateBy { it.userId }
    val entryByUid = mutableMapOf<String, Pair<String, Long>>()

    status.viewerEntries.forEach { raw ->
        val parts = raw.split("|")
        if (parts.isNotEmpty() && parts[0].isNotBlank()) {
            val uid = parts[0]
            val name = parts.getOrNull(1)?.ifBlank { null } ?: ""
            val ts = parts.getOrNull(2)?.toLongOrNull() ?: 0L
            entryByUid[uid] = name to ts
        }
    }

    val allUids = (status.viewerUids + entryByUid.keys).distinct()
    val timeFormatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return allUids.map { uid ->
        val entry = entryByUid[uid]
        val contact = contactByUid[uid]
        val profile = dirByUid[uid]
        val resolvedName = entry?.first?.ifBlank { null }
            ?: contact?.displayName?.ifBlank { null }
            ?: profile?.displayName?.ifBlank { null }
            ?: "Together Member"
        val handle = contact?.username?.ifBlank { null } ?: profile?.username?.ifBlank { null }
        val viewedAt = entry?.second?.takeIf { it > 0L }?.let { "Viewed ${timeFormatter.format(Date(it))}" }
            ?: "Viewed status"
        val subtitle = if (handle != null) "@$handle • $viewedAt" else viewedAt
        StatusViewerInfo(uid = uid, displayName = resolvedName, subtitle = subtitle)
    }
}

@Composable
fun StatusTabScreen(
    statusesState: UiState<List<StatusUpdate>>,
    myProfile: UserPrivate?,
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>,
    currentUserId: String,
    myDisplayName: String,
    onOpenUpload: (initialMode: String) -> Unit,
    onOpenGroup: (StatusAuthorGroup) -> Unit,
    onOpenPrivacy: () -> Unit,
    onDeleteStatus: (String) -> Unit
) {
    var inspectedViewersStatus by remember { mutableStateOf<StatusUpdate?>(null) }
    var showMyUpdatesList by remember { mutableStateOf(false) }

    val statusList = (statusesState as? UiState.Success)?.data.orEmpty()
    val blockedSet = remember(myProfile?.blockedUids) { myProfile?.blockedUids.orEmpty().toSet() }
    val contactSet = remember(contacts) { contacts.map { it.contactUid }.toSet() }
    val groups = remember(statusList, currentUserId, contactSet, blockedSet) {
        groupStatusesByAuthor(statusList, currentUserId, contactSet, blockedSet)
    }

    val myGroup = remember(groups, currentUserId) { groups.firstOrNull { it.authorUid == currentUserId } }
    val recentGroups = remember(groups, currentUserId) {
        groups.filter { it.authorUid != currentUserId && it.hasUnviewed }
    }
    val viewedGroups = remember(groups, currentUserId) {
        groups.filter { it.authorUid != currentUserId && !it.hasUnviewed }
    }

    if (inspectedViewersStatus != null) {
        val liveMatch = statusList.firstOrNull { it.id == inspectedViewersStatus?.id } ?: inspectedViewersStatus!!
        StatusViewersDialog(
            status = liveMatch,
            contacts = contacts,
            directoryUsers = directoryUsers,
            onDismiss = { inspectedViewersStatus = null }
        )
    }

    val privacyLabel = remember(myProfile) {
        formatPrivacySummary(
            mode = myProfile?.statusPrivacyMode ?: "CONTACTS",
            excludedCount = myProfile?.statusExcludedUids?.size ?: 0,
            allowedCount = myProfile?.statusAllowedUids?.size ?: 0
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
                        text = "Status",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Text(
                        text = "24-hour photos, videos & text updates",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onOpenPrivacy,
                    modifier = Modifier.testTag("status_privacy_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AdminPanelSettings,
                        contentDescription = null,
                        tint = AquaTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Privacy")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Audience & Privacy Summary Strip
            Surface(
                onClick = onOpenPrivacy,
                shape = RoundedCornerShape(14.dp),
                color = ElectricIndigo.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("status_audience_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = AquaTeal,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = privacyLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Manage",
                        style = MaterialTheme.typography.labelMedium,
                        color = AquaTeal
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                statusesState is UiState.Loading && statusList.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                statusesState is UiState.Error && statusList.isEmpty() -> {
                    GlassCard(accentBorder = MaterialTheme.colorScheme.error) {
                        Text(
                            text = statusesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 128.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. My Status Card
                        item(key = "my_status_card") {
                            val totalViews = myGroup?.items?.sumOf { it.viewerUids.size } ?: 0
                            GlassCard(
                                accentBorder = if (myGroup != null) AquaTeal.copy(alpha = 0.65f) else null,
                                onClick = {
                                    if (myGroup != null) onOpenGroup(myGroup) else onOpenUpload("IMAGE")
                                },
                                modifier = Modifier.testTag("my_status_card")
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(contentAlignment = Alignment.Center) {
                                            SegmentedStatusRing(
                                                segmentCount = myGroup?.items?.size ?: 0,
                                                unviewed = myGroup != null,
                                                size = 58.dp
                                            )
                                            PresenceAvatar(
                                                name = myDisplayName,
                                                colorHex = myProfile?.avatarColorHex ?: "#6366F1",
                                                online = false,
                                                size = 48.dp
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(AquaTeal)
                                                    .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Add,
                                                    contentDescription = "Add status",
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "My Status",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (myGroup != null) {
                                                    "${myGroup.items.size} active update${if (myGroup.items.size > 1) "s" else ""} • $totalViews view${if (totalViews == 1) "" else "s"}"
                                                } else {
                                                    "Tap to share a photo, video, or text update"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (myGroup != null) {
                                            TextButton(
                                                onClick = { showMyUpdatesList = !showMyUpdatesList },
                                                modifier = Modifier.testTag("toggle_my_updates_button")
                                            ) {
                                                Text(if (showMyUpdatesList) "Hide" else "Viewers")
                                            }
                                        }
                                    }

                                    // Quick Post Format Buttons (Photo, Video, Text)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StatusQuickActionPill(
                                            icon = Icons.Default.AddAPhoto,
                                            label = "Photo",
                                            accent = AquaTeal,
                                            onClick = { onOpenUpload("IMAGE") },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("status_post_photo_button")
                                        )
                                        StatusQuickActionPill(
                                            icon = Icons.Default.Videocam,
                                            label = "Video",
                                            accent = ElectricIndigo,
                                            onClick = { onOpenUpload("VIDEO") },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("status_post_video_button")
                                        )
                                        StatusQuickActionPill(
                                            icon = Icons.Default.TextFields,
                                            label = "Text",
                                            accent = CoralRose,
                                            onClick = { onOpenUpload("TEXT") },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("status_post_text_button")
                                        )
                                    }
                                }
                            }
                        }

                        // Expanded My Updates + Who Viewed Breakdown
                        if (myGroup != null && showMyUpdatesList) {
                            item(key = "my_updates_header") {
                                Text(
                                    text = "My Updates (${myGroup.items.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AquaTeal
                                )
                            }
                            items(myGroup.items, key = { "mine_${it.id}" }) { status ->
                                MyStatusUpdateRow(
                                    status = status,
                                    onOpenViewer = { onOpenGroup(myGroup) },
                                    onInspectViewers = { inspectedViewersStatus = status },
                                    onDelete = { onDeleteStatus(status.id) }
                                )
                            }
                        }

                        // 2. Recent Updates (Unviewed)
                        if (recentGroups.isNotEmpty()) {
                            item(key = "recent_updates_header") {
                                Text(
                                    text = "Recent updates",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AquaTeal,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(recentGroups, key = { "recent_${it.authorUid}" }) { group ->
                                ContactStatusGroupRow(
                                    group = group,
                                    unviewed = true,
                                    onClick = { onOpenGroup(group) }
                                )
                            }
                        }

                        // 3. Viewed Updates
                        if (viewedGroups.isNotEmpty()) {
                            item(key = "viewed_updates_header") {
                                Text(
                                    text = "Viewed updates",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(viewedGroups, key = { "viewed_${it.authorUid}" }) { group ->
                                ContactStatusGroupRow(
                                    group = group,
                                    unviewed = false,
                                    onClick = { onOpenGroup(group) }
                                )
                            }
                        }

                        // 4. Empty Contact Updates Guidance
                        if (recentGroups.isEmpty() && viewedGroups.isEmpty()) {
                            item(key = "empty_contact_statuses") {
                                GlassCard {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        horizontalAlignment = Alignment.Start
                                    ) {
                                        Text(
                                            text = "No contact updates yet",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "When your contacts post photos, videos, or text updates, they appear here for 24 hours.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dual WhatsApp-style Floating Action Buttons (Text + Camera/Media)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SmallFloatingActionButton(
                onClick = { onOpenUpload("TEXT") },
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = AquaTeal,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("status_fab_text")
            ) {
                Icon(Icons.Default.Edit, contentDescription = "Post text status")
            }
            FloatingActionButton(
                onClick = { onOpenUpload("IMAGE") },
                containerColor = AquaTeal,
                contentColor = Color.Black,
                modifier = Modifier.testTag("status_fab_media")
            ) {
                Icon(Icons.Default.AddAPhoto, contentDescription = "Post photo or video status")
            }
        }
    }
}

@Composable
private fun StatusQuickActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.14f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1)
        }
    }
}

@Composable
private fun MyStatusUpdateRow(
    status: StatusUpdate,
    onOpenViewer: () -> Unit,
    onInspectViewers: () -> Unit,
    onDelete: () -> Unit
) {
    val timeText = remember(status.createdAt) { formatRelativeOrClock(status.createdAt?.toDate()) }
    val typeBadge = when (status.mediaType) {
        "VIDEO" -> "Video"
        "IMAGE" -> "Photo"
        else -> "Text"
    }
    GlassCard(
        onClick = onOpenViewer,
        modifier = Modifier.testTag("my_status_item_${status.id}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(parseHexColorSafe(status.bgColorHex)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (status.mediaType) {
                        "VIDEO" -> Icons.Default.Videocam
                        "IMAGE" -> Icons.Default.Image
                        else -> Icons.Default.TextFields
                    },
                    contentDescription = typeBadge,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = status.caption.ifBlank { "$typeBadge status" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$typeBadge • $timeText • ${formatVisibilityShort(status.visibility)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onInspectViewers,
                shape = RoundedCornerShape(12.dp),
                color = AquaTeal.copy(alpha = 0.16f),
                modifier = Modifier.testTag("status_item_viewers_${status.id}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = "Viewers", tint = AquaTeal, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${status.viewerUids.size}", style = MaterialTheme.typography.labelLarge, color = AquaTeal)
                }
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("my_status_delete_${status.id}")
            ) {
                Icon(Icons.Default.Delete, contentDescription = "Delete status", tint = CoralRose)
            }
        }
    }
}

@Composable
private fun ContactStatusGroupRow(
    group: StatusAuthorGroup,
    unviewed: Boolean,
    onClick: () -> Unit
) {
    val latest = group.items.last()
    val timeText = remember(latest.createdAt) { formatRelativeOrClock(latest.createdAt?.toDate()) }
    val kindLabel = when (latest.mediaType) {
        "VIDEO" -> "Video"
        "IMAGE" -> "Photo"
        else -> "Text"
    }

    GlassCard(
        accentBorder = if (unviewed) AquaTeal.copy(alpha = 0.45f) else null,
        onClick = onClick,
        modifier = Modifier.testTag("status_contact_row_${group.authorUid}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                SegmentedStatusRing(
                    segmentCount = group.items.size,
                    unviewed = unviewed,
                    size = 56.dp
                )
                PresenceAvatar(
                    name = group.authorName,
                    colorHex = group.authorAvatarColorHex,
                    online = unviewed,
                    size = 46.dp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.authorName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unviewed) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("$kindLabel • $timeText")
                        if (latest.caption.isNotBlank()) {
                            append(" • ${latest.caption}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (group.items.size > 1) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (unviewed) AquaTeal.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "${group.items.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (unviewed) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedStatusRing(
    segmentCount: Int,
    unviewed: Boolean,
    size: Dp
) {
    val activeColor = AquaTeal
    val secondaryColor = ElectricIndigo
    val mutedColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    Canvas(modifier = Modifier.size(size)) {
        val strokePx = 2.6.dp.toPx()
        val count = segmentCount.coerceAtLeast(1)
        val gapDeg = if (count > 1) 8f else 0f
        val sweep = (360f - gapDeg * count) / count
        for (i in 0 until count) {
            val startAngle = -90f + i * (sweep + gapDeg)
            if (segmentCount == 0) {
                drawArc(
                    color = mutedColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                break
            } else if (unviewed) {
                drawArc(
                    brush = Brush.linearGradient(listOf(activeColor, secondaryColor)),
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            } else {
                drawArc(
                    color = mutedColor,
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
    }
}

@Composable
fun UploadStatusDialog(
    initialMediaMode: String = "TEXT",
    defaultVisibility: String = "CONTACTS",
    defaultExcludedUids: List<String> = emptyList(),
    defaultAllowedUids: List<String> = emptyList(),
    contacts: List<ContactEntry> = emptyList(),
    isUploading: Boolean = false,
    uploadError: String? = null,
    onPost: (
        idempotencyKey: String,
        caption: String,
        mediaType: String,
        imageBase64: String,
        videoUri: String,
        videoDurationMs: Long,
        bgColorHex: String,
        visibility: String,
        allowedUids: List<String>,
        excludedUids: List<String>
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val idempotencyKey = remember { "st_${java.util.UUID.randomUUID().toString().replace("-", "").take(14)}" }
    var mediaMode by remember(initialMediaMode) { mutableStateOf(initialMediaMode) }
    var caption by remember { mutableStateOf("") }
    var bgColorHex by remember { mutableStateOf(STATUS_BG_COLORS.first()) }
    var visibility by remember(defaultVisibility) { mutableStateOf(defaultVisibility) }
    val excludedUids = remember(defaultExcludedUids) { mutableStateListOf<String>().apply { addAll(defaultExcludedUids) } }
    val allowedUids = remember(defaultAllowedUids) { mutableStateListOf<String>().apply { addAll(defaultAllowedUids) } }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var encodedImage by remember { mutableStateOf("") }
    var selectedVideoUri by remember { mutableStateOf("") }
    var videoDurationMs by remember { mutableStateOf(0L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val pair = encodeStatusPhoto(context, uri)
            if (pair != null) {
                mediaMode = "IMAGE"
                selectedBitmap = pair.first
                encodedImage = pair.second
                selectedVideoUri = ""
                videoDurationMs = 0L
                errorMsg = null
            } else {
                errorMsg = "Could not load selected photo."
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Photo Picker temporary grants may not support persistable flag; thumbnail still extracted.
            }
            val extracted = extractVideoThumbnailAndDuration(context, uri)
            mediaMode = "VIDEO"
            selectedBitmap = extracted.first
            encodedImage = extracted.second
            selectedVideoUri = uri.toString()
            videoDurationMs = extracted.third
            errorMsg = null
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        title = { Text("Share Status Update") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Media Type Switcher
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = mediaMode == "TEXT",
                            onClick = {
                                mediaMode = "TEXT"
                                selectedBitmap = null
                                encodedImage = ""
                                selectedVideoUri = ""
                                videoDurationMs = 0L
                            },
                            label = { Text("Text") },
                            modifier = Modifier.testTag("status_mode_text")
                        )
                    }
                    item {
                        FilterChip(
                            selected = mediaMode == "IMAGE",
                            onClick = {
                                mediaMode = "IMAGE"
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            label = { Text("Photo") },
                            modifier = Modifier.testTag("status_mode_photo")
                        )
                    }
                    item {
                        FilterChip(
                            selected = mediaMode == "VIDEO",
                            onClick = {
                                mediaMode = "VIDEO"
                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            label = { Text("Video") },
                            modifier = Modifier.testTag("status_mode_video")
                        )
                    }
                }

                // Live Preview Card
                val previewBg = parseHexColorSafe(bgColorHex)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(155.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(listOf(previewBg, previewBg.copy(alpha = 0.72f)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selectedBitmap != null) {
                        Image(
                            bitmap = selectedBitmap!!.asImageBitmap(),
                            contentDescription = "Selected status preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                    }
                    if (mediaMode == "VIDEO" && selectedVideoUri.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = formatDurationMs(videoDurationMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    }
                    Text(
                        text = caption.ifBlank {
                            when (mediaMode) {
                                "VIDEO" -> if (selectedVideoUri.isNotBlank()) "Video ready • Add optional caption" else "Tap Pick Video below"
                                "IMAGE" -> if (selectedBitmap != null) "Add an optional caption..." else "Tap Pick Photo below"
                                else -> "Type your status update..."
                            }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                    if (selectedBitmap != null || selectedVideoUri.isNotBlank()) {
                        IconButton(
                            onClick = {
                                selectedBitmap = null
                                encodedImage = ""
                                selectedVideoUri = ""
                                videoDurationMs = 0L
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear media", tint = Color.White)
                        }
                    }
                }

                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it.take(280) },
                    label = { Text("Status Caption") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("status_caption_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("status_pick_photo_button")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick Photo")
                    }
                    OutlinedButton(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        modifier = Modifier.testTag("status_pick_video_button")
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick Video")
                    }
                }

                Text("Backdrop Color", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(STATUS_BG_COLORS) { hex ->
                        val color = parseHexColorSafe(hex)
                        Surface(
                            onClick = { bgColorHex = hex },
                            shape = CircleShape,
                            color = color,
                            border = if (bgColorHex == hex) {
                                androidx.compose.foundation.BorderStroke(2.5.dp, AquaTeal)
                            } else null,
                            modifier = Modifier.size(48.dp)
                        ) {}
                    }
                }

                Text("Audience Privacy", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = visibility == "CONTACTS",
                            onClick = { visibility = "CONTACTS" },
                            label = { Text("My Contacts") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = visibility == "CONTACTS_EXCEPT",
                            onClick = { visibility = "CONTACTS_EXCEPT" },
                            label = { Text("Except...") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = visibility == "ONLY_SHARE_WITH",
                            onClick = { visibility = "ONLY_SHARE_WITH" },
                            label = { Text("Only Share With...") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = visibility == "EVERYONE",
                            onClick = { visibility = "EVERYONE" },
                            label = { Text("Everyone") }
                        )
                    }
                }

                if ((visibility == "CONTACTS_EXCEPT" || visibility == "ONLY_SHARE_WITH") && contacts.isNotEmpty()) {
                    val targetList = if (visibility == "CONTACTS_EXCEPT") excludedUids else allowedUids
                    Text(
                        text = if (visibility == "CONTACTS_EXCEPT") "Hide from selected contacts:" else "Share only with selected contacts:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        contacts.take(12).forEach { contact ->
                            val checked = contact.contactUid in targetList
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) targetList.remove(contact.contactUid) else targetList.add(contact.contactUid)
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (checked) targetList.remove(contact.contactUid) else targetList.add(contact.contactUid)
                                    }
                                )
                                Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                if (isUploading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.material3.LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("status_upload_progress")
                        )
                        Text(
                            text = "Uploading status securely...",
                            style = MaterialTheme.typography.bodySmall,
                            color = AquaTeal
                        )
                    }
                }

                val displayError = uploadError ?: errorMsg
                if (!displayError.isNullOrBlank()) {
                    Text(displayError, style = MaterialTheme.typography.bodySmall, color = CoralRose)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isUploading,
                onClick = {
                    if (isUploading) return@Button
                    if (caption.isBlank() && encodedImage.isBlank() && selectedVideoUri.isBlank()) {
                        errorMsg = "Enter text or pick a photo/video."
                        return@Button
                    }
                    if (visibility == "ONLY_SHARE_WITH" && allowedUids.isEmpty() && contacts.isNotEmpty()) {
                        errorMsg = "Select at least one contact to share with."
                        return@Button
                    }
                    errorMsg = null
                    val resolvedType = when {
                        selectedVideoUri.isNotBlank() -> "VIDEO"
                        encodedImage.isNotBlank() -> "IMAGE"
                        else -> "TEXT"
                    }
                    onPost(
                        idempotencyKey,
                        caption,
                        resolvedType,
                        encodedImage,
                        selectedVideoUri,
                        videoDurationMs,
                        bgColorHex,
                        visibility,
                        if (visibility == "ONLY_SHARE_WITH") allowedUids.toList() else emptyList(),
                        if (visibility == "CONTACTS_EXCEPT") excludedUids.toList() else emptyList()
                    )
                },
                modifier = Modifier.testTag("status_post_confirm_button")
            ) {
                if (isUploading) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Uploading...")
                } else {
                    Text(if (!uploadError.isNullOrBlank()) "Retry Post" else "Post Status")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isUploading, onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun StatusPrivacyDialog(
    currentMode: String,
    currentExcludedUids: List<String>,
    currentAllowedUids: List<String>,
    contacts: List<ContactEntry>,
    onSave: (mode: String, excludedUids: List<String>, allowedUids: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedMode by remember(currentMode) { mutableStateOf(currentMode) }
    val excluded = remember(currentExcludedUids) { mutableStateListOf<String>().apply { addAll(currentExcludedUids) } }
    val allowed = remember(currentAllowedUids) { mutableStateListOf<String>().apply { addAll(currentAllowedUids) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Status Privacy") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Who can see my status updates",
                    style = MaterialTheme.typography.labelLarge,
                    color = AquaTeal
                )
                listOf(
                    Triple("CONTACTS", "My contacts", "Share with all your saved TOGETHER contacts"),
                    Triple("CONTACTS_EXCEPT", "My contacts except...", "Hide your status from selected contacts"),
                    Triple("ONLY_SHARE_WITH", "Only share with...", "Share only with the contacts you pick"),
                    Triple("EVERYONE", "Everyone", "Visible to people connected in TOGETHER")
                ).forEach { (mode, title, subtitle) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedMode = mode }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                            .testTag("privacy_mode_${mode.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (selectedMode == "CONTACTS_EXCEPT" || selectedMode == "ONLY_SHARE_WITH") {
                    val activeList = if (selectedMode == "CONTACTS_EXCEPT") excluded else allowed
                    Text(
                        text = if (selectedMode == "CONTACTS_EXCEPT") {
                            "Select contacts to exclude (${excluded.size} selected):"
                        } else {
                            "Select contacts to share with (${allowed.size} selected):"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricIndigo
                    )
                    if (contacts.isEmpty()) {
                        Text(
                            text = "Add contacts in the Contacts tab to customize specific people.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        contacts.forEach { contact ->
                            val checked = contact.contactUid in activeList
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) activeList.remove(contact.contactUid) else activeList.add(contact.contactUid)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (checked) activeList.remove(contact.contactUid) else activeList.add(contact.contactUid)
                                    }
                                )
                                PresenceAvatar(contact.displayName, contact.avatarColorHex, false, 32.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(contact.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                Text(
                    text = "Changes to your privacy settings won't affect status updates you've already posted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(selectedMode, excluded.toList(), allowed.toList()) },
                modifier = Modifier.testTag("save_status_privacy_button")
            ) {
                Text("Save Privacy")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun StatusViewersDialog(
    status: StatusUpdate,
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>,
    onDismiss: () -> Unit
) {
    val viewers = remember(status, contacts, directoryUsers) {
        resolveStatusViewers(status, contacts, directoryUsers)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Viewed by ${viewers.size}")
        },
        text = {
            if (viewers.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(32.dp))
                    Text(
                        text = "No one has viewed this status yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(viewers, key = { it.uid }) { viewer ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PresenceAvatar(
                                name = viewer.displayName,
                                colorHex = "#14B8A6",
                                online = false,
                                size = 38.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(viewer.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = viewer.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_viewers_dialog_button")
            ) {
                Text("Done")
            }
        }
    )
}

@Composable
fun StatusViewerOverlay(
    group: StatusAuthorGroup,
    currentUserId: String,
    contacts: List<ContactEntry>,
    directoryUsers: List<PublicProfile>,
    onDismiss: () -> Unit,
    onMarkViewed: (StatusUpdate) -> Unit,
    onReact: (StatusUpdate, String) -> Unit,
    onDelete: (String) -> Unit
) {
    BackHandler(onBack = onDismiss)

    val items = group.items
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var index by remember(group.authorUid) { mutableIntStateOf(0) }
    val safeIndex = index.coerceIn(0, items.lastIndex)
    val current = items[safeIndex]
    var showViewersSheet by remember(current.id) { mutableStateOf(false) }
    var videoPlaybackFailed by remember(current.id) { mutableStateOf(false) }

    if (showViewersSheet) {
        StatusViewersDialog(
            status = current,
            contacts = contacts,
            directoryUsers = directoryUsers,
            onDismiss = { showViewersSheet = false }
        )
    }

    LaunchedEffect(current.id) {
        if (current.authorUid != currentUserId && currentUserId !in current.viewerUids) {
            onMarkViewed(current)
        }
    }

    val decodedBitmap = remember(current.id, current.imageBase64) {
        if (current.imageBase64.isNotBlank()) {
            try {
                val bytes = Base64.decode(current.imageBase64, Base64.NO_WRAP)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    val bg = parseHexColorSafe(current.bgColorHex)
    val timeText = remember(current.createdAt) {
        current.createdAt?.toDate()?.let {
            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(it)
        } ?: "Just now"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Content Stage
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0.72f), ObsidianDeep))
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                current.mediaType == "VIDEO" && current.videoUri.isNotBlank() && !videoPlaybackFailed -> {
                    var videoViewRef by remember(current.id) { mutableStateOf<VideoView?>(null) }
                    DisposableEffect(current.id) {
                        onDispose {
                            try {
                                videoViewRef?.stopPlayback()
                            } catch (_: Exception) {
                            }
                        }
                    }
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                videoViewRef = this
                                setVideoURI(Uri.parse(current.videoUri))
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                                setOnErrorListener { _, _, _ ->
                                    videoPlaybackFailed = true
                                    true
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                decodedBitmap != null -> {
                    Image(
                        bitmap = decodedBitmap.asImageBitmap(),
                        contentDescription = current.caption.ifBlank { "Status media" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (current.mediaType == "VIDEO") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Black.copy(alpha = 0.6f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Videocam, contentDescription = null, tint = AquaTeal)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Video preview (${formatDurationMs(current.videoDurationMs)})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = current.caption.ifBlank { "Status update" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    )
                }
            }

            // Left / Right Story Tap Navigation
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            if (safeIndex > 0) index = safeIndex - 1
                        }
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            if (safeIndex < items.lastIndex) index = safeIndex + 1 else onDismiss()
                        }
                )
            }
        }

        // Top Progress & Author Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items.forEachIndexed { idx, _ ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (idx <= safeIndex) Color.White else Color.White.copy(alpha = 0.3f)
                            )
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PresenceAvatar(
                    name = group.authorName,
                    colorHex = group.authorAvatarColorHex,
                    online = true,
                    size = 40.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(group.authorName, style = MaterialTheme.typography.titleSmall, color = Color.White)
                    Text(
                        text = "$timeText • ${formatVisibilityShort(current.visibility)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                if (items.size > 1) {
                    IconButton(onClick = { if (safeIndex > 0) index = safeIndex - 1 }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous status", tint = Color.White)
                    }
                    IconButton(onClick = { if (safeIndex < items.lastIndex) index = safeIndex + 1 else onDismiss() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next status", tint = Color.White)
                    }
                }
                if (current.authorUid == currentUserId) {
                    IconButton(
                        onClick = {
                            onDelete(current.id)
                            if (items.size <= 1) onDismiss() else index = (safeIndex - 1).coerceAtLeast(0)
                        },
                        modifier = Modifier.testTag("status_delete_button")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete status", tint = CoralRose)
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("status_viewer_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close status viewer", tint = Color.White)
                }
            }
        }

        // Bottom Caption + Views / Reactions
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if ((decodedBitmap != null || current.mediaType == "VIDEO") && current.caption.isNotBlank()) {
                Text(
                    text = current.caption,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White
                )
            }

            if (current.authorUid == currentUserId) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        onClick = { showViewersSheet = true },
                        shape = RoundedCornerShape(16.dp),
                        color = AquaTeal.copy(alpha = 0.2f),
                        modifier = Modifier.testTag("status_viewers_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = "Viewers", tint = AquaTeal, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Viewed by ${current.viewerUids.size} • Tap to see who",
                                style = MaterialTheme.typography.labelLarge,
                                color = AquaTeal
                            )
                        }
                    }
                    if (current.reactionSummary.isNotBlank()) {
                        Text(current.reactionSummary, style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        STATUS_REACTIONS.forEach { emoji ->
                            Surface(
                                onClick = { onReact(current, emoji) },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(emoji, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    if (current.reactionSummary.isNotBlank()) {
                        Text(current.reactionSummary, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    }
                }
            }
        }
    }
}

private fun formatPrivacySummary(mode: String, excludedCount: Int, allowedCount: Int): String {
    return when (mode) {
        "EVERYONE" -> "Status privacy: Everyone on TOGETHER"
        "CONTACTS_EXCEPT" -> "Status privacy: My contacts except $excludedCount"
        "ONLY_SHARE_WITH" -> "Status privacy: Only $allowedCount selected"
        else -> "Status privacy: My contacts"
    }
}

private fun formatVisibilityShort(visibility: String): String {
    return when (visibility) {
        "EVERYONE" -> "Everyone"
        "CONTACTS_EXCEPT" -> "Contacts except..."
        "ONLY_SHARE_WITH" -> "Selected contacts"
        else -> "My contacts"
    }
}

private fun formatRelativeOrClock(date: Date?): String {
    if (date == null) return "Just now"
    val diffMs = (System.currentTimeMillis() - date.time).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    return when {
        mins < 1L -> "Just now"
        mins < 60L -> "${mins}m ago"
        else -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
    }
}

private fun formatDurationMs(durationMs: Long): String {
    val totalSecs = (durationMs / 1000L).coerceAtLeast(0L)
    val mins = totalSecs / 60L
    val secs = totalSecs % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

private fun encodeStatusPhoto(context: Context, uri: Uri): Pair<Bitmap, String>? {
    return try {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sample = 1
        while (maxDim / sample > 640) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        bmp to compressBitmapToBase64(bmp)
    } catch (_: Exception) {
        null
    }
}

private fun extractVideoThumbnailAndDuration(context: Context, uri: Uri): Triple<Bitmap?, String, Long> {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        val scaled = frame?.let { bmp ->
            val maxDim = maxOf(bmp.width, bmp.height).coerceAtLeast(1)
            if (maxDim > 640) {
                val ratio = 640f / maxDim
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * ratio).toInt().coerceAtLeast(1),
                    (bmp.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
        }
        val encoded = scaled?.let { compressBitmapToBase64(it) }.orEmpty()
        Triple(scaled, encoded, durationMs)
    } catch (_: Exception) {
        Triple(null, "", 0L)
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) {
        }
    }
}

private fun compressBitmapToBase64(bmp: Bitmap): String {
    val out = ByteArrayOutputStream()
    var quality = 65
    bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
    while (out.size() > 105_000 && quality > 25) {
        out.reset()
        quality -= 15
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
    }
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
