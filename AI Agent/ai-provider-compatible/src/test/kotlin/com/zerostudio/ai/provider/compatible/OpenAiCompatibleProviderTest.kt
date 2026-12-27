package com.zerostudio.ai.provider.compatible

import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.openai.OpenAiChatRequest
import com.zerostudio.ai.provider.openai.OpenAiStreamEvent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleProviderTest {
    @Test
    fun completeUsesConfiguredVendorEndpointAndCredentialReference() = runBlocking {
        var captured: okhttp3.Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            response(
                chain.request(),
                """{"id":"compat-1","model":"vendor-model","choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":2,"total_tokens":5}}"""
            )
        }.build()

        val result = OpenAiCompatibleProvider(
            client,
            ProviderCredentialResolver { reference ->
                assertEquals("vendor-key-ref", reference)
                "vendor-secret"
            }
        ).complete(profile(), request())

        assertEquals("https://gateway.example.test/v1/chat/completions", captured!!.url.toString())
        assertEquals("Bearer vendor-secret", captured!!.header("Authorization"))
        assertEquals("ok", result.content)
        assertEquals(5L, result.usage!!.totalTokens)
    }

    @Test
    fun streamForwardsNormalizedEvents() = runBlocking {
        val body = """
            data: {"choices":[{"index":0,"delta":{"content":"compatible"},"finish_reason":null}]}

            data: [DONE]

        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), body, "text/event-stream")
        }.build()
        val events = mutableListOf<OpenAiStreamEvent>()

        OpenAiCompatibleProvider(client, ProviderCredentialResolver { "secret" })
            .stream(profile(), request()) { events += it }

        assertTrue(events.any { it is OpenAiStreamEvent.TextDelta && it.text == "compatible" })
        assertTrue(events.any { it is OpenAiStreamEvent.Completed })
    }

    @Test
    fun rejectsNativeOpenAiProtocol() = runBlocking {
        val failure = runCatching {
            OpenAiCompatibleProvider(OkHttpClient(), ProviderCredentialResolver { "secret" })
                .complete(
                    profile().copy(protocol = ProviderProtocol.OPENAI_CHAT_COMPLETIONS),
                    request()
                )
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun rejectsDisabledProviderBeforeNetworkAccess() = runBlocking {
        val failure = runCatching {
            OpenAiCompatibleProvider(OkHttpClient(), ProviderCredentialResolver { "secret" })
                .complete(profile().copy(enabled = false), request())
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun request() = OpenAiChatRequest(
        model = "vendor-model",
        messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "hello")
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("compatible-test"),
        name = "Compatible Test",
        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
        endpoint = ProviderEndpoint(
            baseUrl = "https://gateway.example.test/v1",
            requestTimeoutMillis = 10_000
        ),
        authentication = ProviderAuthentication(
            type = ProviderAuthType.BEARER,
            credentialRef = "vendor-key-ref"
        )
    )

    private fun response(
        request: okhttp3.Request,
        body: String,
        contentType: String = "application/json"
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()
}
