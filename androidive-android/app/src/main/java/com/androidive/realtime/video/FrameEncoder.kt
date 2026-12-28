package com.androidive.realtime.video

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class FrameSamplingConfig(
    val maxWidth: Int = 720,
    val maxHeight: Int = 1280,
    val targetFps: Float = 0.5f,
    val jpegQuality: Int = 65,
    val adaptiveQualityEnabled: Boolean = true
) {
    val intervalMs: Long
        get() = (1000f / targetFps.coerceAtLeast(0.1f)).toLong()
}

/**
 * Downscales and JPEG-compresses captured frames for providers that accept
 * sampled image frames rather than continuous full-frame-rate video.
 */
@Singleton
class AdaptiveFrameEncoder @Inject constructor() {
    var lastEncodeLatencyMs: Long? = null
        private set

    fun encode(
        bitmap: Bitmap,
        config: FrameSamplingConfig,
        constrainedNetwork: Boolean = false,
        onEncodeLatency: ((Long) -> Unit)? = null
    ): ByteArray {
        val startNs = System.nanoTime()
        val scale = minOf(
            config.maxWidth.toFloat() / bitmap.width.toFloat(),
            config.maxHeight.toFloat() / bitmap.height.toFloat(),
            1f
        )
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }
        val quality = if (config.adaptiveQualityEnabled && constrainedNetwork) {
            (config.jpegQuality - 20).coerceIn(30, 85)
        } else {
            config.jpegQuality.coerceIn(30, 95)
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        lastEncodeLatencyMs = elapsedMs
        onEncodeLatency?.invoke(elapsedMs)
        return out.toByteArray()
    }
}
