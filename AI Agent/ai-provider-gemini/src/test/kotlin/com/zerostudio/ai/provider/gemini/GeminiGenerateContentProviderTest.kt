package com.zerostudio.ai.provider.gemini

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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiGenerateContentProviderTest {
    @Test
    fun generateUsesNativeEndpointAndParsesCandidatesFunctionsAndUsage() = runBlocking {
        var captured: Request? = null
        var requestBody = ""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            requestBody = buffer.readUtf8()
            response(
                chain.request(),
                """
                {
                  "candidates": [{
                    "index": 0,
                    "content": {
                      "role": "model",
                      "parts": [
                        {"text": "Hello"},
                        {"functionCall": {"name": "lookup", "args": {"q": "x"}}}
                      ]
                    },
                    "finishReason": "STOP"
                  }],
                  "usageMetadata": {
                    "promptTokenCount": 12,
                    "candidatesTokenCount": 8,
                    "totalTokenCount": 20,
                    "thoughtsTokenCount": 2
                  },
                  "modelVersion": "gemini-test-001",
                  "responseId": "response-1"
                }
                """.trimIndent()
            )
        }.build()

        val result = GeminiGenerateContentProvider(
            client,
            ProviderCredentialResolver { "gemini-secret" }
        ).generate(profile(), request())

        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent",
            captured!!.url.toString()
        )
        assertEquals("gemini-secret", captured!!.header("x-goog-api-key"))
        val payload = Json.parseToJsonElement(requestBody).jsonObject
        assertEquals("hello", payload["contents"]!!.jsonArray[0].jsonObject["parts"]!!
            .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("model", result.candidates.single().role)
        assertEquals("Hello", result.candidates.single().text)
        assertEquals("lookup", result.candidates.single().functionCalls.single().name)
        assertEquals("STOP", result.candidates.single().finishReason)
        assertEquals(12L, result.usage!!.promptTokenCount)
        assertEquals(2L, result.usage.thoughtsTokenCount)
        assertEquals("response-1", result.responseId)
    }

    @Test
    fun streamUsesSseAndEmitsTextFunctionCallUsageAndCompletedResult() = runBlocking {
        val streamBody = """
            data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"Hel"}]}}]}

            data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"lo"},{"functionCall":{"name":"lookup","args":{"q":"x"}}}]}}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4,"totalTokenCount":7}}

            data: {"candidates":[{"index":0,"finishReason":"STOP"}],"responseId":"stream-1"}

        """.trimIndent()
        var captured: Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            response(chain.request(), streamBody, "text/event-stream")
        }.build()
        val events = mutableListOf<GeminiStreamEvent>()

        GeminiGenerateContentProvider(
            client,
            ProviderCredentialResolver { "gemini-secret" }
        ).stream(profile(), request()) { events += it }

        assertEquals("streamGenerateContent", captured!!.url.encodedPath.substringAfterLast(':'))
        assertEquals("sse", captured!!.url.queryParameter("alt"))
        assertTrue(events.any { it is GeminiStreamEvent.TextDelta && it.text == "Hel" })
        assertTrue(events.any { it is GeminiStreamEvent.TextDelta && it.text == "lo" })
        assertTrue(events.any { it is GeminiStreamEvent.FunctionCall && it.call.name == "lookup" })
        assertTrue(events.any { it is GeminiStreamEvent.Usage && it.metadata.totalTokenCount == 7L })
        val completed = events.filterIsInstance<GeminiStreamEvent.Completed>().single()
        assertEquals("Hello", completed.result.candidates.single().text)
        assertEquals("STOP", completed.result.candidates.single().finishReason)
        assertEquals("stream-1", completed.result.responseId)
    }

    @Test
    fun streamRejectsPrematureEofWithoutCandidateFinishReason() = runBlocking {
        val streamBody = """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"partial"}]}}]}"""
        val events = mutableListOf<GeminiStreamEvent>()
        val failure = runCatching {
            GeminiGenerateContentProvider(
                OkHttpClient.Builder().addInterceptor { chain ->
                    response(chain.request(), streamBody, "text/event-stream")
                }.build(),
                ProviderCredentialResolver { "gemini-secret" }
            ).stream(profile(), request()) { events += it }
        }.exceptionOrNull()

        assertTrue(failure is GeminiProviderException)
        assertTrue(events.any { it is GeminiStreamEvent.TextDelta && it.text == "partial" })
        assertTrue(events.none { it is GeminiStreamEvent.Completed })
    }

    @Test
    fun reportsStructuredGoogleError() = runBlocking {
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

        val failure = runCatching {
            GeminiGenerateContentProvider(
                client,
                ProviderCredentialResolver { "gemini-secret" }
            ).generate(profile(), request())
        }.exceptionOrNull() as? GeminiProviderException

        assertEquals(429, failure?.statusCode)
        assertEquals("RESOURCE_EXHAUSTED", failure?.googleStatus)
        assertEquals(429, failure?.googleErrorCode)
        assertEquals("quota exceeded", failure?.message)
    }

    @Test
    fun rejectsVertexProtocolAndDoesNotTreatItAsGeminiDeveloperApi() = runBlocking {
        val failure = runCatching {
            GeminiGenerateContentProvider(
                OkHttpClient(),
                ProviderCredentialResolver { "gemini-secret" }
            ).generate(
                profile().copy(protocol = ProviderProtocol.VERTEX_AI_GEMINI),
                request()
            )
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun request() = GeminiGenerateContentRequest(
        model = "gemini-test",
        contents = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", "hello") })
                })
            })
        },
        systemInstruction = buildJsonObject {
            put("parts", buildJsonArray {
                add(buildJsonObject { put("text", "Be concise") })
            })
        },
        tools = buildJsonArray {
            add(buildJsonObject {
                put("functionDeclarations", buildJsonArray {
                    add(buildJsonObject {
                        put("name", "lookup")
                        put("description", "Lookup a value")
                        put("parameters", buildJsonObject {})
                    })
                })
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("gemini-test-provider"),
        name = "Gemini Test",
        protocol = ProviderProtocol.GEMINI,
        endpoint = ProviderEndpoint("https://generativelanguage.googleapis.com/v1beta"),
        authentication = ProviderAuthentication(
            type = ProviderAuthType.GOOGLE_API_KEY,
            credentialRef = "gemini-secret-ref"
        )
    )

    private fun response(
        request: Request,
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
