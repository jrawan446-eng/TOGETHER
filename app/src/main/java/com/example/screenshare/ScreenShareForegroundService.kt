package com.example.screenshare

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ScreenShareState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val frameCount: Long = 0L,
    val latestBitmap: Bitmap? = null,
    val errorMessage: String? = null
)

object ScreenShareStateHolder {
    private val _state = MutableStateFlow(ScreenShareState())
    val state: StateFlow<ScreenShareState> = _state.asStateFlow()

    fun setActive(width: Int, height: Int) {
        _state.update {
            it.copy(
                active = true,
                paused = false,
                width = width,
                height = height,
                errorMessage = null
            )
        }
    }

    fun setPaused(paused: Boolean) {
        _state.update { it.copy(paused = paused) }
    }

    fun onFrame(bitmap: Bitmap) {
        _state.update {
            if (!it.active || it.paused) it
            else it.copy(frameCount = it.frameCount + 1L, latestBitmap = bitmap)
        }
    }

    fun setError(message: String) {
        _state.update { it.copy(active = false, paused = false, errorMessage = message) }
    }

    fun reset() {
        _state.value = ScreenShareState()
    }
}

class ScreenShareForegroundService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureHandler: Handler? = null
    private var lastFrameTimestampMs = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopScreenCapture()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopScreenCapture()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                ScreenShareStateHolder.setPaused(true)
                return START_STICKY
            }
            ACTION_RESUME -> {
                ScreenShareStateHolder.setPaused(false)
                return START_STICKY
            }
            ACTION_START -> {
                startForegroundWithNotification()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    ScreenShareStateHolder.setError("Screen capture permission was not granted.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startProjection(resultCode, resultData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification() {
        createNotificationChannel()
        val returnIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val returnPending = PendingIntent.getActivity(
            this,
            100,
            returnIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, ScreenShareForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.screen_share_notification_title))
            .setContentText(getString(R.string.screen_share_notification_body))
            .setOngoing(true)
            .setContentIntent(returnPending)
            .addAction(0, "Stop Sharing", stopPending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProjection(resultCode: Int, resultData: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                ScreenShareStateHolder.setError("MediaProjection unavailable on this device.")
                stopSelf()
                return
            }
            mediaProjection = projection
            captureHandler = Handler(Looper.getMainLooper())
            projection.registerCallback(projectionCallback, captureHandler)

            val metrics = DisplayMetrics()
            val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            val width = (metrics.widthPixels / 2).coerceAtLeast(360)
            val height = (metrics.heightPixels / 2).coerceAtLeast(640)
            val density = metrics.densityDpi

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ r ->
                val now = System.currentTimeMillis()
                if (now - lastFrameTimestampMs < 250L) {
                    r.acquireLatestImage()?.close()
                    return@setOnImageAvailableListener
                }
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    if (!ScreenShareStateHolder.state.value.paused) {
                        val plane = image.planes[0]
                        val buffer = plane.buffer
                        val pixelStride = plane.pixelStride
                        val rowStride = plane.rowStride
                        val rowPadding = rowStride - pixelStride * width
                        val bitmap = Bitmap.createBitmap(
                            width + rowPadding / pixelStride,
                            height,
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.copyPixelsFromBuffer(buffer)
                        val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
                        if (cropped != bitmap) bitmap.recycle()
                        lastFrameTimestampMs = now
                        ScreenShareStateHolder.onFrame(cropped)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Frame capture skipped: ${e.message}")
                } finally {
                    image.close()
                }
            }, captureHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "TogetherScreenShare",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )

            ScreenShareStateHolder.setActive(width, height)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaProjection", e)
            ScreenShareStateHolder.setError(e.localizedMessage ?: "Screen sharing failed to start.")
            stopScreenCapture()
            stopSelf()
        }
    }

    private fun stopScreenCapture() {
        try {
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
            mediaProjection = null
        } catch (e: Exception) {
            Log.w(TAG, "Cleanup warning: ${e.message}")
        } finally {
            ScreenShareStateHolder.reset()
        }
    }

    override fun onDestroy() {
        stopScreenCapture()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.screen_share_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "ScreenShareService"
        private const val CHANNEL_ID = "together_screen_share"
        private const val NOTIFICATION_ID = 4092

        const val ACTION_START = "com.example.screenshare.START"
        const val ACTION_STOP = "com.example.screenshare.STOP"
        const val ACTION_PAUSE = "com.example.screenshare.PAUSE"
        const val ACTION_RESUME = "com.example.screenshare.RESUME"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        fun startService(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}
