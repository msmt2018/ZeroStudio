# OpenAI-Compatible Provider

This module owns the `OPENAI_COMPATIBLE` provider boundary for third-party services that implement the Chat Completions request and response format.

## Responsibilities

- Accept only `ProviderProtocol.OPENAI_COMPATIBLE` profiles.
- Use the configured provider base URL and optional `protocolOptions.chatCompletionsPath` (default `chat/completions`).
- Resolve credentials through the opaque `ProviderCredentialResolver` contract.
- Support Bearer, API-key header and API-key query authentication supported by the shared Chat Completions transport.
- Preserve provider-specific custom headers, query parameters and custom request body fields.
- Expose non-streaming completions and normalized SSE events including text, reasoning metadata, tool-call argument deltas, usage and completion.
- Reject native OpenAI Chat Completions, Responses, Anthropic, Gemini and Vertex profiles.

## Implementation boundary

The public provider adapter is isolated in this module. It reuses the low-level Chat Completions HTTP/SSE codec from `:ai-agent:provider-openai` to avoid duplicating wire parsing and cancellation behavior. Native OpenAI provider registration and Responses remain in `:ai-agent:provider-openai`; compatible vendors are registered through this module.

This is protocol compatibility, not a claim that every third-party service implements every OpenAI extension. Provider-specific fields must be configured explicitly and tested against the selected service.

## Usage

```kotlin
val adapter = OpenAiCompatibleProvider(okHttpClient, credentialResolver)
val completion = adapter.complete(compatibleProfile, request)
adapter.stream(compatibleProfile, request) { event ->
    forwardToAgentEventStream(event)
}
```

The profile's `protocol` must be `OPENAI_COMPATIBLE`. Configure the vendor's base URL and bind an opaque credential reference; never persist the API key in the profile.
