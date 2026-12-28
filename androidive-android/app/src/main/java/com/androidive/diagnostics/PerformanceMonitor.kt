package com.androidive.diagnostics

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class PerformanceSnapshot(
    // Session & provider state
    val sessionState: String = "DISCONNECTED",
    val providerId: String? = null,
    val modelId: String? = null,
    val providerTransport: String? = null,
    val tokenExpiresAtEpochMs: Long? = null,
    val fallbackTriggered: Boolean = false,
    val providerConnected: Boolean = false,
    val reconnectAttempts: Int = 0,
    val activeMode: String = "GUIDE",
    val autonomousControlLocked: Boolean = false,
    val overlayActive: Boolean = false,
    val takeoverTriggered: Boolean = false,
    // Audio metrics (null = unavailable / not yet measured)
    val audioCapturing: Boolean = false,
    val audioPlaying: Boolean = false,
    val echoCancelerEnabled: Boolean? = null,
    val noiseSuppressorEnabled: Boolean? = null,
    val lastAudioCaptureLatencyMs: Long? = null,
    val lastAudioPlaybackLatencyMs: Long? = null,
    val audioDroppedOutputChunks: Long? = null,
    val audioError: String? = null,
    // Screen capture & frame metrics (null = unavailable / not yet measured)
    val captureActive: Boolean = false,
    val capturePaused: Boolean = false,
    val captureRevocationReason: String? = null,
    val lastFrameCaptureLatencyMs: Long? = null,
    val lastFrameEncodeLatencyMs: Long? = null,
    val droppedFrames: Long? = null,
    val skippedUnchangedFrames: Long? = null,
    // Provider latency (null = unavailable / not yet measured)
    val lastProviderResponseLatencyMs: Long? = null,
    val avgProviderLatencyMs: Long? = null,
    // Device resources & warnings
    val resourcesSampled: Boolean = false,
    val cpuTimeMs: Long? = null,
    val usedHeapMb: Long = 0L,
    val maxHeapMb: Long = 0L,
    val highMemoryWarning: Boolean = false,
    val batteryPercent: Int? = null,
    val isCharging: Boolean? = null,
    val lowBatteryWarning: Boolean = false,
    // Errors & recovery
    val lastErrorMessage: String? = null,
    val lastRecoveryEvent: String? = null
)

/**
 * Lightweight, thread-safe runtime telemetry collector aggregating session, provider,
 * audio, capture, frame, overlay, mode, CPU, heap memory, and battery state.
 * Never records credentials, tokens, or screen contents.
 * Unavailable measurements remain null so UI explicitly shows "Unavailable".
 */
@Singleton
class PerformanceMonitor @Inject constructor() {

    private val _snapshot = MutableStateFlow(PerformanceSnapshot())
    val snapshot: StateFlow<PerformanceSnapshot> = _snapshot.asStateFlow()

    private val sampleLock = Any()
    private val providerSamples = ArrayDeque<Long>()

    fun recordSessionState(
        stateName: String,
        reconnectAttempts: Int,
        providerId: String? = _snapshot.value.providerId,
        modelId: String? = _snapshot.value.modelId,
        errorMessage: String? = _snapshot.value.lastErrorMessage
    ) {
        val connected = stateName == "CONNECTED" ||
            stateName == "LISTENING" ||
            stateName == "PROCESSING" ||
            stateName == "RESPONDING" ||
            stateName == "EXECUTING"
        _snapshot.update {
            it.copy(
                sessionState = stateName,
                reconnectAttempts = reconnectAttempts,
                providerId = providerId,
                modelId = modelId,
                providerConnected = connected,
                lastErrorMessage = if (stateName == "ERROR") errorMessage else it.lastErrorMessage
            )
        }
    }

    fun recordRecoveryEvent(description: String) {
        _snapshot.update { it.copy(lastRecoveryEvent = description) }
    }

    fun recordProviderTransport(
        transport: String,
        providerId: String? = _snapshot.value.providerId,
        modelId: String? = _snapshot.value.modelId,
        tokenExpiresAtEpochMs: Long? = _snapshot.value.tokenExpiresAtEpochMs
    ) {
        _snapshot.update {
            it.copy(
                providerTransport = transport,
                providerId = providerId,
                modelId = modelId,
                tokenExpiresAtEpochMs = tokenExpiresAtEpochMs
            )
        }
    }

    fun recordFallbackTriggered(reason: String) {
        _snapshot.update {
            it.copy(
                fallbackTriggered = true,
                lastRecoveryEvent = reason
            )
        }
    }

    fun recordError(message: String?) {
        _snapshot.update { it.copy(lastErrorMessage = message) }
    }

    fun recordModeAndOverlay(
        modeName: String,
        autonomousControlLocked: Boolean,
        overlayActive: Boolean,
        takeoverTriggered: Boolean
    ) {
        _snapshot.update {
            it.copy(
                activeMode = modeName,
                autonomousControlLocked = autonomousControlLocked,
                overlayActive = overlayActive,
                takeoverTriggered = takeoverTriggered
            )
        }
    }

    fun recordAudioLatency(ms: Long) {
        _snapshot.update { it.copy(lastAudioCaptureLatencyMs = ms.coerceAtLeast(0L)) }
    }

    fun recordAudioPlayback(latencyMs: Long?, droppedChunks: Long, isPlaying: Boolean) {
        _snapshot.update {
            it.copy(
                audioPlaying = isPlaying,
                lastAudioPlaybackLatencyMs = latencyMs?.coerceAtLeast(0L),
                audioDroppedOutputChunks = droppedChunks.coerceAtLeast(0L)
            )
        }
    }

    fun recordAudioCaptureState(
        isCapturing: Boolean,
        echoCancelerEnabled: Boolean?,
        noiseSuppressorEnabled: Boolean?,
        lastCaptureLatencyMs: Long?,
        errorMessage: String?
    ) {
        _snapshot.update {
            it.copy(
                audioCapturing = isCapturing,
                echoCancelerEnabled = echoCancelerEnabled,
                noiseSuppressorEnabled = noiseSuppressorEnabled,
                lastAudioCaptureLatencyMs = lastCaptureLatencyMs?.coerceAtLeast(0L) ?: it.lastAudioCaptureLatencyMs,
                audioError = errorMessage
            )
        }
    }

    fun recordFrameMetrics(captureToSendMs: Long, dropped: Long, skippedUnchanged: Long) {
        _snapshot.update {
            it.copy(
                lastFrameCaptureLatencyMs = captureToSendMs.coerceAtLeast(0L),
                droppedFrames = dropped.coerceAtLeast(0L),
                skippedUnchangedFrames = skippedUnchanged.coerceAtLeast(0L)
            )
        }
    }

    fun recordFrameEncodeLatency(ms: Long) {
        _snapshot.update { it.copy(lastFrameEncodeLatencyMs = ms.coerceAtLeast(0L)) }
    }

    fun recordCaptureState(
        isActive: Boolean,
        isPaused: Boolean,
        dropped: Long,
        skippedUnchanged: Long,
        lastEncodeLatencyMs: Long?,
        revocationReason: String?
    ) {
        _snapshot.update {
            it.copy(
                captureActive = isActive,
                capturePaused = isPaused,
                droppedFrames = dropped.coerceAtLeast(0L),
                skippedUnchangedFrames = skippedUnchanged.coerceAtLeast(0L),
                lastFrameEncodeLatencyMs = lastEncodeLatencyMs?.coerceAtLeast(0L) ?: it.lastFrameEncodeLatencyMs,
                captureRevocationReason = revocationReason
            )
        }
    }

    fun recordProviderLatency(ms: Long) {
        val clamped = ms.coerceAtLeast(0L)
        val avg = synchronized(sampleLock) {
            providerSamples.addLast(clamped)
            if (providerSamples.size > 20) providerSamples.removeFirst()
            providerSamples.average().toLong()
        }
        _snapshot.update {
            it.copy(
                lastProviderResponseLatencyMs = clamped,
                avgProviderLatencyMs = avg
            )
        }
    }

    fun sampleDeviceResources(context: Context? = null) {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val maxMb = runtime.maxMemory() / (1024L * 1024L)
        val highMem = maxMb > 0L && (usedMb.toFloat() / maxMb.toFloat()) >= 0.80f
        val cpuMs = runCatching { Process.getElapsedCpuTime() }.getOrNull()

        var batteryPct: Int? = null
        var charging: Boolean? = null
        if (context != null) {
            runCatching {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (intent != null) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) batteryPct = (level * 100) / scale
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                }
            }
        }
        val lowBattery = batteryPct != null && batteryPct!! <= 15 && charging != true

        _snapshot.update {
            it.copy(
                resourcesSampled = true,
                cpuTimeMs = cpuMs,
                usedHeapMb = usedMb,
                maxHeapMb = maxMb,
                highMemoryWarning = highMem,
                batteryPercent = batteryPct,
                isCharging = charging,
                lowBatteryWarning = lowBattery
            )
        }
    }

    fun resetSessionMetrics() {
        synchronized(sampleLock) {
            providerSamples.clear()
        }
        _snapshot.value = PerformanceSnapshot()
    }
}
