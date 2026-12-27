package com.zerostudio.ai.chat.provider.anthropic

import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.model.ConversationId
import com.zerostudio.ai.chat.runtime.ChatGenerationOptions
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelRequest
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesProvider
import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicChatModelGatewayTest {

    @Test
    fun mapsTextThinkingToolUseUsageAndCompletion() = runBlocking {
        val sse = listOf(
            """event: message_start
data: {"type":"message_start","message":{"id":"msg_1","model":"claude-test","role":"assistant","usage":{"input_tokens":7,"output_tokens":0}}}""",
            """event: content_block_start
data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """event: content_block_delta
data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"hello"}}""",
            """event: content_block_start
data: {"type":"content_block_start","index":1,"content_block":{"type":"thinking","thinking":""}}""",
            """event: content_block_delta
data: {"type":"content_block_delta","index":1,"delta":{"type":"thinking_delta","thinking":"reason"}}""",
            """event: content_block_start
data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"toolu_1","name":"lookup","input":{}}}""",
            """event: content_block_delta
data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"query\":\"zero\"}"}}""",
            """event: message_delta
data: {"type":"message_delta","delta":{"stop_reason":"tool_use","stop_sequence":null},"usage":{"output_tokens":3}}""",
            """event: message_stop
data: {"type":"message_stop"}"""
        ).joinToString("\n\n", postfix = "\n\n")
        val gateway = gateway(sse)
        val events = gateway.generate(request()).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("hello") })
        assertTrue(events.any { it == ChatModelEvent.ReasoningDelta("reason") })
        val call = events.filterIsInstance<ChatModelEvent.ToolCall>().single()
        assertEquals("toolu_1", call.callId)
        assertEquals("lookup", call.name)
        assertEquals("\"zero\"", call.arguments["query"]?.toString())
        assertTrue(events.any { it is ChatModelEvent.Usage && it.inputTokens == 7L && it.outputTokens == 3L })
        assertEquals(ChatModelEvent.Completed("tool_calls"), events.last())
    }

    @Test
    fun systemPromptAndContextAreSentInTopLevelSystemField() = runBlocking {
        var payload = ""
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val buffer = Buffer()
                chain.request().body?.writeTo(buffer)
                payload = buffer.readUtf8()
                response(chain, "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n")
            })
            .build()
        val events = AnthropicChatModelGateway(
            profile(),
            AnthropicMessagesProvider(client) { null }
        ).generate(request()).toList()

        val body = Json.parseToJsonElement(payload).jsonObject
        assertEquals("trusted system\n\n<context>safe</context>", body["system"]?.jsonPrimitive?.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals("user", messages.single().jsonObject["role"]?.jsonPrimitive?.content)
        assertFalse(messages.any { it.jsonObject["role"]?.jsonPrimitive?.content == "system" })
        assertTrue(events.last() is ChatModelEvent.Completed)
    }

    @Test
    fun prematureEofEmitsFailureInsteadOfCompletion() = runBlocking {
        val events = gateway(
            """event: content_block_delta
data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"partial"}}"""
        ).generate(request()).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("partial") })
        assertTrue(events.any { it is ChatModelEvent.Failed && it.code == "ANTHROPIC_INCOMPLETE_STREAM" })
        assertFalse(events.any { it is ChatModelEvent.Completed })
    }

    @Test
    fun mapsHttpRateLimitToRetryableFailure() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .body("""{"type":"error","error":{"type":"rate_limit_error","message":"slow down"}}"""
                        .toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val events = AnthropicChatModelGateway(
            profile(),
            AnthropicMessagesProvider(client) { null }
        ).generate(request()).toList()

        val failure = events.filterIsInstance<ChatModelEvent.Failed>().single()
        assertEquals(429, failure.httpStatus)
        assertTrue(failure.retryable)
    }

    private fun request() = ChatModelRequest(
        conversationId = ConversationId("conversation"),
        providerId = "anthropic",
        modelId = "claude-test",
        systemPrompt = "trusted system",
        messages = listOf(
            ChatMessage(
                conversationId = ConversationId("conversation"),
                role = ChatMessageRole.USER,
                parts = listOf(ChatMessagePart.Text("question")),
                createdAtEpochMillis = 1
            )
        ),
        context = listOf(
            com.zerostudio.ai.chat.runtime.ChatModelContext(
                id = "context-1",
                content = "<context>safe</context>",
                sourceKind = "workspace",
                trust = "untrusted",
                sourceId = "file-1",
                revision = null,
                contentSha256 = "a".repeat(64)
            )
        ),
        options = ChatGenerationOptions(maxOutputTokens = 256)
    )

    private fun gateway(sse: String): AnthropicChatModelGateway =
        AnthropicChatModelGateway(
            profile(),
            AnthropicMessagesProvider(client(sse)) { null }
        )

    private fun profile() = ProviderProfile(
        id = ProviderId("anthropic"),
        name = "Anthropic test",
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
        endpoint = ProviderEndpoint("https://api.anthropic.com"),
        authentication = ProviderAuthentication()
    )

    private fun client(sse: String): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain -> response(chain, sse) })
        .build()

    private fun response(chain: okhttp3.Interceptor.Chain, sse: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(sse.toResponseBody("text/event-stream".toMediaType()))
            .build()
}
