package com.androidive

import com.androidive.realtime.video.VisionFrameScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePipelineTest {
    @Test
    fun enforcesMonotonicOrderingDedupAndDropOldestBackpressure() {
        val scheduler = VisionFrameScheduler(
            baseIntervalMs = 1_000L,
            constrainedIntervalMs = 2_500L,
            highLatencyThresholdMs = 800L
        )

        // First frame accepted
        assertTrue(scheduler.submitFrame(1_000L, 720, 1280, contentHash = 101L, encodedBytes = byteArrayOf(1)))
        // Within rate limit -> skipped
        assertFalse(scheduler.submitFrame(1_400L, 720, 1280, contentHash = 202L, encodedBytes = byteArrayOf(2)))
        // Same content hash -> skipped to avoid redundant JPEG transfer
        assertFalse(scheduler.submitFrame(2_500L, 720, 1280, contentHash = 101L, encodedBytes = byteArrayOf(3)))
        // Newer frame while previous unconsumed -> drop-oldest backpressure
        assertTrue(scheduler.submitFrame(3_000L, 720, 1280, contentHash = 303L, encodedBytes = byteArrayOf(4)))

        assertEquals(1L, scheduler.stats.framesDroppedBackpressure)
        assertEquals(1L, scheduler.stats.framesSkippedUnchanged)
        assertEquals(1L, scheduler.stats.framesSkippedRateLimit)

        val consumed = scheduler.consumeNextFrame(nowMs = 3_250L)
        assertNotNull(consumed)
        assertEquals(2L, consumed!!.sequenceId)
        assertEquals(303L, consumed.contentHash)
        assertEquals(250L, scheduler.stats.lastCaptureToSendLatencyMs)
    }

    @Test
    fun throttlesMoreAggressivelyUnderConstrainedNetwork() {
        val scheduler = VisionFrameScheduler(baseIntervalMs = 500L, constrainedIntervalMs = 2_000L)
        assertTrue(scheduler.submitFrame(0L, 720, 1280, 1L, byteArrayOf(1), constrainedNetwork = true))
        assertFalse(scheduler.submitFrame(1_000L, 720, 1280, 2L, byteArrayOf(2), constrainedNetwork = true))
        assertTrue(scheduler.submitFrame(2_100L, 720, 1280, 3L, byteArrayOf(3), constrainedNetwork = true))
    }
}
