package com.example.screenshare

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

class AudioCallHardwareManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _networkQuality = MutableStateFlow(NetworkQuality.HD_OPTIMAL)
    val networkQuality: StateFlow<NetworkQuality> = _networkQuality.asStateFlow()

    private val _currentRoute = MutableStateFlow(AudioRoute.SPEAKER)
    val currentRoute: StateFlow<AudioRoute> = _currentRoute.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentRecordingFile: File? = null
    private var recordingStartMs: Long = 0L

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
        } catch (_: Exception) {
        }
    }

    fun startVoiceNoteRecording(): Boolean {
        return try {
            stopVoiceNotePlayback()
            val file = File(appContext.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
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
            recordingStartMs = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            Log.e("AudioCallHardware", "Failed to start voice note recording", e)
            false
        }
    }

    fun stopVoiceNoteRecording(): Pair<File?, Int> {
        return try {
            val durationSec = ((System.currentTimeMillis() - recordingStartMs) / 1000L).toInt().coerceAtLeast(1)
            mediaRecorder?.apply {
                stop()
                release()
            }
            mediaRecorder = null
            currentRecordingFile to durationSec
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Stop recording error: ${e.message}")
            mediaRecorder?.release()
            mediaRecorder = null
            null to 0
        }
    }

    fun playAudioFile(path: String, onFinished: () -> Unit) {
        try {
            stopVoiceNotePlayback()
            val player = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    onFinished()
                }
                start()
            }
            mediaPlayer = player
        } catch (e: Exception) {
            Log.w("AudioCallHardware", "Playback failed: ${e.message}")
            onFinished()
        }
    }

    fun stopVoiceNotePlayback() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
    }

    fun release() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
        stopVoiceNotePlayback()
        mediaRecorder?.release()
        mediaRecorder = null
        resetCallAudio()
    }
}
