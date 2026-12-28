package com.androidive.core.security

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.credentialDataStore by preferencesDataStore(name = "androidive_secure_prefs")

data class SessionTokenResult(
    val token: String,
    val tokenId: String,
    val providerId: String,
    val modelId: String?,
    val expiresAtEpochMs: Long,
    val transport: String = "websocket"
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs >= (expiresAtEpochMs - 5_000L)
}

/**
 * Contract supporting an optional HTTPS backend that exchanges Android client
 * authentication for short-lived provider session tokens so long-lived API keys
 * never live on device.
 */
interface SessionTokenProvider {
    suspend fun fetchShortLivedToken(providerId: String): String?

    suspend fun fetchSessionToken(
        providerId: String,
        modelId: String? = null
    ): com.androidive.core.common.AppResult<SessionTokenResult> {
        val raw = fetchShortLivedToken(providerId)
            ?: return com.androidive.core.common.AppResult.Error("Session token unavailable for $providerId.")
        return com.androidive.core.common.AppResult.Success(
            SessionTokenResult(
                token = raw,
                tokenId = "legacy",
                providerId = providerId,
                modelId = modelId,
                expiresAtEpochMs = System.currentTimeMillis() + 60_000L
            )
        )
    }

    suspend fun revokeSessionToken(tokenId: String): com.androidive.core.common.AppResult<Unit> =
        com.androidive.core.common.AppResult.Success(Unit)
}

@Singleton
class DirectKeyCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: KeystoreCipher
) {
    private fun keyFor(providerId: String) = stringPreferencesKey("cred_$providerId")
    private fun endpointKeyFor(providerId: String) = stringPreferencesKey("endpoint_$providerId")
    private val defaultProviderKey = stringPreferencesKey("default_provider")
    private val selectedModelPrefix = "model_"

    suspend fun saveApiKey(providerId: String, rawKey: String) {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty()) { "API key must not be blank" }
        val encrypted = cipher.encrypt(trimmed)
        context.credentialDataStore.edit { prefs ->
            prefs[keyFor(providerId)] = encrypted
        }
    }

    suspend fun getApiKey(providerId: String): String? {
        val encrypted = context.credentialDataStore.data.first()[keyFor(providerId)] ?: return null
        return runCatching { cipher.decrypt(encrypted) }.getOrNull()
    }

    suspend fun deleteApiKey(providerId: String) {
        context.credentialDataStore.edit { prefs ->
            prefs.remove(keyFor(providerId))
        }
    }

    fun hasApiKeyFlow(providerId: String): Flow<Boolean> =
        context.credentialDataStore.data.map { !it[keyFor(providerId)].isNullOrBlank() }

    suspend fun saveCustomEndpoint(providerId: String, endpoint: String) {
        context.credentialDataStore.edit { prefs ->
            if (endpoint.isBlank()) prefs.remove(endpointKeyFor(providerId))
            else prefs[endpointKeyFor(providerId)] = endpoint.trim()
        }
    }

    suspend fun getCustomEndpoint(providerId: String): String? =
        context.credentialDataStore.data.first()[endpointKeyFor(providerId)]

    suspend fun setDefaultProvider(providerId: String) {
        context.credentialDataStore.edit { prefs ->
            prefs[defaultProviderKey] = providerId
        }
    }

    fun defaultProviderFlow(): Flow<String> =
        context.credentialDataStore.data.map { it[defaultProviderKey] ?: "gemini-live" }

    suspend fun setSelectedModel(providerId: String, modelId: String) {
        context.credentialDataStore.edit { prefs ->
            prefs[stringPreferencesKey("$selectedModelPrefix$providerId")] = modelId
        }
    }

    suspend fun getSelectedModel(providerId: String): String? =
        context.credentialDataStore.data.first()[stringPreferencesKey("$selectedModelPrefix$providerId")]
}
