package com.androidive.core.security

import com.androidive.core.common.AppResult
import com.androidive.core.network.EndpointValidator
import com.androidive.core.network.NetworkClientFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

data class TokenBackendConfig(
    val baseUrl: String,
    val clientAuthToken: String,
    val allowInsecureLocalDev: Boolean = false
) {
    fun isEndpointAllowed(): Boolean {
        if (EndpointValidator.validateSecureEndpoint(baseUrl)) return true
        return allowInsecureLocalDev &&
            (baseUrl.startsWith("http://10.0.2.2:") || baseUrl.startsWith("http://localhost:") || baseUrl.startsWith("http://127.0.0.1:"))
    }
}

/**
 * Production HTTPS client exchanging Android client authentication for short-lived
 * session credentials issued by the standalone `androidive-backend` service.
 * Permanent provider API keys never touch the Android device.
 */
@Singleton
class RemoteSessionTokenClient @Inject constructor(
    private val networkClientFactory: NetworkClientFactory
) : SessionTokenProvider {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private var config: TokenBackendConfig? = null
    private var httpClient: OkHttpClient? = null

    fun configure(config: TokenBackendConfig) {
        this.config = config
        if (httpClient == null) {
            httpClient = networkClientFactory.createOkHttpClient(readTimeoutSeconds = 15L)
        }
    }

    override suspend fun fetchShortLivedToken(providerId: String): String? {
        return when (val result = fetchSessionToken(providerId, null)) {
            is AppResult.Success -> result.value.token
            is AppResult.Error -> null
        }
    }

    override suspend fun fetchSessionToken(
        providerId: String,
        modelId: String?
    ): AppResult<SessionTokenResult> {
        val cfg = config ?: return AppResult.Error("Token backend is not configured.")
        if (!cfg.isEndpointAllowed()) {
            return AppResult.Error("Token backend URL must use HTTPS.")
        }
        if (cfg.clientAuthToken.isBlank()) {
            return AppResult.Error("Missing Android client authentication token.")
        }
        val client = httpClient ?: networkClientFactory.createOkHttpClient(readTimeoutSeconds = 15L).also {
            httpClient = it
        }

        val payload = buildJsonObject {
            put("providerId", providerId)
            modelId?.takeIf { it.isNotBlank() }?.let { put("modelId", it) }
        }
        val url = "${cfg.baseUrl.trimEnd('/')}/v1/session-tokens"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${cfg.clientAuthToken}")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val safeMsg = SecretRedactor.redact(
                        "Token backend rejected request (HTTP ${response.code})",
                        setOf(cfg.clientAuthToken)
                    )
                    return AppResult.Error(safeMsg)
                }
                val obj = json.parseToJsonElement(body).jsonObject
                val token = obj["token"]?.jsonPrimitive?.content
                    ?: return AppResult.Error("Token response missing token field.")
                val tokenId = obj["tokenId"]?.jsonPrimitive?.content ?: "unknown"
                val expiresAt = obj["expiresAtEpochMs"]?.jsonPrimitive?.longOrNull
                    ?: return AppResult.Error("Token response missing expiration timestamp.")
                val result = SessionTokenResult(
                    token = token,
                    tokenId = tokenId,
                    providerId = obj["providerId"]?.jsonPrimitive?.content ?: providerId,
                    modelId = obj["modelId"]?.jsonPrimitive?.content ?: modelId,
                    expiresAtEpochMs = expiresAt,
                    transport = obj["transport"]?.jsonPrimitive?.content ?: "websocket"
                )
                if (result.isExpired()) {
                    return AppResult.Error("Issued session token is already expired.")
                }
                AppResult.Success(result)
            }
        }.getOrElse { err ->
            AppResult.Error(SecretRedactor.redact(err.message ?: "Token request failed", setOf(cfg.clientAuthToken)))
        }
    }

    override suspend fun revokeSessionToken(tokenId: String): AppResult<Unit> {
        val cfg = config ?: return AppResult.Error("Token backend is not configured.")
        if (!cfg.isEndpointAllowed()) {
            return AppResult.Error("Token backend URL must use HTTPS.")
        }
        val client = httpClient ?: return AppResult.Error("HTTP client unavailable.")
        val url = "${cfg.baseUrl.trimEnd('/')}/v1/session-tokens/$tokenId"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${cfg.clientAuthToken}")
            .delete()
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) AppResult.Success(Unit)
                else AppResult.Error("Token revocation failed (HTTP ${response.code}).")
            }
        }.getOrElse { err ->
            AppResult.Error(SecretRedactor.redact(err.message ?: "Revocation failed", setOf(cfg.clientAuthToken)))
        }
    }
}
