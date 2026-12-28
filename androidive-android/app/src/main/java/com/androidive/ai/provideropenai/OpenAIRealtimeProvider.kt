package com.androidive.ai.provideropenai

import android.util.Base64
import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ModelCapabilities
import com.androidive.ai.providerapi.ProviderCapabilityRegistry
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ProviderTransport
import com.androidive.ai.providerapi.ToolCallRequest
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.core.common.AppResult
import com.androidive.core.network.EndpointValidator
import com.androidive.core.network.NetworkClientFactory
import com.androidive.core.security.SecretRedactor
import com.androidive.diagnostics.PerformanceMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject

/**
 * Lightweight socket abstraction allowing deterministic JVM unit tests to inspect
 * outbound GA Realtime frames and inject server events without altering production logic.
 */
interface RealtimeSocketConnection {
    fun send(text: String): Boolean
    fun close(code: Int, reason: String)
}

interface RealtimeSocketCallbacks {
    fun onOpen()
    fun onMessage(text: String)
    fun onFailure(message: String)
    fun onClosed(code: Int, reason: String)
}

fun interface RealtimeSocketFactory {
    fun open(
        url: String,
        headers: Map<String, String>,
        callbacks: RealtimeSocketCallbacks
    ): RealtimeSocketConnection?
}

/**
 * Production OpenAI Realtime GA WebSocket provider adapter.
 *
 * Protocol notes (OpenAI Realtime GA):
 * - Endpoint: `wss://api.openai.com/v1/realtime?model=<model>`
 * - Authentication: `Authorization: Bearer <ephemeral ek_... token or key>`
 * - No legacy `OpenAI-Beta` header is required on the GA endpoint.
 * - Image/screen frames are NOT natively supported on audio-only Realtime sockets
 *   and are explicitly rejected rather than silently dropped.
 */
class OpenAIRealtimeProvider @Inject constructor(
    private val networkClientFactory: NetworkClientFactory,
    private val registry: ProviderCapabilityRegistry,
    private val performanceMonitor: PerformanceMonitor
) : AIProvider {

    private var socketFactoryOverride: RealtimeSocketFactory? = null

    /** Secondary constructor allowing deterministic JVM unit tests with a fake socket factory. */
    internal constructor(
        networkClientFactory: NetworkClientFactory,
        registry: ProviderCapabilityRegistry,
        performanceMonitor: PerformanceMonitor,
        socketFactory: RealtimeSocketFactory
    ) : this(networkClientFactory, registry, performanceMonitor) {
        this.socketFactoryOverride = socketFactory
    }

    override val providerId: String = "openai-realtime"

    private val json = Json { ignoreUnknownKeys = true }
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 64)
    override val events: Flow<ProviderEvent> = _events.asSharedFlow()

    private var activeConfig: ProviderConfig? = null
    private var client: OkHttpClient? = null
    private var socket: RealtimeSocketConnection? = null
    private var knownSecrets: Set<String> = emptySet()

    @Volatile private var userInitiatedDisconnect: Boolean = false
    @Volatile private var pendingRequestStartNs: Long = 0L
    @Volatile var activeSessionId: String? = null
        private set

    override val capabilities: ModelCapabilities
        get() = registry.capabilitiesFor(
            providerId,
            activeConfig?.modelId ?: DEFAULT_MODEL
        ) ?: registry.descriptorFor(providerId)!!.models.first()

    override suspend fun initialize(config: ProviderConfig): AppResult<Unit> {
        val credential = config.shortLivedSessionToken?.takeIf { it.isNotBlank() } ?: config.apiKey
        if (credential.isNullOrBlank()) {
            return AppResult.Error("OpenAI Realtime requires an ephemeral session token or API key.")
        }
        if (config.isSessionTokenExpired()) {
            return AppResult.Error("OpenAI Realtime session token has expired. Refresh before connecting.")
        }
        val custom = config.customEndpoint
        if (!custom.isNullOrBlank() && !EndpointValidator.validateWebSocketEndpoint(custom)) {
            return AppResult.Error("OpenAI Realtime custom endpoint must start with wss://")
        }
        activeConfig = config
        knownSecrets = setOfNotNull(config.apiKey, config.shortLivedSessionToken)
            .filter { it.length >= 6 }
            .toSet()
        if (socketFactoryOverride == null && client == null) {
            client = networkClientFactory.createOkHttpClient(readTimeoutSeconds = 0L)
        }
        return AppResult.Success(Unit)
    }

    override suspend fun testConnectivity(config: ProviderConfig): AppResult<String> {
        val credential = config.shortLivedSessionToken?.takeIf { it.isNotBlank() } ?: config.apiKey
        if (credential.isNullOrBlank()) {
            return AppResult.Error("Missing API key or ephemeral client token.")
        }
        if (config.isSessionTokenExpired()) {
            return AppResult.Error("Ephemeral client token is expired.")
        }
        val endpoint = config.customEndpoint?.takeIf { it.isNotBlank() }
            ?: registry.descriptorFor(providerId)!!.defaultEndpoint
        if (!EndpointValidator.validateWebSocketEndpoint(endpoint)) {
            return AppResult.Error("Endpoint must use wss:// transport.")
        }
        return AppResult.Success(
            "OpenAI Realtime GA configuration valid (${config.modelId}). Live WebSocket handshake occurs on Connect."
        )
    }

    override suspend fun connect(): AppResult<Unit> {
        val config = activeConfig ?: return AppResult.Error("Provider not initialized.")
        if (config.isSessionTokenExpired()) {
            val msg = "OpenAI Realtime session token expired. Request a new short-lived token."
            performanceMonitor.recordError(msg)
            return AppResult.Error(msg)
        }
        val credential = config.shortLivedSessionToken?.takeIf { it.isNotBlank() } ?: config.apiKey
            ?: return AppResult.Error("Missing credential.")
        val baseUrl = config.customEndpoint?.takeIf { it.isNotBlank() }
            ?: registry.descriptorFor(providerId)!!.defaultEndpoint
        val separator = if (baseUrl.contains("?")) "&" else "?"
        val requestUrl = "$baseUrl${separator}model=${config.modelId}"

        // Clean up any previous socket before reconnecting.
        socket?.close(1000, "Replacing existing connection")
        socket = null
        activeSessionId = null
        userInitiatedDisconnect = false

        val headers = mapOf(
            "Authorization" to "Bearer $credential"
        )
        val callbacks = createCallbacks(config)

        val opened = socketFactoryOverride?.open(requestUrl, headers, callbacks)
            ?: openOkHttpSocket(requestUrl, headers, callbacks)
            ?: return AppResult.Error("HTTP client not initialized.")

        socket = opened
        performanceMonitor.recordProviderTransport(
            transport = ProviderTransport.WEBSOCKET.name,
            providerId = providerId,
            modelId = config.modelId,
            tokenExpiresAtEpochMs = config.tokenExpiresAtEpochMs
        )
        return AppResult.Success(Unit)
    }

    private fun openOkHttpSocket(
        url: String,
        headers: Map<String, String>,
        callbacks: RealtimeSocketCallbacks
    ): RealtimeSocketConnection? {
        val okClient = client ?: return null
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        val ws = okClient.newWebSocket(builder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                callbacks.onOpen()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                callbacks.onMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                callbacks.onFailure(t.message ?: "WebSocket failure (code=${response?.code ?: -1})")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                callbacks.onClosed(code, reason)
            }
        })
        return object : RealtimeSocketConnection {
            override fun send(text: String): Boolean = ws.send(text)
            override fun close(code: Int, reason: String) {
                ws.close(code, reason)
            }
        }
    }

    private fun createCallbacks(config: ProviderConfig) = object : RealtimeSocketCallbacks {
        override fun onOpen() {
            val sessionUpdate = buildJsonObject {
                put("type", "session.update")
                putJsonObject("session") {
                    put("type", "realtime")
                    config.systemInstruction?.takeIf { it.isNotBlank() }?.let {
                        put("instructions", it)
                    }
                    putJsonObject("audio") {
                        putJsonObject("input") {
                            putJsonObject("format") {
                                put("type", "audio/pcm")
                                put("rate", 24_000)
                            }
                            putJsonObject("turn_detection") {
                                put("type", "server_vad")
                                put("interrupt_response", true)
                            }
                        }
                        putJsonObject("output") {
                            putJsonObject("format") {
                                put("type", "audio/pcm")
                                put("rate", 24_000)
                            }
                        }
                    }
                }
            }
            socket?.send(sessionUpdate.toString())
            _events.tryEmit(ProviderEvent.Connected)
        }

        override fun onMessage(text: String) {
            handleServerEvent(text)
        }

        override fun onFailure(message: String) {
            if (userInitiatedDisconnect) return
            val safe = SecretRedactor.redact(message, knownSecrets)
            performanceMonitor.recordError(safe)
            _events.tryEmit(ProviderEvent.Error(safe, recoverable = true))
        }

        override fun onClosed(code: Int, reason: String) {
            activeSessionId = null
            val safeReason = if (userInitiatedDisconnect) {
                null
            } else {
                SecretRedactor.redact(reason, knownSecrets).ifBlank { "Closed (code=$code)" }
            }
            _events.tryEmit(ProviderEvent.Disconnected(safeReason))
        }
    }

    internal fun handleServerEvent(raw: String) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            val type = root["type"]?.jsonPrimitive?.content ?: return
            when (type) {
                "session.created", "session.updated" -> {
                    activeSessionId = root["session"]?.jsonObject?.get("id")?.jsonPrimitive?.content
                        ?: activeSessionId
                }
                "response.output_text.delta", "response.text.delta" -> {
                    recordFirstResponseLatency()
                    val delta = root["delta"]?.jsonPrimitive?.content.orEmpty()
                    if (delta.isNotEmpty()) _events.tryEmit(ProviderEvent.TextDelta(delta))
                }
                "response.output_audio.delta", "response.audio.delta" -> {
                    recordFirstResponseLatency()
                    val b64 = root["delta"]?.jsonPrimitive?.content ?: return
                    val pcm = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return
                    _events.tryEmit(ProviderEvent.AudioChunk(pcm, 24_000))
                }
                "response.output_audio_transcript.delta" -> {
                    val delta = root["delta"]?.jsonPrimitive?.content.orEmpty()
                    if (delta.isNotEmpty()) {
                        _events.tryEmit(ProviderEvent.TranscriptUpdate(isUser = false, text = delta))
                    }
                }
                "conversation.item.input_audio_transcription.completed" -> {
                    val transcript = root["transcript"]?.jsonPrimitive?.content.orEmpty()
                    if (transcript.isNotEmpty()) {
                        _events.tryEmit(ProviderEvent.TranscriptUpdate(isUser = true, text = transcript))
                    }
                }
                "response.function_call_arguments.done" -> {
                    recordFirstResponseLatency()
                    _events.tryEmit(
                        ProviderEvent.ToolCall(
                            ToolCallRequest(
                                callId = root["call_id"]?.jsonPrimitive?.content ?: "call",
                                name = root["name"]?.jsonPrimitive?.content ?: "unknown",
                                argumentsJson = root["arguments"]?.jsonPrimitive?.content ?: "{}"
                            )
                        )
                    )
                }
                "response.done" -> {
                    _events.tryEmit(ProviderEvent.TurnComplete)
                }
                "input_audio_buffer.speech_started" -> {
                    _events.tryEmit(ProviderEvent.Interrupted)
                }
                "error" -> {
                    val errorObj = root["error"]?.jsonObject
                    val rawMsg = errorObj?.get("message")?.jsonPrimitive?.content ?: "OpenAI Realtime error"
                    val errorCode = errorObj?.get("code")?.jsonPrimitive?.content
                    val safeMsg = SecretRedactor.redact(rawMsg, knownSecrets)
                    val recoverable = errorCode != "invalid_api_key" &&
                        errorCode != "session_expired" &&
                        errorCode != "authentication_error"
                    performanceMonitor.recordError(safeMsg)
                    _events.tryEmit(ProviderEvent.Error(safeMsg, recoverable = recoverable))
                }
            }
        }.onFailure { err ->
            val safe = SecretRedactor.redact(err.message ?: "Malformed Realtime event", knownSecrets)
            performanceMonitor.recordError(safe)
            _events.tryEmit(ProviderEvent.Error(safe, recoverable = true))
        }
    }

    private fun recordFirstResponseLatency() {
        val startNs = pendingRequestStartNs
        if (startNs > 0L) {
            pendingRequestStartNs = 0L
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            performanceMonitor.recordProviderLatency(elapsedMs)
        }
    }

    private fun sendChecked(payload: String, trackLatency: Boolean = false): AppResult<Unit> {
        val conn = socket ?: return AppResult.Error("OpenAI Realtime is not connected.")
        if (activeConfig?.isSessionTokenExpired() == true) {
            return AppResult.Error("OpenAI Realtime session token expired.")
        }
        if (trackLatency && pendingRequestStartNs == 0L) {
            pendingRequestStartNs = System.nanoTime()
        }
        return if (conn.send(payload)) {
            AppResult.Success(Unit)
        } else {
            if (trackLatency) pendingRequestStartNs = 0L
            AppResult.Error("OpenAI Realtime send rejected (socket closing).")
        }
    }

    override suspend fun disconnect() {
        userInitiatedDisconnect = true
        socket?.close(1000, "Session ended by user")
        socket = null
        activeSessionId = null
        pendingRequestStartNs = 0L
        client?.connectionPool?.evictAll()
    }

    override suspend fun sendText(text: String): AppResult<Unit> {
        val itemCreate = buildJsonObject {
            put("type", "conversation.item.create")
            putJsonObject("item") {
                put("type", "message")
                put("role", "user")
                put("content", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject {
                        put("type", "input_text")
                        put("text", text)
                    })
                })
            }
        }
        val first = sendChecked(itemCreate.toString(), trackLatency = true)
        if (first is AppResult.Error) return first
        val responseCreate = buildJsonObject { put("type", "response.create") }
        return sendChecked(responseCreate.toString())
    }

    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int): AppResult<Unit> {
        val encoded = Base64.encodeToString(pcm16Bytes, Base64.NO_WRAP)
        val append = buildJsonObject {
            put("type", "input_audio_buffer.append")
            put("audio", encoded)
        }
        return sendChecked(append.toString(), trackLatency = true)
    }

    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int): AppResult<Unit> =
        AppResult.Error("OpenAI Realtime WebSocket does not accept native image frames. Use Gemini Live or a vision fallback.")

    override suspend fun sendToolResult(response: ToolCallResponse): AppResult<Unit> {
        val itemCreate = buildJsonObject {
            put("type", "conversation.item.create")
            putJsonObject("item") {
                put("type", "function_call_output")
                put("call_id", response.callId)
                put("output", response.resultJson)
            }
        }
        val first = sendChecked(itemCreate.toString(), trackLatency = true)
        if (first is AppResult.Error) return first
        val responseCreate = buildJsonObject { put("type", "response.create") }
        return sendChecked(responseCreate.toString())
    }

    override suspend fun interrupt(): AppResult<Unit> {
        pendingRequestStartNs = 0L
        val cancel = buildJsonObject { put("type", "response.cancel") }
        val res = sendChecked(cancel.toString())
        if (res is AppResult.Success) {
            socket?.send(buildJsonObject { put("type", "input_audio_buffer.clear") }.toString())
            _events.tryEmit(ProviderEvent.Interrupted)
        }
        return res
    }

    companion object {
        const val DEFAULT_MODEL = "gpt-realtime"
    }
}
