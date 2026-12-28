package com.androidive.realtime.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Simple RMS-based voice activity detector for PCM16 audio buffers.
 * Avoids extra native ML dependencies in Phase 1.
 */
@Singleton
class VoiceActivityDetector @Inject constructor() {
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    fun analyzePcm16(bytes: ByteArray, threshold: Float = 0.045f): Boolean {
        if (bytes.size < 2) return false
        var sumSquares = 0.0
        val sampleCount = bytes.size / 2
        for (i in 0 until sampleCount) {
            val low = bytes[i * 2].toInt() and 0xFF
            val high = bytes[i * 2 + 1].toInt()
            val sample = (high shl 8) or low
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / sampleCount).toFloat().coerceIn(0f, 1f)
        _level.value = rms
        val speaking = rms >= threshold
        _isSpeaking.value = speaking
        return speaking
    }

    fun reset() {
        _level.value = 0f
        _isSpeaking.value = false
    }
}

interface AudioCaptureController {
    fun startCapture(sampleRateHz: Int = 16_000, onChunk: (ByteArray) -> Unit)
    fun stopCapture()
}

interface AudioPlaybackController {
    fun enqueuePcm16(bytes: ByteArray, sampleRateHz: Int = 24_000)
    fun flushAndStop()
}
