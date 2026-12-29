package com.zerostudio.ai.provider.anthropic

import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicMessagesProviderTest {
    @Test
    fun createUsesAnthropicHeadersAndParsesTextToolUseAndUsage() = runBlocking {
        var captured: okhttp3.Request? = null
        var requestBody = ""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            requestBody = buffer.readUtf8()
            response(
                chain.request(),
                """
                {
                  "id":"msg_123",
                  "type":"message",
                  "role":"assistant",
                  "model":"claude-test",
                  "content":[
                    {"type":"text","text":"Hello"},
                    {"type":"tool_use","id":"tool_1","name":"lookup","input":{"q":"x"}}
                  ],
                  "stop_reason":"tool_use",
                  "stop_sequence":null,
                  "usage":{
                    "input_tokens":12,
                    "output_tokens":8,
                    "cache_creation_input_tokens":2,
                    "cache_read_input_tokens":3
                  }
                }
                """.trimIndent()
            )
        }.build()

        val result = AnthropicMessagesProvider(
            client,
            ProviderCredentialResolver { "anthropic-secret" }
        ).create(profile(), request())

        assertEquals("https://api.anthropic.com/v1/messages", captured!!.url.toString())
        assertEquals("anthropic-secret", captured!!.header("x-api-key"))
        assertEquals("2023-06-01", captured!!.header("anthropic-version"))
        assertEquals("claude-test", Json.parseToJsonElement(requestBody).jsonObject["model"]!!.jsonPrimitive.content)
        assertEquals("Hello", result.content.first().text)
        assertEquals("lookup", result.content.last().name)
        assertEquals("tool_use", result.stopReason)
        assertEquals(12L, result.usage!!.inputTokens)
        assertEquals(3L, result.usage.cacheReadInputTokens)
    }

    @Test
    fun streamDispatchesMessageAndContentBlockEvents() = runBlocking {
        val streamBody = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_stream","type":"message","role":"assistant","model":"claude-test","content":[],"usage":{"input_tokens":5,"output_tokens":0}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hello"}}

            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"tool_1","name":"lookup","input":{}}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"q\":\"x\"}"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":1}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"tool_use","stop_sequence":null},"usage":{"output_tokens":9}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), streamBody, "text/event-stream")
        }.build()
        val events = mutableListOf<AnthropicMessagesEvent>()

        AnthropicMessagesProvider(
            client,
            ProviderCredentialResolver { "anthropic-secret" }
        ).stream(profile(), request()) { events += it }

        assertTrue(events.any { it is AnthropicMessagesEvent.MessageStarted && it.id == "msg_stream" })
        assertTrue(events.any { it is AnthropicMessagesEvent.TextDelta && it.text == "Hello" })
        assertTrue(events.any { it is AnthropicMessagesEvent.InputJsonDelta && it.partialJson.contains("\"q\"") })
        assertTrue(events.any { it is AnthropicMessagesEvent.ContentBlockStopped && it.index == 1 })
        assertTrue(events.any { it is AnthropicMessagesEvent.MessageDelta && it.stopReason == "tool_use" })
        val stopped = events.filterIsInstance<AnthropicMessagesEvent.MessageStopped>().single()
        assertEquals("msg_stream", stopped.result?.id)
        assertEquals("Hello", stopped.result?.content?.firstOrNull()?.text)
        assertEquals("{\"q\":\"x\"}", stopped.result?.content?.lastOrNull()?.input?.toString())
    }

    @Test
    fun rejectsNonAnthropicProtocol() = runBlocking {
        val failure = runCatching {
            AnthropicMessagesProvider(
                OkHttpClient(),
                ProviderCredentialResolver { "anthropic-secret" }
            ).create(profile().copy(protocol = ProviderProtocol.OPENAI_RESPONSES), request())
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun reportsAnthropicErrorPayload() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body(
                    """{"type":"error","error":{"type":"authentication_error","message":"invalid key"}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val failure = runCatching {
            AnthropicMessagesProvider(
                client,
                ProviderCredentialResolver { "anthropic-secret" }
            ).create(profile(), request())
        }.exceptionOrNull() as? AnthropicMessagesProviderException

        assertEquals(401, failure?.statusCode)
        assertEquals("authentication_error", failure?.errorType)
        assertEquals("invalid key", failure?.message)
    }

    private fun request() = AnthropicMessagesRequest(
        model = "claude-test",
        messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "hello")
            })
        },
        maxTokens = 512,
        system = kotlinx.serialization.json.JsonPrimitive("Be concise"),
        tools = buildJsonArray {
            add(buildJsonObject {
                put("name", "lookup")
                put("description", "Lookup a value")
                put("input_schema", buildJsonObject {})
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("anthropic-test"),
        name = "Anthropic Test",
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
        endpoint = ProviderEndpoint("https://api.anthropic.com"),
        authentication = ProviderAuthentication(
            type = ProviderAuthType.ANTHROPIC_API_KEY,
            credentialRef = "anthropic-secret-ref"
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
