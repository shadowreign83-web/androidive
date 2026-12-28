package com.androidive.ai.providerapi

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth describing what each provider and model actually supports.
 * Androidive never claims continuous full-frame-rate video when a provider only
 * accepts sampled image frames.
 */
@Singleton
class ProviderCapabilityRegistry @Inject constructor() {
    val descriptors: List<ProviderDescriptor> = listOf(
        ProviderDescriptor(
            providerId = "gemini-live",
            displayName = "Gemini Live",
            defaultEndpoint = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent",
            requiresCustomEndpoint = false,
            models = listOf(
                ModelCapabilities(
                    modelId = "gemini-2.0-flash-exp",
                    displayName = "Gemini 2.0 Flash Live",
                    supportsText = true,
                    supportsAudioInput = true,
                    supportsAudioOutput = true,
                    supportsImageInput = true,
                    videoInputMode = VideoInputMode.SAMPLED_IMAGES,
                    supportsToolCalling = true,
                    supportsStreamingEvents = true,
                    supportsInterruption = true,
                    supportsShortLivedTokens = true,
                    maxRecommendedFps = 1.0f,
                    notes = "Bidirectional WebSocket audio + sampled JPEG screen frames (typically 0.5–1 FPS).",
                    transport = ProviderTransport.WEBSOCKET,
                    supportsSessionResumption = true,
                    maxInputAudioSampleRateHz = 16_000,
                    maxImageDimensionPx = 1280,
                    maxPayloadBytes = 4 * 1024 * 1024
                ),
                ModelCapabilities(
                    modelId = "gemini-2.5-flash-native-audio-preview",
                    displayName = "Gemini 2.5 Flash Native Audio",
                    supportsText = true,
                    supportsAudioInput = true,
                    supportsAudioOutput = true,
                    supportsImageInput = true,
                    videoInputMode = VideoInputMode.SAMPLED_IMAGES,
                    supportsToolCalling = true,
                    supportsStreamingEvents = true,
                    supportsInterruption = true,
                    supportsShortLivedTokens = true,
                    maxRecommendedFps = 1.0f,
                    notes = "Native audio streaming with tool calling and sampled image context.",
                    transport = ProviderTransport.WEBSOCKET,
                    supportsSessionResumption = true,
                    maxInputAudioSampleRateHz = 16_000,
                    maxImageDimensionPx = 1280,
                    maxPayloadBytes = 4 * 1024 * 1024
                )
            )
        ),
        ProviderDescriptor(
            providerId = "openai-realtime",
            displayName = "OpenAI Realtime",
            defaultEndpoint = "wss://api.openai.com/v1/realtime",
            requiresCustomEndpoint = false,
            models = listOf(
                ModelCapabilities(
                    modelId = "gpt-realtime",
                    displayName = "GPT Realtime (GA)",
                    supportsText = true,
                    supportsAudioInput = true,
                    supportsAudioOutput = true,
                    supportsImageInput = false,
                    videoInputMode = VideoInputMode.NONE,
                    supportsToolCalling = true,
                    supportsStreamingEvents = true,
                    supportsInterruption = true,
                    supportsShortLivedTokens = true,
                    maxRecommendedFps = 0f,
                    notes = "GA Realtime WebSocket using ephemeral client_secrets (ek_...). Expects 24 kHz PCM16 mono.",
                    transport = ProviderTransport.WEBSOCKET,
                    supportsSessionResumption = false,
                    maxInputAudioSampleRateHz = 24_000,
                    maxImageDimensionPx = 0,
                    maxPayloadBytes = 2 * 1024 * 1024
                ),
                ModelCapabilities(
                    modelId = "gpt-4o-realtime-preview",
                    displayName = "GPT-4o Realtime Preview",
                    supportsText = true,
                    supportsAudioInput = true,
                    supportsAudioOutput = true,
                    supportsImageInput = false,
                    videoInputMode = VideoInputMode.NONE,
                    supportsToolCalling = true,
                    supportsStreamingEvents = true,
                    supportsInterruption = true,
                    supportsShortLivedTokens = true,
                    maxRecommendedFps = 0f,
                    notes = "Legacy preview realtime WebSocket model retained for compatibility. Screen frames require a separate vision call.",
                    transport = ProviderTransport.WEBSOCKET,
                    supportsSessionResumption = false,
                    maxInputAudioSampleRateHz = 24_000,
                    maxImageDimensionPx = 0,
                    maxPayloadBytes = 2 * 1024 * 1024
                )
            )
        ),
        ProviderDescriptor(
            providerId = "openai-custom",
            displayName = "OpenAI-Compatible Custom",
            defaultEndpoint = "",
            requiresCustomEndpoint = true,
            models = listOf(
                ModelCapabilities(
                    modelId = "custom-vision-chat",
                    displayName = "Custom Chat / Vision Endpoint",
                    supportsText = true,
                    supportsAudioInput = false,
                    supportsAudioOutput = false,
                    supportsImageInput = true,
                    videoInputMode = VideoInputMode.SAMPLED_IMAGES,
                    supportsToolCalling = true,
                    supportsStreamingEvents = true,
                    supportsInterruption = false,
                    supportsShortLivedTokens = false,
                    maxRecommendedFps = 0.2f,
                    notes = "Uses HTTPS /v1/chat/completions. No native realtime voice or server barge-in.",
                    transport = ProviderTransport.HTTPS_REST,
                    supportsSessionResumption = false,
                    maxInputAudioSampleRateHz = 0,
                    maxImageDimensionPx = 1024,
                    maxPayloadBytes = 4 * 1024 * 1024
                )
            )
        )
    )

    fun descriptorFor(providerId: String): ProviderDescriptor? =
        descriptors.firstOrNull { it.providerId == providerId }

    fun capabilitiesFor(providerId: String, modelId: String): ModelCapabilities? =
        descriptorFor(providerId)?.models?.firstOrNull { it.modelId == modelId }

    fun validateRequirements(
        capabilities: ModelCapabilities,
        requirements: ProviderRequirements
    ): List<String> = buildList {
        if (requirements.requiresAudioInput && !capabilities.supportsAudioInput) {
            add("audio input")
        }
        if (requirements.requiresAudioOutput && !capabilities.supportsAudioOutput) {
            add("audio output")
        }
        if (requirements.requiresImageInput && !capabilities.supportsImageInput) {
            add("image/frame input")
        }
        if (requirements.requiresToolCalling && !capabilities.supportsToolCalling) {
            add("tool calling")
        }
        if (requirements.requiresInterruption && !capabilities.supportsInterruption) {
            add("server-side interruption")
        }
    }
}
