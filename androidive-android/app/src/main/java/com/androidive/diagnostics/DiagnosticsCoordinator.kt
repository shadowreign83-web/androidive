package com.androidive.diagnostics

import android.content.Context
import com.androidive.agent.runtime.ModePolicyGate
import com.androidive.ai.providerapi.ProviderRouter
import com.androidive.core.common.DispatcherProvider
import com.androidive.overlay.OverlayController
import com.androidive.realtime.audio.AndroidAudioCaptureController
import com.androidive.realtime.audio.AndroidAudioPlaybackController
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.screen.capture.ScreenCaptureService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single deduplicated collector wiring live runtime flows from session, audio,
 * screen capture, overlay, and mode gate into [PerformanceMonitor] on background dispatchers.
 *
 * Prevents duplicate collectors and excessive polling; safe to call [startMonitoring] repeatedly.
 */
@Singleton
class DiagnosticsCoordinator @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val dispatchers: DispatcherProvider,
    private val performanceMonitor: PerformanceMonitor,
    private val sessionManager: LiveSessionManager,
    private val audioCapture: AndroidAudioCaptureController,
    private val audioPlayback: AndroidAudioPlaybackController,
    private val overlayController: OverlayController,
    private val modePolicyGate: ModePolicyGate,
    private val providerRouter: ProviderRouter
) {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatchers.default)
    private var monitorJobs: List<Job> = emptyList()
    private var resourceSamplerJob: Job? = null

    val isMonitoring: Boolean
        get() = synchronized(lock) { monitorJobs.any { it.isActive } }

    fun startMonitoring(resourceSampleIntervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS) {
        synchronized(lock) {
            if (monitorJobs.any { it.isActive }) return

            val sessionJob = scope.launch {
                sessionManager.snapshot.collect { snap ->
                    performanceMonitor.recordSessionState(
                        stateName = snap.state.name,
                        reconnectAttempts = snap.reconnectAttempt,
                        providerId = snap.providerId,
                        modelId = snap.modelId,
                        errorMessage = snap.errorMessage
                    )
                }
            }

            val captureJob = scope.launch {
                ScreenCaptureService.state.collect { capture ->
                    performanceMonitor.recordCaptureState(
                        isActive = capture.isActive,
                        isPaused = capture.isPaused,
                        dropped = capture.framesDropped,
                        skippedUnchanged = capture.framesSkippedUnchanged,
                        lastEncodeLatencyMs = if (capture.framesSampled > 0L) capture.lastEncodeLatencyMs else null,
                        revocationReason = capture.revocationReason
                    )
                }
            }

            val audioCaptureJob = scope.launch {
                audioCapture.state.collect { audio ->
                    performanceMonitor.recordAudioCaptureState(
                        isCapturing = audio.isCapturing,
                        echoCancelerEnabled = if (audio.isCapturing) audio.echoCancelerEnabled else null,
                        noiseSuppressorEnabled = if (audio.isCapturing) audio.noiseSuppressorEnabled else null,
                        lastCaptureLatencyMs = if (audio.lastCaptureLatencyMs > 0L) audio.lastCaptureLatencyMs else null,
                        errorMessage = audio.errorMessage
                    )
                }
            }

            val audioPlaybackJob = scope.launch {
                combine(
                    audioPlayback.isPlaying,
                    audioPlayback.lastPlaybackLatencyMs,
                    audioPlayback.droppedOutputChunks
                ) { playing, latencyMs, drops ->
                    Triple(playing, latencyMs, drops)
                }.collect { (playing, latencyMs, drops) ->
                    performanceMonitor.recordAudioPlayback(
                        latencyMs = latencyMs,
                        droppedChunks = drops,
                        isPlaying = playing
                    )
                }
            }

            val modeOverlayJob = scope.launch {
                combine(
                    overlayController.snapshot,
                    modePolicyGate.state
                ) { overlay, gate ->
                    overlay to gate
                }.collect { (overlay, gate) ->
                    performanceMonitor.recordModeAndOverlay(
                        modeName = gate.mode.name,
                        autonomousControlLocked = gate.autonomousControlLocked,
                        overlayActive = overlay.isOverlayActive,
                        takeoverTriggered = overlay.takeoverTriggered
                    )
                }
            }

            val samplerJob = scope.launch {
                try {
                    while (isActive) {
                        performanceMonitor.sampleDeviceResources(appContext)
                        delay(resourceSampleIntervalMs.coerceAtLeast(1_000L))
                    }
                } catch (_: CancellationException) {
                    // Clean cancellation
                }
            }

            val routerJob = scope.launch {
                providerRouter.state.collect { routing ->
                    val reason = routing.lastFallbackReason
                    if (!reason.isNullOrBlank()) {
                        performanceMonitor.recordFallbackTriggered(reason)
                    }
                }
            }

            monitorJobs = listOf(sessionJob, captureJob, audioCaptureJob, audioPlaybackJob, modeOverlayJob, routerJob)
            resourceSamplerJob = samplerJob
        }
    }

    fun refreshResourcesNow() {
        scope.launch {
            performanceMonitor.sampleDeviceResources(appContext)
        }
    }

    fun stopMonitoring() {
        synchronized(lock) {
            monitorJobs.forEach { it.cancel() }
            monitorJobs = emptyList()
            resourceSamplerJob?.cancel()
            resourceSamplerJob = null
        }
    }

    companion object {
        const val DEFAULT_SAMPLE_INTERVAL_MS = 5_000L
    }
}
