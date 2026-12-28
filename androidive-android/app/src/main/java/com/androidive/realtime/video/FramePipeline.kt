package com.androidive.realtime.video

import kotlin.math.abs

enum class FrameDeliveryMode {
    NONE,
    SAMPLED_IMAGES,
    WEBRTC_VIDEO_TRACK
}

data class TimestampedFrame(
    val sequenceId: Long,
    val captureTimestampMs: Long,
    val width: Int,
    val height: Int,
    val contentHash: Long,
    val encodedBytes: ByteArray
)

data class VisionPipelineStats(
    val deliveryMode: FrameDeliveryMode = FrameDeliveryMode.SAMPLED_IMAGES,
    val framesAccepted: Long = 0L,
    val framesDroppedBackpressure: Long = 0L,
    val framesSkippedUnchanged: Long = 0L,
    val framesSkippedRateLimit: Long = 0L,
    val lastSequenceId: Long = 0L,
    val lastCaptureToSendLatencyMs: Long = 0L
)

/**
 * Pure Kotlin frame scheduler providing:
 * - Strict monotonic sequence ordering
 * - Adaptive FPS throttling based on network/latency conditions
 * - Content-hash deduplication to skip redundant JPEG encoding & uploads
 * - Single-slot drop-oldest backpressure when downstream falls behind
 */
class VisionFrameScheduler(
    private val baseIntervalMs: Long = 1_000L,
    private val constrainedIntervalMs: Long = 2_500L,
    private val highLatencyThresholdMs: Long = 800L
) {
    private var sequenceCounter: Long = 0L
    private var lastAcceptedAtMs: Long = -1L
    private var lastContentHash: Long? = null
    private var pendingFrame: TimestampedFrame? = null

    var stats: VisionPipelineStats = VisionPipelineStats()
        private set

    fun submitFrame(
        captureTimestampMs: Long,
        width: Int,
        height: Int,
        contentHash: Long,
        encodedBytes: ByteArray,
        constrainedNetwork: Boolean = false,
        lastProviderLatencyMs: Long = 0L
    ): Boolean {
        val adaptiveInterval = if (constrainedNetwork || lastProviderLatencyMs > highLatencyThresholdMs) {
            constrainedIntervalMs
        } else {
            baseIntervalMs
        }

        // Enforce rate limit while never dropping the very first frame.
        if (lastAcceptedAtMs >= 0L && abs(captureTimestampMs - lastAcceptedAtMs) < adaptiveInterval) {
            stats = stats.copy(framesSkippedRateLimit = stats.framesSkippedRateLimit + 1L)
            return false
        }

        // Skip redundant upload if screen hash has not changed.
        if (lastContentHash != null && lastContentHash == contentHash) {
            stats = stats.copy(framesSkippedUnchanged = stats.framesSkippedUnchanged + 1L)
            return false
        }

        // Drop-oldest single-slot backpressure so the model always sees the newest frame.
        if (pendingFrame != null) {
            stats = stats.copy(framesDroppedBackpressure = stats.framesDroppedBackpressure + 1L)
        }

        sequenceCounter += 1L
        val frame = TimestampedFrame(
            sequenceId = sequenceCounter,
            captureTimestampMs = captureTimestampMs,
            width = width,
            height = height,
            contentHash = contentHash,
            encodedBytes = encodedBytes
        )
        pendingFrame = frame
        lastAcceptedAtMs = captureTimestampMs
        lastContentHash = contentHash
        stats = stats.copy(
            framesAccepted = stats.framesAccepted + 1L,
            lastSequenceId = sequenceCounter
        )
        return true
    }

    fun consumeNextFrame(nowMs: Long): TimestampedFrame? {
        val frame = pendingFrame ?: return null
        pendingFrame = null
        val latency = (nowMs - frame.captureTimestampMs).coerceAtLeast(0L)
        stats = stats.copy(lastCaptureToSendLatencyMs = latency)
        return frame
    }

    fun reset() {
        sequenceCounter = 0L
        lastAcceptedAtMs = -1L
        lastContentHash = null
        pendingFrame = null
        stats = VisionPipelineStats()
    }
}
