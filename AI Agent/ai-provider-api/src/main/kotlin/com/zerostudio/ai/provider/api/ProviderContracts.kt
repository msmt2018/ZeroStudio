package com.zerostudio.ai.provider.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@JvmInline
@Serializable
value class ProviderId(val value: String) {
    init {
        require(value.isNotBlank()) { "Provider ID must not be blank" }
    }
}

@JvmInline
@Serializable
value class ModelKey(val value: String) {
    init {
        require(value.isNotBlank()) { "Model key must not be blank" }
    }
}

@Serializable
enum class ProviderProtocol {
    OPENAI_CHAT_COMPLETIONS,
    OPENAI_RESPONSES,
    OPENAI_COMPATIBLE,
    ANTHROPIC_MESSAGES,
    GEMINI,
    VERTEX_AI_GEMINI,
    OLLAMA,
    CUSTOM_HTTP
}

@Serializable
enum class ProviderAuthType {
    NONE,
    BEARER,
    API_KEY_HEADER,
    API_KEY_QUERY,
    GOOGLE_API_KEY,
    ANTHROPIC_API_KEY
}

/**
 * Secret material is deliberately kept outside ProviderProfile. credentialRef points to
 * the host application's encrypted credential store and is never an API key itself.
 */
@Serializable
data class ProviderAuthentication(
    val type: ProviderAuthType = ProviderAuthType.NONE,
    val credentialRef: String? = null,
    val headerName: String? = null,
    val queryName: String? = null,
    val valuePrefix: String = ""
) {
    init {
        require(credentialRef == null || credentialRef.isNotBlank())
        require(headerName == null || headerName.isNotBlank())
        require(queryName == null || queryName.isNotBlank())
    }
}

@Serializable
data class ProviderEndpoint(
    val baseUrl: String,
    val modelsPath: String = "models",
    val requestTimeoutMillis: Long = 30_000,
    val connectTimeoutMillis: Long = 15_000,
    val customQuery: Map<String, String> = emptyMap()
) {
    init {
        require(baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) {
            "Provider base URL must be absolute HTTP(S)"
        }
        require(requestTimeoutMillis in 1_000L..300_000L)
        require(connectTimeoutMillis in 1_000L..120_000L)
    }
}

@Serializable
data class ProviderProfile(
    val id: ProviderId,
    val name: String,
    val protocol: ProviderProtocol,
    val endpoint: ProviderEndpoint,
    val authentication: ProviderAuthentication = ProviderAuthentication(),
    val enabled: Boolean = true,
    val customHeaders: Map<String, String> = emptyMap(),
    val protocolOptions: JsonObject = JsonObject(emptyMap()),
    val catalogTags: Set<String> = emptySet()
) {
    init {
        require(name.isNotBlank()) { "Provider name must not be blank" }
        require(customHeaders.keys.none { it.isBlank() })
    }
}

@Serializable
enum class ModelKind {
    CHAT,
    EMBEDDING,
    IMAGE,
    AUDIO,
    VIDEO,
    UNKNOWN
}

@Serializable
enum class ModelModality {
    TEXT,
    IMAGE,
    AUDIO,
    VIDEO
}

@Serializable
enum class ModelCapability {
    STREAMING,
    TOOL_CALLING,
    STRUCTURED_OUTPUT,
    REASONING,
    EMBEDDINGS,
    IMAGE_GENERATION,
    AUDIO_INPUT,
    AUDIO_OUTPUT,
    VIDEO_INPUT,
    WEB_SEARCH,
    URL_CONTEXT
}

@Serializable
enum class CapabilityEvidence {
    PROVIDER_METADATA,
    PROTOCOL_VERIFIED,
    USER_OVERRIDE,
    UNKNOWN
}

@Serializable
data class ModelCapabilities(
    val inputModalities: Set<ModelModality> = setOf(ModelModality.TEXT),
    val outputModalities: Set<ModelModality> = setOf(ModelModality.TEXT),
    val capabilities: Set<ModelCapability> = emptySet(),
    val evidence: CapabilityEvidence = CapabilityEvidence.UNKNOWN
)

@Serializable
data class ModelLimits(
    val contextWindowTokens: Long? = null,
    val maxOutputTokens: Long? = null
) {
    init {
        require(contextWindowTokens == null || contextWindowTokens > 0)
        require(maxOutputTokens == null || maxOutputTokens > 0)
    }
}

@Serializable
data class ProviderModel(
    val key: ModelKey,
    val providerId: ProviderId,
    val modelId: String,
    val displayName: String,
    val kind: ModelKind = ModelKind.UNKNOWN,
    val capabilities: ModelCapabilities = ModelCapabilities(),
    val limits: ModelLimits = ModelLimits(),
    val ownedBy: String? = null,
    val createdAtEpochSeconds: Long? = null,
    val lifecycle: String? = null,
    val rawMetadata: JsonObject = JsonObject(emptyMap()),
    val isUserDefined: Boolean = false,
    val overriddenFields: Set<String> = emptySet(),
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    val source: String = "provider"
) {
    init {
        require(modelId.isNotBlank())
        require(displayName.isNotBlank())
        require(createdAtEpochSeconds == null || createdAtEpochSeconds >= 0)
    }

    companion object {
        fun key(providerId: ProviderId, modelId: String): ModelKey =
            ModelKey("${providerId.value}::${modelId}")
    }
}

@Serializable
data class ModelDiscoveryPage(
    val models: List<ProviderModel>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false
) {
    init {
        require(!hasMore || !nextCursor.isNullOrBlank()) {
            "A paginated response must provide a next cursor"
        }
    }
}

@Serializable
data class ProviderFailure(
    val providerId: ProviderId,
    val operation: String,
    val message: String,
    val httpStatus: Int? = null,
    val retryable: Boolean = false,
    val requestId: String? = null
)

fun interface ProviderCredentialResolver {
    suspend fun resolve(credentialRef: String): String?
}

interface ModelDiscoveryAdapter {
    val protocol: ProviderProtocol

    suspend fun discover(
        provider: ProviderProfile,
        credentials: ProviderCredentialResolver,
        cursor: String? = null
    ): ModelDiscoveryPage
}

interface ProviderAdapter {
    val protocol: ProviderProtocol
}

@Serializable
data class ModelSyncReport(
    val providerId: ProviderId,
    val discoveredCount: Int,
    val addedCount: Int,
    val updatedCount: Int,
    val preservedCustomCount: Int,
    val completedAtEpochMillis: Long
)
