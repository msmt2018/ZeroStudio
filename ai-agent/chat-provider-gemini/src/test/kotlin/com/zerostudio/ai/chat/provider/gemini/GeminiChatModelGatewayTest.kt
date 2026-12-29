package com.zerostudio.ai.chat.provider.gemini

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
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiChatModelGatewayTest {
    @Test
    fun mapsTextThoughtFunctionCallUsageAndFinishReason() = runBlocking {
        val sse = listOf(
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"analysis","thought":true}]}}]}""",
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"answer"}]}}]}""",
            """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"functionCall":{"name":"lookup","args":{"q":"zero"}}}]}}]}""",
            """data: {"candidates":[{"index":0,"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":4,"totalTokenCount":9,"thoughtsTokenCount":2}}"""
        ).joinToString("\n\n", postfix = "\n\n")
        var requestBody = ""
        val gateway = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client(sse) { requestBody = it }, { "secret" })
        )

        val events = gateway.generate(request()).toList()
        val payload = Json.parseToJsonElement(requestBody).jsonObject

        assertTrue(events.any { it == ChatModelEvent.ReasoningDelta("analysis") })
        assertTrue(events.any { it == ChatModelEvent.TextDelta("answer") })
        val call = events.filterIsInstance<ChatModelEvent.ToolCall>().single()
        assertEquals("lookup", call.name)
        assertEquals("zero", call.arguments["q"]?.jsonPrimitive?.content)
        val usage = events.filterIsInstance<ChatModelEvent.Usage>().single()
        assertEquals(9L, usage.totalTokens)
        assertEquals(2L, usage.reasoningTokens)
        assertEquals(ChatModelEvent.Completed("stop"), events.last())
        assertEquals("system prompt", payload["systemInstruction"]!!.jsonObject["parts"]!!
            .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(128, payload["generationConfig"]!!.jsonObject["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun serializesGeminiRolesAndToolHistoryWithoutOpenAiMessageSchema() = runBlocking {
        val sse = """data: {"candidates":[{"index":0,"finishReason":"STOP"}]}"""
        var requestBody = ""
        val gateway = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client(sse) { requestBody = it }, { "secret" })
        )
        val history = request().copy(
            messages = listOf(
                message(ChatMessageRole.USER, ChatMessagePart.Text("question")),
                message(
                    ChatMessageRole.ASSISTANT,
                    ChatMessagePart.ToolCall("call-1", "lookup", buildJsonObject { })
                ),
                message(
                    ChatMessageRole.TOOL,
                    ChatMessagePart.ToolResult("call-1", "lookup", "found")
                )
            )
        )

        gateway.generate(history).toList()
        val contents = Json.parseToJsonElement(requestBody).jsonObject["contents"]!!.jsonArray
        assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertTrue(contents[1].jsonObject["parts"]!!.jsonArray[0].jsonObject.containsKey("functionCall"))
        assertTrue(contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject.containsKey("functionResponse"))
    }

    @Test
    fun prematureEofIsFailureAndNeverSuccessfulCompletion() = runBlocking {
        val sse = """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"partial"}]}}]}"""
        val events = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client(sse) {}, { "secret" })
        ).generate(request()).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("partial") })
        assertTrue(events.none { it is ChatModelEvent.Completed })
        assertTrue(events.any {
            it is ChatModelEvent.Failed && it.code == "GEMINI_INCOMPLETE_STREAM"
        })
    }

    @Test
    fun mapsExplicitPromptSafetyBlockToCompletedContentFilter() = runBlocking {
        val sse = """data: {"promptFeedback":{"blockReason":"SAFETY"}}"""
        val events = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client(sse) {}, { "secret" })
        ).generate(request()).toList()

        assertEquals(ChatModelEvent.Completed("content_filter"), events.last())
        assertTrue(events.none { it is ChatModelEvent.Failed })
    }

    @Test
    fun mapsRetryableGoogleHttpErrors() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .body(
                    """{"error":{"code":429,"message":"quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val events = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client, { "secret" })
        ).generate(request()).toList()

        assertTrue(events.any {
            it is ChatModelEvent.Failed &&
                it.httpStatus == 429 &&
                it.retryable &&
                it.code == "RESOURCE_EXHAUSTED"
        })
    }

    @Test
    fun rejectsUnresolvedAttachmentsBeforeNetworkRequest() = runBlocking {
        var requestSent = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requestSent = true
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """data: {"candidates":[{"index":0,"finishReason":"STOP"}]}"""
                        .toResponseBody("text/event-stream".toMediaType())
                )
                .build()
        }.build()
        val events = GeminiChatModelGateway(
            profile(),
            GeminiGenerateContentProvider(client, { "secret" })
        ).generate(request().copy(messages = listOf(
            message(ChatMessageRole.USER, ChatMessagePart.ImageReference("image-1"))
        ))).toList()

        assertFalse(requestSent)
        assertTrue(events.any { it is ChatModelEvent.Failed && it.code == "GEMINI_ADAPTER_ERROR" })
    }

    private fun request() = ChatModelRequest(
        conversationId = ConversationId("conversation"),
        providerId = "gemini-provider",
        modelId = "gemini-test",
        systemPrompt = "system prompt",
        messages = listOf(message(ChatMessageRole.USER, ChatMessagePart.Text("hello"))),
        context = emptyList(),
        options = ChatGenerationOptions(maxOutputTokens = 128)
    )

    private fun message(role: ChatMessageRole, part: ChatMessagePart) = ChatMessage(
        conversationId = ConversationId("conversation"),
        role = role,
        parts = listOf(part),
        createdAtEpochMillis = 1
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("gemini-provider"),
        name = "Gemini test",
        protocol = ProviderProtocol.GEMINI,
        endpoint = ProviderEndpoint("https://generativelanguage.googleapis.com/v1beta"),
        authentication = ProviderAuthentication()
    )

    private fun client(sse: String, capture: (String) -> Unit): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body?.writeTo(buffer)
            capture(buffer.readUtf8())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
}
