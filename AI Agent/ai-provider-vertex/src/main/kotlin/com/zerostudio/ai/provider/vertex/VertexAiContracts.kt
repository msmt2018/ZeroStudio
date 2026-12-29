package com.zerostudio.ai.provider.vertex

import com.zerostudio.ai.provider.api.ProviderProfile

/**
 * Supplies a short-lived OAuth 2.0 access token for Vertex AI.
 *
 * Implementations may use Google Application Default Credentials, workload identity,
 * an authorized service account, or an interactive user grant. Token acquisition and
 * refresh remain outside the HTTP adapter so private key material never enters a
 * ProviderProfile or request DTO.
 */
fun interface VertexAccessTokenProvider {
    suspend fun accessToken(provider: ProviderProfile): String
}

data class VertexAiLocation(
    val projectId: String,
    val location: String
) {
    init {
        require(projectId.isNotBlank()) { "Vertex AI project ID must not be blank" }
        require(location.isNotBlank()) { "Vertex AI location must not be blank" }
        require(projectId.none(Char::isWhitespace))
        require(location.none(Char::isWhitespace))
    }
}

data class VertexAiRequestOptions(
    val apiVersion: String = "v1",
    val publisher: String = "google",
    val streamQueryParameter: String = "alt",
    val streamQueryValue: String = "sse"
) {
    init {
        require(apiVersion.isNotBlank())
        require(publisher.isNotBlank())
        require(streamQueryParameter.isNotBlank())
        require(streamQueryValue.isNotBlank())
    }
}

/**
 * Bridges the encrypted credential vault's opaque credential reference to Vertex OAuth
 * token injection. Token acquisition/refresh is intentionally delegated to a separate
 * OAuth issuer; this adapter only resolves a previously issued access token.
 */
class CredentialResolverVertexAccessTokenProvider(
    private val credentials: com.zerostudio.ai.provider.api.ProviderCredentialResolver
) : VertexAccessTokenProvider {
    override suspend fun accessToken(provider: ProviderProfile): String {
        require(provider.protocol == com.zerostudio.ai.provider.api.ProviderProtocol.VERTEX_AI_GEMINI)
        val reference = provider.authentication.credentialRef
            ?: throw IllegalArgumentException("Vertex AI OAuth credential reference is required")
        return credentials.resolve(reference)
            ?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("Vertex AI OAuth access token is unavailable or expired")
    }
}
