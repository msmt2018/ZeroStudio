package com.zerostudio.ai.provider.openai

import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiChatCompletionsProviderTest {
    @Test
    fun completeBuildsRequestAndParsesToolCalls() = runBlocking {
        var captured: okhttp3.Request? = null
        var requestJson = ""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            requestJson = buffer.readUtf8()
            response(
                chain.request(),
                """{"id":"chatcmpl-test","model":"test-model","choices":[{"index":0,"message":{"role":"assistant","content":"done","tool_calls":[{"id":"call-1","type":"function","function":{"name":"lookup","arguments":"{}"}}]},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}"""
            )
        }.build()

        val result = OpenAiChatCompletionsProvider(
            client,
            ProviderCredentialResolver { "secret-value" }
        ).complete(profile(), request())

        assertEquals("https://api.example.test/v1/chat/completions", captured!!.url.toString())
        assertEquals("Bearer secret-value", captured!!.header("Authorization"))
        assertEquals("test-model", kotlinx.serialization.json.Json.parseToJsonElement(requestJson)
            .jsonObject["model"]!!.jsonPrimitive.content)
        assertEquals("done", result.content)
        assertEquals("lookup", result.toolCalls.single().name)
        assertEquals(15L, result.usage!!.totalTokens)
    }

    @Test
    fun streamParsesTextReasoningToolAndCompletionEvents() = runBlocking {
        val body = """
            data: {"id":"chunk-1","choices":[{"index":0,"delta":{"content":"Hello","reasoning_content":"think"},"finish_reason":null}]}

            data: {"id":"chunk-2","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"search","arguments":"{}"}}]},"finish_reason":null}]}

            data: {"id":"chunk-3","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":2,"completion_tokens":3,"total_tokens":5}}

            data: [DONE]

        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), body, "text/event-stream")
        }.build()
        val events = mutableListOf<OpenAiStreamEvent>()

        OpenAiChatCompletionsProvider(
            client,
            ProviderCredentialResolver { "secret-value" }
        ).stream(profile(), request()) { events += it }

        assertTrue(events.any { it is OpenAiStreamEvent.TextDelta && it.text == "Hello" })
        assertTrue(events.any { it is OpenAiStreamEvent.ReasoningDelta && it.text == "think" })
        assertTrue(events.any { it is OpenAiStreamEvent.ToolCallDelta && it.name == "search" })
        assertTrue(events.any { it is OpenAiStreamEvent.Finished && it.reason == "stop" })
        assertTrue(events.any { it is OpenAiStreamEvent.Completed })
    }

    private fun request() = OpenAiChatRequest(
        model = "test-model",
        messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "hello")
            })
        },
        tools = buildJsonArray {
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject { put("name", "lookup") })
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("openai-test"),
        name = "OpenAI Test",
        protocol = ProviderProtocol.OPENAI_CHAT_COMPLETIONS,
        endpoint = ProviderEndpoint("https://api.example.test/v1"),
        authentication = ProviderAuthentication(
            type = ProviderAuthType.BEARER,
            credentialRef = "openai-secret"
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
