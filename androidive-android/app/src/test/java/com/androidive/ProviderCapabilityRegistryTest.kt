package com.androidive

import com.androidive.ai.providerapi.ProviderCapabilityRegistry
import com.androidive.ai.providerapi.VideoInputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCapabilityRegistryTest {
    private val registry = ProviderCapabilityRegistry()

    @Test
    fun geminiLiveReportsSampledImagesNotFullVideo() {
        val caps = registry.capabilitiesFor("gemini-live", "gemini-2.0-flash-exp")!!
        assertTrue(caps.supportsAudioInput)
        assertTrue(caps.supportsImageInput)
        assertEquals(VideoInputMode.SAMPLED_IMAGES, caps.videoInputMode)
        assertTrue(caps.maxRecommendedFps <= 1.0f)
    }

    @Test
    fun openAiRealtimeDoesNotClaimNativeImageStreaming() {
        val caps = registry.capabilitiesFor("openai-realtime", "gpt-4o-realtime-preview")!!
        assertTrue(caps.supportsAudioOutput)
        assertFalse(caps.supportsImageInput)
        assertEquals(VideoInputMode.NONE, caps.videoInputMode)
    }

    @Test
    fun customProviderDoesNotClaimNativeAudioOrInterruption() {
        val caps = registry.capabilitiesFor("openai-custom", "custom-vision-chat")!!
        assertFalse(caps.supportsAudioInput)
        assertFalse(caps.supportsInterruption)
    }
}
