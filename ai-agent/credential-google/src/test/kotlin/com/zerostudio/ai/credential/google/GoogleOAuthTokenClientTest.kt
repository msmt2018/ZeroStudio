package com.zerostudio.ai.credential.google

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleOAuthTokenClientTest {
    @Test
    fun oauthClientConfigRedactsConfidentialClientSecret() {
        val secret = "confidential-client-secret"
        val config = GoogleOAuthClientConfig("client-id", clientSecret = secret)
        assertTrue(!config.toString().contains(secret))
    }

    @Test
    fun authorizationRequestUsesStateAndPkceS256() {
        val server = MockWebServer()
        server.start()
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("public-client-id", authorizationEndpoint = server.url("/authorize").toString()),
                OkHttpClient()
            )
            val request = client.createAuthorizationRequest(
                redirectUri = "com.example.app:/oauth2redirect",
                scopes = setOf("https://www.googleapis.com/auth/cloud-platform", "openid")
            )
            val url = request.authorizationUrl.toHttpUrl()
            assertEquals("S256", url.queryParameter("code_challenge_method"))
            assertNotNull(url.queryParameter("code_challenge"))
            assertEquals(request.state, url.queryParameter("state"))
            assertTrue(client.isValidState(request.state, request.state))
            assertTrue(!client.isValidState(request.state, "attacker-state"))
            assertTrue(!request.toString().contains(request.state))
            assertTrue(!request.toString().contains(request.codeVerifier))
            assertEquals("offline", url.queryParameter("access_type"))
            assertEquals("https://www.googleapis.com/auth/cloud-platform openid", url.queryParameter("scope"))
        } finally {
            server.close()
        }
    }

    @Test
    fun exchangesAuthorizationCodeWithPkceVerifier() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse(
                code = 200,
                body = """{"access_token":"access-from-code","expires_in":3600,"refresh_token":"refresh-from-code","scope":"openid"}"""
            )
        )
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("public-client-id", tokenEndpoint = server.url("/token").toString()),
                OkHttpClient()
            )
            val result = client.exchangeAuthorizationCode(
                authorizationCode = "one-time-code",
                redirectUri = "com.example.app:/oauth2redirect",
                codeVerifier = "pkce-verifier-value"
            )
            assertEquals("access-from-code", result.accessToken)
            assertEquals("refresh-from-code", result.refreshToken)
            assertEquals("openid", result.grantedScope)
            assertTrue(!result.toString().contains(result.accessToken))
            assertTrue(!result.toString().contains(result.refreshToken.orEmpty()))
            val request = server.takeRequest()
            val body = request.body?.utf8().orEmpty()
            assertEquals("POST", request.method)
            assertTrue(body.contains("grant_type=authorization_code"))
            assertTrue(body.contains("code_verifier=pkce-verifier-value"))
        } finally {
            server.close()
        }
    }

    @Test
    fun refreshParsesAccessTokenAndOptionalRefreshRotation() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse(
                code = 200,
                body = """{"access_token":"ya29.access","expires_in":3600,"token_type":"Bearer","refresh_token":"refresh-next"}"""
            )
        )
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("client-id", "not-a-real-secret", tokenEndpoint = server.url("/token").toString()),
                OkHttpClient()
            )
            val result = client.refresh("refresh-current")
            assertEquals("ya29.access", result.accessToken)
            assertEquals(3600L, result.expiresInSeconds)
            assertEquals("refresh-next", result.rotatedRefreshToken)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.body?.utf8().orEmpty().contains("grant_type=refresh_token"))
        } finally {
            server.close()
        }
    }

    @Test
    fun refreshAllowsNoRotatedRefreshToken() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse(
                code = 200,
                body = """{"access_token":"ya29.access","expires_in":1800}"""
            )
        )
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("client-id", tokenEndpoint = server.url("/token").toString()),
                OkHttpClient()
            )
            assertNull(client.refresh("refresh-current").rotatedRefreshToken)
        } finally {
            server.close()
        }
    }

    @Test
    fun revokesTokenWithoutLoggingOrParsingSuccessfulBody() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse(code = 200))
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig(
                    clientId = "client-id",
                    revocationEndpoint = server.url("/revoke").toString()
                ),
                OkHttpClient()
            )
            client.revokeToken("refresh-token-value")
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.body?.utf8().orEmpty().contains("token=refresh-token-value"))
        } finally {
            server.close()
        }
    }

    @Test
    fun oauthErrorsDoNotExposeResponseBody() = runBlocking {
        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse(
                code = 400,
                body = """{"error":"invalid_grant","error_description":"sensitive detail"}"""
            )
        )
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("client-id", tokenEndpoint = server.url("/token").toString()),
                OkHttpClient()
            )
            val failure = runCatching { client.refresh("refresh-current") }.exceptionOrNull()
            assertTrue(failure is GoogleOAuthException)
            assertEquals("invalid_grant", (failure as GoogleOAuthException).oauthError)
            assertTrue(failure.message?.contains("sensitive detail") == false)
        } finally {
            server.close()
        }
    }
}
