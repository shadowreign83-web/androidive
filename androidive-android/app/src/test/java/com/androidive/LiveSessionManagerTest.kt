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
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeAIProvider : AIProvider {
    override val providerId = "fake-live"
    override val capabilities = ModelCapabilities(
        modelId = "fake-v1",
        displayName = "Fake Live",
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
        notes = "Test double"
    )
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 16)
    override val events: Flow<ProviderEvent> = _events

    override suspend fun initialize(config: ProviderConfig): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun testConnectivity(config: ProviderConfig): AppResult<String> = AppResult.Success("OK")
    override suspend fun connect(): AppResult<Unit> {
        _events.tryEmit(ProviderEvent.Connected)
        return AppResult.Success(Unit)
    }
    override suspend fun disconnect() {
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
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSessionManagerTest {
    @Test
    fun preventsDuplicateSessionsAndTransitionsCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
        val manager = LiveSessionManager(dispatchers, StructuredLogger())
        val provider = FakeAIProvider()
        val config = ProviderConfig("fake-live", "fake-v1", "test-key-value")

        val first = manager.startSession("s1", provider, config)
        advanceUntilIdle()
        assertTrue(first is AppResult.Success)
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)

        val duplicate = manager.startSession("s2", provider, config)
        assertTrue(duplicate is AppResult.Error)

        manager.interrupt()
        assertEquals(SessionState.INTERRUPTED, manager.snapshot.value.state)

        manager.stopSession()
        assertEquals(SessionState.DISCONNECTED, manager.snapshot.value.state)
    }
}
