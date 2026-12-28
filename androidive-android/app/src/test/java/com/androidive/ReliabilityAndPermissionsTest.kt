package com.androidive

import com.androidive.agent.actions.AgentAction
import com.androidive.agent.runtime.ModeGateDecision
import com.androidive.agent.runtime.ModePolicyGate
import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ModelCapabilities
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.ai.providerapi.VideoInputMode
import com.androidive.core.common.AppResult
import com.androidive.core.common.DispatcherProvider
import com.androidive.diagnostics.PerformanceMonitor
import com.androidive.diagnostics.StructuredLogger
import com.androidive.overlay.InteractionMode
import com.androidive.overlay.OverlayController
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.realtime.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class DeterministicPhase3Provider(
    private val rejectInitMessage: String? = null
) : AIProvider {
    override val providerId = "deterministic-phase3"
    override val capabilities = ModelCapabilities(
        modelId = "det-v1",
        displayName = "Deterministic Test Double",
        supportsText = true,
        supportsAudioInput = true,
        supportsAudioOutput = true,
        supportsImageInput = true,
        videoInputMode = VideoInputMode.SAMPLED_IMAGES,
        supportsToolCalling = true,
        supportsStreamingEvents = true,
        supportsInterruption = true,
        supportsShortLivedTokens = false,
        maxRecommendedFps = 1.0f,
        notes = "API-key-free deterministic Phase 3A test provider"
    )

    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 32)
    override val events: Flow<ProviderEvent> = _events

    var connectCalls = 0
    var disconnectCalls = 0

    override suspend fun initialize(config: ProviderConfig): AppResult<Unit> {
        if (rejectInitMessage != null) return AppResult.Error(rejectInitMessage)
        if (config.apiKey.isNullOrBlank()) return AppResult.Error("Missing credentials")
        return AppResult.Success(Unit)
    }

    override suspend fun testConnectivity(config: ProviderConfig): AppResult<String> =
        AppResult.Success("OK")

    override suspend fun connect(): AppResult<Unit> {
        connectCalls++
        _events.tryEmit(ProviderEvent.Connected)
        return AppResult.Success(Unit)
    }

    override suspend fun disconnect() {
        disconnectCalls++
        _events.tryEmit(ProviderEvent.Disconnected(null))
    }

    override suspend fun sendText(text: String) = AppResult.Success(Unit)
    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int) = AppResult.Success(Unit)
    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int) = AppResult.Success(Unit)
    override suspend fun sendToolResult(response: ToolCallResponse) = AppResult.Success(Unit)
    override suspend fun interrupt(): AppResult<Unit> {
        _events.tryEmit(ProviderEvent.Interrupted)
        return AppResult.Success(Unit)
    }

    fun emitRecoverableError(message: String) {
        _events.tryEmit(ProviderEvent.Error(message, recoverable = true))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReliabilityAndPermissionsTest {

    private fun testDispatchers(dispatcher: CoroutineDispatcher): DispatcherProvider =
        object : DispatcherProvider {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }

    @Test
    fun missingCredentialsAreRejectedWithoutBypass() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = LiveSessionManager(testDispatchers(dispatcher), StructuredLogger())
        val provider = DeterministicPhase3Provider()
        val blankConfig = ProviderConfig("deterministic-phase3", "det-v1", "")

        val result = manager.startSession("perm_reject", provider, blankConfig)
        advanceUntilIdle()

        assertTrue(result is AppResult.Error)
        assertEquals(SessionState.ERROR, manager.snapshot.value.state)
        assertEquals(0, provider.connectCalls)
    }

    @Test
    fun immediateStopCancelsPendingReconnectAndPreventsGhostConnect() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = LiveSessionManager(testDispatchers(dispatcher), StructuredLogger())
        val provider = DeterministicPhase3Provider()
        val config = ProviderConfig("deterministic-phase3", "det-v1", "local-test-token")

        manager.startSession("stop_race", provider, config)
        advanceUntilIdle()
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)
        assertEquals(1, provider.connectCalls)

        // Schedule a backoff reconnect, then immediately stop before the delay elapses.
        provider.emitRecoverableError("Socket dropped")
        runCurrent()
        assertEquals(SessionState.CONNECTING, manager.snapshot.value.state)

        manager.stopSession()
        assertEquals(SessionState.DISCONNECTED, manager.snapshot.value.state)
        assertEquals(1, provider.disconnectCalls)

        advanceTimeBy(30_000L)
        advanceUntilIdle()

        assertEquals(SessionState.DISCONNECTED, manager.snapshot.value.state)
        assertEquals(1, provider.connectCalls)
    }

    @Test
    fun appBackgroundPausesReconnectAndRecoverRestoresInterruptedSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = LiveSessionManager(testDispatchers(dispatcher), StructuredLogger())
        val provider = DeterministicPhase3Provider()
        val config = ProviderConfig("deterministic-phase3", "det-v1", "local-test-token")

        manager.startSession("bg_recover", provider, config)
        advanceUntilIdle()
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)

        provider.emitRecoverableError("Temporary drop")
        runCurrent()
        assertEquals(SessionState.CONNECTING, manager.snapshot.value.state)

        manager.onAppBackgrounded()
        advanceTimeBy(30_000L)
        advanceUntilIdle()
        assertEquals(1, provider.connectCalls)

        manager.interrupt()
        assertEquals(SessionState.INTERRUPTED, manager.snapshot.value.state)

        val recovery = manager.recoverSession()
        advanceUntilIdle()
        assertTrue(recovery is AppResult.Success)
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)
        assertEquals(2, provider.connectCalls)

        manager.stopSession()
    }

    @Test
    fun combinedTakeoverStopAndResumeEnforceControlLock() {
        val gate = ModePolicyGate()
        val overlay = OverlayController()

        gate.setMode(InteractionMode.CONTROL)
        overlay.setMode(InteractionMode.CONTROL)
        overlay.setOverlayActive(true)
        gate.registerPendingAction("pending_tap_1")

        val cancelled = gate.triggerInstantTakeover("User tapped floating HUD Takeover")
        overlay.triggerManualTakeover("Takeover active ($cancelled pending cancelled)")

        assertEquals(1, cancelled)
        assertTrue(gate.state.value.autonomousControlLocked)
        assertTrue(overlay.snapshot.value.takeoverTriggered)

        val tap = AgentAction.MockTap("tap_after_lock", 0.5f, 0.5f, "Submit", "Should be denied")
        assertTrue(gate.evaluate(tap) is ModeGateDecision.Denied)

        // Explicit resume unlocks autonomous actions.
        gate.authorizeControlResume()
        assertFalse(gate.state.value.autonomousControlLocked)
        assertTrue(gate.evaluate(tap) is ModeGateDecision.Allow)

        // Stop deactivates overlay cleanly.
        overlay.setOverlayActive(false)
        assertFalse(overlay.snapshot.value.isOverlayActive)
    }

    @Test
    fun performanceMonitorTracksLatencyResourcesWithoutSecrets() {
        val monitor = PerformanceMonitor()
        monitor.recordSessionState(SessionState.LISTENING.name, reconnectAttempts = 2)
        monitor.recordAudioLatency(-5L)
        monitor.recordFrameMetrics(captureToSendMs = 48L, dropped = 3L, skippedUnchanged = 12L)
        monitor.recordProviderLatency(100L)
        monitor.recordProviderLatency(200L)
        monitor.sampleDeviceResources(context = null)

        val snap = monitor.snapshot.value
        assertEquals("LISTENING", snap.sessionState)
        assertEquals(2, snap.reconnectAttempts)
        assertEquals(0L, snap.lastAudioCaptureLatencyMs)
        assertEquals(48L, snap.lastFrameCaptureLatencyMs)
        assertEquals(3L, snap.droppedFrames)
        assertEquals(12L, snap.skippedUnchangedFrames)
        assertEquals(200L, snap.lastProviderResponseLatencyMs)
        assertEquals(150L, snap.avgProviderLatencyMs)
        assertTrue(snap.maxHeapMb > 0L)
        assertFalse(snap.lowBatteryWarning)
    }
}
