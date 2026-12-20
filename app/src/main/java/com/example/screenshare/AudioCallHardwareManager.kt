package com.example.screenshare

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class AudioRoute {
    EARPIECE,
    SPEAKER,
    BLUETOOTH
}

enum class NetworkQuality {
    HD_OPTIMAL,
    LOW_BANDWIDTH,
    RECONNECTING
}

data class VoiceRecordingUiState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedSeconds: Int = 0,
    val amplitudes: List<Float> = emptyList(),
    val filePath: String = ""
)

data class VoicePlaybackUiState(
    val playingMessageId: String? = null,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)

class AudioCallHardwareManager(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _networkQuality = MutableStateFlow(NetworkQuality.HD_OPTIMAL)
    val networkQuality: StateFlow<NetworkQuality> = _networkQuality.asStateFlow()

    private val _currentRoute = MutableStateFlow(AudioRoute.SPEAKER)
    val currentRoute: StateFlow<AudioRoute> = _currentRoute.asStateFlow()

    private val _voiceRecordingState = MutableStateFlow(VoiceRecordingUiState())
    val voiceRecordingState: StateFlow<VoiceRecordingUiState> = _voiceRecordingState.asStateFlow()

    private val _voicePlaybackState = MutableStateFlow(VoicePlaybackUiState())
    val voicePlaybackState: StateFlow<VoicePlaybackUiState> = _voicePlaybackState.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentRecordingFile: File? = null
    private var accumulatedRecordingMs: Long = 0L
    private var segmentStartMs: Long = 0L
    private var recordingTickerJob: Job? = null
    private var playbackTickerJob: Job? = null
    private var callAudioFocusRequest: AudioFocusRequest? = null
    private var hasCallAudioFocus: Boolean = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            evaluateNetwork(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            evaluateNetwork(network, caps)
        }

        override fun onLost(network: Network) {
            _networkQuality.value = NetworkQuality.RECONNECTING
        }
    }

    init {
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
            evaluateNetwork(connectivityManager.activeNetwork)
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Network callback unavailable: ${e.message}")
        }
    }

    private fun evaluateNetwork(network: Network?, capsOverride: NetworkCapabilities? = null) {
        val caps = capsOverride ?: network?.let { connectivityManager.getNetworkCapabilities(it) }
        if (caps == null) {
            _networkQuality.value = NetworkQuality.RECONNECTING
            return
        }
        val downKbps = caps.linkDownstreamBandwidthKbps
        _networkQuality.value = if (downKbps in 1..1500) {
            NetworkQuality.LOW_BANDWIDTH
        } else {
            NetworkQuality.HD_OPTIMAL
        }
    }

    fun setAudioRoute(route: AudioRoute, muted: Boolean = false) {
        _currentRoute.value = route
        try {
            requestCallAudioFocus()
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isMicrophoneMute = muted
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = when (route) {
                    AudioRoute.SPEAKER -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    AudioRoute.EARPIECE -> AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    AudioRoute.BLUETOOTH -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
                val match = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == targetType || (route == AudioRoute.BLUETOOTH && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
                if (match != null) {
                    audioManager.setCommunicationDevice(match)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = (route == AudioRoute.SPEAKER)
                }
            } else {
                @Suppress("DEPRECATION")
                when (route) {
                    AudioRoute.SPEAKER -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = true
                    }
                    AudioRoute.EARPIECE -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                    AudioRoute.BLUETOOTH -> {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Audio route update warning: ${e.message}")
        }
    }

    fun setMuted(muted: Boolean) {
        try {
            audioManager.isMicrophoneMute = muted
        } catch (_: Exception) {
        }
    }

    fun hasBluetoothDeviceAvailable(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.availableCommunicationDevices.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoAvailableOffCall ||
                    audioManager.isBluetoothA2dpOn ||
                    audioManager.isBluetoothScoOn
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun requestCallAudioFocus() {
        if (hasCallAudioFocus) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { }
                    .build()
                val granted = audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                callAudioFocusRequest = req
                hasCallAudioFocus = granted
            } else {
                @Suppress("DEPRECATION")
                val granted = audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                hasCallAudioFocus = granted
            }
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Audio focus request warning: ${e.message}")
        }
    }

    private fun abandonCallAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                callAudioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                callAudioFocusRequest = null
            } else if (hasCallAudioFocus) {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        } finally {
            hasCallAudioFocus = false
        }
    }

    fun resetCallAudio() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.isMicrophoneMute = false
            audioManager.mode = AudioManager.MODE_NORMAL
            abandonCallAudioFocus()
        } catch (_: Exception) {
        }
    }

    fun voiceMediaDirectory(): File = File(appContext.filesDir, "media/voice").apply { mkdirs() }

    fun startVoiceNoteRecording(): Boolean {
        return try {
            stopVoiceNotePlayback()
            cancelVoiceNoteRecording()
            val dir = voiceMediaDirectory()
            val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            currentRecordingFile = file
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setAudioEncodingBitRate(64000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            accumulatedRecordingMs = 0L
            segmentStartMs = System.currentTimeMillis()
            _voiceRecordingState.value = VoiceRecordingUiState(
                isRecording = true,
                isPaused = false,
                elapsedSeconds = 0,
                amplitudes = emptyList(),
                filePath = file.absolutePath
            )
            startRecordingTicker()
            true
        } catch (e: Exception) {
            Log.e("AudioCallHardware", "Failed to start voice note recording", e)
            _voiceRecordingState.value = VoiceRecordingUiState()
            false
        }
    }

    private fun startRecordingTicker() {
        recordingTickerJob?.cancel()
        recordingTickerJob = scope.launch {
            while (_voiceRecordingState.value.isRecording) {
                val cur = _voiceRecordingState.value
                if (!cur.isPaused) {
                    val activeElapsedMs = accumulatedRecordingMs + (System.currentTimeMillis() - segmentStartMs)
                    val amp = try {
                        ((mediaRecorder?.maxAmplitude ?: 0) / 18_000f).coerceIn(0.10f, 1.0f)
                    } catch (_: Exception) {
                        0.15f
                    }
                    val bars = (cur.amplitudes + amp).takeLast(28)
                    _voiceRecordingState.value = cur.copy(
                        elapsedSeconds = (activeElapsedMs / 1000L).toInt(),
                        amplitudes = bars
                    )
                }
                delay(120L)
            }
        }
    }

    fun pauseVoiceNoteRecording() {
        if (!_voiceRecordingState.value.isRecording || _voiceRecordingState.value.isPaused) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                mediaRecorder?.pause()
                accumulatedRecordingMs += (System.currentTimeMillis() - segmentStartMs).coerceAtLeast(0L)
                _voiceRecordingState.value = _voiceRecordingState.value.copy(isPaused = true)
            }
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Pause recording warning: ${e.message}")
        }
    }

    fun resumeVoiceNoteRecording() {
        if (!_voiceRecordingState.value.isRecording || !_voiceRecordingState.value.isPaused) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                mediaRecorder?.resume()
                segmentStartMs = System.currentTimeMillis()
                _voiceRecordingState.value = _voiceRecordingState.value.copy(isPaused = false)
            }
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Resume recording warning: ${e.message}")
        }
    }

    fun cancelVoiceNoteRecording() {
        recordingTickerJob?.cancel()
        recordingTickerJob = null
        try {
            mediaRecorder?.apply {
                try { stop() } catch (_: Exception) {}
                release()
            }
        } catch (_: Exception) {
        }
        mediaRecorder = null
        currentRecordingFile?.let { f ->
            if (f.exists()) f.delete()
        }
        currentRecordingFile = null
        accumulatedRecordingMs = 0L
        _voiceRecordingState.value = VoiceRecordingUiState()
    }

    fun stopVoiceNoteRecording(): Pair<File?, Int> {
        recordingTickerJob?.cancel()
        recordingTickerJob = null
        return try {
            val totalMs = if (_voiceRecordingState.value.isPaused) {
                accumulatedRecordingMs
            } else {
                accumulatedRecordingMs + (System.currentTimeMillis() - segmentStartMs).coerceAtLeast(0L)
            }
            val durationSec = (totalMs / 1000L).toInt().coerceAtLeast(1)
            mediaRecorder?.apply {
                stop()
                release()
            }
            mediaRecorder = null
            val outFile = currentRecordingFile
            currentRecordingFile = null
            accumulatedRecordingMs = 0L
            _voiceRecordingState.value = VoiceRecordingUiState()
            outFile to durationSec
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Stop recording error: ${e.message}")
            mediaRecorder?.release()
            mediaRecorder = null
            _voiceRecordingState.value = VoiceRecordingUiState()
            null to 0
        }
    }

    fun playAudioFile(path: String, messageId: String = path, onFinished: () -> Unit = {}) {
        try {
            stopVoiceNotePlayback()
            val player = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    stopVoiceNotePlayback()
                    onFinished()
                }
                start()
            }
            mediaPlayer = player
            _voicePlaybackState.value = VoicePlaybackUiState(
                playingMessageId = messageId,
                isPlaying = true,
                isPaused = false,
                positionMs = 0,
                durationMs = player.duration.coerceAtLeast(1)
            )
            startPlaybackTicker()
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Playback failed: ${e.message}")
            _voicePlaybackState.value = VoicePlaybackUiState()
            onFinished()
        }
    }

    private fun startPlaybackTicker() {
        playbackTickerJob?.cancel()
        playbackTickerJob = scope.launch {
            while (mediaPlayer != null) {
                val p = mediaPlayer ?: break
                val cur = _voicePlaybackState.value
                try {
                    _voicePlaybackState.value = cur.copy(
                        isPlaying = p.isPlaying,
                        positionMs = p.currentPosition.coerceAtLeast(0),
                        durationMs = p.duration.coerceAtLeast(1)
                    )
                } catch (_: Exception) {
                    break
                }
                delay(150L)
            }
        }
    }

    fun pauseAudioPlayback() {
        val p = mediaPlayer ?: return
        try {
            if (p.isPlaying) {
                p.pause()
                _voicePlaybackState.value = _voicePlaybackState.value.copy(
                    isPlaying = false,
                    isPaused = true,
                    positionMs = p.currentPosition.coerceAtLeast(0)
                )
            }
        } catch (_: Exception) {
        }
    }

    fun resumeAudioPlayback() {
        val p = mediaPlayer ?: return
        try {
            p.start()
            _voicePlaybackState.value = _voicePlaybackState.value.copy(
                isPlaying = true,
                isPaused = false
            )
        } catch (_: Exception) {
        }
    }

    fun seekAudioPlayback(positionMs: Int) {
        val p = mediaPlayer ?: return
        try {
            val clamped = positionMs.coerceIn(0, p.duration.coerceAtLeast(1))
            p.seekTo(clamped)
            _voicePlaybackState.value = _voicePlaybackState.value.copy(positionMs = clamped)
        } catch (_: Exception) {
        }
    }

    fun stopVoiceNotePlayback() {
        playbackTickerJob?.cancel()
        playbackTickerJob = null
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
            _voicePlaybackState.value = VoicePlaybackUiState()
        }
    }

    fun release() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
        stopVoiceNotePlayback()
        cancelVoiceNoteRecording()
        resetCallAudio()
    }
}
