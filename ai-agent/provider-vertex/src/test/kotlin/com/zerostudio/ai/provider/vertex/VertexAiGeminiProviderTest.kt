package com.zerostudio.ai.provider.vertex

import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentRequest
import com.zerostudio.ai.provider.gemini.GeminiStreamEvent
import kotlinx.coroutines.runBlocking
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

class VertexAiGeminiProviderTest {
    @Test
    fun generateUsesRegionalVertexEndpointAndOAuthBearerToken() = runBlocking {
        var captured: Request? = null
        var body = ""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            body = buffer.readUtf8()
            response(
                chain.request(),
                """{"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"Vertex"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":2,"totalTokenCount":7}}"""
            )
        }.build()

        val result = VertexAiGeminiProvider(client, VertexAccessTokenProvider { "ya29.test-token" })
            .generate(profile(), request())

        assertEquals(
            "https://us-central1-aiplatform.googleapis.com/v1/projects/zero-studio/locations/us-central1/publishers/google/models/gemini-2.5-flash:generateContent",
            captured!!.url.toString()
        )
        assertEquals("Bearer ya29.test-token", captured!!.header("Authorization"))
        val payload = kotlinx.serialization.json.Json.parseToJsonElement(body).jsonObject
        assertEquals(
            "hello",
            payload["contents"]!!.jsonArray[0].jsonObject["parts"]!!
                .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        )
        assertEquals("Vertex", result.candidates.single().text)
        assertEquals(7L, result.usage!!.totalTokenCount)
    }

    @Test
    fun streamEmitsTextUsageAndCompletedCandidate() = runBlocking {
        val stream = """
            data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"A"}]}}]}

            data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"B"}]}}],"usageMetadata":{"promptTokenCount":2,"candidatesTokenCount":2,"totalTokenCount":4}}

            data: {"candidates":[{"index":0,"finishReason":"STOP"}]}

        """.trimIndent()
        var captured: Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            response(chain.request(), stream, "text/event-stream")
        }.build()
        val events = mutableListOf<GeminiStreamEvent>()

        VertexAiGeminiProvider(client, VertexAccessTokenProvider { "vertex-token" })
            .stream(profile(), request()) { events += it }

        assertEquals("streamGenerateContent", captured!!.url.encodedPath.substringAfterLast(':'))
        assertEquals("sse", captured!!.url.queryParameter("alt"))
        assertTrue(events.any { it is GeminiStreamEvent.TextDelta && it.text == "A" })
        assertTrue(events.any { it is GeminiStreamEvent.TextDelta && it.text == "B" })
        assertTrue(events.any { it is GeminiStreamEvent.Usage && it.metadata.totalTokenCount == 4L })
        assertEquals(
            "AB",
            events.filterIsInstance<GeminiStreamEvent.Completed>().single()
                .result.candidates.single().text
        )
    }

    @Test
    fun prematureStreamEofFailsWithoutCompletedEvent() = runBlocking {
        val stream = """data: {"candidates":[{"index":0,"content":{"role":"model","parts":[{"text":"partial"}]}}]}"""
        val events = mutableListOf<GeminiStreamEvent>()
        val failure = runCatching {
            VertexAiGeminiProvider(
                OkHttpClient.Builder().addInterceptor { chain ->
                    response(chain.request(), stream, "text/event-stream")
                }.build(),
                VertexAccessTokenProvider { "vertex-token" }
            ).stream(profile(), request()) { events += it }
        }.exceptionOrNull()

        assertTrue(failure is VertexAiProviderException)
        assertTrue(failure?.message.orEmpty().contains("without an explicit candidate finishReason"))
        assertTrue(events.none { it is GeminiStreamEvent.Completed })
    }

    @Test
    fun rejectsGeminiDeveloperProtocol() = runBlocking {
        val failure = runCatching {
            VertexAiGeminiProvider(OkHttpClient(), VertexAccessTokenProvider { "token" })
                .generate(profile().copy(protocol = ProviderProtocol.GEMINI), request())
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun requiresProjectAndLocationConfiguration() = runBlocking {
        val failure = runCatching {
            VertexAiGeminiProvider(OkHttpClient(), VertexAccessTokenProvider { "token" })
                .generate(
                    profile().copy(protocolOptions = buildJsonObject { put("projectId", "zero-studio") }),
                    request()
                )
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }


    @Test
    fun credentialResolverSuppliesConfiguredOAuthToken() = runBlocking {
        val provider = profile().copy(
            authentication = com.zerostudio.ai.provider.api.ProviderAuthentication(
                credentialRef = "vertex-access-token-ref"
            )
        )
        val resolver = CredentialResolverVertexAccessTokenProvider { reference ->
            assertEquals("vertex-access-token-ref", reference)
            "ya29.access-token"
        }
        assertEquals("ya29.access-token", resolver.accessToken(provider))
    }

    private fun request() = GeminiGenerateContentRequest(
        model = "gemini-2.5-flash",
        contents = buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", "hello") })
                })
            })
        }
    )

    private fun profile() = ProviderProfile(
        id = ProviderId("vertex-test"),
        name = "Vertex Test",
        protocol = ProviderProtocol.VERTEX_AI_GEMINI,
        endpoint = ProviderEndpoint("https://us-central1-aiplatform.googleapis.com"),
        protocolOptions = buildJsonObject {
            put("projectId", "zero-studio")
            put("location", "us-central1")
        }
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
