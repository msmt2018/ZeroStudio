package com.zerostudio.ai.provider.discovery

import com.zerostudio.ai.provider.api.CapabilityEvidence
import com.zerostudio.ai.provider.api.ModelCapability
import com.zerostudio.ai.provider.api.ModelCapabilities
import com.zerostudio.ai.provider.api.ModelDiscoveryAdapter
import com.zerostudio.ai.provider.api.ModelDiscoveryPage
import com.zerostudio.ai.provider.api.ModelKind
import com.zerostudio.ai.provider.api.ModelKey
import com.zerostudio.ai.provider.api.ModelLimits
import com.zerostudio.ai.provider.api.ModelModality
import com.zerostudio.ai.provider.api.ProviderAuthentication
import com.zerostudio.ai.provider.api.ProviderAuthType
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderModel
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

private val providerJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
}

abstract class HttpModelDiscoveryAdapter(
    protected val client: OkHttpClient,
    final override val protocol: ProviderProtocol
) : ModelDiscoveryAdapter {

    protected abstract fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl

    protected abstract fun parsePage(
        provider: ProviderProfile,
        payload: JsonObject
    ): ModelDiscoveryPage

    override suspend fun discover(
        provider: ProviderProfile,
        credentials: ProviderCredentialResolver,
        cursor: String?
    ): ModelDiscoveryPage = withContext(Dispatchers.IO) {
        require(provider.protocol == protocol) {
            "Adapter $protocol cannot discover models for ${provider.protocol}"
        }

        val url = buildUrl(provider, cursor)
        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")

        provider.customHeaders.forEach { (name, value) ->
            requestBuilder.header(name, value)
        }
        if (protocol == ProviderProtocol.ANTHROPIC_MESSAGES &&
            requestBuilder.build().header("anthropic-version") == null
        ) {
            requestBuilder.header("anthropic-version", "2023-06-01")
        }
        applyAuthentication(requestBuilder, url, provider.authentication, credentials)

        val configuredClient = client.newBuilder()
            .connectTimeout(provider.endpoint.connectTimeoutMillis, TimeUnit.MILLISECONDS)
            .callTimeout(provider.endpoint.requestTimeoutMillis, TimeUnit.MILLISECONDS)
            .build()
        configuredClient.newCall(requestBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ProviderHttpException(
                    statusCode = response.code,
                    message = extractError(body).ifBlank {
                        "Model discovery failed with HTTP ${response.code}"
                    },
                    requestId = response.header("x-request-id")
                        ?: response.header("request-id")
                        ?: response.header("x-goog-request-id")
                )
            }
            if (body.isBlank()) {
                throw IOException("Provider returned an empty model catalog")
            }
            val payload = try {
                providerJson.parseToJsonElement(body).jsonObject
            } catch (failure: Exception) {
                throw IOException("Provider returned invalid model catalog JSON", failure)
            }
            parsePage(provider, payload)
        }
    }

    protected fun model(
        provider: ProviderProfile,
        id: String,
        displayName: String = id,
        kind: ModelKind = ModelKind.UNKNOWN,
        capabilities: ModelCapabilities = ModelCapabilities(),
        limits: ModelLimits = ModelLimits(),
        ownedBy: String? = null,
        createdAt: Long? = null,
        lifecycle: String? = null,
        raw: JsonObject = JsonObject(emptyMap())
    ): ProviderModel = ProviderModel(
        key = ModelKey("${provider.id.value}::${id}"),
        providerId = provider.id,
        modelId = id,
        displayName = displayName.ifBlank { id },
        kind = kind,
        capabilities = capabilities,
        limits = limits,
        ownedBy = ownedBy,
        createdAtEpochSeconds = createdAt,
        lifecycle = lifecycle,
        rawMetadata = raw
    )

    protected fun JsonObject.string(name: String): String? =
        this[name]?.jsonPrimitive?.contentOrNull

    protected fun JsonObject.long(name: String): Long? =
        this[name]?.jsonPrimitive?.contentOrNull?.toLongOrNull()

    protected fun JsonObject.int(name: String): Int? =
        this[name]?.jsonPrimitive?.intOrNull

    protected fun JsonObject.objectArray(name: String): List<JsonObject> =
        (this[name] as? JsonArray)?.mapNotNull {
            runCatching { it.jsonObject }.getOrNull()
        }.orEmpty()

    protected fun endpoint(provider: ProviderProfile, pathOverride: String? = null): HttpUrl {
        val path = (pathOverride ?: provider.endpoint.modelsPath).trim('/')
        val base = provider.endpoint.baseUrl.trimEnd('/')
        val url = "$base/$path".toHttpUrl()
        val builder = url.newBuilder()
        provider.endpoint.customQuery.forEach { (name, value) ->
            builder.setQueryParameter(name, value)
        }
        return builder.build()
    }

    protected fun extractError(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val root = providerJson.parseToJsonElement(body).jsonObject
            root["error"]?.let { error ->
                runCatching { error.jsonObject["message"]?.jsonPrimitive?.contentOrNull }
                    .getOrNull()
                    ?: error.jsonPrimitive.contentOrNull
            } ?: root["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty().take(2_000)
    }

    private suspend fun applyAuthentication(
        request: Request.Builder,
        initialUrl: HttpUrl,
        authentication: ProviderAuthentication,
        credentials: ProviderCredentialResolver
    ) {
        if (authentication.type == ProviderAuthType.NONE) return
        val reference = authentication.credentialRef
            ?: throw IllegalArgumentException("Provider credential reference is missing")
        val secret = credentials.resolve(reference)
            ?: throw IllegalStateException("Provider credential '$reference' is unavailable")
        require(secret.isNotBlank()) { "Provider credential '$reference' is empty" }

        when (authentication.type) {
            ProviderAuthType.NONE -> Unit
            ProviderAuthType.BEARER -> request.header(
                authentication.headerName ?: "Authorization",
                "${authentication.valuePrefix.ifBlank { "Bearer " }}$secret"
            )
            ProviderAuthType.API_KEY_HEADER -> request.header(
                authentication.headerName ?: "X-API-Key",
                "${authentication.valuePrefix}$secret"
            )
            ProviderAuthType.API_KEY_QUERY -> request.url(
                initialUrl.newBuilder()
                    .setQueryParameter(authentication.queryName ?: "key", secret)
                    .build()
            )
            ProviderAuthType.GOOGLE_API_KEY -> request.header("x-goog-api-key", secret)
            ProviderAuthType.ANTHROPIC_API_KEY -> request.header("x-api-key", secret)
        }
    }
}

class OpenAiModelsAdapter(client: OkHttpClient) :
    HttpModelDiscoveryAdapter(client, ProviderProtocol.OPENAI_COMPATIBLE) {

    public override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl {
        val base = endpoint(provider)
        val builder = base.newBuilder()
        if (cursor != null) {
            val parameter = provider.protocolOptions["cursorParameter"]
                ?.jsonPrimitive?.contentOrNull ?: "after"
            builder.setQueryParameter(parameter, cursor)
        }
        return builder.build()
    }

    public override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage {
        val models = payload.objectArray("data").mapNotNull { item ->
            val id = item.string("id") ?: return@mapNotNull null
            model(
                provider = provider,
                id = id,
                displayName = item.string("name") ?: id,
                ownedBy = item.string("owned_by"),
                createdAt = item.long("created"),
                lifecycle = item.string("status"),
                raw = item
            )
        }
        val hasMore = payload["has_more"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
            ?: false
        val nextCursor = if (hasMore) {
            payload.string("last_id") ?: models.lastOrNull()?.modelId
                ?: error("OpenAI-compatible model catalog indicated more pages without a cursor")
        } else {
            null
        }
        return ModelDiscoveryPage(models, nextCursor, hasMore)
    }
}

class OpenAiChatCompletionsModelsAdapter(client: OkHttpClient) :
    HttpModelDiscoveryAdapter(client, ProviderProtocol.OPENAI_CHAT_COMPLETIONS) {

    private val delegate = OpenAiModelsAdapter(client)

    override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl =
        delegate.buildUrl(provider, cursor)

    override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage =
        delegate.parsePage(provider, payload)
}

class OpenAiResponsesModelsAdapter(client: OkHttpClient) :
    HttpModelDiscoveryAdapter(client, ProviderProtocol.OPENAI_RESPONSES) {

    private val delegate = OpenAiModelsAdapter(client)

    override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl =
        delegate.buildUrl(provider, cursor)

    override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage =
        delegate.parsePage(provider, payload)
}

class AnthropicModelsAdapter(client: OkHttpClient) :
    HttpModelDiscoveryAdapter(client, ProviderProtocol.ANTHROPIC_MESSAGES) {

    override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl {
        val builder = endpoint(provider).newBuilder()
            .setQueryParameter("limit", "1000")
        if (cursor != null) builder.setQueryParameter("after_id", cursor)
        return builder.build()
    }

    override suspend fun discover(
        provider: ProviderProfile,
        credentials: ProviderCredentialResolver,
        cursor: String?
    ): ModelDiscoveryPage {
        val page = super.discover(provider, credentials, cursor)
        return page
    }

    override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage {
        val models = payload.objectArray("data").mapNotNull { item ->
            val id = item.string("id") ?: return@mapNotNull null
            model(
                provider = provider,
                id = id,
                displayName = item.string("display_name") ?: id,
                lifecycle = item.string("type"),
                raw = item
            )
        }
        val hasMore = payload["has_more"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
            ?: false
        val nextCursor = if (hasMore) {
            payload.string("last_id") ?: models.lastOrNull()?.modelId
                ?: error("Anthropic model catalog indicated more pages without a cursor")
        } else {
            null
        }
        return ModelDiscoveryPage(models, nextCursor, hasMore)
    }
}

open class GeminiModelsAdapter(
    client: OkHttpClient,
    protocol: ProviderProtocol = ProviderProtocol.GEMINI
) : HttpModelDiscoveryAdapter(client, protocol) {

    override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl {
        val builder = endpoint(provider).newBuilder()
            .setQueryParameter("pageSize", "100")
        if (cursor != null) builder.setQueryParameter("pageToken", cursor)
        return builder.build()
    }

    override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage {
        val models = payload.objectArray("models").mapNotNull { item ->
            val fullName = item.string("name") ?: return@mapNotNull null
            val id = fullName.substringAfterLast('/')
            val methods = (item["supportedGenerationMethods"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()
            val isChat = "generateContent" in methods || "streamGenerateContent" in methods
            val isEmbedding = "embedContent" in methods || "batchEmbedContents" in methods
            if (!isChat && !isEmbedding) return@mapNotNull null

            val inputTokens = item.int("inputTokenLimit")?.toLong()
            val outputTokens = item.int("outputTokenLimit")?.toLong()
            val caps = buildSet {
                if (isChat) add(ModelCapability.STREAMING)
                if (isEmbedding) add(ModelCapability.EMBEDDINGS)
                if (item["thinking"] != null) add(ModelCapability.REASONING)
            }
            model(
                provider = provider,
                id = id,
                displayName = item.string("displayName") ?: id,
                kind = if (isEmbedding && !isChat) ModelKind.EMBEDDING else ModelKind.CHAT,
                capabilities = ModelCapabilities(
                    inputModalities = setOf(ModelModality.TEXT),
                    outputModalities = setOf(ModelModality.TEXT),
                    capabilities = caps,
                    evidence = CapabilityEvidence.PROVIDER_METADATA
                ),
                limits = ModelLimits(inputTokens, outputTokens),
                raw = item
            )
        }
        val next = payload.string("nextPageToken")
        return ModelDiscoveryPage(models, next, !next.isNullOrBlank())
    }
}

class VertexAiGeminiModelsAdapter(client: OkHttpClient) :
    GeminiModelsAdapter(client, ProviderProtocol.VERTEX_AI_GEMINI)

class OllamaModelsAdapter(client: OkHttpClient) :
    HttpModelDiscoveryAdapter(client, ProviderProtocol.OLLAMA) {

    override fun buildUrl(provider: ProviderProfile, cursor: String?): HttpUrl = endpoint(provider)

    override fun parsePage(provider: ProviderProfile, payload: JsonObject): ModelDiscoveryPage {
        val models = payload.objectArray("models").mapNotNull { item ->
            val id = item.string("name") ?: return@mapNotNull null
            val details = item["details"] as? JsonObject ?: JsonObject(emptyMap())
            model(
                provider = provider,
                id = id,
                displayName = id,
                kind = ModelKind.CHAT,
                capabilities = ModelCapabilities(
                    inputModalities = setOf(ModelModality.TEXT),
                    outputModalities = setOf(ModelModality.TEXT),
                    evidence = CapabilityEvidence.UNKNOWN
                ),
                ownedBy = details.string("family"),
                raw = item
            )
        }
        return ModelDiscoveryPage(models)
    }
}

class ProviderHttpException(
    val statusCode: Int,
    override val message: String,
    val requestId: String? = null
) : IOException(message)
