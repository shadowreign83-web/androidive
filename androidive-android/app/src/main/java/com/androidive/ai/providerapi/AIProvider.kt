package com.androidive.ai.providerapi

import com.androidive.core.common.AppResult
import kotlinx.coroutines.flow.Flow

enum class VideoInputMode {
    NONE,
    SAMPLED_IMAGES,
    WEBRTC_VIDEO_TRACK
}

enum class ProviderTransport {
    WEBSOCKET,
    WEBRTC,
    HTTPS_REST,
    CUSTOM
}

data class ModelCapabilities(
    val modelId: String,
    val displayName: String,
    val supportsText: Boolean,
    val supportsAudioInput: Boolean,
    val supportsAudioOutput: Boolean,
    val supportsImageInput: Boolean,
    val videoInputMode: VideoInputMode,
    val supportsToolCalling: Boolean,
    val supportsStreamingEvents: Boolean,
    val supportsInterruption: Boolean,
    val supportsShortLivedTokens: Boolean,
    val maxRecommendedFps: Float,
    val notes: String,
    val transport: ProviderTransport = ProviderTransport.WEBSOCKET,
    val supportsSessionResumption: Boolean = false,
    val maxInputAudioSampleRateHz: Int = 0,
    val maxImageDimensionPx: Int = 0,
    val maxPayloadBytes: Int = 0
)

data class ProviderDescriptor(
    val providerId: String,
    val displayName: String,
    val defaultEndpoint: String,
    val requiresCustomEndpoint: Boolean,
    val models: List<ModelCapabilities>
)

data class ProviderConfig(
    val providerId: String,
    val modelId: String,
    val apiKey: String?,
    val shortLivedSessionToken: String? = null,
    val tokenExpiresAtEpochMs: Long? = null,
    val customEndpoint: String? = null,
    val systemInstruction: String? = null
) {
    /** Returns true when a short-lived token is present and past its expiry window (5s safety buffer). */
    fun isSessionTokenExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val token = shortLivedSessionToken ?: return false
        val expiresAt = tokenExpiresAtEpochMs ?: return false
        return token.isNotBlank() && nowMs >= (expiresAt - 5_000L)
    }
}

data class ProviderRequirements(
    val requiresAudioInput: Boolean = false,
    val requiresAudioOutput: Boolean = false,
    val requiresImageInput: Boolean = false,
    val requiresToolCalling: Boolean = false,
    val requiresInterruption: Boolean = false
)

data class ToolCallRequest(
    val callId: String,
    val name: String,
    val argumentsJson: String
)

data class ToolCallResponse(
    val callId: String,
    val name: String,
    val resultJson: String
)

sealed interface ProviderEvent {
    data object Connected : ProviderEvent
    data class Disconnected(val reason: String?) : ProviderEvent
    data class TextDelta(val text: String) : ProviderEvent
    data class AudioChunk(val pcm16Bytes: ByteArray, val sampleRateHz: Int) : ProviderEvent
    data class TranscriptUpdate(val isUser: Boolean, val text: String) : ProviderEvent
    data class ToolCall(val request: ToolCallRequest) : ProviderEvent
    data object TurnComplete : ProviderEvent
    data object Interrupted : ProviderEvent
    data class Error(val message: String, val recoverable: Boolean) : ProviderEvent
}

interface AIProvider {
    val providerId: String
    val capabilities: ModelCapabilities
    val events: Flow<ProviderEvent>

    suspend fun initialize(config: ProviderConfig): AppResult<Unit>
    suspend fun testConnectivity(config: ProviderConfig): AppResult<String>
    suspend fun connect(): AppResult<Unit>
    suspend fun disconnect()

    suspend fun sendText(text: String): AppResult<Unit>
    suspend fun sendAudioChunk(pcm16Bytes: ByteArray, sampleRateHz: Int): AppResult<Unit>
    suspend fun sendImageFrame(jpegBytes: ByteArray, width: Int, height: Int): AppResult<Unit>
    suspend fun sendToolResult(response: ToolCallResponse): AppResult<Unit>
    suspend fun interrupt(): AppResult<Unit>
}
