package com.zerostudio.ai.provider.compatible

import com.zerostudio.ai.provider.api.ProviderAdapter
import com.zerostudio.ai.provider.api.ProviderCredentialResolver
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.openai.OpenAiChatCompletion
import com.zerostudio.ai.provider.openai.OpenAiChatCompletionsProvider
import com.zerostudio.ai.provider.openai.OpenAiChatRequest
import com.zerostudio.ai.provider.openai.OpenAiStreamEvent
import okhttp3.OkHttpClient

/**
 * OpenAI-compatible chat adapter for third-party vendors exposing the Chat Completions
 * wire format. The adapter has its own module and accepts only OPENAI_COMPATIBLE profiles.
 *
 * The low-level Chat Completions HTTP/SSE codec is reused from provider-openai; native
 * OpenAI profiles remain owned by that module and cannot enter this adapter.
 */
class OpenAiCompatibleProvider(
    client: OkHttpClient,
    credentials: ProviderCredentialResolver
) : ProviderAdapter {
    override val protocol: ProviderProtocol = ProviderProtocol.OPENAI_COMPATIBLE

    private val transport = OpenAiChatCompletionsProvider(
        client = client,
        credentials = credentials,
        protocol = ProviderProtocol.OPENAI_COMPATIBLE
    )

    suspend fun complete(
        provider: ProviderProfile,
        request: OpenAiChatRequest
    ): OpenAiChatCompletion {
        validate(provider)
        return transport.complete(provider, request)
    }

    suspend fun stream(
        provider: ProviderProfile,
        request: OpenAiChatRequest,
        onEvent: suspend (OpenAiStreamEvent) -> Unit
    ) {
        validate(provider)
        transport.stream(provider, request, onEvent)
    }

    private fun validate(provider: ProviderProfile) {
        require(provider.protocol == protocol) {
            "OpenAI-compatible adapter cannot serve protocol ${provider.protocol}"
        }
        require(provider.enabled) { "Provider is disabled" }
    }
}
