package com.zerostudio.ai.provider.openai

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
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiResponsesProviderTest {
    @Test
    fun createBuildsNativeResponsesRequestAndParsesOutputAndFunctionCall() = runBlocking {
        var captured: okhttp3.Request? = null
        var bodyJson = ""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            bodyJson = buffer.readUtf8()
            response(
                chain.request(),
                """
                {
                  "id":"resp_123",
                  "object":"response",
                  "model":"gpt-test",
                  "status":"completed",
                  "output":[
                    {"type":"message","role":"assistant","content":[{"type":"output_text","text":"Hello from Responses"}]},
                    {"type":"function_call","id":"fc_1","call_id":"call_1","name":"lookup","arguments":"{\"q\":\"x\"}"}
                  ],
                  "usage":{
                    "input_tokens":11,
                    "output_tokens":7,
                    "total_tokens":18,
                    "input_tokens_details":{"cached_tokens":3},
                    "output_tokens_details":{"reasoning_tokens":2}
                  }
                }
                """.trimIndent()
            )
        }.build()

        val result = OpenAiResponsesProvider(
            client,
            ProviderCredentialResolver { "responses-secret" }
        ).create(profile(), request())

        assertEquals("https://api.example.test/v1/responses", captured!!.url.toString())
        assertEquals("Bearer responses-secret", captured!!.header("Authorization"))
        val payload = Json.parseToJsonElement(bodyJson).jsonObject
        assertEquals("gpt-test", payload["model"]!!.jsonPrimitive.content)
        assertEquals(false, payload["store"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("Hello from Responses", result.outputText)
        assertEquals("lookup", result.functionCalls.single().name)
        assertEquals(18L, result.usage!!.totalTokens)
        assertEquals(3L, result.usage.cachedInputTokens)
        assertEquals(2L, result.usage.reasoningTokens)
    }

    @Test
    fun streamDispatchesResponsesSpecificEventsAndCompletion() = runBlocking {
        val streamBody = """
            event: response.created
            data: {"type":"response.created","response":{"id":"resp_stream","status":"in_progress"}}

            event: response.output_item.added
            data: {"type":"response.output_item.added","output_index":0,"item":{"id":"fc_stream","type":"function_call","call_id":"call_stream","name":"search","arguments":""}}

            event: response.output_text.delta
            data: {"type":"response.output_text.delta","item_id":"msg_1","output_index":1,"delta":"Hello"}

            event: response.reasoning_summary_text.delta
            data: {"type":"response.reasoning_summary_text.delta","item_id":"reason_1","summary_index":0,"delta":"Planning"}

            event: response.function_call_arguments.delta
            data: {"type":"response.function_call_arguments.delta","item_id":"fc_stream","output_index":0,"delta":"{}"}

            event: response.output_item.done
            data: {"type":"response.output_item.done","output_index":0,"item":{"id":"fc_stream","type":"function_call","call_id":"call_stream","name":"search","arguments":"{}"}}

            event: response.completed
            data: {"type":"response.completed","response":{"id":"resp_stream","model":"gpt-test","status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"Hello"}]}],"usage":{"input_tokens":1,"output_tokens":1,"total_tokens":2}}}

        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), streamBody, "text/event-stream")
        }.build()
        val events = mutableListOf<OpenAiResponsesEvent>()

        OpenAiResponsesProvider(
            client,
            ProviderCredentialResolver { "responses-secret" }
        ).stream(profile(), request()) { events += it }

        assertTrue(events.any { it is OpenAiResponsesEvent.Lifecycle && it.event == "response.created" })
        assertTrue(events.any { it is OpenAiResponsesEvent.FunctionCallStarted && it.name == "search" })
        assertTrue(events.any { it is OpenAiResponsesEvent.TextDelta && it.text == "Hello" })
        assertTrue(events.any { it is OpenAiResponsesEvent.ReasoningDelta && it.text == "Planning" })
        assertTrue(events.any { it is OpenAiResponsesEvent.FunctionArgumentsDelta && it.delta == "{}" })
        assertTrue(events.any { it is OpenAiResponsesEvent.FunctionCallCompleted && it.call.callId == "call_stream" })
        assertTrue(events.any { it is OpenAiResponsesEvent.Completed && it.result?.id == "resp_stream" })
    }

    @Test
    fun rejectsOtherProviderProtocols() = runBlocking {
        val incompatible = profile().copy(protocol = ProviderProtocol.OPENAI_CHAT_COMPLETIONS)
        val failure = runCatching {
            OpenAiResponsesProvider(
                OkHttpClient(),
                ProviderCredentialResolver { "responses-secret" }
            ).create(incompatible, request())
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun request() = OpenAiResponsesRequest(
        model = "gpt-test",
        input = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "hello")
            })
        },
        instructions = "Be concise",
        maxOutputTokens = 256,
        tools = buildJsonArray {
            add(buildJsonObject {
                put("type", "function")
                put("name", "lookup")
                put("parameters", buildJsonObject {})
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("openai-responses-test"),
        name = "OpenAI Responses Test",
        protocol = ProviderProtocol.OPENAI_RESPONSES,
        endpoint = ProviderEndpoint("https://api.example.test/v1"),
        authentication = ProviderAuthentication(
            type = ProviderAuthType.BEARER,
            credentialRef = "openai-responses-secret"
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
