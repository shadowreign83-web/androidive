package com.androidive

import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ProviderCapabilityRegistry
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ProviderRequirements
import com.androidive.ai.providerapi.ProviderRouter
import com.androidive.ai.providerapi.ProviderTransport
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.ai.providergemini.GeminiLiveProvider
import com.androidive.ai.provideropenai.OpenAIRealtimeProvider
import com.androidive.ai.provideropenai.RealtimeSocketCallbacks
import com.androidive.ai.provideropenai.RealtimeSocketConnection
import com.androidive.ai.provideropenai.RealtimeSocketFactory
import com.androidive.core.common.AppResult
import com.androidive.core.common.DispatcherProvider
import com.androidive.core.network.NetworkClientFactory
import com.androidive.core.security.SessionTokenResult
import com.androidive.diagnostics.PerformanceMonitor
import com.androidive.diagnostics.StructuredLogger
import com.androidive.realtime.session.LiveSessionManager
import com.androidive.realtime.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class RecordingSocketFactory : RealtimeSocketFactory {
    val sentFrames = mutableListOf<String>()
    var openedUrl: String? = null
    var openedHeaders: Map<String, String> = emptyMap()
    var lastCallbacks: RealtimeSocketCallbacks? = null
    var closed = false

    override fun open(
        url: String,
        headers: Map<String, String>,
        callbacks: RealtimeSocketCallbacks
    ): RealtimeSocketConnection {
        openedUrl = url
        openedHeaders = headers
        lastCallbacks = callbacks
        closed = false
        return object : RealtimeSocketConnection {
            override fun send(text: String): Boolean {
                sentFrames.add(text)
                return true
            }
            override fun close(code: Int, reason: String) {
                closed = true
                callbacks.onClosed(code, reason)
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MultiProviderAndTokenTest {

    private val registry = ProviderCapabilityRegistry()

    @Test
    fun capabilityDeclarationsExposeTransportResumptionAndInputLimits() {
        val gemini = registry.capabilitiesFor("gemini-live", "gemini-2.0-flash-exp")!!
        assertEquals(ProviderTransport.WEBSOCKET, gemini.transport)
        assertTrue(gemini.supportsSessionResumption)
        assertEquals(16_000, gemini.maxInputAudioSampleRateHz)
        assertEquals(1280, gemini.maxImageDimensionPx)

        val openai = registry.capabilitiesFor("openai-realtime", "gpt-realtime")!!
        assertEquals(ProviderTransport.WEBSOCKET, openai.transport)
        assertFalse(openai.supportsSessionResumption)
        assertEquals(24_000, openai.maxInputAudioSampleRateHz)
        assertFalse(openai.supportsImageInput)

        val custom = registry.capabilitiesFor("openai-custom", "custom-vision-chat")!!
        assertEquals(ProviderTransport.HTTPS_REST, custom.transport)
        assertFalse(custom.supportsAudioInput)
        assertEquals(0, custom.maxInputAudioSampleRateHz)
    }

    @Test
    fun routerValidatesCapabilitiesBlocksActiveActionSwitchAndFallbacksSafely() {
        val monitor = PerformanceMonitor()
        val gemini = GeminiLiveProvider(NetworkClientFactory(), registry, monitor)
        val openai = OpenAIRealtimeProvider(NetworkClientFactory(), registry, monitor, RecordingSocketFactory())
        val router = ProviderRouter(
            registry = registry,
            providers = mapOf("gemini-live" to gemini, "openai-realtime" to openai)
        )
        router.configureFallbackOrder(listOf("gemini-live", "openai-realtime"))

        // Reject OpenAI Realtime when caller requires image/frame input.
        val imageReq = ProviderRequirements(requiresAudioInput = true, requiresImageInput = true)
        assertTrue(router.selectProvider("openai-realtime", requirements = imageReq) is AppResult.Error)

        // Allow OpenAI Realtime for audio-only sessions.
        val audioReq = ProviderRequirements(requiresAudioInput = true, requiresToolCalling = true)
        assertTrue(router.selectProvider("openai-realtime", requirements = audioReq) is AppResult.Success)

        // Block silent switch while an agent action is actively executing.
        assertTrue(
            router.selectProvider("gemini-live", isActionInProgress = true) is AppResult.Error
        )
        assertTrue(
            router.resolveFallback("openai-realtime", "Socket drop", isActionInProgress = true) is AppResult.Error
        )

        // Allow explicit safe fallback once no action is running.
        val fallback = router.resolveFallback("openai-realtime", "Socket drop", requirements = audioReq)
        assertTrue(fallback is AppResult.Success)
        assertEquals("gemini-live", (fallback as AppResult.Success).value.first)
        assertTrue(router.state.value.lastFallbackReason?.contains("openai-realtime") == true)
    }

    @Test
    fun expiredSessionTokensAreRejectedBeforeSocketOpens() = runTest {
        val fakeSocket = RecordingSocketFactory()
        val openai = OpenAIRealtimeProvider(NetworkClientFactory(), registry, PerformanceMonitor(), fakeSocket)
        val gemini = GeminiLiveProvider(NetworkClientFactory(), registry, PerformanceMonitor())

        val expiredCfg = ProviderConfig(
            providerId = "openai-realtime",
            modelId = "gpt-realtime",
            apiKey = null,
            shortLivedSessionToken = "ek_expired_123456",
            tokenExpiresAtEpochMs = System.currentTimeMillis() - 1_000L
        )
        assertTrue(expiredCfg.isSessionTokenExpired())
        assertTrue(openai.initialize(expiredCfg) is AppResult.Error)
        assertTrue(gemini.initialize(expiredCfg.copy(providerId = "gemini-live", modelId = "gemini-2.0-flash-exp")) is AppResult.Error)
        assertEquals(null, fakeSocket.openedUrl)

        val tokenResult = SessionTokenResult("tok_abc", "tok_1", "openai-realtime", "gpt-realtime", System.currentTimeMillis() + 2_000L)
        assertTrue("Token within 5s expiry safety buffer must be treated as expired", tokenResult.isExpired())
    }

    @Test
    fun openAiRealtimeProviderHandlesGaEventsBargeInToolCallsAndImageRejection() = runTest {
        val fakeSocket = RecordingSocketFactory()
        val monitor = PerformanceMonitor()
        val provider = OpenAIRealtimeProvider(NetworkClientFactory(), registry, monitor, fakeSocket)

        val validConfig = ProviderConfig(
            providerId = "openai-realtime",
            modelId = "gpt-realtime",
            apiKey = null,
            shortLivedSessionToken = "ek_valid_test_token_123",
            tokenExpiresAtEpochMs = System.currentTimeMillis() + 60_000L,
            systemInstruction = "Be concise."
        )
        assertTrue(provider.initialize(validConfig) is AppResult.Success)
        assertTrue(provider.connect() is AppResult.Success)
        assertEquals("wss://api.openai.com/v1/realtime?model=gpt-realtime", fakeSocket.openedUrl)
        assertEquals("Bearer ek_valid_test_token_123", fakeSocket.openedHeaders["Authorization"])
        assertEquals("WEBSOCKET", monitor.snapshot.value.providerTransport)

        val emitted = mutableListOf<ProviderEvent>()
        val collectJob = launch {
            provider.events.collect { emitted.add(it) }
        }
        runCurrent()

        fakeSocket.lastCallbacks!!.onOpen()
        assertTrue(fakeSocket.sentFrames.first().contains("session.update"))
        assertTrue(fakeSocket.sentFrames.first().contains("server_vad"))

        // Reject native image frames explicitly.
        assertTrue(provider.sendImageFrame(byteArrayOf(1, 2, 3), 320, 240) is AppResult.Error)

        // Audio chunk & interruption frames.
        assertTrue(provider.sendAudioChunk(byteArrayOf(0, 1, 2, 3), 24_000) is AppResult.Success)
        assertTrue(fakeSocket.sentFrames.any { it.contains("input_audio_buffer.append") })

        assertTrue(provider.interrupt() is AppResult.Success)
        assertTrue(fakeSocket.sentFrames.any { it.contains("response.cancel") })
        assertTrue(fakeSocket.sentFrames.any { it.contains("input_audio_buffer.clear") })

        // Tool call routing.
        provider.handleServerEvent("""{"type":"response.function_call_arguments.done","call_id":"call_9","name":"highlight_element","arguments":"{\"id\":\"wifi\"}"}""")
        assertTrue(provider.sendToolResult(ToolCallResponse("call_9", "highlight_element", "{\"ok\":true}")) is AppResult.Success)
        assertTrue(fakeSocket.sentFrames.any { it.contains("function_call_output") })

        // GA text, speech_started, and redacted error parsing.
        provider.handleServerEvent("""{"type":"response.output_text.delta","delta":"Tap Wi-Fi."}""")
        provider.handleServerEvent("""{"type":"input_audio_buffer.speech_started"}""")
        provider.handleServerEvent("""{"type":"error","error":{"code":"invalid_api_key","message":"Bad token ek_valid_test_token_123"}}""")
        runCurrent()

        assertTrue(emitted.any { it is ProviderEvent.Connected })
        assertTrue(emitted.any { it is ProviderEvent.ToolCall && it.request.callId == "call_9" })
        assertTrue(emitted.any { it is ProviderEvent.TextDelta && it.text == "Tap Wi-Fi." })
        assertTrue(emitted.any { it is ProviderEvent.Interrupted })
        val authErr = emitted.filterIsInstance<ProviderEvent.Error>().last()
        assertFalse("invalid_api_key must not trigger auto-reconnect", authErr.recoverable)
        assertFalse("Secret token must be redacted from error messages", authErr.message.contains("ek_valid_test_token_123"))

        provider.disconnect()
        assertTrue(fakeSocket.closed)
        collectJob.cancel()
    }

    @Test
    fun sessionManagerPreservesSessionIdentityDuringRecovery() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }
        val fakeSocket = RecordingSocketFactory()
        val monitor = PerformanceMonitor()
        val provider = OpenAIRealtimeProvider(NetworkClientFactory(), registry, monitor, fakeSocket)
        val manager = LiveSessionManager(dispatchers, StructuredLogger(), monitor)

        val cfg = ProviderConfig(
            providerId = "openai-realtime",
            modelId = "gpt-realtime",
            apiKey = null,
            shortLivedSessionToken = "ek_session_recover_123",
            tokenExpiresAtEpochMs = System.currentTimeMillis() + 60_000L
        )
        assertTrue(manager.startSession("sess_preserve_1", provider, cfg) is AppResult.Success)
        runCurrent()
        fakeSocket.lastCallbacks!!.onOpen()
        runCurrent()
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)

        manager.interrupt()
        assertEquals(SessionState.INTERRUPTED, manager.snapshot.value.state)
        assertEquals("sess_preserve_1", manager.snapshot.value.sessionId)

        assertTrue(manager.recoverSession() is AppResult.Success)
        runCurrent()
        fakeSocket.lastCallbacks!!.onOpen()
        advanceUntilIdle()
        assertEquals(SessionState.CONNECTED, manager.snapshot.value.state)
        assertEquals("sess_preserve_1", manager.snapshot.value.sessionId)

        manager.stopSession()
    }
}
