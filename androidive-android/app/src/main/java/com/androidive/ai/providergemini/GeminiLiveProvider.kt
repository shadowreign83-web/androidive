package com.androidive.ai.providergemini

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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject

/**
 * Gemini Live bidirectional WebSocket provider foundation.
 * Sends sampled JPEG frames and PCM16 audio chunks; never logs raw credentials.
 */
class GeminiLiveProvider @Inject constructor(
    private val networkClientFactory: NetworkClientFactory,
    private val registry: ProviderCapabilityRegistry,
    private val performanceMonitor: PerformanceMonitor
) : AIProvider {

    constructor(
        networkClientFactory: NetworkClientFactory,
        registry: ProviderCapabilityRegistry
    ) : this(networkClientFactory, registry, PerformanceMonitor())

    override val providerId: String = "gemini-live"

    private val json = Json { ignoreUnknownKeys = true }
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 64)
    override val events: Flow<ProviderEvent> = _events.asSharedFlow()

    private var activeConfig: ProviderConfig? = null
    private var webSocket: WebSocket? = null
    private var client: OkHttpClient? = null
    @Volatile private var userInitiatedDisconnect: Boolean = false
    @Volatile private var pendingRequestStartNs: Long = 0L

    override val capabilities: ModelCapabilities
        get() = registry.capabilitiesFor(
            providerId,
            activeConfig?.modelId ?: "gemini-2.0-flash-exp"
        ) ?: registry.descriptorFor(providerId)!!.models.first()

    override suspend fun initialize(config: ProviderConfig): AppResult<Unit> {
        val credential = config.shortLivedSessionToken ?: config.apiKey
        if (credential.isNullOrBlank()) {
            return AppResult.Error("Gemini Live requires an API key or short-lived session token.")
        }
        if (config.isSessionTokenExpired()) {
            return AppResult.Error("Gemini Live session token has expired. Refresh before connecting.")
        }
        val custom = config.customEndpoint
        if (!custom.isNullOrBlank() && !EndpointValidator.validateWebSocketEndpoint(custom)) {
            return AppResult.Error("Custom Gemini endpoint must start with wss://")
        }
        activeConfig = config
        if (client == null) {
            client = networkClientFactory.createOkHttpClient(readTimeoutSeconds = 0L)
        }
        return AppResult.Success(Unit)
    }

    override suspend fun testConnectivity(config: ProviderConfig): AppResult<String> {
        val credential = config.shortLivedSessionToken ?: config.apiKey
        if (credential.isNullOrBlank()) {
            return AppResult.Error("Missing API key or session token.")
        }
        val endpoint = config.customEndpoint?.takeIf { it.isNotBlank() }
            ?: registry.descriptorFor(providerId)!!.defaultEndpoint
        if (!EndpointValidator.validateWebSocketEndpoint(endpoint)) {
            return AppResult.Error("Endpoint must use wss:// transport.")
        }
        return AppResult.Success("Configuration valid for ${config.modelId}. Live handshake occurs when session starts.")
    }

    override suspend fun connect(): AppResult<Unit> {
        val config = activeConfig ?: return AppResult.Error("Provider not initialized.")
        if (config.isSessionTokenExpired()) {
            return AppResult.Error("Gemini Live session token has expired.")
        }
        val credential = config.shortLivedSessionToken ?: config.apiKey
            ?: return AppResult.Error("Missing credential.")
        val baseUrl = config.customEndpoint?.takeIf { it.isNotBlank() }
            ?: registry.descriptorFor(providerId)!!.defaultEndpoint
        val separator = if (baseUrl.contains("?")) "&" else "?"
        val requestUrl = "$baseUrl${separator}key=$credential"

        // Prevent leaking an existing socket on reconnect.
        webSocket?.close(1000, "Replacing existing connection")
        webSocket = null
        userInitiatedDisconnect = false

        val request = Request.Builder().url(requestUrl).build()
        webSocket = client?.newWebSocket(request, createListener(config, setOf(credential)))
            ?: return AppResult.Error("HTTP client not initialized.")
        performanceMonitor.recordProviderTransport(
            transport = ProviderTransport.WEBSOCKET.name,
            providerId = providerId,
            modelId = config.modelId,
            tokenExpiresAtEpochMs = config.tokenExpiresAtEpochMs
        )
        return AppResult.Success(Unit)
    }

    private fun createListener(
        config: ProviderConfig,
        knownSecrets: Set<String>
    ) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val setupPayload = buildJsonObject {
                putJsonObject("setup") {
                    put("model", "models/${config.modelId}")
                    config.systemInstruction?.let { instruction ->
                        putJsonObject("systemInstruction") {
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", instruction) })
                            }
                        }
                    }
                    putJsonObject("generationConfig") {
                        putJsonArray("responseModalities") {
                            add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                        }
                    }
                }
            }
            webSocket.send(setupPayload.toString())
            _events.tryEmit(ProviderEvent.Connected)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            parseIncomingMessage(text, knownSecrets)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (userInitiatedDisconnect) return
            val safeMessage = SecretRedactor.redact(
                t.message ?: "WebSocket connection failed",
                knownSecrets
            )
            performanceMonitor.recordError(safeMessage)
            _events.tryEmit(ProviderEvent.Error(safeMessage, recoverable = true))
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            val safeReason = if (userInitiatedDisconnect) null else SecretRedactor.redact(reason, knownSecrets).ifBlank { null }
            _events.tryEmit(ProviderEvent.Disconnected(safeReason))
        }
    }

    private fun parseIncomingMessage(raw: String, knownSecrets: Set<String>) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            root["serverContent"]?.jsonObject?.let { content ->
                val startNs = pendingRequestStartNs
                if (startNs > 0L) {
                    val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                    pendingRequestStartNs = 0L
                    performanceMonitor.recordProviderLatency(latencyMs)
                }
                if (content["interrupted"]?.jsonPrimitive?.content == "true") {
                    _events.tryEmit(ProviderEvent.Interrupted)
                }
                if (content["turnComplete"]?.jsonPrimitive?.content == "true") {
                    _events.tryEmit(ProviderEvent.TurnComplete)
                }
                content["modelTurn"]?.jsonObject?.get("parts")?.jsonArray?.forEach { part ->
                    val obj = part.jsonObject
                    obj["text"]?.jsonPrimitive?.content?.let {
                        _events.tryEmit(ProviderEvent.TextDelta(it))
                    }
                    obj["inlineData"]?.jsonObject?.get("data")?.jsonPrimitive?.content?.let { b64 ->
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        _events.tryEmit(ProviderEvent.AudioChunk(pcm, 24000))
                    }
                }
            }
            root["toolCall"]?.jsonObject?.get("functionCalls")?.jsonArray?.forEach { fn ->
                val obj = fn.jsonObject
                _events.tryEmit(
                    ProviderEvent.ToolCall(
                        ToolCallRequest(
                            callId = obj["id"]?.jsonPrimitive?.content ?: "call",
                            name = obj["name"]?.jsonPrimitive?.content ?: "unknown",
                            argumentsJson = obj["args"]?.toString() ?: "{}"
                        )
                    )
                )
            }
        }.onFailure { err ->
            val safe = SecretRedactor.redact(err.message ?: "Parse error", knownSecrets)
            _events.tryEmit(ProviderEvent.Error(safe, recoverable = true))
        }
    }

    override suspend fun disconnect() {
        userInitiatedDisconnect = true
        webSocket?.close(1000, "Session ended by user")
        webSocket = null
        client?.connectionPool?.evictAll()
    }

    private fun sendChecked(payload: String, trackLatency: Boolean = false): AppResult<Unit> {
        val ws = webSocket ?: return AppResult.Error("Not connected.")
        if (trackLatency && pendingRequestStartNs == 0L) {
            pendingRequestStartNs = System.nanoTime()
        }
        return if (ws.send(payload)) {
            AppResult.Success(Unit)
        } else {
            if (trackLatency) pendingRequestStartNs = 0L
            AppResult.Error("WebSocket send queue rejected payload (connection closing).")
        }
    }

    override suspend fun sendText(text: String): AppResult<Unit> {
        val payload = buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", text) })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }
        return sendChecked(payload.toString(), trackLatency = true)
    }

    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int): AppResult<Unit> {
        val encoded = Base64.encodeToString(pcm16Bytes, Base64.NO_WRAP)
        val payload = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "audio/pcm;rate=$sampleRateHz")
                        put("data", encoded)
                    })
                }
            }
        }
        return sendChecked(payload.toString(), trackLatency = true)
    }

    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int): AppResult<Unit> {
        val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonArray("mediaChunks") {
                    add(buildJsonObject {
                        put("mimeType", "image/jpeg")
                        put("data", encoded)
                    })
                }
            }
        }
        return sendChecked(payload.toString())
    }

    override suspend fun sendToolResult(response: ToolCallResponse): AppResult<Unit> {
        val payload = buildJsonObject {
            putJsonObject("toolResponse") {
                putJsonArray("functionResponses") {
                    add(buildJsonObject {
                        put("id", response.callId)
                        put("name", response.name)
                        putJsonObject("response") {
                            put("result", response.resultJson)
                        }
                    })
                }
            }
        }
        return sendChecked(payload.toString())
    }

    override suspend fun interrupt(): AppResult<Unit> {
        val payload = buildJsonObject {
            putJsonObject("clientContent") {
                put("turnComplete", false)
            }
        }
        val res = sendChecked(payload.toString())
        if (res is AppResult.Success) {
            _events.tryEmit(ProviderEvent.Interrupted)
        }
        return res
    }
}
