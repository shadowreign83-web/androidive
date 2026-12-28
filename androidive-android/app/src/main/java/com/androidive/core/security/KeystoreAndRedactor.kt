package com.androidive.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts and decrypts sensitive local credentials using an AES-256-GCM key
 * held inside the Android Keystore.
 *
 * SECURITY DISCLOSURE: Direct client-side API keys can still be extracted from
 * a rooted or compromised device at runtime. For production multi-user builds,
 * pair Androidive with an optional backend that issues short-lived session tokens
 * via [SessionTokenProvider].
 */
@Singleton
class KeystoreCipher @Inject constructor() {
    private val keyStoreType = "AndroidKeyStore"
    private val keyAlias = "androidive_credentials_aes_v1"
    private val transformation = "AES/GCM/NoPadding"
    private val gcmTagLengthBits = 128

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(keyStoreType).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, keyStoreType)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(1 + iv.size + ciphertext.size)
        payload[0] = iv.size.toByte()
        System.arraycopy(iv, 0, payload, 1, iv.size)
        System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLength = payload[0].toInt() and 0xFF
        val iv = payload.copyOfRange(1, 1 + ivLength)
        val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(gcmTagLengthBits, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}

object SecretRedactor {
    private val keyPatterns = listOf(
        Regex("AIza[0-9A-Za-z\\-_]{20,}"),
        Regex("sk-[0-9A-Za-z\\-_]{16,}"),
        Regex("Bearer\\s+[0-9A-Za-z\\-._~+/]+=*", RegexOption.IGNORE_CASE),
        Regex("([?&]key=)[^&\\s]+", RegexOption.IGNORE_CASE)
    )

    fun redact(input: String, knownSecrets: Set<String> = emptySet()): String {
        var sanitized = input
        for (secret in knownSecrets) {
            if (secret.length >= 6) {
                sanitized = sanitized.replace(secret, "[REDACTED]")
            }
        }
        keyPatterns.forEach { pattern ->
            sanitized = pattern.replace(sanitized) { match ->
                if (match.groups.size > 1 && match.groupValues[1].isNotEmpty()) {
                    "${match.groupValues[1]}[REDACTED]"
                } else {
                    "[REDACTED]"
                }
            }
        }
        return sanitized
    }

    fun maskForDisplay(secret: String): String {
        if (secret.isBlank()) return ""
        if (secret.length <= 8) return "••••••••"
        return "${secret.take(4)}••••${secret.takeLast(4)}"
    }
}
