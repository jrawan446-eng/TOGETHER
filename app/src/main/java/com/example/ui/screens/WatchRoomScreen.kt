package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.WatchRoom
import com.example.screenshare.ScreenShareForegroundService
import com.example.screenshare.ScreenShareStateHolder
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep

private val WATCH_REACTIONS = listOf("🍿", "😂", "🔥", "❤️", "👏", "😮")

@Composable
fun WatchRoomScreen(
    room: WatchRoom,
    currentUserId: String,
    onBack: () -> Unit,
    onSyncPlayback: (playbackState: String, positionMs: Long, youtubeVideoId: String, videoTitle: String, watchMode: String) -> Unit,
    onToggleHostLock: () -> Unit,
    onSendReaction: (String) -> Unit,
    onStartVoiceCall: () -> Unit,
    chatMessages: List<com.example.data.local.WatchChatMessageEntity> = emptyList(),
    onSendChatMessage: (String) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val screenShareState by ScreenShareStateHolder.state.collectAsStateWithLifecycle()
    val isHost = room.hostUid == currentUserId
    val canControl = !room.hostLocked || isHost

    var videoUrlInput by remember { mutableStateOf("") }
    var showScreenConsent by remember { mutableStateOf(false) }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenShareForegroundService.startService(context, result.resultCode, result.data!!)
            onSyncPlayback("PLAYING", room.positionMs, room.youtubeVideoId, room.videoTitle, "SCREEN_SHARE")
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    if (showScreenConsent) {
        AlertDialog(
            onDismissRequest = { showScreenConsent = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = AmberGold) },
            title = { Text("Watch via Screen Share") },
            text = {
                Text(
                    "Your mobile screen will be shared with room members. DRM-protected streaming apps may appear blank per Android security policy."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showScreenConsent = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    }
                ) { Text("Start Sharing") }
            },
            dismissButton = {
                TextButton(onClick = { showScreenConsent = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("watch_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(room.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${room.privacy} • Code ${room.inviteCode} • ${room.memberUids.size} watching",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                }
                if (isHost) {
                    IconButton(
                        onClick = onToggleHostLock,
                        modifier = Modifier.testTag("watch_host_lock_button")
                    ) {
                        Icon(
                            imageVector = if (room.hostLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Toggle host playback lock",
                            tint = if (room.hostLocked) AmberGold else AquaTeal
                        )
                    }
                }
                IconButton(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Join my TOGETHER Watch Room '${room.title}'! Room Code: ${room.inviteCode}"
                        )
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Invite to Watch Room"))
                }) {
                    Icon(Icons.Default.Share, contentDescription = "Share invite code")
                }
                IconButton(onClick = onStartVoiceCall, modifier = Modifier.testTag("watch_voice_button")) {
                    Icon(Icons.Default.Call, contentDescription = "Start voice chat", tint = EmeraldLive)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Mode Switcher
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = room.watchMode == "SYNC_VIDEO",
                    enabled = canControl,
                    onClick = {
                        onSyncPlayback(room.playbackState, room.positionMs, room.youtubeVideoId, room.videoTitle, "SYNC_VIDEO")
                    },
                    leadingIcon = { Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Synchronized Video") }
                )
                FilterChip(
                    selected = room.watchMode == "SCREEN_SHARE",
                    enabled = canControl,
                    onClick = {
                        onSyncPlayback(room.playbackState, room.positionMs, room.youtubeVideoId, room.videoTitle, "SCREEN_SHARE")
                    },
                    leadingIcon = { Icon(Icons.Default.ScreenShare, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Screen Share Mode") }
                )
            }

            if (room.hostLocked && !isHost) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberGold.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Host locked playback controls. Enjoy watching in sync!",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberGold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Video Stage
            if (room.watchMode == "SYNC_VIDEO") {
                val safeVideoId = room.youtubeVideoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifBlank { "aqz-KE-bpKQ" }
                HardenedYouTubeEmbedView(
                    videoId = safeVideoId,
                    isPlaying = room.playbackState == "PLAYING",
                    positionSeconds = (room.positionMs / 1000L).toInt(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, ElectricIndigo.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                )

                // Synced Controls
                GlassCard(accentBorder = AmberGold.copy(alpha = 0.5f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(room.videoTitle, style = MaterialTheme.typography.titleSmall)
                            val secs = room.positionMs / 1000L
                            Text(
                                text = "${room.playbackState} • %02d:%02d • Synced".format(secs / 60, secs % 60),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (room.playbackState == "PLAYING") EmeraldLive else AmberGold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                enabled = canControl,
                                onClick = {
                                    val nextPos = (room.positionMs - 15_000L).coerceAtLeast(0L)
                                    onSyncPlayback(room.playbackState, nextPos, safeVideoId, room.videoTitle, "SYNC_VIDEO")
                                }
                            ) {
                                Icon(Icons.Default.FastRewind, contentDescription = "Rewind 15s")
                            }
                            IconButton(
                                enabled = canControl,
                                onClick = {
                                    val nextState = if (room.playbackState == "PLAYING") "PAUSED" else "PLAYING"
                                    onSyncPlayback(nextState, room.positionMs, safeVideoId, room.videoTitle, "SYNC_VIDEO")
                                },
                                modifier = Modifier.testTag("watch_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (room.playbackState == "PLAYING") Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play or pause",
                                    tint = AmberGold,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            IconButton(
                                enabled = canControl,
                                onClick = {
                                    val nextPos = room.positionMs + 15_000L
                                    onSyncPlayback(room.playbackState, nextPos, safeVideoId, room.videoTitle, "SYNC_VIDEO")
                                }
                            ) {
                                Icon(Icons.Default.FastForward, contentDescription = "Forward 15s")
                            }
                        }
                    }
                }

                // Change Video
                if (canControl) {
                    GlassCard {
                        Text("Load Another Authorized Video", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = videoUrlInput,
                                onValueChange = { videoUrlInput = it.take(120) },
                                placeholder = { Text("Paste YouTube URL or 11-char ID") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("watch_video_url_input")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val parsed = extractYouTubeVideoId(videoUrlInput)
                                    if (parsed != null) {
                                        onSyncPlayback("PLAYING", 0L, parsed, "Shared Video ($parsed)", "SYNC_VIDEO")
                                        videoUrlInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("watch_load_video_button")
                            ) {
                                Text("Load")
                            }
                        }
                    }
                }
            } else {
                // Mode A: Screen Share Watching
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF101628),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AquaTeal.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (screenShareState.active && screenShareState.latestBitmap != null) {
                            Image(
                                bitmap = screenShareState.latestBitmap!!.asImageBitmap(),
                                contentDescription = "Screen share watch feed",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(20.dp)
                            ) {
                                Icon(Icons.Default.ScreenShare, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(40.dp))
                                Text(
                                    text = if (screenShareState.active) "Screen Share Broadcast Active" else "Watch Together via Screen Share",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White
                                )
                                Text(
                                    text = "Share your phone screen so everyone in this Watch Room sees the same content live.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                                Button(
                                    onClick = {
                                        if (screenShareState.active) {
                                            ScreenShareForegroundService.sendAction(context, ScreenShareForegroundService.ACTION_STOP)
                                        } else {
                                            showScreenConsent = true
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (screenShareState.active) CoralRose else AquaTeal,
                                        contentColor = if (screenShareState.active) Color.White else Color.Black
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (screenShareState.active) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                        contentDescription = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (screenShareState.active) "Stop Sharing" else "Share My Screen")
                                }
                            }
                        }
                    }
                }
            }

            // Live Reactions Strip
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Room Reactions", style = MaterialTheme.typography.titleSmall)
                    if (room.latestReaction.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = AmberGold.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = "Latest: ${room.latestReaction}",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberGold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(WATCH_REACTIONS) { emoji ->
                        Surface(
                            onClick = { onSendReaction(emoji) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(emoji, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }

            // Live In-Room Text Chat (Req 24)
            var chatDraft by remember { mutableStateOf("") }
            GlassCard {
                Text("Room Chat (${chatMessages.size})", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                if (chatMessages.isEmpty()) {
                    Text(
                        text = "Chat live with everyone watching this stream.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        chatMessages.takeLast(12).forEach { msg ->
                            Text(
                                text = "${msg.senderName}: ${msg.text}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (msg.senderUid == currentUserId) AquaTeal else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chatDraft,
                        onValueChange = { chatDraft = it.take(300) },
                        placeholder = { Text("Say something to the room...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("watch_chat_input")
                    )
                    Button(
                        onClick = {
                            if (chatDraft.isNotBlank()) {
                                onSendChatMessage(chatDraft)
                                chatDraft = ""
                            }
                        },
                        modifier = Modifier.height(52.dp).testTag("watch_chat_send_button")
                    ) { Text("Send") }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HardenedYouTubeEmbedView(
    videoId: String,
    isPlaying: Boolean,
    positionSeconds: Int,
    modifier: Modifier = Modifier
) {
    val safeId = remember(videoId) {
        videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifBlank { "aqz-KE-bpKQ" }
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedVideoId by remember { mutableStateOf("") }
    var lastSentPlaying by remember { mutableStateOf<Boolean?>(null) }
    var lastSentPositionSec by remember { mutableStateOf(-1) }

    val htmlContent = remember(safeId) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <style>
            html, body, #player { margin: 0; padding: 0; width: 100%; height: 100%; background: #000; overflow: hidden; }
            #err { display: none; position: fixed; inset: 0; background: #101628; color: #fff; font-family: sans-serif;
                   align-items: center; justify-content: center; text-align: center; padding: 16px; font-size: 13px; }
          </style>
        </head>
        <body>
          <div id="player"></div>
          <div id="err">This YouTube video cannot be embedded by its owner. Choose another embeddable video URL or use Screen Share mode.</div>
          <script>
            var tag = document.createElement('script');
            tag.src = "https://www.youtube.com/iframe_api";
            document.head.appendChild(tag);
            var player = null;
            var ready = false;
            var pendingPlay = ${if (isPlaying) "true" else "false"};
            var pendingPos = ${positionSeconds.coerceAtLeast(0)};
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                videoId: '$safeId',
                playerVars: { playsinline: 1, rel: 0, enablejsapi: 1, origin: 'https://www.youtube.com', start: pendingPos },
                events: {
                  onReady: function() {
                    ready = true;
                    if (pendingPos > 0) { try { player.seekTo(pendingPos, true); } catch(e){} }
                    try { if (pendingPlay) player.playVideo(); else player.pauseVideo(); } catch(e){}
                  },
                  onError: function(ev) {
                    if (ev.data === 101 || ev.data === 150) {
                      document.getElementById('err').style.display = 'flex';
                    }
                  }
                }
              });
            }
            window.__tgSync = function(shouldPlay, posSec) {
              pendingPlay = shouldPlay;
              pendingPos = posSec;
              if (!ready || !player) return;
              try {
                var cur = player.getCurrentTime ? player.getCurrentTime() : posSec;
                if (Math.abs(cur - posSec) > 3) {
                  player.seekTo(posSec, true);
                }
                if (shouldPlay) player.playVideo(); else player.pauseVideo();
              } catch(e) {}
            };
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    LaunchedEffect(safeId, isPlaying, positionSeconds, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (lastLoadedVideoId != safeId) return@LaunchedEffect
        val playChanged = lastSentPlaying != isPlaying
        val posJumped = kotlin.math.abs(positionSeconds - lastSentPositionSec) > 3
        if (playChanged || posJumped) {
            lastSentPlaying = isPlaying
            lastSentPositionSec = positionSeconds
            wv.evaluateJavascript("window.__tgSync && window.__tgSync(${isPlaying}, ${positionSeconds.coerceAtLeast(0)});", null)
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    allowFileAccess = false
                    allowContentAccess = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val host = request?.url?.host?.lowercase().orEmpty()
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        val allowed = scheme == "https" && (
                            host.endsWith("youtube.com") ||
                                host.endsWith("youtube-nocookie.com") ||
                                host.endsWith("youtu.be") ||
                                host.endsWith("googlevideo.com") ||
                                host.endsWith("ytimg.com")
                            )
                        return !allowed
                    }
                }
                lastLoadedVideoId = safeId
                lastSentPlaying = isPlaying
                lastSentPositionSec = positionSeconds
                loadDataWithBaseURL("https://www.youtube.com", htmlContent, "text/html", "UTF-8", null)
                webViewRef = this
            }
        },
        update = { webView ->
            if (lastLoadedVideoId != safeId) {
                lastLoadedVideoId = safeId
                lastSentPlaying = isPlaying
                lastSentPositionSec = positionSeconds
                webView.loadDataWithBaseURL("https://www.youtube.com", htmlContent, "text/html", "UTF-8", null)
            }
        },
        modifier = modifier
    )
}

