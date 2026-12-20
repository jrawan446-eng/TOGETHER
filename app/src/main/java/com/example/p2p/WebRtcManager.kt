package com.example.p2p

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Base64
import android.util.Log
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "WebRtcManager"

data class WebRtcSessionState(
    val activePeerUid: String = "",
    val connectionState: String = "IDLE", // IDLE, CONNECTING, CONNECTED, DISCONNECTED, FAILED
    val dataChannelOpen: Boolean = false,
    val transportMode: String = "Direct P2P", // LAN Direct, Direct P2P, TURN Relay
    val remoteVideoTrack: VideoTrack? = null,
    val remoteScreenTrack: VideoTrack? = null,
    val localVideoTrack: VideoTrack? = null,
    val localScreenTrack: VideoTrack? = null,
    val isFrontCamera: Boolean = true,
    val screenSharingActive: Boolean = false,
    val lastTransferProgress: Map<String, Float> = emptyMap()
)

data class TurnConfig(
    val enabled: Boolean = false,
    val url: String = "",
    val username: String = "",
    val credential: String = ""
)

/**
 * Genuine native Android WebRTC manager (`io.getstream:stream-webrtc-android`):
 * - Real PeerConnection + DataChannel (`together_data`) for E2EE chat, ACKs, and chunked file/voice transfer
 * - Separate Camera2 capture pipeline and ScreenCapturerAndroid pipeline so stopping screen share restores camera cleanly
 * - Automatic ICE restart on FAILED/DISCONNECTED or network switches
 * - Direct STUN ICE by default; zero automatic TURN usage unless user explicitly supplies TURN credentials
 */
class WebRtcManager(
    context: Context,
    private val networkMonitor: P2pNetworkMonitor,
    private val onSendSignalingEnvelope: suspend (targetUid: String, envelope: P2pEnvelope) -> Unit,
    private val onDataEnvelopeReceived: suspend (P2pEnvelope) -> Unit,
    private val onBinaryFileReceived: suspend (
        senderUid: String,
        chatId: String,
        messageId: String,
        fileName: String,
        mimeOrType: String,
        file: File,
        sha256: String
    ) -> Unit
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val eglBase: EglBase by lazy { EglBase.create() }
    private var factory: PeerConnectionFactory? = null

    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var audioSender: RtpSender? = null

    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var cameraSender: RtpSender? = null
    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var screenSource: VideoSource? = null
    private var localScreenTrack: VideoTrack? = null
    private var screenSender: RtpSender? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var screenSurfaceTextureHelper: SurfaceTextureHelper? = null

    private var myUid: String = ""
    private var myName: String = ""
    private var activePeerUid: String = ""
    private var turnConfig = TurnConfig()
    private val pendingIceCandidates = Collections.synchronizedList(mutableListOf<IceCandidate>())
    private var remoteDescriptionSet = false
    private var lastCameraEnabled = true
    private var lastIceRestartMs = 0L
    private var disconnectRestartJob: Job? = null

    private val cancelledTransfers = Collections.synchronizedSet(mutableSetOf<String>())
    private val incomingChunks = ConcurrentHashMap<String, IncomingChunkAssembler>()

    private val _state = MutableStateFlow(WebRtcSessionState())
    val state: StateFlow<WebRtcSessionState> = _state.asStateFlow()

    private class IncomingChunkAssembler(
        val senderUid: String,
        val chatId: String,
        val messageId: String,
        val fileName: String,
        val mediaType: String,
        val totalChunks: Int,
        val expectedSha256: String
    ) {
        val parts = arrayOfNulls<ByteArray>(totalChunks)
        var receivedCount = 0
    }

    fun configureIdentity(uid: String, displayName: String, turn: TurnConfig) {
        myUid = uid
        myName = displayName
        turnConfig = turn
    }

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                override fun onWebRtcAudioRecordInitError(errorMessage: String?) {
                    Log.e(TAG, "AudioRecord init error: $errorMessage")
                }
                override fun onWebRtcAudioRecordStartError(
                    errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                    errorMessage: String?
                ) {
                    Log.e(TAG, "AudioRecord start error ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioRecordError(errorMessage: String?) {
                    Log.e(TAG, "AudioRecord error: $errorMessage")
                }
            })
            .setAudioTrackErrorCallback(object : JavaAudioDeviceModule.AudioTrackErrorCallback {
                override fun onWebRtcAudioTrackInitError(errorMessage: String?) {
                    Log.e(TAG, "AudioTrack init error: $errorMessage")
                }
                override fun onWebRtcAudioTrackStartError(
                    errorCode: JavaAudioDeviceModule.AudioTrackStartErrorCode?,
                    errorMessage: String?
                ) {
                    Log.e(TAG, "AudioTrack start error ($errorCode): $errorMessage")
                }
                override fun onWebRtcAudioTrackError(errorMessage: String?) {
                    Log.e(TAG, "AudioTrack error: $errorMessage")
                }
            })
            .createAudioDeviceModule()
        val created = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
        audioModule.release()
        factory = created
        return created
    }

    private fun buildIceServers(): List<PeerConnection.IceServer> {
        val list = mutableListOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
        )
        if (turnConfig.enabled && turnConfig.url.isNotBlank()) {
            list.add(
                PeerConnection.IceServer.builder(turnConfig.url.trim())
                    .setUsername(turnConfig.username.trim())
                    .setPassword(turnConfig.credential)
                    .createIceServer()
            )
        }
        return list
    }

    @Synchronized
    fun startPeerSession(
        peerUid: String,
        enableAudio: Boolean,
        enableVideo: Boolean,
        isInitiator: Boolean,
        peerLanIp: String = ""
    ) {
        lastCameraEnabled = enableVideo
        val existingPc = peerConnection
        val pcf = ensureFactory()

        // Preserve existing healthy PeerConnection for same peer so we don't wipe incoming offer/ICE on Accept
        if (existingPc != null && activePeerUid == peerUid &&
            existingPc.connectionState() != PeerConnection.PeerConnectionState.CLOSED &&
            existingPc.connectionState() != PeerConnection.PeerConnectionState.FAILED
        ) {
            var addedMedia = false
            if (enableAudio && localAudioTrack == null) {
                attachLocalAudioTrack(existingPc, pcf)
                addedMedia = true
            }
            if (enableVideo && localVideoTrack == null) {
                attachLocalCameraTrack(existingPc, pcf, front = _state.value.isFrontCamera)
                addedMedia = true
            }
            if (addedMedia && existingPc.signalingState() == PeerConnection.SignalingState.STABLE) {
                createAndSendOffer(existingPc, peerUid, iceRestart = false)
            }
            return
        }

        // Preserve early ICE candidates if they arrived for this same peer before the offer/PC started.
        if (activePeerUid != peerUid) {
            synchronized(pendingIceCandidates) {
                pendingIceCandidates.clear()
            }
        }
        activePeerUid = peerUid
        remoteDescriptionSet = false
        closePeerConnectionOnly()

        val rtcConfig = PeerConnection.RTCConfiguration(buildIceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val initialTransport = when {
            peerLanIp.isNotBlank() -> "LAN Direct"
            turnConfig.enabled && turnConfig.url.isNotBlank() -> "Direct P2P / TURN Ready"
            else -> "Direct P2P"
        }
        _state.value = _state.value.copy(
            activePeerUid = peerUid,
            connectionState = "CONNECTING",
            transportMode = initialTransport
        )

        val pc = pcf.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}

            override fun onIceConnectionChange(iceState: PeerConnection.IceConnectionState?) {
                val mapped = when (iceState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        disconnectRestartJob?.cancel()
                        "CONNECTED"
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        scope.launch { restartIceIfActive() }
                        "FAILED"
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        disconnectRestartJob?.cancel()
                        disconnectRestartJob = scope.launch {
                            delay(2_800L)
                            if (_state.value.connectionState == "DISCONNECTED") {
                                restartIceIfActive()
                            }
                        }
                        "DISCONNECTED"
                    }
                    PeerConnection.IceConnectionState.CLOSED -> "DISCONNECTED"
                    else -> "CONNECTING"
                }
                _state.value = _state.value.copy(connectionState = mapped)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                val mapped = when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        disconnectRestartJob?.cancel()
                        "CONNECTED"
                    }
                    PeerConnection.PeerConnectionState.FAILED -> {
                        scope.launch { restartIceIfActive() }
                        "FAILED"
                    }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> {
                        disconnectRestartJob?.cancel()
                        disconnectRestartJob = scope.launch {
                            delay(2_800L)
                            if (_state.value.connectionState == "DISCONNECTED") {
                                restartIceIfActive()
                            }
                        }
                        "DISCONNECTED"
                    }
                    PeerConnection.PeerConnectionState.CLOSED -> "DISCONNECTED"
                    else -> "CONNECTING"
                }
                _state.value = _state.value.copy(connectionState = mapped)
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null || activePeerUid.isBlank()) return
                if (candidate.sdp.contains(" typ relay ")) {
                    _state.value = _state.value.copy(transportMode = "TURN Relay")
                }
                val peerTarget = activePeerUid
                scope.launch {
                    val payload = JSONObject()
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)
                        .toString()
                    onSendSignalingEnvelope(
                        peerTarget,
                        P2pEnvelope(
                            packetId = "ice_${UUID.randomUUID()}",
                            type = P2pPacketTypes.RTC_ICE,
                            senderUid = myUid,
                            senderName = myName,
                            targetUid = peerTarget,
                            payloadJson = payload
                        )
                    )
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}

            override fun onAddStream(stream: MediaStream?) {
                stream?.audioTracks?.forEach { audioTrack ->
                    try { audioTrack.setEnabled(true) } catch (_: Exception) {}
                }
                val track = stream?.videoTracks?.firstOrNull() ?: return
                assignRemoteVideoTrack(track, stream.id.orEmpty())
            }

            override fun onRemoveStream(stream: MediaStream?) {
                if (stream?.id?.contains("SCREEN", ignoreCase = true) == true) {
                    _state.value = _state.value.copy(remoteScreenTrack = null)
                } else {
                    _state.value = _state.value.copy(remoteVideoTrack = null)
                }
            }

            override fun onDataChannel(dc: DataChannel?) {
                if (dc != null) attachDataChannel(dc)
            }

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is AudioTrack) {
                    try { track.setEnabled(true) } catch (_: Exception) {}
                } else if (track is VideoTrack) {
                    val streamId = mediaStreams?.firstOrNull()?.id.orEmpty()
                    assignRemoteVideoTrack(track, streamId)
                }
            }
        }) ?: return

        peerConnection = pc

        if (enableAudio) attachLocalAudioTrack(pc, pcf)
        if (enableVideo) attachLocalCameraTrack(pc, pcf, front = _state.value.isFrontCamera)

        if (isInitiator) {
            val dcInit = DataChannel.Init().apply { ordered = true }
            val dc = pc.createDataChannel("together_data", dcInit)
            attachDataChannel(dc)
            createAndSendOffer(pc, peerUid, iceRestart = false)
        }
    }

    private fun assignRemoteVideoTrack(track: VideoTrack, streamId: String) {
        val currentCam = _state.value.remoteVideoTrack
        val isScreenTrack = streamId.contains("SCREEN", ignoreCase = true) ||
            track.id().contains("SCREEN", ignoreCase = true)
        if (isScreenTrack || (currentCam != null && currentCam.id() != track.id())) {
            _state.value = _state.value.copy(remoteScreenTrack = track)
        } else {
            _state.value = _state.value.copy(remoteVideoTrack = track)
        }
    }

    fun ensureLocalMediaAfterPermission(enableAudio: Boolean, enableVideo: Boolean) {
        val pc = peerConnection ?: return
        val pcf = ensureFactory()
        var changed = false
        if (enableAudio && localAudioTrack == null) {
            attachLocalAudioTrack(pc, pcf)
            changed = true
        }
        if (enableVideo && localVideoTrack == null) {
            lastCameraEnabled = true
            attachLocalCameraTrack(pc, pcf, front = _state.value.isFrontCamera)
            changed = true
        }
        if (changed && activePeerUid.isNotBlank() && pc.signalingState() == PeerConnection.SignalingState.STABLE) {
            createAndSendOffer(pc, activePeerUid, iceRestart = false)
        }
    }

    fun restartIceIfActive() {
        val pc = peerConnection ?: return
        val target = activePeerUid.ifBlank { return }
        val now = System.currentTimeMillis()
        if (now - lastIceRestartMs < 6_000L) return
        lastIceRestartMs = now
        try {
            pc.restartIce()
            createAndSendOffer(pc, target, iceRestart = true)
        } catch (e: Exception) {
            Log.w(TAG, "ICE restart skipped: ${e.message}")
        }
    }

    private fun attachDataChannel(dc: DataChannel) {
        dataChannel = dc
        _state.value = _state.value.copy(dataChannelOpen = dc.state() == DataChannel.State.OPEN)
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                val open = dc.state() == DataChannel.State.OPEN
                _state.value = _state.value.copy(dataChannelOpen = open)
            }

            override fun onMessage(buffer: DataChannel.Buffer?) {
                val data = buffer?.data ?: return
                val bytes = ByteArray(data.remaining())
                data.get(bytes)
                val text = String(bytes, Charsets.UTF_8)
                networkMonitor.recordMessageReceived(viaP2pDirect = true, bytes = bytes.size.toLong())
                scope.launch { handleDataChannelPayload(text) }
            }
        })
    }

    private suspend fun handleDataChannelPayload(text: String) {
        val env = P2pEnvelope.fromJson(text) ?: return
        if (env.type == P2pPacketTypes.MEDIA_CHUNK) {
            handleIncomingMediaChunk(env)
        } else {
            onDataEnvelopeReceived(env)
        }
    }

    suspend fun handleIncomingMediaChunk(env: P2pEnvelope) {
        try {
            val obj = JSONObject(env.payloadJson)
            val messageId = obj.getString("messageId")
            val fileName = obj.optString("fileName", "media_${messageId}.bin")
            val mediaType = obj.optString("mediaType", "FILE")
            val chunkIdx = obj.getInt("chunkIndex")
            val totalChunks = obj.getInt("totalChunks").coerceAtLeast(1)
            val expectedSha = obj.optString("sha256", "")
            val bytes = Base64.decode(obj.getString("dataBase64"), Base64.NO_WRAP)

            val assembler = incomingChunks.getOrPut(messageId) {
                IncomingChunkAssembler(
                    senderUid = env.senderUid,
                    chatId = env.chatId,
                    messageId = messageId,
                    fileName = fileName,
                    mediaType = mediaType,
                    totalChunks = totalChunks,
                    expectedSha256 = expectedSha
                )
            }
            if (chunkIdx in 0 until assembler.totalChunks && assembler.parts[chunkIdx] == null) {
                assembler.parts[chunkIdx] = bytes
                assembler.receivedCount++
                val progress = assembler.receivedCount.toFloat() / assembler.totalChunks.toFloat()
                _state.value = _state.value.copy(
                    lastTransferProgress = _state.value.lastTransferProgress + (messageId to progress)
                )
            }
            if (assembler.receivedCount >= assembler.totalChunks) {
                incomingChunks.remove(messageId)
                val outStream = ByteArrayOutputStream()
                assembler.parts.forEach { part -> if (part != null) outStream.write(part) }
                val allBytes = outStream.toByteArray()
                val baseDir = if (mediaType == "VOICE") {
                    File(appContext.filesDir, "media/voice")
                } else {
                    File(appContext.filesDir, "media")
                }.apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val destFile = File(baseDir, "${messageId}_$safeName")
                destFile.writeBytes(allBytes)
                val actualSha = CryptoManager.sha256Hex(allBytes.decodeToString())
                val fileSha = KeystoreCryptoManager.sha256File(destFile)
                if (expectedSha.isBlank() || expectedSha == fileSha || expectedSha == actualSha) {
                    onBinaryFileReceived(env.senderUid, env.chatId, messageId, fileName, mediaType, destFile, fileSha)
                } else {
                    destFile.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Chunk assembly error: ${e.message}")
        }
    }

    fun sendOverDataChannel(peerUid: String, envelope: P2pEnvelope): Boolean {
        val dc = dataChannel ?: return false
        if (activePeerUid != peerUid || dc.state() != DataChannel.State.OPEN) return false
        return try {
            val bytes = envelope.toJsonString().toByteArray(Charsets.UTF_8)
            val ok = dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
            if (ok) networkMonitor.recordP2pTransfer(bytes.size.toLong())
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun sendFileOverDataChannel(
        peerUid: String,
        chatId: String,
        messageId: String,
        file: File,
        mediaType: String
    ) {
        val maxTransferBytes = 25L * 1024L * 1024L // 25 MB safety limit for in-memory P2P chunking
        if (!file.exists()) return
        if (file.length() > maxTransferBytes) {
            Log.w(TAG, "File ${file.name} exceeds 25 MB P2P limit (${file.length()} bytes)")
            _state.value = _state.value.copy(
                lastTransferProgress = _state.value.lastTransferProgress + (messageId to -1f)
            )
            return
        }
        cancelledTransfers.remove(messageId)
        scope.launch {
            // Wait up to 4.5s for freshly created DataChannel to become OPEN
            for (attempt in 0 until 45) {
                if (activePeerUid == peerUid && dataChannel?.state() == DataChannel.State.OPEN) break
                delay(100L)
            }
            val bytes = file.readBytes()
            val sha256 = KeystoreCryptoManager.sha256File(file)
            val chunkSize = 12 * 1024 // 12 KB raw chunks (~16 KB base64) safe for DataChannel, LAN & relay
            val totalChunks = ((bytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
            for (idx in 0 until totalChunks) {
                if (messageId in cancelledTransfers) {
                    cancelledTransfers.remove(messageId)
                    break
                }
                val start = idx * chunkSize
                val end = minOf(bytes.size, start + chunkSize)
                val slice = bytes.copyOfRange(start, end)
                val payload = JSONObject()
                    .put("messageId", messageId)
                    .put("fileName", file.name)
                    .put("mediaType", mediaType)
                    .put("chunkIndex", idx)
                    .put("totalChunks", totalChunks)
                    .put("sha256", sha256)
                    .put("dataBase64", Base64.encodeToString(slice, Base64.NO_WRAP))
                    .toString()
                val env = P2pEnvelope(
                    packetId = "chunk_${messageId}_$idx",
                    type = P2pPacketTypes.MEDIA_CHUNK,
                    senderUid = myUid,
                    senderName = myName,
                    targetUid = peerUid,
                    chatId = chatId,
                    payloadJson = payload
                )
                val sentDirect = sendOverDataChannel(peerUid, env)
                if (!sentDirect) {
                    onSendSignalingEnvelope(peerUid, env)
                    if (totalChunks > 1) delay(45L)
                }
                _state.value = _state.value.copy(
                    lastTransferProgress = _state.value.lastTransferProgress + (messageId to ((idx + 1).toFloat() / totalChunks.toFloat()))
                )
            }
        }
    }

    fun cancelTransfer(messageId: String) {
        cancelledTransfers.add(messageId)
    }

    private fun attachLocalAudioTrack(pc: PeerConnection, pcf: PeerConnectionFactory) {
        if (localAudioTrack != null) return
        try {
            val constraints = MediaConstraints()
            val src = pcf.createAudioSource(constraints)
            val track = pcf.createAudioTrack("ARDAMSa0", src)
            track.setEnabled(true)
            audioSource = src
            localAudioTrack = track
            audioSender = pc.addTrack(track, listOf("TOGETHER_STREAM"))
        } catch (e: Exception) {
            Log.w(TAG, "Audio track init skipped: ${e.message}")
        }
    }

    private fun attachLocalCameraTrack(pc: PeerConnection, pcf: PeerConnectionFactory, front: Boolean) {
        if (localVideoTrack != null) return
        try {
            val enumerator = Camera2Enumerator(appContext)
            val deviceName = enumerator.deviceNames.firstOrNull {
                if (front) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
            } ?: enumerator.deviceNames.firstOrNull() ?: return
            val capturer = enumerator.createCapturer(deviceName, null) ?: return
            videoCapturer = capturer
            val helper = SurfaceTextureHelper.create("TogetherCapture", eglBase.eglBaseContext)
            surfaceTextureHelper = helper
            val src = pcf.createVideoSource(capturer.isScreencast)
            videoSource = src
            capturer.initialize(helper, appContext, src.capturerObserver)
            capturer.startCapture(640, 480, 24)
            val track = pcf.createVideoTrack("ARDAMSv0", src)
            track.setEnabled(true)
            localVideoTrack = track
            _state.value = _state.value.copy(localVideoTrack = track, isFrontCamera = front)
            cameraSender = pc.addTrack(track, listOf("TOGETHER_STREAM"))
        } catch (e: Exception) {
            Log.w(TAG, "Camera capture unavailable: ${e.message}")
        }
    }

    fun switchCamera() {
        val cam = videoCapturer as? CameraVideoCapturer ?: return
        cam.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                _state.value = _state.value.copy(isFrontCamera = isFrontCamera)
            }

            override fun onCameraSwitchError(errorDescription: String?) {}
        })
    }

    fun startScreenShareTrack(mediaProjectionIntent: Intent) {
        val pc = peerConnection ?: return
        val pcf = ensureFactory()
        try {
            stopScreenCapturerOnly()
            val capturer = ScreenCapturerAndroid(
                mediaProjectionIntent,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        scope.launch { stopScreenShareTrack() }
                    }
                }
            )
            screenCapturer = capturer
            val helper = SurfaceTextureHelper.create("TogetherScreenCapture", eglBase.eglBaseContext)
            screenSurfaceTextureHelper = helper
            val src = pcf.createVideoSource(true)
            screenSource = src
            capturer.initialize(helper, appContext, src.capturerObserver)
            capturer.startCapture(720, 1280, 15)
            val track = pcf.createVideoTrack("TOGETHER_SCREEN", src)
            track.setEnabled(true)
            localScreenTrack = track
            screenSender = pc.addTrack(track, listOf("TOGETHER_SCREEN_STREAM"))
            _state.value = _state.value.copy(localScreenTrack = track, screenSharingActive = true)
            if (activePeerUid.isNotBlank() && pc.signalingState() == PeerConnection.SignalingState.STABLE) {
                createAndSendOffer(pc, activePeerUid, iceRestart = false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "WebRTC ScreenCapturer error: ${e.message}")
        }
    }

    fun stopScreenShareTrack() {
        val pc = peerConnection
        stopScreenCapturerOnly()
        try {
            screenSender?.let { sender -> pc?.removeTrack(sender) }
        } catch (_: Exception) {
        }
        screenSender = null
        try {
            localScreenTrack?.dispose()
            screenSource?.dispose()
        } catch (_: Exception) {
        }
        localScreenTrack = null
        screenSource = null

        // Ensure camera track stays live when returning from screen share
        if (lastCameraEnabled && pc != null) {
            if (localVideoTrack == null) {
                attachLocalCameraTrack(pc, ensureFactory(), front = _state.value.isFrontCamera)
            } else {
                localVideoTrack?.setEnabled(true)
            }
        }
        _state.value = _state.value.copy(
            localScreenTrack = null,
            localVideoTrack = localVideoTrack,
            screenSharingActive = false
        )
        if (pc != null && activePeerUid.isNotBlank() && pc.signalingState() == PeerConnection.SignalingState.STABLE) {
            createAndSendOffer(pc, activePeerUid, iceRestart = false)
        }
    }

    private fun createAndSendOffer(pc: PeerConnection, peerUid: String, iceRestart: Boolean) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null) return
                // Only dispatch RTC_OFFER after setLocalDescription actually succeeds.
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        scope.launch {
                            val payload = JSONObject().put("sdp", sdp.description).toString()
                            onSendSignalingEnvelope(
                                peerUid,
                                P2pEnvelope(
                                    packetId = "offer_${UUID.randomUUID()}",
                                    type = P2pPacketTypes.RTC_OFFER,
                                    senderUid = myUid,
                                    senderName = myName,
                                    targetUid = peerUid,
                                    payloadJson = payload
                                )
                            )
                        }
                    }
                }, sdp)
            }
        }, constraints)
    }

    fun handleIncomingOffer(senderUid: String, sdpText: String, enableAudio: Boolean, enableVideo: Boolean) {
        if (peerConnection == null || activePeerUid != senderUid) {
            startPeerSession(senderUid, enableAudio, enableVideo, isInitiator = false)
        } else {
            ensureLocalMediaAfterPermission(enableAudio, enableVideo)
        }
        val pc = peerConnection ?: return

        val applyRemoteOffer: () -> Unit = {
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    remoteDescriptionSet = true
                    flushPendingIce(pc)
                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                    }
                    pc.createAnswer(object : SimpleSdpObserver() {
                        override fun onCreateSuccess(answer: SessionDescription?) {
                            if (answer == null) return
                            // Only dispatch RTC_ANSWER after setLocalDescription actually succeeds.
                            pc.setLocalDescription(object : SimpleSdpObserver() {
                                override fun onSetSuccess() {
                                    scope.launch {
                                        val payload = JSONObject().put("sdp", answer.description).toString()
                                        onSendSignalingEnvelope(
                                            senderUid,
                                            P2pEnvelope(
                                                packetId = "answer_${UUID.randomUUID()}",
                                                type = P2pPacketTypes.RTC_ANSWER,
                                                senderUid = myUid,
                                                senderName = myName,
                                                targetUid = senderUid,
                                                payloadJson = payload
                                            )
                                        )
                                    }
                                }
                            }, answer)
                        }
                    }, constraints)
                }
            }, SessionDescription(SessionDescription.Type.OFFER, sdpText))
        }

        // Glare guard: if we already have a local offer pending, rollback before applying remote offer.
        if (pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
            pc.setLocalDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    applyRemoteOffer()
                }
            }, SessionDescription(SessionDescription.Type.ROLLBACK, ""))
        } else {
            applyRemoteOffer()
        }
    }

    fun handleIncomingAnswer(sdpText: String) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIce(pc)
            }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdpText))
    }

    fun handleIncomingIce(payloadJson: String) {
        try {
            val obj = JSONObject(payloadJson)
            val candidate = IceCandidate(
                obj.getString("sdpMid"),
                obj.getInt("sdpMLineIndex"),
                obj.getString("candidate")
            )
            val pc = peerConnection
            if (pc != null && remoteDescriptionSet) {
                pc.addIceCandidate(candidate)
            } else {
                pendingIceCandidates.add(candidate)
            }
        } catch (_: Exception) {
        }
    }

    private fun flushPendingIce(pc: PeerConnection) {
        synchronized(pendingIceCandidates) {
            pendingIceCandidates.forEach { pc.addIceCandidate(it) }
            pendingIceCandidates.clear()
        }
    }

    fun setMicMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setVideoEnabled(enabled: Boolean) {
        lastCameraEnabled = enabled
        localVideoTrack?.setEnabled(enabled)
        if (enabled && localVideoTrack == null) {
            val pc = peerConnection ?: return
            attachLocalCameraTrack(pc, ensureFactory(), front = _state.value.isFrontCamera)
            if (activePeerUid.isNotBlank() && pc.signalingState() == PeerConnection.SignalingState.STABLE) {
                createAndSendOffer(pc, activePeerUid, iceRestart = false)
            }
        }
    }

    private fun stopCameraCapturerOnly() {
        try {
            videoCapturer?.stopCapture()
            videoCapturer?.dispose()
        } catch (_: Exception) {
        }
        videoCapturer = null
        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null
    }

    private fun stopScreenCapturerOnly() {
        try {
            screenCapturer?.stopCapture()
            screenCapturer?.dispose()
        } catch (_: Exception) {
        }
        screenCapturer = null
        try {
            screenSurfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        screenSurfaceTextureHelper = null
    }

    private fun closePeerConnectionOnly() {
        stopCameraCapturerOnly()
        stopScreenCapturerOnly()
        try {
            dataChannel?.close()
            dataChannel?.dispose()
            dataChannel = null
            peerConnection?.close()
            peerConnection?.dispose()
            peerConnection = null
            audioSender = null
            cameraSender = null
            screenSender = null
            localAudioTrack?.dispose()
            localAudioTrack = null
            audioSource?.dispose()
            audioSource = null
            localVideoTrack?.dispose()
            localVideoTrack = null
            videoSource?.dispose()
            videoSource = null
            localScreenTrack?.dispose()
            localScreenTrack = null
            screenSource?.dispose()
            screenSource = null
        } catch (_: Exception) {
        }
    }

    fun closeSession() {
        disconnectRestartJob?.cancel()
        disconnectRestartJob = null
        synchronized(pendingIceCandidates) {
            pendingIceCandidates.clear()
        }
        remoteDescriptionSet = false
        closePeerConnectionOnly()
        activePeerUid = ""
        _state.value = WebRtcSessionState()
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {
            Log.w(TAG, "SDP create failure: $error")
        }
        override fun onSetFailure(error: String?) {
            Log.w(TAG, "SDP set failure: $error")
        }
    }
}
