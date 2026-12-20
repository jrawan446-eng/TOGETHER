package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.findActivity
import com.example.model.CallSession
import com.example.model.RemoteAnnotation
import com.example.p2p.WebRtcSessionState
import com.example.screenshare.AudioCallHardwareManager
import com.example.screenshare.AudioRoute
import com.example.screenshare.NetworkQuality
import com.example.screenshare.ScreenShareForegroundService
import com.example.screenshare.ScreenShareStateHolder
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun ActiveCallScreen(
    call: CallSession,
    annotations: List<RemoteAnnotation>,
    currentUserId: String,
    hardwareManager: AudioCallHardwareManager,
    webRtcState: WebRtcSessionState,
    eglBase: EglBase,
    onStartWebRtcScreenShare: (Intent) -> Unit,
    onStopWebRtcScreenShare: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSetMicMuted: (Boolean) -> Unit,
    onSetVideoEnabled: (Boolean) -> Unit,
    onEnsureMedia: (Boolean, Boolean) -> Unit = { _, _ -> },
    onMinimize: () -> Unit,
    onEndCall: (Long) -> Unit,
    onUpdateScreenShare: (Boolean, Boolean) -> Unit,
    onUpdateLayoutAndBandwidth: (String, String) -> Unit,
    onAddAnnotation: (String, String, String) -> Unit,
    onOpenWatchRoom: () -> Unit,
    onOpenSharedAi: () -> Unit,
    onOpenWorkDocs: () -> Unit = {}
) {
    BackHandler(onBack = onMinimize)

    val context = LocalContext.current
    val screenShareState by ScreenShareStateHolder.state.collectAsStateWithLifecycle()
    val networkQuality by hardwareManager.networkQuality.collectAsStateWithLifecycle()
    val audioRoute by hardwareManager.currentRoute.collectAsStateWithLifecycle()

    var elapsedSeconds by remember(call.id) { mutableLongStateOf(0L) }
    var micMuted by remember { mutableStateOf(false) }
    var cameraOn by remember(call.id) { mutableStateOf(call.callType != "VOICE") }
    var showScreenShareConsent by remember { mutableStateOf(false) }
    var dualPeerStreamEnabled by remember(call.id, call.callType) { mutableStateOf(call.callType == "DUAL_SCREEN") }
    var dualPeerPaused by remember { mutableStateOf(false) }
    var fullSwitchShowMine by remember { mutableStateOf(true) }
    var remoteAssistMode by remember { mutableStateOf(false) }
    var instructionDraft by remember { mutableStateOf("") }
    var pointerNormalized by remember { mutableStateOf<Offset?>(null) }
    val localDragPoints = remember { mutableStateListOf<Offset>() }

    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val audioGranted = result[Manifest.permission.RECORD_AUDIO] == true || hasAudioPerm
        val camGranted = result[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasAudioPerm = audioGranted
        hasCameraPerm = camGranted
        onEnsureMedia(audioGranted, cameraOn && camGranted)
    }

    val bluetoothPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            hardwareManager.setAudioRoute(AudioRoute.BLUETOOTH, micMuted)
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenShareForegroundService.startService(context, result.resultCode, result.data!!)
            onStartWebRtcScreenShare(result.data!!)
            onUpdateScreenShare(true, dualPeerStreamEnabled)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    LaunchedEffect(call.id) {
        val needed = buildList {
            if (!hasAudioPerm) add(Manifest.permission.RECORD_AUDIO)
            if (cameraOn && !hasCameraPerm) add(Manifest.permission.CAMERA)
        }
        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        } else {
            onEnsureMedia(hasAudioPerm, cameraOn && hasCameraPerm)
        }
        hardwareManager.setAudioRoute(AudioRoute.SPEAKER, micMuted)
    }

    // Only advance active call talk timer once the WebRTC peer connection is genuinely CONNECTED.
    LaunchedEffect(call.id, webRtcState.connectionState) {
        if (webRtcState.connectionState == "CONNECTED") {
            while (true) {
                delay(1000L)
                elapsedSeconds += 1L
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            hardwareManager.resetCallAudio()
        }
    }

    if (showScreenShareConsent) {
        AlertDialog(
            onDismissRequest = { showScreenShareConsent = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = AmberGold) },
            title = { Text("Screen Sharing Privacy Notice") },
            text = {
                Text(
                    "Everything displayed on your screen—including notifications, messages, and other apps—will be shared in real time. Protected DRM playback appears blank per Android security policy. A persistent indicator stays visible until you stop."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showScreenShareConsent = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier.testTag("confirm_screen_share_consent_button")
                ) {
                    Text("Start Sharing")
                }
            },
            dismissButton = {
                TextButton(onClick = { showScreenShareConsent = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onMinimize, modifier = Modifier.testTag("minimize_call_button")) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Minimize call", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    call.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val mins = elapsedSeconds / 60
                    val secs = elapsedSeconds % 60
                    val (statusLabel, statusColor) = when {
                        webRtcState.connectionState == "CONNECTED" ->
                            "%02d:%02d • Connected".format(mins, secs) to EmeraldLive
                        webRtcState.connectionState == "DISCONNECTED" ->
                            "Reconnecting..." to AmberGold
                        webRtcState.connectionState == "FAILED" ->
                            "Failed — Check Network / TURN" to CoralRose
                        call.status == "RINGING" ->
                            "Ringing..." to AmberGold
                        else ->
                            "Connecting..." to AquaTeal
                    }
                    Surface(shape = RoundedCornerShape(8.dp), color = statusColor.copy(alpha = 0.18f)) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("call_connection_status_badge")
                        )
                    }
                    Text(
                        text = webRtcState.transportMode,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (networkQuality != NetworkQuality.HD_OPTIMAL) {
                        Surface(shape = RoundedCornerShape(8.dp), color = AmberGold.copy(alpha = 0.2f)) {
                            Text(
                                text = if (networkQuality == NetworkQuality.RECONNECTING) "No Network" else "Low Bandwidth",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                IconButton(onClick = {
                    val activity = context.findActivity()
                    activity?.enterPictureInPictureMode(
                        PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(9, 16))
                            .build()
                    )
                }) {
                    Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
                }
            }
        }

        val shareLive = screenShareState.active || webRtcState.screenSharingActive
        if (shareLive || dualPeerStreamEnabled) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (screenShareState.paused) AmberGold.copy(alpha = 0.2f) else CoralRose.copy(alpha = 0.22f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            shareLive && screenShareState.paused -> "SCREEN SHARE PAUSED"
                            shareLive && dualPeerStreamEnabled -> "DUAL SCREEN MODE LIVE (${call.dualLayout})"
                            shareLive -> "LIVE SCREEN SHARING (${screenShareState.width}x${screenShareState.height})"
                            else -> "DUAL SCREEN STAGE READY"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (screenShareState.paused) AmberGold else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (shareLive) {
                        Row {
                            IconButton(onClick = {
                                ScreenShareForegroundService.sendAction(
                                    context,
                                    if (screenShareState.paused) ScreenShareForegroundService.ACTION_RESUME else ScreenShareForegroundService.ACTION_PAUSE
                                )
                            }) {
                                Icon(
                                    if (screenShareState.paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = "Pause or resume sharing",
                                    tint = Color.White
                                )
                            }
                            IconButton(onClick = {
                                ScreenShareForegroundService.sendAction(context, ScreenShareForegroundService.ACTION_STOP)
                                onStopWebRtcScreenShare()
                                onUpdateScreenShare(false, dualPeerStreamEnabled)
                            }) {
                                Icon(Icons.Default.StopScreenShare, contentDescription = "Stop sharing", tint = CoralRose)
                            }
                        }
                    }
                }
            }
        }

        if (shareLive || dualPeerStreamEnabled || webRtcState.remoteScreenTrack != null) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                items(listOf("SPLIT" to "Split Screen", "PIP" to "PiP Float", "FULL_SWITCH" to "Full Switch")) { (key, label) ->
                    FilterChip(
                        selected = call.dualLayout == key,
                        onClick = { onUpdateLayoutAndBandwidth(key, call.bandwidthMode) },
                        label = { Text(label) }
                    )
                }
                item {
                    FilterChip(
                        selected = dualPeerStreamEnabled,
                        onClick = {
                            dualPeerStreamEnabled = !dualPeerStreamEnabled
                            onUpdateScreenShare(shareLive, dualPeerStreamEnabled)
                        },
                        label = { Text(if (dualPeerStreamEnabled) "Dual Screen: ON" else "Enable Dual Screen") }
                    )
                }
                item {
                    FilterChip(
                        selected = remoteAssistMode,
                        onClick = { remoteAssistMode = !remoteAssistMode },
                        leadingIcon = { Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Remote Assist") }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF121728))
                .border(1.dp, Color(0xFF283150), RoundedCornerShape(24.dp))
        ) {
            val remoteTrack = webRtcState.remoteScreenTrack ?: webRtcState.remoteVideoTrack
            val localCamTrack = webRtcState.localVideoTrack
            val localScreenTrack = webRtcState.localScreenTrack

            if (shareLive || dualPeerStreamEnabled || webRtcState.remoteScreenTrack != null) {
                when (call.dualLayout) {
                    "SPLIT" -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LocalStagePane(
                                label = when {
                                    shareLive -> "You • Live Screen"
                                    localCamTrack != null && cameraOn -> "You • Camera (Tap Share for Screen)"
                                    else -> "You • Ready to Share"
                                },
                                screenShareActive = shareLive,
                                screenSharePaused = screenShareState.paused,
                                bitmap = screenShareState.latestBitmap,
                                localScreenTrack = localScreenTrack,
                                localCameraTrack = if (cameraOn) localCamTrack else null,
                                mirrorCamera = webRtcState.isFrontCamera,
                                eglBase = eglBase,
                                accentColor = ElectricIndigo,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                            PeerWebRtcStreamPane(
                                label = "Partner • ${webRtcState.transportMode}",
                                remoteTrack = remoteTrack,
                                eglBase = eglBase,
                                isPaused = dualPeerPaused,
                                onTogglePause = { dualPeerPaused = !dualPeerPaused },
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                    }
                    "PIP" -> {
                        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            if (fullSwitchShowMine) {
                                LocalStagePane(
                                    label = if (shareLive) "Your Screen (Primary)" else "Your Camera (Primary)",
                                    screenShareActive = shareLive,
                                    screenSharePaused = screenShareState.paused,
                                    bitmap = screenShareState.latestBitmap,
                                    localScreenTrack = localScreenTrack,
                                    localCameraTrack = if (cameraOn) localCamTrack else null,
                                    mirrorCamera = webRtcState.isFrontCamera,
                                    eglBase = eglBase,
                                    accentColor = ElectricIndigo,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                PeerWebRtcStreamPane(
                                    label = "Partner (${webRtcState.transportMode})",
                                    remoteTrack = remoteTrack,
                                    eglBase = eglBase,
                                    isPaused = dualPeerPaused,
                                    onTogglePause = { dualPeerPaused = !dualPeerPaused },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Surface(
                                onClick = { fullSwitchShowMine = !fullSwitchShowMine },
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF0E1322),
                                border = androidx.compose.foundation.BorderStroke(1.5.dp, AquaTeal),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                                    .width(126.dp)
                                    .height(190.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    val pipTrack = if (fullSwitchShowMine) remoteTrack else (localScreenTrack ?: localCamTrack)
                                    if (pipTrack != null) {
                                        WebRtcVideoView(
                                            track = pipTrack,
                                            eglBase = eglBase,
                                            mirror = !fullSwitchShowMine && webRtcState.isFrontCamera && localScreenTrack == null,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color.Black.copy(alpha = 0.65f),
                                        modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        ) {
                                            Icon(Icons.Default.SwapHoriz, contentDescription = "Swap screens", tint = AquaTeal, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Swap", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Box(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                            if (fullSwitchShowMine) {
                                LocalStagePane(
                                    label = "Full Screen: Your Device",
                                    screenShareActive = shareLive,
                                    screenSharePaused = screenShareState.paused,
                                    bitmap = screenShareState.latestBitmap,
                                    localScreenTrack = localScreenTrack,
                                    localCameraTrack = if (cameraOn) localCamTrack else null,
                                    mirrorCamera = webRtcState.isFrontCamera,
                                    eglBase = eglBase,
                                    accentColor = ElectricIndigo,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                PeerWebRtcStreamPane(
                                    label = "Full Screen: Partner Device",
                                    remoteTrack = remoteTrack,
                                    eglBase = eglBase,
                                    isPaused = dualPeerPaused,
                                    onTogglePause = { dualPeerPaused = !dualPeerPaused },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Button(
                                onClick = { fullSwitchShowMine = !fullSwitchShowMine },
                                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                            ) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (fullSwitchShowMine) "Switch to Partner" else "Switch to Mine")
                            }
                        }
                    }
                }
            } else if (remoteTrack != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    WebRtcVideoView(
                        track = remoteTrack,
                        eglBase = eglBase,
                        mirror = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (localCamTrack != null && cameraOn) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .size(width = 110.dp, height = 160.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.5.dp, AquaTeal, RoundedCornerShape(14.dp))
                        ) {
                            WebRtcVideoView(
                                track = localCamTrack,
                                eglBase = eglBase,
                                mirror = webRtcState.isFrontCamera,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            } else if (localCamTrack != null && cameraOn) {
                Box(modifier = Modifier.fillMaxSize()) {
                    WebRtcVideoView(
                        track = localCamTrack,
                        eglBase = eglBase,
                        mirror = webRtcState.isFrontCamera,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.6f),
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                    ) {
                        Text(
                            text = if (call.status == "RINGING") "Ringing ${call.title}..." else "Waiting for partner video (${webRtcState.connectionState})",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PresenceAvatar(call.title, "#6366F1", true, 96.dp)
                        Text(call.title, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                        Text(
                            text = "${webRtcState.connectionState} • ${webRtcState.transportMode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AquaTeal
                        )
                    }
                }
            }

            if (remoteAssistMode) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(call.id) {
                            detectTapGestures { offset ->
                                val nx = offset.x / size.width.coerceAtLeast(1)
                                val ny = offset.y / size.height.coerceAtLeast(1)
                                pointerNormalized = Offset(nx, ny)
                                onAddAnnotation("POINTER", "Look right here", "${"%.3f".format(nx)},${"%.3f".format(ny)}")
                            }
                        }
                        .pointerInput(call.id) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    localDragPoints.clear()
                                    localDragPoints.add(Offset(start.x / size.width.coerceAtLeast(1), start.y / size.height.coerceAtLeast(1)))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pos = change.position
                                    localDragPoints.add(Offset(pos.x / size.width.coerceAtLeast(1), pos.y / size.height.coerceAtLeast(1)))
                                },
                                onDragEnd = {
                                    if (localDragPoints.size >= 2) {
                                        val encoded = localDragPoints.joinToString(";") { "${"%.3f".format(it.x)},${"%.3f".format(it.y)}" }
                                        onAddAnnotation("STROKE", "Highlighted area", encoded)
                                    }
                                    localDragPoints.clear()
                                }
                            )
                        }
                ) {
                    annotations.takeLast(8).forEach { ann ->
                        val pts = ann.pointsEncoded.split(";").mapNotNull { token ->
                            val xy = token.split(",")
                            if (xy.size == 2) {
                                val x = xy[0].toFloatOrNull()
                                val y = xy[1].toFloatOrNull()
                                if (x != null && y != null) Offset(x * size.width, y * size.height) else null
                            } else null
                        }
                        if (ann.kind == "POINTER" && pts.isNotEmpty()) {
                            drawCircle(color = AquaTeal.copy(alpha = 0.35f), radius = 42f, center = pts.first())
                            drawCircle(color = AquaTeal, radius = 14f, center = pts.first())
                        } else if (pts.size >= 2) {
                            val path = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                pts.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            drawPath(path, color = AmberGold, style = Stroke(width = 7f))
                        }
                    }
                    pointerNormalized?.let { p ->
                        drawCircle(color = AquaTeal, radius = 18f, center = Offset(p.x * size.width, p.y * size.height))
                    }
                    if (localDragPoints.size >= 2) {
                        val path = Path().apply {
                            moveTo(localDragPoints.first().x * size.width, localDragPoints.first().y * size.height)
                            localDragPoints.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                        }
                        drawPath(path, color = AmberGold, style = Stroke(width = 7f))
                    }
                }

                val latestStep = annotations.lastOrNull { it.instruction.isNotBlank() }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(10.dp)
                ) {
                    if (latestStep != null) {
                        Text(
                            text = "${latestStep.authorName}: ${latestStep.instruction}",
                            style = MaterialTheme.typography.labelLarge,
                            color = AquaTeal
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = instructionDraft,
                            onValueChange = { instructionDraft = it.take(120) },
                            placeholder = { Text("Tap screen or type step instruction...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(onClick = {
                            if (instructionDraft.isNotBlank()) {
                                onAddAnnotation("STEP", instructionDraft, "0.5,0.5")
                                instructionDraft = ""
                            }
                        }) {
                            Text("Guide")
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                val hasBt = hardwareManager.hasBluetoothDeviceAvailable()
                val next = when (audioRoute) {
                    AudioRoute.SPEAKER -> AudioRoute.EARPIECE
                    AudioRoute.EARPIECE -> if (hasBt) AudioRoute.BLUETOOTH else AudioRoute.SPEAKER
                    AudioRoute.BLUETOOTH -> AudioRoute.SPEAKER
                }
                if (next == AudioRoute.BLUETOOTH && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                ) {
                    bluetoothPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    hardwareManager.setAudioRoute(next, micMuted)
                }
            }) {
                Icon(
                    imageVector = when (audioRoute) {
                        AudioRoute.SPEAKER -> Icons.Default.VolumeUp
                        AudioRoute.EARPIECE -> Icons.Default.Hearing
                        AudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
                    },
                    contentDescription = "Audio route: ${audioRoute.name}",
                    tint = AquaTeal
                )
            }
            IconButton(onClick = onSwitchCamera) {
                Icon(Icons.Default.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
            }
            IconButton(onClick = onOpenWatchRoom) {
                Icon(Icons.Default.Movie, contentDescription = "Together Watch", tint = AmberGold)
            }
            TextButton(onClick = onOpenWorkDocs, modifier = Modifier.testTag("call_open_work_docs")) {
                Text("Docs", color = AquaTeal)
            }
            TextButton(onClick = onOpenSharedAi) {
                Text("AI", color = Color(0xFFC084FC))
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF171D30),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlCircle(
                    icon = if (micMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    label = if (micMuted) "Unmute" else "Mute",
                    active = !micMuted,
                    onClick = {
                        micMuted = !micMuted
                        hardwareManager.setMuted(micMuted)
                        onSetMicMuted(micMuted)
                    }
                )
                CallControlCircle(
                    icon = if (cameraOn) Icons.Default.Videocam else Icons.Default.VideocamOff,
                    label = "Camera",
                    active = cameraOn,
                    onClick = {
                        cameraOn = !cameraOn
                        if (cameraOn && !hasCameraPerm) {
                            permissionsLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                        } else {
                            onSetVideoEnabled(cameraOn)
                        }
                    }
                )
                CallControlCircle(
                    icon = if (shareLive) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                    label = if (shareLive) "Stop Share" else "Share",
                    active = shareLive,
                    accent = AquaTeal,
                    onClick = {
                        if (shareLive) {
                            ScreenShareForegroundService.sendAction(context, ScreenShareForegroundService.ACTION_STOP)
                            onStopWebRtcScreenShare()
                            onUpdateScreenShare(false, dualPeerStreamEnabled)
                        } else {
                            showScreenShareConsent = true
                        }
                    }
                )
                Surface(
                    onClick = {
                        if (shareLive) {
                            ScreenShareForegroundService.sendAction(context, ScreenShareForegroundService.ACTION_STOP)
                            onStopWebRtcScreenShare()
                        }
                        onEndCall(elapsedSeconds)
                    },
                    shape = CircleShape,
                    color = CoralRose,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("end_call_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoView(
    track: VideoTrack,
    eglBase: EglBase,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(track, rendererRef) {
        val renderer = rendererRef
        if (renderer != null) {
            try {
                track.addSink(renderer)
            } catch (_: Exception) {
            }
        }
        onDispose {
            if (renderer != null) {
                try {
                    track.removeSink(renderer)
                } catch (_: Exception) {
                }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglBase.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
                rendererRef = this
            }
        },
        update = { renderer ->
            renderer.setMirror(mirror)
        },
        onRelease = { renderer ->
            rendererRef = null
            try {
                track.removeSink(renderer)
                renderer.release()
            } catch (_: Exception) {
            }
        },
        modifier = modifier
    )
}

@Composable
private fun LocalStagePane(
    label: String,
    screenShareActive: Boolean,
    screenSharePaused: Boolean,
    bitmap: android.graphics.Bitmap?,
    localScreenTrack: VideoTrack?,
    localCameraTrack: VideoTrack?,
    mirrorCamera: Boolean,
    eglBase: EglBase,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0C101B),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, accentColor),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                screenShareActive && bitmap != null && !screenSharePaused -> {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Live local screen share",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                screenShareActive && localScreenTrack != null && !screenSharePaused -> {
                    WebRtcVideoView(
                        track = localScreenTrack,
                        eglBase = eglBase,
                        mirror = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                !screenShareActive && localCameraTrack != null -> {
                    WebRtcVideoView(
                        track = localCameraTrack,
                        eglBase = eglBase,
                        mirror = mirrorCamera,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.ScreenShare, contentDescription = null, tint = accentColor, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (screenSharePaused) "Stream Paused" else if (screenShareActive) "Capturing Screen..." else "Tap Share to broadcast your screen",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PeerWebRtcStreamPane(
    label: String,
    remoteTrack: VideoTrack?,
    eglBase: EglBase,
    isPaused: Boolean,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0F1926),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, AquaTeal),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (remoteTrack != null && !isPaused) {
                WebRtcVideoView(
                    track = remoteTrack,
                    eglBase = eglBase,
                    mirror = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(Icons.Default.Devices, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(34.dp))
                    Text(
                        text = if (isPaused) "Partner Stream Paused" else "Waiting for Partner WebRTC Video / Screen Track",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
                    )
                    TextButton(onClick = onTogglePause) {
                        Text(if (isPaused) "Resume View" else "Pause Partner View", color = AquaTeal)
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = AquaTeal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun CallControlCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    accent: Color = ElectricIndigo,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (active) accent.copy(alpha = 0.25f) else Color(0xFF252C44),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = if (active) Color.White else Color(0xFF94A3B8))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}
