package com.zerostudio.ai.credential.google

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleOAuthTokenClientTest {
    @Test
    fun authorizationRequestUsesStateAndPkceS256() {
        val server = MockWebServer()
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
            assertEquals("offline", url.queryParameter("access_type"))
            assertEquals("https://www.googleapis.com/auth/cloud-platform openid", url.queryParameter("scope"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun refreshParsesAccessTokenAndOptionalRefreshRotation() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"access_token":"ya29.access","expires_in":3600,"token_type":"Bearer","refresh_token":"refresh-next"}""")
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
            assertTrue(request.body.readUtf8().contains("grant_type=refresh_token"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun refreshAllowsNoRotatedRefreshToken() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"access_token":"ya29.access","expires_in":1800}""")
        )
        try {
            val client = GoogleOAuthTokenClient(
                GoogleOAuthClientConfig("client-id", tokenEndpoint = server.url("/token").toString()),
                OkHttpClient()
            )
            assertNull(client.refresh("refresh-current").rotatedRefreshToken)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun oauthErrorsDoNotExposeResponseBody() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":"invalid_grant","error_description":"sensitive detail"}""")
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
            server.shutdown()
        }
    }
}
