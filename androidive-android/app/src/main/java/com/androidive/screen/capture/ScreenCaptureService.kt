package com.androidive.screen.capture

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
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.androidive.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream

data class CaptureState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val width: Int = 720,
    val height: Int = 1280,
    val samplingFps: Float = 0.5f,
    val framesSampled: Long = 0L,
    val framesSkippedUnchanged: Long = 0L,
    val framesDropped: Long = 0L,
    val lastEncodeLatencyMs: Long = 0L,
    val revocationReason: String? = null
)

/**
 * Foreground service with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION.
 * Captures sampled JPEG frames via VirtualDisplay + ImageReader, respecting pause/resume,
 * secure windows (FLAG_SECURE), and immediate revocation cleanup.
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var lastFrameTimestampMs: Long = 0L
    private var lastPixelHash: Long? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCaptureInternal()
            _state.value = CaptureState(
                isActive = false,
                isPaused = false,
                revocationReason = "Screen capture permission was stopped or revoked."
            )
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureInternal()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                _state.value = _state.value.copy(isPaused = true)
                return START_STICKY
            }
            ACTION_RESUME -> {
                _state.value = _state.value.copy(isPaused = false)
                return START_STICKY
            }
            ACTION_START -> {
                ensureNotificationChannel()
                val notification = buildNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultData != null) {
                    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjection = manager.getMediaProjection(resultCode, resultData)?.apply {
                        registerCallback(projectionCallback, null)
                    }
                    startVirtualDisplayLoop()
                    _state.value = CaptureState(isActive = true, isPaused = false)
                } else {
                    _state.value = CaptureState(isActive = false, revocationReason = "Missing projection token.")
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startVirtualDisplayLoop() {
        // Release any prior capture loop to prevent thread/surface leaks on recreation.
        releaseVirtualDisplayResources()

        val projection = mediaProjection ?: return
        val metrics = resources.displayMetrics
        val targetW = 720
        val targetH = ((targetW.toFloat() / metrics.widthPixels.coerceAtLeast(1)) * metrics.heightPixels)
            .toInt()
            .coerceIn(720, 1600)

        val thread = HandlerThread("AndroidiveFrameSampler").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val current = _state.value
                val minIntervalMs = (1000f / current.samplingFps.coerceAtLeast(0.1f)).toLong()
                val now = System.currentTimeMillis()
                if (!current.isActive || current.isPaused || now - lastFrameTimestampMs < minIntervalMs) {
                    return@setOnImageAvailableListener
                }
                val plane = image.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val buffer = plane.buffer ?: return@setOnImageAvailableListener
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                if (pixelStride <= 0 || rowStride <= 0 || buffer.remaining() <= 0) {
                    return@setOnImageAvailableListener
                }
                lastFrameTimestampMs = now

                // Sparse 8x8 hash directly over ByteBuffer BEFORE allocating a Bitmap.
                var hash = 1125899906842597L
                val stepX = (targetW / 8).coerceAtLeast(1)
                val stepY = (targetH / 8).coerceAtLeast(1)
                val capacity = buffer.limit()
                var py = 0
                while (py < targetH) {
                    var px = 0
                    while (px < targetW) {
                        val idx = py * rowStride + px * pixelStride
                        if (idx + 3 < capacity) {
                            hash = 31L * hash + buffer.getInt(idx).toLong()
                        }
                        px += stepX
                    }
                    py += stepY
                }
                if (lastPixelHash != null && lastPixelHash == hash) {
                    _state.value = current.copy(framesSkippedUnchanged = current.framesSkippedUnchanged + 1L)
                    return@setOnImageAvailableListener
                }
                lastPixelHash = hash

                val startNs = System.nanoTime()
                val rowPadding = rowStride - pixelStride * targetW
                val bitmap = Bitmap.createBitmap(
                    targetW + rowPadding / pixelStride,
                    targetH,
                    Bitmap.Config.ARGB_8888
                )
                buffer.rewind()
                bitmap.copyPixelsFromBuffer(buffer)
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, targetW, targetH)
                if (cropped !== bitmap) bitmap.recycle()
                val out = ByteArrayOutputStream()
                cropped.compress(Bitmap.CompressFormat.JPEG, 65, out)
                cropped.recycle()
                val encodeMs = (System.nanoTime() - startNs) / 1_000_000L
                val emitted = _frames.tryEmit(out.toByteArray())
                _state.value = current.copy(
                    width = targetW,
                    height = targetH,
                    framesSampled = current.framesSampled + 1L,
                    framesDropped = current.framesDropped + if (emitted) 0L else 1L,
                    lastEncodeLatencyMs = encodeMs
                )
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "AndroidiveCapture",
            targetW,
            targetH,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    private fun releaseVirtualDisplayResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        lastPixelHash = null
    }

    private fun stopCaptureInternal() {
        releaseVirtualDisplayResources()
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        _state.value = CaptureState(isActive = false, isPaused = false)
    }

    override fun onDestroy() {
        stopCaptureInternal()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_notification_title),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_androidive_logo)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(getString(R.string.capture_notification_text))
            .setOngoing(true)
            .addAction(0, getString(R.string.stop), stopPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "androidive_media_projection"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START = "com.androidive.action.START_CAPTURE"
        const val ACTION_PAUSE = "com.androidive.action.PAUSE_CAPTURE"
        const val ACTION_RESUME = "com.androidive.action.RESUME_CAPTURE"
        const val ACTION_STOP = "com.androidive.action.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private val _state = MutableStateFlow(CaptureState())
        val state: StateFlow<CaptureState> = _state.asStateFlow()

        private val _frames = MutableSharedFlow<ByteArray>(extraBufferCapacity = 4)
        val frames: SharedFlow<ByteArray> = _frames.asSharedFlow()
    }
}
