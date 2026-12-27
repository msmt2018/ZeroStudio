package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderEndpoint
import com.zerostudio.ai.provider.api.ProviderId
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpModelDiscoveryTest {
    @Test
    fun openAiCompatibleAdapterReadsDataIdsAndBearerAuth() {
        var captured: okhttp3.Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            jsonResponse(
                chain.request(),
                """{"object":"list","has_more":false,"data":[{"id":"provider/model-x","owned_by":"vendor"}]}"""
            )
        }.build()
        val profile = profile(
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            auth = ProviderAuthentication(ProviderAuthType.BEARER, "secret-ref")
        )

        val page = kotlinx.coroutines.runBlocking {
            OpenAiModelsAdapter(client).discover(profile, ProviderCredentialResolver { "secret-value" })
        }

        assertEquals("provider/model-x", page.models.single().modelId)
        assertEquals("vendor", page.models.single().ownedBy)
        assertEquals("Bearer secret-value", captured!!.header("Authorization"))
        assertEquals("/v1/models", captured!!.url.encodedPath)
    }

    @Test
    fun anthropicAdapterUsesApiKeyHeaderVersionAndAfterIdPagination() {
        var captured: okhttp3.Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            jsonResponse(
                chain.request(),
                """{"data":[{"id":"claude-model","display_name":"Claude Model"}],"has_more":false}"""
            )
        }.build()
        val profile = profile(
            protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
            auth = ProviderAuthentication(ProviderAuthType.ANTHROPIC_API_KEY, "anthropic-key")
        )

        val page = kotlinx.coroutines.runBlocking {
            AnthropicModelsAdapter(client).discover(profile, ProviderCredentialResolver { "secret-value" }, "cursor-1")
        }

        assertEquals("Claude Model", page.models.single().displayName)
        assertEquals("secret-value", captured!!.header("x-api-key"))
        assertEquals("2023-06-01", captured!!.header("anthropic-version"))
        assertEquals("cursor-1", captured!!.url.queryParameter("after_id"))
        assertEquals("1000", captured!!.url.queryParameter("limit"))
    }

    @Test
    fun geminiAdapterFiltersUnsupportedModelsAndClassifiesEmbeddings() {
        var captured: okhttp3.Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            captured = chain.request()
            jsonResponse(
                chain.request(),
                """{
                    "models":[
                      {"name":"models/gemini-chat","displayName":"Gemini Chat","supportedGenerationMethods":["generateContent","streamGenerateContent"],"inputTokenLimit":1000,"outputTokenLimit":500},
                      {"name":"models/text-embedding","supportedGenerationMethods":["embedContent"]},
                      {"name":"models/not-supported","supportedGenerationMethods":["countTokens"]}
                    ],
                    "nextPageToken":"next-page"
                }"""
            )
        }.build()
        val profile = profile(
            protocol = ProviderProtocol.GEMINI,
            auth = ProviderAuthentication(ProviderAuthType.GOOGLE_API_KEY, "google-key"),
            baseUrl = "https://generativelanguage.googleapis.com/v1beta"
        )

        val page = kotlinx.coroutines.runBlocking {
            GeminiModelsAdapter(client).discover(profile, ProviderCredentialResolver { "google-secret" })
        }

        assertEquals(listOf("gemini-chat", "text-embedding"), page.models.map { it.modelId })
        assertEquals("CHAT", page.models.first().kind.name)
        assertEquals("EMBEDDING", page.models.last().kind.name)
        assertEquals("next-page", page.nextCursor)
        assertTrue(page.hasMore)
        assertEquals("google-secret", captured!!.header("x-goog-api-key"))
        assertEquals("100", captured!!.url.queryParameter("pageSize"))
    }

    private fun profile(
        protocol: ProviderProtocol,
        auth: ProviderAuthentication,
        baseUrl: String = "https://api.example.test/v1"
    ) = ProviderProfile(
        id = ProviderId("provider-test"),
        name = "Provider Test",
        protocol = protocol,
        endpoint = ProviderEndpoint(baseUrl),
        authentication = auth
    )

    private fun jsonResponse(request: okhttp3.Request, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
}
