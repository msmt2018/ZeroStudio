package com.zerostudio.ai.chat.provider.vertex

import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.model.ConversationId
import com.zerostudio.ai.chat.runtime.ChatGenerationOptions
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelRequest
import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.vertex.VertexAccessTokenProvider
import com.zerostudio.ai.provider.vertex.VertexAiGeminiProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VertexGeminiChatModelGatewayTest {
    @Test
    fun mapsTextThoughtToolCallUsageAndFinishReason() = runBlocking {
        val stream = listOf(
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"reasoning","thought":true}]}}]}""",
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"answer"}]}}]}""",
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"functionCall":{"name":"lookup","args":{"q":"vertex"}}}]}}]}""",
            """data: {"candidates":[{"index":0,"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":6,"candidatesTokenCount":4,"totalTokenCount":10,"thoughtsTokenCount":2}}"""
        ).joinToString("\n\n", postfix = "\n\n")
        var requestBody = ""
        val events = gateway(stream) { requestBody = it }.generate(request()).toList()
        val payload = Json.parseToJsonElement(requestBody).jsonObject
        assertTrue(events.any { it == ChatModelEvent.ReasoningDelta("reasoning") })
        assertTrue(events.any { it == ChatModelEvent.TextDelta("answer") })
        assertEquals("lookup", events.filterIsInstance<ChatModelEvent.ToolCall>().single().name)
        assertEquals("vertex", events.filterIsInstance<ChatModelEvent.ToolCall>().single()
            .arguments["q"]!!.jsonPrimitive.content)
        assertEquals(10L, events.filterIsInstance<ChatModelEvent.Usage>().single().totalTokens)
        assertEquals(ChatModelEvent.Completed("stop"), events.last())
        assertEquals("system prompt", payload["systemInstruction"]!!.jsonObject["parts"]!!
            .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(96, payload["generationConfig"]!!.jsonObject["maxOutputTokens"]!!
            .jsonPrimitive.content.toInt())
    }

    @Test
    fun serializesVertexHistoryUsingNativeGeminiContentParts() = runBlocking {
        val stream = """data: {"candidates":[{"index":0,"finishReason":"STOP"}]}"""
        var body = ""
        val history = request().copy(messages = listOf(
            message(ChatMessageRole.USER, ChatMessagePart.Text("question")),
            message(ChatMessageRole.ASSISTANT,
                ChatMessagePart.ToolCall("call-1", "lookup", buildJsonObject { })),
            message(ChatMessageRole.TOOL, ChatMessagePart.ToolResult("call-1", "lookup", "result"))
        ))
        gateway(stream) { body = it }.generate(history).toList()
        val contents = Json.parseToJsonElement(body).jsonObject["contents"]!!.jsonArray
        assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertTrue(contents[1].jsonObject["parts"]!!.jsonArray[0].jsonObject.containsKey("functionCall"))
        assertTrue(contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject.containsKey("functionResponse"))
    }

    @Test
    fun prematureEofProducesFailureAndNoCompletedEvent() = runBlocking {
        val stream = """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"partial"}]}}]}"""
        val events = gateway(stream).generate(request()).toList()
        assertTrue(events.any { it == ChatModelEvent.TextDelta("partial") })
        assertFalse(events.any { it is ChatModelEvent.Completed })
        assertTrue(events.any { it is ChatModelEvent.Failed && it.code == "VERTEX_INCOMPLETE_STREAM" })
    }

    @Test
    fun mapsExplicitPromptBlockToContentFilter() = runBlocking {
        val events = gateway("""data: {"promptFeedback":{"blockReason":"SAFETY"}}""")
            .generate(request()).toList()
        assertEquals(ChatModelEvent.Completed("content_filter"), events.last())
    }

    @Test
    fun mapsHttp429AsRetryableProviderFailure() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Too Many Requests")
                .body("""{"error":{"code":429,"message":"quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""
                    .toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val events = VertexGeminiChatModelGateway(profile(), VertexAiGeminiProvider(
            client, VertexAccessTokenProvider { "oauth-token" }
        )).generate(request()).toList()
        assertTrue(events.any { it is ChatModelEvent.Failed &&
            it.httpStatus == 429 && it.retryable && it.code == "RESOURCE_EXHAUSTED" })
    }

    @Test
    fun mapsExpiredOrRejectedOAuthTokenWithoutRetryingBlindly() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(401).message("Unauthorized")
                .body("""{"error":{"code":401,"message":"Invalid authentication credentials","status":"UNAUTHENTICATED"}}"""
                    .toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val events = VertexGeminiChatModelGateway(profile(), VertexAiGeminiProvider(
            client, VertexAccessTokenProvider { "expired-token" }
        )).generate(request()).toList()
        assertTrue(events.any { it is ChatModelEvent.Failed &&
            it.httpStatus == 401 && !it.retryable && it.code == "UNAUTHENTICATED" })
    }

    @Test
    fun rejectsUnresolvedAttachmentsBeforeSendingRequest() = runBlocking {
        var sent = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            sent = true
            response(chain.request(), """data: {"candidates":[{"index":0,"finishReason":"STOP"}]}""",
                "text/event-stream")
        }.build()
        val events = VertexGeminiChatModelGateway(profile(), VertexAiGeminiProvider(
            client, VertexAccessTokenProvider { "oauth-token" }
        )).generate(request().copy(messages = listOf(
            message(ChatMessageRole.USER, ChatMessagePart.ImageReference("attachment"))
        ))).toList()
        assertFalse(sent)
        assertTrue(events.any { it is ChatModelEvent.Failed && it.code == "VERTEX_ADAPTER_ERROR" })
    }

    private fun gateway(sse: String, capture: (String) -> Unit = {}) =
        VertexGeminiChatModelGateway(profile(), VertexAiGeminiProvider(client(sse, capture),
            VertexAccessTokenProvider { "oauth-token" }))

    private fun request() = ChatModelRequest(
        conversationId = ConversationId("conversation"),
        providerId = "vertex-provider",
        modelId = "gemini-2.5-flash",
        systemPrompt = "system prompt",
        messages = listOf(message(ChatMessageRole.USER, ChatMessagePart.Text("hello"))),
        context = emptyList(),
        options = ChatGenerationOptions(maxOutputTokens = 96)
    )

    private fun message(role: ChatMessageRole, part: ChatMessagePart) = ChatMessage(
        conversationId = ConversationId("conversation"), role = role,
        parts = listOf(part), createdAtEpochMillis = 1
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("vertex-provider"), name = "Vertex test",
        protocol = ProviderProtocol.VERTEX_AI_GEMINI,
        endpoint = ProviderEndpoint("https://us-central1-aiplatform.googleapis.com"),
        authentication = ProviderAuthentication(),
        protocolOptions = buildJsonObject {
            put("projectId", "zero-studio")
            put("location", "us-central1")
        }
    )

    private fun client(sse: String, capture: (String) -> Unit = {}) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = Buffer()
            chain.request().body?.writeTo(buffer)
            capture(buffer.readUtf8())
            response(chain.request(), sse, "text/event-stream")
        }.build()

    private fun response(request: okhttp3.Request, body: String, contentType: String) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK")
            .body(body.toResponseBody(contentType.toMediaType())).build()
}
