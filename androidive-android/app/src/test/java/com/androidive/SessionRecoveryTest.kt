package com.androidive

import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ModelCapabilities
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.ai.providerapi.VideoInputMode
import com.androidive.core.common.AppResult
import com.androidive.core.common.DispatcherProvider
import com.androidive.diagnostics.StructuredLogger
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.realtime.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FlakyProvider : AIProvider {
    override val providerId = "flaky"
    override val capabilities = ModelCapabilities(
        modelId = "flaky-1",
        displayName = "Flaky",
        supportsText = true,
        supportsAudioInput = true,
        supportsAudioOutput = true,
        supportsImageInput = true,
        videoInputMode = VideoInputMode.SAMPLED_IMAGES,
        supportsToolCalling = false,
        supportsStreamingEvents = true,
        supportsInterruption = true,
        supportsShortLivedTokens = false,
        maxRecommendedFps = 0.5f,
        notes = "Reconnect test double"
    )
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 32)
    override val events: Flow<ProviderEvent> = _events
    var connectCalls = 0

    override suspend fun initialize(config: ProviderConfig) = AppResult.Success(Unit)
    override suspend fun testConnectivity(config: ProviderConfig) = AppResult.Success("OK")
    override suspend fun connect(): AppResult<Unit> {
        connectCalls++
        if (connectCalls == 1) _events.tryEmit(ProviderEvent.Connected)
        else _events.tryEmit(ProviderEvent.Error("Transient network drop", recoverable = true))
        return AppResult.Success(Unit)
    }
    override suspend fun disconnect() {
        _events.tryEmit(ProviderEvent.Disconnected(null))
    }
    override suspend fun sendText(text: String) = AppResult.Success(Unit)
    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int) = AppResult.Success(Unit)
    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int) = AppResult.Success(Unit)
    override suspend fun sendToolResult(response: ToolCallResponse) = AppResult.Success(Unit)
    override suspend fun interrupt() = AppResult.Success(Unit)
    fun emitRecoverableError() {
        _events.tryEmit(ProviderEvent.Error("Socket reset", recoverable = true))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SessionRecoveryTest {
    @Test
    fun recoverableErrorsStopAtMaxReconnectLimitAndEnterErrorState() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
        val manager = LiveSessionManager(dispatchers, StructuredLogger())
        val provider = FlakyProvider()
        val config = ProviderConfig("flaky", "flaky-1", "test-key-value")

        manager.startSession("rec_1", provider, config)
        advanceUntilIdle()
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)

        provider.emitRecoverableError()
        advanceTimeBy(30_000L)
        advanceUntilIdle()

        assertEquals(SessionState.ERROR, manager.snapshot.value.state)
        assertTrue(manager.snapshot.value.reconnectAttempt == 3)
        manager.stopSession()
        assertEquals(SessionState.DISCONNECTED, manager.snapshot.value.state)
    }
}
