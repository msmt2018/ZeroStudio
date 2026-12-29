package com.zerostudio.ai.provider.vertex.adc

import com.zerostudio.ai.credential.google.GoogleAdcAccessTokenSource
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.vertex.VertexAccessTokenProvider

/**
 * Host/workload-only bridge. This module is intentionally not part of the Android
 * provider dependency graph because Google Auth Library ADC is not Android login.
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
