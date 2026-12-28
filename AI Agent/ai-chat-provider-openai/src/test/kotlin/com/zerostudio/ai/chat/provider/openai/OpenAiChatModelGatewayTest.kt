package com.zerostudio.ai.chat.provider.openai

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
import com.zerostudio.ai.provider.openai.OpenAiChatCompletionsProvider
import com.zerostudio.ai.provider.openai.OpenAiResponsesProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiChatModelGatewayTest {
    @Test
    fun chatCompletionsMapsTextReasoningToolCallsUsageAndCompletion() = runBlocking {
        val sse = listOf(
            """data: {"choices":[{"delta":{"content":"hello"}}]}""",
            """data: {"choices":[{"delta":{"reasoning_content":"think"}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"lookup","arguments":"{\"q\":"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"x\"}"}}]},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":5,"completion_tokens":3,"total_tokens":8}}""",
            """data: [DONE]"""
        ).joinToString("\n\n", postfix = "\n\n")
        val gateway = OpenAiChatModelGateway.chatCompletions(
            profile(ProviderProtocol.OPENAI_CHAT_COMPLETIONS),
            OpenAiChatCompletionsProvider(client(sse), { null })
        )
        val events = gateway.generate(request(ProviderProtocol.OPENAI_CHAT_COMPLETIONS)).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("hello") })
        assertTrue(events.any { it == ChatModelEvent.ReasoningDelta("think") })
        val call = events.filterIsInstance<ChatModelEvent.ToolCall>().single()
        assertEquals("lookup", call.name)
        assertEquals("x", call.arguments["q"]?.toString()?.trim('"'))
        assertTrue(events.any { it is ChatModelEvent.Usage && it.totalTokens == 8L })
        assertTrue(events.last() == ChatModelEvent.Completed("tool_calls"))
    }

    @Test
    fun responsesKeepsResponsesNativeFunctionCallAndUsageSemantics() = runBlocking {
        val sse = listOf(
            """event: response.output_text.delta
data: {"type":"response.output_text.delta","delta":"answer"}""",
            """event: response.output_item.done
data: {"type":"response.output_item.done","item":{"type":"function_call","id":"fc_1","call_id":"call_2","name":"lookup","arguments":"{\"q\":\"x\"}"}}""",
            """event: response.completed
data: {"type":"response.completed","response":{"id":"resp_1","status":"completed","output":[{"type":"function_call","id":"fc_1","call_id":"call_2","name":"lookup","arguments":"{\"q\":\"x\"}"}],"usage":{"input_tokens":7,"output_tokens":4,"total_tokens":11}}}"""
        ).joinToString("\n\n", postfix = "\n\n")
        val gateway = OpenAiChatModelGateway.responses(
            profile(ProviderProtocol.OPENAI_RESPONSES),
            OpenAiResponsesProvider(client(sse), { null })
        )
        val events = gateway.generate(request(ProviderProtocol.OPENAI_RESPONSES)).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("answer") })
        assertEquals(1, events.filterIsInstance<ChatModelEvent.ToolCall>().size)
        assertTrue(events.any { it is ChatModelEvent.Usage && it.inputTokens == 7L })
        assertTrue(events.last() == ChatModelEvent.Completed("tool_calls"))
    }

    @Test
    fun responsesPrematureEofDoesNotEmitSuccessfulCompletion() = runBlocking {
        val sse = """event: response.output_text.delta
data: {"type":"response.output_text.delta","delta":"partial"}

"""
        val gateway = OpenAiChatModelGateway.responses(
            profile(ProviderProtocol.OPENAI_RESPONSES),
            OpenAiResponsesProvider(client(sse), { null })
        )

        val events = gateway.generate(request(ProviderProtocol.OPENAI_RESPONSES)).toList()

        assertTrue(events.any { it == ChatModelEvent.TextDelta("partial") })
        assertTrue(events.none { it is ChatModelEvent.Completed })
    }

    private fun request(protocol: ProviderProtocol) = ChatModelRequest(
        conversationId = ConversationId("conversation"),
        providerId = "openai",
        modelId = "gpt-test",
        systemPrompt = "system",
        messages = listOf(
            ChatMessage(
                conversationId = ConversationId("conversation"),
                role = ChatMessageRole.USER,
                parts = listOf(ChatMessagePart.Text("hello")),
                createdAtEpochMillis = 1
            )
        ),
        context = emptyList(),
        options = ChatGenerationOptions(maxOutputTokens = 128)
    )

    private fun profile(protocol: ProviderProtocol) = ProviderProfile(
        id = ProviderId("openai"),
        name = "OpenAI test",
        protocol = protocol,
        endpoint = ProviderEndpoint("https://api.openai.com/v1"),
        authentication = ProviderAuthentication()
    )

    private fun client(sse: String): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(sse.toResponseBody("text/event-stream".toMediaType()))
                .build()
        })
        .build()
}
