package com.zerostudio.ai.provider.vertex

import com.zerostudio.ai.credential.google.GoogleAdcAccessTokenSource
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol

/**
 * Uses host/workload Application Default Credentials for Vertex AI requests.
 * This adapter is intended for JVM services and developer tooling, not Android login.
 */
class GoogleAdcVertexAccessTokenProvider(
    private val source: GoogleAdcAccessTokenSource,
    private val scopes: Set<String> = setOf(CLOUD_PLATFORM_SCOPE)
) : VertexAccessTokenProvider {
    init {
        require(scopes.isNotEmpty() && scopes.none(String::isBlank))
    }

    override suspend fun accessToken(provider: ProviderProfile): String {
        require(provider.protocol == ProviderProtocol.VERTEX_AI_GEMINI)
        return source.accessToken(scopes)
    }

    companion object {
        const val CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform"
    }
}
