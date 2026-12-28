package com.androidive

import com.androidive.core.security.SecretRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun redactsGoogleApiKeyPatternAndQueryParam() {
        val raw = "Failed connecting wss://example.com/ws?key=AIzaSyAbcDefGhIjKlMnOpQrStUvWxYz123456"
        val sanitized = SecretRedactor.redact(raw)
        assertFalse(sanitized.contains("AIzaSy"))
    }

    @Test
    fun redactsExplicitlyRegisteredSecret() {
        val secret = "custom_provider_secret_987654"
        val sanitized = SecretRedactor.redact("Error using $secret", setOf(secret))
        assertEquals("Error using [REDACTED]", sanitized)
    }

    @Test
    fun masksSecretForDisplay() {
        assertEquals("AIza••••3456", SecretRedactor.maskForDisplay("AIzaSyAbcdef123456"))
    }
}
