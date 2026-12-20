package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.SocialMediaCodec
import com.example.data.SocialMediaItem
import com.example.data.SocialRepository
import com.example.data.SocialUploadState
import com.example.data.local.SocialCommentEntity
import com.example.data.local.SocialPostEntity
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialFeedScreen(
    allPosts: List<SocialPostEntity>,
    currentUserId: String,
    currentUserName: String,
    friendUids: Set<String>,
    blockedUids: Set<String>,
    activeComments: List<SocialCommentEntity>,
    uploadState: SocialUploadState,
    hasMorePages: Boolean,
    loadingMore: Boolean,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onResetUploadState: () -> Unit,
    onCreatePost: (postType: String, caption: String, mediaUris: List<Uri>, videoUrl: String, audience: String) -> Unit,
    onRetryUpload: (SocialPostEntity) -> Unit,
    onToggleLike: (SocialPostEntity) -> Unit,
    onOpenComments: (String?) -> Unit,
    onAddComment: (SocialPostEntity, String, String) -> Unit,
    onSharePost: (SocialPostEntity) -> Unit,
    onDeletePost: (SocialPostEntity) -> Unit,
    onReport: (targetUid: String, postId: String?, reason: String, details: String) -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Feed, 1=Shorts, 2=My Posts
    var showCreateDialog by remember { mutableStateOf(false) }
    var commentsPost by remember { mutableStateOf<SocialPostEntity?>(null) }
    var reportTarget by remember { mutableStateOf<SocialPostEntity?>(null) }
    var detailPost by remember { mutableStateOf<SocialPostEntity?>(null) }

    val visiblePosts = remember(allPosts, currentUserId, friendUids, blockedUids) {
        SocialRepository.filterFeedPosts(allPosts, currentUserId, friendUids, blockedUids)
    }
    val shortsPosts = remember(visiblePosts) {
        visiblePosts.filter { it.postType == "SHORT" || it.postType == "VIDEO" }
    }
    val myPosts = remember(allPosts, currentUserId) {
        allPosts.filter { it.authorUid == currentUserId }
    }

    if (showCreateDialog) {
        CreateSocialPostDialog(
            uploadState = uploadState,
            onCreate = { type, caption, uris, videoUrl, audience ->
                onCreatePost(type, caption, uris, videoUrl, audience)
            },
            onDismiss = {
                onResetUploadState()
                showCreateDialog = false
            }
        )
    }

    if (uploadState is SocialUploadState.Published && showCreateDialog) {
        onResetUploadState()
        showCreateDialog = false
    }

    commentsPost?.let { post ->
        CommentsSheetDialog(
            post = post,
            comments = activeComments,
            onAddComment = { text, parentId -> onAddComment(post, text, parentId) },
            onDismiss = {
                commentsPost = null
                onOpenComments(null)
            }
        )
    }

    reportTarget?.let { post ->
        var reason by remember { mutableStateOf("Spam or misleading") }
        var details by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("Report Content") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Report post by ${post.authorName}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(80) },
                        label = { Text("Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = details,
                        onValueChange = { details = it.take(400) },
                        label = { Text("Additional details (optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onReport(post.authorUid, post.postId, reason, details)
                    reportTarget = null
                }) { Text("Submit Report") }
            },
            dismissButton = {
                TextButton(onClick = { reportTarget = null }) { Text("Cancel") }
            }
        )
    }

    detailPost?.let { post ->
        AlertDialog(
            onDismissRequest = { detailPost = null },
            title = { Text(post.authorName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${post.postType} • ${post.audience} • ${formatRelativeTime(post.createdAtMs)}", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                    val items = SocialMediaCodec.decode(post.mediaJson)
                    if (items.isNotEmpty()) {
                        SocialMediaCarousel(items = items)
                    }
                    if (post.caption.isNotBlank()) {
                        Text(post.caption, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("${post.likeCount} likes • ${post.commentCount} comments • ${post.shareCount} shares", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailPost = null }) { Text("Close") }
            }
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("TOGETHER Social", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("social_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            onResetUploadState()
                            showCreateDialog = true
                        },
                        modifier = Modifier.testTag("social_create_top_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Create post", tint = AquaTeal)
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab != 1) {
                FloatingActionButton(
                    onClick = {
                        onResetUploadState()
                        showCreateDialog = true
                    },
                    containerColor = ElectricIndigo,
                    modifier = Modifier.testTag("social_create_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New post", tint = Color.White)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Feed") },
                    modifier = Modifier.testTag("social_tab_feed")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Shorts") },
                    modifier = Modifier.testTag("social_tab_shorts")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("My Posts") },
                    modifier = Modifier.testTag("social_tab_mine")
                )
            }

            when (selectedTab) {
                1 -> {
                    ShortsVerticalFeed(
                        posts = shortsPosts,
                        currentUserId = currentUserId,
                        onToggleLike = onToggleLike,
                        onOpenComments = { post ->
                            commentsPost = post
                            onOpenComments(post.postId)
                        },
                        onShare = { post ->
                            sharePostExternally(context, post)
                            onSharePost(post)
                        },
                        onReport = { reportTarget = it },
                        onCreateShort = {
                            onResetUploadState()
                            showCreateDialog = true
                        }
                    )
                }
                else -> {
                    val list = if (selectedTab == 0) visiblePosts else myPosts
                    if (list.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(48.dp))
                                Text(
                                    text = if (selectedTab == 0) "No posts yet" else "You haven't posted yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Share text, photos, multi-image carousels, videos, or vertical Shorts with your friends or the public.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        onResetUploadState()
                                        showCreateDialog = true
                                    },
                                    modifier = Modifier.testTag("social_empty_create_button")
                                ) {
                                    Text("Create First Post")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(list, key = { it.postId }) { post ->
                                SocialPostCard(
                                    post = post,
                                    isMine = post.authorUid == currentUserId,
                                    onOpenDetail = { detailPost = post },
                                    onToggleLike = { onToggleLike(post) },
                                    onOpenComments = {
                                        commentsPost = post
                                        onOpenComments(post.postId)
                                    },
                                    onShare = {
                                        sharePostExternally(context, post)
                                        onSharePost(post)
                                    },
                                    onDelete = { onDeletePost(post) },
                                    onRetryUpload = { onRetryUpload(post) },
                                    onReport = { reportTarget = post }
                                )
                            }
                            if (selectedTab == 0 && hasMorePages) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (loadingMore) {
                                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        } else {
                                            OutlinedButton(
                                                onClick = onLoadMore,
                                                modifier = Modifier.testTag("social_load_more_button")
                                            ) {
                                                Text("Load More Posts")
                                            }
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(72.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialPostCard(
    post: SocialPostEntity,
    isMine: Boolean,
    onOpenDetail: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRetryUpload: () -> Unit,
    onReport: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val mediaItems = remember(post.mediaJson) { SocialMediaCodec.decode(post.mediaJson) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                PresenceAvatar(
                    name = post.authorName,
                    colorHex = post.authorAvatarColorHex,
                    online = false,
                    size = 40.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(post.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val audienceIcon = when (post.audience) {
                            "PRIVATE" -> Icons.Default.Lock
                            "FRIENDS" -> Icons.Default.People
                            else -> Icons.Default.Public
                        }
                        Icon(audienceIcon, contentDescription = post.audience, tint = AquaTeal, modifier = Modifier.size(12.dp))
                        Text(
                            text = "${post.audience} • ${formatRelativeTime(post.createdAtMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (post.postType != "TEXT") {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = ElectricIndigo.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = post.postType,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricIndigo,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Post options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (isMine) {
                            DropdownMenuItem(
                                text = { Text("Delete Post", color = CoralRose) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = CoralRose) },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("Report Post / User") },
                                leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null, tint = AmberGold) },
                                onClick = {
                                    menuOpen = false
                                    onReport()
                                }
                            )
                        }
                    }
                }
            }

            if (post.uploadStatus == "FAILED" && isMine) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CoralRose.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Saved locally — cloud upload pending", style = MaterialTheme.typography.labelSmall, color = CoralRose)
                        TextButton(onClick = onRetryUpload) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }

            if (post.caption.isNotBlank()) {
                Text(post.caption, style = MaterialTheme.typography.bodyMedium)
            }

            if (mediaItems.isNotEmpty()) {
                SocialMediaCarousel(items = mediaItems)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onToggleLike,
                    modifier = Modifier.testTag("social_like_${post.postId}")
                ) {
                    Icon(
                        imageVector = if (post.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (post.likedByMe) "Unlike" else "Like",
                        tint = if (post.likedByMe) CoralRose else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${post.likeCount}")
                }
                TextButton(
                    onClick = onOpenComments,
                    modifier = Modifier.testTag("social_comment_${post.postId}")
                ) {
                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = "Comments", modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${post.commentCount}")
                }
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("social_share_${post.postId}")
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share", modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("${post.shareCount}")
                }
            }
        }
    }
}

@Composable
private fun SocialMediaCarousel(items: List<SocialMediaItem>) {
    if (items.size == 1) {
        SocialSingleMediaView(item = items.first(), modifier = Modifier.fillMaxWidth().height(220.dp))
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items) { item ->
                SocialSingleMediaView(
                    item = item,
                    modifier = Modifier
                        .width(240.dp)
                        .height(200.dp)
                )
            }
        }
    }
}

@Composable
private fun SocialSingleMediaView(item: SocialMediaItem, modifier: Modifier) {
    if (item.type == "VIDEO" || item.type == "SHORT") {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (item.uri.isNotBlank() && (item.uri.startsWith("http") || File(item.uri).exists())) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val mc = MediaController(ctx)
                            mc.setAnchorView(this)
                            setMediaController(mc)
                            setVideoURI(if (item.uri.startsWith("http")) Uri.parse(item.uri) else Uri.fromFile(File(item.uri)))
                            setOnPreparedListener { mp -> mp.isLooping = item.type == "SHORT" }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("Video unavailable on this device", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    } else {
        val bitmap = remember(item.uri, item.thumbnailBase64) {
            decodeBase64Bitmap(item.thumbnailBase64)
                ?: item.uri.takeIf { it.isNotBlank() && File(it).exists() }?.let { BitmapFactory.decodeFile(it) }
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Post photo",
                contentScale = ContentScale.Crop,
                modifier = modifier.clip(RoundedCornerShape(12.dp))
            )
        } else {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = modifier
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Image preview unavailable", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ShortsVerticalFeed(
    posts: List<SocialPostEntity>,
    currentUserId: String,
    onToggleLike: (SocialPostEntity) -> Unit,
    onOpenComments: (SocialPostEntity) -> Unit,
    onShare: (SocialPostEntity) -> Unit,
    onReport: (SocialPostEntity) -> Unit,
    onCreateShort: () -> Unit
) {
    if (posts.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(48.dp))
                Text("No Shorts or Videos yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Post a vertical Short or video to start the immersive vertical feed.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = onCreateShort) { Text("Create Short") }
            }
        }
        return
    }
    val pagerState = rememberPagerState(pageCount = { posts.size })
    VerticalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize()
    ) { page ->
        val post = posts[page]
        val media = remember(post.mediaJson) { SocialMediaCodec.decode(post.mediaJson).firstOrNull() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (media != null && (media.uri.startsWith("http") || File(media.uri).exists())) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoURI(if (media.uri.startsWith("http")) Uri.parse(media.uri) else Uri.fromFile(File(media.uri)))
                            setOnPreparedListener { mp ->
                                mp.isLooping = true
                                start()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(post.caption.ifBlank { "Short video preview" }, color = Color.White, modifier = Modifier.padding(24.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 24.dp, end = 88.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresenceAvatar(name = post.authorName, colorHex = post.authorAvatarColorHex, online = false, size = 34.dp)
                    Text(post.authorName, color = Color.White, fontWeight = FontWeight.Bold)
                }
                if (post.caption.isNotBlank()) {
                    Text(post.caption, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShortActionButton(
                    icon = if (post.likedByMe) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    tint = if (post.likedByMe) CoralRose else Color.White,
                    label = "${post.likeCount}",
                    onClick = { onToggleLike(post) }
                )
                ShortActionButton(
                    icon = Icons.Default.ChatBubbleOutline,
                    tint = Color.White,
                    label = "${post.commentCount}",
                    onClick = { onOpenComments(post) }
                )
                ShortActionButton(
                    icon = Icons.Default.Share,
                    tint = Color.White,
                    label = "${post.shareCount}",
                    onClick = { onShare(post) }
                )
                if (post.authorUid != currentUserId) {
                    ShortActionButton(
                        icon = Icons.Default.Flag,
                        tint = AmberGold,
                        label = "Report",
                        onClick = { onReport(post) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShortActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.45f),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = tint)
            }
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun CommentsSheetDialog(
    post: SocialPostEntity,
    comments: List<SocialCommentEntity>,
    onAddComment: (text: String, parentCommentId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<SocialCommentEntity?>(null) }

    val topLevel = comments.filter { it.parentCommentId.isBlank() }
    val repliesByParent = comments.filter { it.parentCommentId.isNotBlank() }.groupBy { it.parentCommentId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comments (${comments.size})") },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (comments.isEmpty()) {
                    Text("No comments yet. Start the conversation!", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.height(240.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(topLevel, key = { it.commentId }) { c ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(c.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AquaTeal)
                                            TextButton(onClick = { replyTo = c }) {
                                                Icon(Icons.Default.Reply, contentDescription = "Reply", modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Text("Reply", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        Text(c.text, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                repliesByParent[c.commentId].orEmpty().forEach { reply ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 24.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text(reply.authorName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = EmeraldLive)
                                            Text(reply.text, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                replyTo?.let { target ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Replying to ${target.authorName}", style = MaterialTheme.typography.labelSmall, color = ElectricIndigo)
                        TextButton(onClick = { replyTo = null }) { Text("Cancel") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(600) },
                        placeholder = { Text(if (replyTo != null) "Write a reply..." else "Write a comment...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("social_comment_input")
                    )
                    IconButton(
                        onClick = {
                            if (draft.isNotBlank()) {
                                onAddComment(draft, replyTo?.commentId.orEmpty())
                                draft = ""
                                replyTo = null
                            }
                        },
                        modifier = Modifier.testTag("social_comment_send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment", tint = AquaTeal)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun sharePostExternally(context: android.content.Context, post: SocialPostEntity) {
    val shareText = buildString {
        append("${post.authorName} on TOGETHER:\n")
        if (post.caption.isNotBlank()) append(post.caption)
        else append("[${post.postType} Post]")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    context.startActivity(Intent.createChooser(intent, "Share Post"))
}

private fun formatRelativeTime(tsMs: Long): String {
    val diff = (System.currentTimeMillis() - tsMs).coerceAtLeast(0L)
    val mins = diff / 60_000L
    return when {
        mins < 1L -> "Just now"
        mins < 60L -> "${mins}m ago"
        mins < 1440L -> "${mins / 60L}h ago"
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(tsMs))
    }
}
