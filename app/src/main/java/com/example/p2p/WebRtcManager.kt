package com.example.p2p

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Base64
import android.util.Log
import com.example.core.CryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    val localVideoTrack: VideoTrack? = null,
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
 * - Real PeerConnection + DataChannel (`together_data`) for E2EE chat, ACKs, and chunked file transfer
 * - Real AudioTrack & Camera2 VideoTrack + ScreenCapturerAndroid (`MediaProjection`)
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
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: VideoCapturer? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var myUid: String = ""
    private var myName: String = ""
    private var activePeerUid: String = ""
    private var turnConfig = TurnConfig()
    private val pendingIceCandidates = Collections.synchronizedList(mutableListOf<IceCandidate>())
    private var remoteDescriptionSet = false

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
        val audioModule = JavaAudioDeviceModule.builder(appContext).createAudioDeviceModule()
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
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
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

    fun startPeerSession(
        peerUid: String,
        enableAudio: Boolean,
        enableVideo: Boolean,
        isInitiator: Boolean,
        peerLanIp: String = ""
    ) {
        activePeerUid = peerUid
        remoteDescriptionSet = false
        pendingIceCandidates.clear()

        val pcf = ensureFactory()
        peerConnection?.close()
        peerConnection = null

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
                    PeerConnection.IceConnectionState.COMPLETED -> "CONNECTED"
                    PeerConnection.IceConnectionState.FAILED -> "FAILED"
                    PeerConnection.IceConnectionState.DISCONNECTED,
                    PeerConnection.IceConnectionState.CLOSED -> "DISCONNECTED"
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
                scope.launch {
                    val payload = JSONObject()
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)
                        .toString()
                    onSendSignalingEnvelope(
                        activePeerUid,
                        P2pEnvelope(
                            packetId = "ice_${UUID.randomUUID()}",
                            type = P2pPacketTypes.RTC_ICE,
                            senderUid = myUid,
                            senderName = myName,
                            targetUid = activePeerUid,
                            payloadJson = payload
                        )
                    )
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                val track = stream?.videoTracks?.firstOrNull()
                if (track != null) {
                    _state.value = _state.value.copy(remoteVideoTrack = track)
                }
            }

            override fun onRemoveStream(stream: MediaStream?) {
                _state.value = _state.value.copy(remoteVideoTrack = null)
            }

            override fun onDataChannel(dc: DataChannel?) {
                if (dc != null) attachDataChannel(dc)
            }

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    _state.value = _state.value.copy(remoteVideoTrack = track)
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
            createAndSendOffer(pc, peerUid)
        }
    }

    private fun attachDataChannel(dc: DataChannel) {
        dataChannel = dc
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

    private suspend fun handleIncomingMediaChunk(env: P2pEnvelope) {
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
                val mediaDir = File(appContext.filesDir, "media").apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val destFile = File(mediaDir, "${messageId}_$safeName")
                destFile.writeBytes(allBytes)
                val actualSha = CryptoManager.sha256Hex(allBytes.decodeToString())
                val fileSha = com.example.core.KeystoreCryptoManager.sha256File(destFile)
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
        if (!file.exists()) return
        cancelledTransfers.remove(messageId)
        scope.launch {
            val bytes = file.readBytes()
            val sha256 = com.example.core.KeystoreCryptoManager.sha256File(file)
            val chunkSize = 12 * 1024 // 12 KB chunks for reliable DataChannel delivery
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
                if (!sentDirect && totalChunks <= 6) {
                    // Fallback over encrypted relay only for small voice notes / thumbnails
                    onSendSignalingEnvelope(peerUid, env)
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
        try {
            val constraints = MediaConstraints()
            val src = pcf.createAudioSource(constraints)
            val track = pcf.createAudioTrack("ARDAMSa0", src)
            track.setEnabled(true)
            audioSource = src
            localAudioTrack = track
            pc.addTrack(track, listOf("TOGETHER_STREAM"))
        } catch (e: Exception) {
            Log.w(TAG, "Audio track init skipped: ${e.message}")
        }
    }

    private fun attachLocalCameraTrack(pc: PeerConnection, pcf: PeerConnectionFactory, front: Boolean) {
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
            pc.addTrack(track, listOf("TOGETHER_STREAM"))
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
            stopVideoCapturers()
            val capturer = ScreenCapturerAndroid(
                mediaProjectionIntent,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        _state.value = _state.value.copy(screenSharingActive = false)
                    }
                }
            )
            screenCapturer = capturer
            val helper = SurfaceTextureHelper.create("TogetherScreenCapture", eglBase.eglBaseContext)
            surfaceTextureHelper = helper
            val src = pcf.createVideoSource(true)
            videoSource = src
            capturer.initialize(helper, appContext, src.capturerObserver)
            capturer.startCapture(720, 1280, 15)
            val track = pcf.createVideoTrack("TOGETHER_SCREEN", src)
            track.setEnabled(true)
            localVideoTrack = track
            pc.addTrack(track, listOf("TOGETHER_SCREEN_STREAM"))
            _state.value = _state.value.copy(localVideoTrack = track, screenSharingActive = true)
            if (activePeerUid.isNotBlank()) {
                createAndSendOffer(pc, activePeerUid)
            }
        } catch (e: Exception) {
            Log.w(TAG, "WebRTC ScreenCapturer error: ${e.message}")
        }
    }

    fun stopScreenShareTrack() {
        try {
            screenCapturer?.stopCapture()
            screenCapturer?.dispose()
            screenCapturer = null
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(screenSharingActive = false)
    }

    private fun createAndSendOffer(pc: PeerConnection, peerUid: String) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null) return
                pc.setLocalDescription(SimpleSdpObserver(), sdp)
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
        }, constraints)
    }

    fun handleIncomingOffer(senderUid: String, sdpText: String, enableAudio: Boolean, enableVideo: Boolean) {
        if (peerConnection == null || activePeerUid != senderUid) {
            startPeerSession(senderUid, enableAudio, enableVideo, isInitiator = false)
        }
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingIce(pc)
                val constraints = MediaConstraints()
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answer: SessionDescription?) {
                        if (answer == null) return
                        pc.setLocalDescription(SimpleSdpObserver(), answer)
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
                }, constraints)
            }
        }, SessionDescription(SessionDescription.Type.OFFER, sdpText))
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
        localVideoTrack?.setEnabled(enabled)
    }

    private fun stopVideoCapturers() {
        try {
            videoCapturer?.stopCapture()
            videoCapturer?.dispose()
        } catch (_: Exception) {
        }
        videoCapturer = null
        try {
            screenCapturer?.stopCapture()
            screenCapturer?.dispose()
        } catch (_: Exception) {
        }
        screenCapturer = null
        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null
    }

    fun closeSession() {
        stopVideoCapturers()
        try {
            dataChannel?.close()
            dataChannel?.dispose()
            dataChannel = null
            peerConnection?.close()
            peerConnection?.dispose()
            peerConnection = null
            localAudioTrack?.dispose()
            localAudioTrack = null
            audioSource?.dispose()
            audioSource = null
            localVideoTrack?.dispose()
            localVideoTrack = null
            videoSource?.dispose()
            videoSource = null
        } catch (_: Exception) {
        }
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
