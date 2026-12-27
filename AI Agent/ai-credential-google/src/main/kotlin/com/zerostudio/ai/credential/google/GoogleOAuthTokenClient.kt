package com.zerostudio.ai.credential.google

import com.zerostudio.ai.credential.OAuthTokenRefreshResult
import com.zerostudio.ai.credential.OAuthTokenRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

data class GoogleOAuthClientConfig(
    val clientId: String,
    val clientSecret: String? = null,
    val authorizationEndpoint: String = GOOGLE_AUTHORIZATION_ENDPOINT,
    val tokenEndpoint: String = GOOGLE_TOKEN_ENDPOINT,
    val revocationEndpoint: String = GOOGLE_REVOCATION_ENDPOINT
) {
    init {
        require(clientId.isNotBlank())
        require(isAllowedEndpoint(authorizationEndpoint))
        require(isAllowedEndpoint(tokenEndpoint))
        require(isAllowedEndpoint(revocationEndpoint))
        require(clientSecret == null || clientSecret.isNotBlank())
    }

    override fun toString(): String =
        "GoogleOAuthClientConfig(clientId=$clientId, clientSecret=<redacted>, authorizationEndpoint=$authorizationEndpoint, tokenEndpoint=$tokenEndpoint, revocationEndpoint=$revocationEndpoint)"

    companion object {
        private fun isAllowedEndpoint(value: String): Boolean = runCatching {
            val url = value.toHttpUrl()
            (url.scheme == "https" &&
                (url.host == "accounts.google.com" || url.host == "oauth2.googleapis.com")) ||
                (url.scheme == "http" &&
                    (url.host == "localhost" || url.host == "127.0.0.1" || url.host == "::1"))
        }.getOrDefault(false)

        const val GOOGLE_AUTHORIZATION_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        const val GOOGLE_REVOCATION_ENDPOINT = "https://oauth2.googleapis.com/revoke"
    }
}

data class GoogleOAuthAuthorizationRequest(
    val authorizationUrl: String,
    val state: String,
    val codeVerifier: String
) {
    override fun toString(): String =
        "GoogleOAuthAuthorizationRequest(authorizationUrl=<redacted>, state=<redacted>, codeVerifier=<redacted>)"
}

data class GoogleOAuthAuthorizationCodeResult(
    val accessToken: String,
    val expiresInSeconds: Long,
    val refreshToken: String?,
    val idToken: String?,
    val grantedScope: String?
) {
    override fun toString(): String =
        "GoogleOAuthAuthorizationCodeResult(accessToken=<redacted>, expiresInSeconds=$expiresInSeconds, refreshToken=<redacted>, idToken=<redacted>, grantedScope=$grantedScope)"
}

class GoogleOAuthException(
    val httpStatus: Int,
    val oauthError: String?,
    val requestId: String? = null
) : IOException(
    "Google OAuth token request failed (HTTP " + httpStatus +
        (oauthError?.let { ", " + it } ?: "") + ")"
)

/**
 * Google OAuth 2.0 client for trusted JVM hosts and secure backend environments.
 * Native Android applications should use Google's Android authorization APIs and
 * should not embed a confidential client secret or persist long-lived refresh tokens
 * on-device.
 */
class GoogleOAuthTokenClient(
    private val config: GoogleOAuthClientConfig,
    private val client: OkHttpClient,
    private val random: SecureRandom = SecureRandom()
) : OAuthTokenRefresher {

    fun createAuthorizationRequest(
        redirectUri: String,
        scopes: Set<String>,
        forceConsent: Boolean = false
    ): GoogleOAuthAuthorizationRequest {
        require(redirectUri.isNotBlank())
        require(scopes.isNotEmpty() && scopes.none(String::isBlank))
        val verifier = randomUrlSafe(64)
        val state = randomUrlSafe(32)
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val url = config.authorizationEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", config.clientId)
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", scopes.sorted().joinToString(" "))
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("include_granted_scopes", "true")
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .apply { if (forceConsent) addQueryParameter("prompt", "consent") }
            .build()
        return GoogleOAuthAuthorizationRequest(url.toString(), state, verifier)
    }

    fun isValidState(expectedState: String, returnedState: String): Boolean {
        if (expectedState.isBlank() || returnedState.isBlank()) return false
        return MessageDigest.isEqual(
            expectedState.toByteArray(Charsets.UTF_8),
            returnedState.toByteArray(Charsets.UTF_8)
        )
    }

    suspend fun exchangeAuthorizationCode(
        authorizationCode: String,
        redirectUri: String,
        codeVerifier: String
    ): GoogleOAuthAuthorizationCodeResult = withContext(Dispatchers.IO) {
        require(authorizationCode.isNotBlank())
        require(redirectUri.isNotBlank())
        require(codeVerifier.isNotBlank())
        val root = executeTokenRequest(
            form {
                add("grant_type", "authorization_code")
                add("code", authorizationCode)
                add("redirect_uri", redirectUri)
                add("code_verifier", codeVerifier)
            }
        )
        GoogleOAuthAuthorizationCodeResult(
            accessToken = root.requiredString("access_token"),
            expiresInSeconds = root.requiredLong("expires_in"),
            refreshToken = root.optionalString("refresh_token"),
            idToken = root.optionalString("id_token"),
            grantedScope = root.optionalString("scope")
        )
    }

    suspend fun revokeToken(token: String) = withContext(Dispatchers.IO) {
        require(token.isNotBlank())
        val call = client.newBuilder()
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
            .newCall(
                Request.Builder()
                    .url(config.revocationEndpoint)
                    .post(FormBody.Builder().add("token", token).build())
                    .header("Accept", "application/json")
                    .build()
            )
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = readBoundedBody(response)
                    val root = runCatching { JSON.parseToJsonElement(errorBody).jsonObject }.getOrNull()
                    throw GoogleOAuthException(
                        httpStatus = response.code,
                        oauthError = root?.optionalString("error"),
                        requestId = response.header("x-request-id") ?: response.header("x-guploader-uploadid")
                    )
                }
            }
        } finally {
            cancellation?.dispose()
        }
    }

    override suspend fun refresh(refreshToken: String): OAuthTokenRefreshResult =
        withContext(Dispatchers.IO) {
            require(refreshToken.isNotBlank())
            val root = executeTokenRequest(
                form {
                    add("grant_type", "refresh_token")
                    add("refresh_token", refreshToken)
                }
            )
            OAuthTokenRefreshResult(
                accessToken = root.requiredString("access_token"),
                expiresInSeconds = root.requiredLong("expires_in"),
                rotatedRefreshToken = root.optionalString("refresh_token")
            )
        }

    private suspend fun executeTokenRequest(form: FormBody): kotlinx.serialization.json.JsonObject {
        val call = client.newBuilder()
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
            .newCall(
                Request.Builder()
                    .url(config.tokenEndpoint)
                    .post(form)
                    .header("Accept", "application/json")
                    .build()
            )
        val cancellation = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        return try {
            call.execute().use { response ->
                val body = readBoundedBody(response)
                val root = runCatching { JSON.parseToJsonElement(body).jsonObject }.getOrNull()
                if (!response.isSuccessful) {
                    throw GoogleOAuthException(
                        httpStatus = response.code,
                        oauthError = root?.optionalString("error"),
                        requestId = response.header("x-request-id") ?: response.header("x-guploader-uploadid")
                    )
                }
                root ?: throw IOException("Google OAuth returned an invalid JSON response")
            }
        } finally {
            cancellation?.dispose()
        }
    }

    private fun readBoundedBody(response: okhttp3.Response): String {
        val source = response.body?.source() ?: return ""
        source.request(MAX_RESPONSE_BYTES + 1L)
        if (source.buffer.size > MAX_RESPONSE_BYTES) {
            throw IOException("Google OAuth response exceeds the configured size limit")
        }
        return source.readUtf8()
    }

    private fun form(block: FormBody.Builder.() -> Unit): FormBody =
        FormBody.Builder().apply {
            add("client_id", config.clientId)
            config.clientSecret?.let { add("client_secret", it) }
            block()
        }.build()

    private fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return try {
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private fun kotlinx.serialization.json.JsonObject.requiredString(name: String): String =
        optionalString(name)?.takeIf(String::isNotBlank)
            ?: throw IOException("Google OAuth response is missing " + name)

    private fun kotlinx.serialization.json.JsonObject.optionalString(name: String): String? =
        this[name]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun kotlinx.serialization.json.JsonObject.requiredLong(name: String): Long =
        optionalString(name)?.toLongOrNull()?.takeIf { it > 0 }
            ?: throw IOException("Google OAuth response contains an invalid " + name)

    private companion object {
        const val MAX_RESPONSE_BYTES = 64L * 1024L
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
