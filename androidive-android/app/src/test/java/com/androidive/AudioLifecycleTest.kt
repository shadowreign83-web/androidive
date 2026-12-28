package com.androidive

import com.androidive.realtime.audio.AudioCaptureController
import com.androidive.realtime.audio.AudioPlaybackController
import com.androidive.realtime.audio.AudioSessionCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeCapture : AudioCaptureController {
    var started = 0
    var stopped = 0
    override fun startCapture(sampleRateHz: Int, onChunk: (ByteArray) -> Unit) {
        started++
    }
    override fun stopCapture() {
        stopped++
    }
}

private class FakePlayback : AudioPlaybackController {
    var enqueued = 0
    var flushed = 0
    override fun enqueuePcm16(bytes: ByteArray, sampleRateHz: Int) {
        enqueued++
    }
    override fun flushAndStop() {
        flushed++
    }
}

class AudioLifecycleTest {
    @Test
    fun preventsDuplicateStartAndFlushesOnBargeIn() {
        val capture = FakeCapture()
        val playback = FakePlayback()
        var bargeIns = 0
        val coordinator = AudioSessionCoordinator(capture, playback) { bargeIns++ }

        assertTrue(coordinator.start(16_000) {})
        assertFalse(coordinator.start(16_000) {})
        assertEquals(1, capture.started)

        coordinator.onAgentAudioReceived(ByteArray(640))
        assertTrue(coordinator.isAgentSpeaking)
        assertEquals(1, playback.enqueued)

        coordinator.onVoiceActivityDetected()
        assertFalse(coordinator.isAgentSpeaking)
        assertEquals(1, playback.flushed)
        assertEquals(1, bargeIns)
        assertEquals(1, coordinator.interruptCount)

        coordinator.stop()
        assertFalse(coordinator.isActive)
        assertEquals(1, capture.stopped)
        assertEquals(2, playback.flushed)
    }
}
