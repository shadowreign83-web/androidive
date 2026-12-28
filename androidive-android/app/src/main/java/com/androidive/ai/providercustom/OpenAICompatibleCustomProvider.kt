package com.androidive.ai.providercustom

import com.androidive.ai.providerapi.AIProvider
import com.androidive.ai.providerapi.ModelCapabilities
import com.androidive.ai.providerapi.ProviderCapabilityRegistry
import com.androidive.ai.providerapi.ProviderConfig
import com.androidive.ai.providerapi.ProviderEvent
import com.androidive.ai.providerapi.ProviderTransport
import com.androidive.ai.providerapi.ToolCallResponse
import com.androidive.core.common.AppResult
import com.androidive.core.network.EndpointValidator
import com.androidive.diagnostics.PerformanceMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject

/**
 * OpenAI-compatible custom HTTPS provider foundation (Ollama gateway, vLLM, OpenRouter, etc.).
 * Explicitly reports HTTPS_REST transport and does not claim native voice streaming
 * or server-side interruption.
 */
class OpenAICompatibleCustomProvider @Inject constructor(
    private val registry: ProviderCapabilityRegistry,
    private val performanceMonitor: PerformanceMonitor
) : AIProvider {
    constructor(registry: ProviderCapabilityRegistry) : this(registry, PerformanceMonitor())

    override val providerId: String = "openai-custom"
    private val _events = MutableSharedFlow<ProviderEvent>(extraBufferCapacity = 32)
    override val events: Flow<ProviderEvent> = _events.asSharedFlow()
    private var config: ProviderConfig? = null

    override val capabilities: ModelCapabilities
        get() = registry.descriptorFor(providerId)!!.models.first()

    override suspend fun initialize(config: ProviderConfig): AppResult<Unit> {
        val endpoint = config.customEndpoint.orEmpty()
        if (!EndpointValidator.validateSecureEndpoint(endpoint)) {
            return AppResult.Error("Custom endpoint must be a valid https:// URL.")
        }
        this.config = config
        performanceMonitor.recordProviderTransport(
            transport = ProviderTransport.HTTPS_REST.name,
            providerId = providerId,
            modelId = config.modelId,
            tokenExpiresAtEpochMs = null
        )
        return AppResult.Success(Unit)
    }

    override suspend fun testConnectivity(config: ProviderConfig): AppResult<String> {
        val endpoint = config.customEndpoint.orEmpty()
        if (!EndpointValidator.validateSecureEndpoint(endpoint)) {
            return AppResult.Error("Custom endpoint must be a valid https:// URL.")
        }
        return AppResult.Success("Custom endpoint URL is valid. Full /v1/chat/completions adapter arrives in Phase 2.")
    }

    override suspend fun connect(): AppResult<Unit> =
        AppResult.Error("Custom OpenAI-compatible REST adapter is scheduled for Phase 2.")

    override suspend fun disconnect() = Unit

    override suspend fun sendText(text: String): AppResult<Unit> =
        AppResult.Error("Not connected.")

    override suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int): AppResult<Unit> =
        AppResult.Error("Custom OpenAI-compatible providers do not advertise native audio input.")

    override suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int): AppResult<Unit> =
        AppResult.Error("Not connected.")

    override suspend fun sendToolResult(response: ToolCallResponse): AppResult<Unit> =
        AppResult.Error("Not connected.")

    override suspend fun interrupt(): AppResult<Unit> =
        AppResult.Error("Server-side interruption is not supported by this provider.")
}
