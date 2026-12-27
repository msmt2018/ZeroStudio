# Anthropic Messages Provider

This module implements Anthropic's native Messages protocol independently. It does not depend on the legacy `core/chatai` implementation and does not translate requests into OpenAI Chat Completions or Responses formats.

## Supported request fields

- `model`, `messages`, required `max_tokens`.
- `system` as either a text value or native content-block array.
- `metadata`, `stop_sequences`, `temperature`, `top_k`, `top_p`.
- Native `tools`, `tool_choice`, and extended-thinking configuration.
- Custom JSON fields for versioned protocol additions.

## Authentication and endpoint

- `ANTHROPIC_API_KEY` resolves a credential reference and sends the secret in `x-api-key`.
- `API_KEY_HEADER` is accepted for explicitly configured compatible gateways.
- The `anthropic-version` header defaults to `2023-06-01` and can be overridden with `protocolOptions.anthropicVersion`.
- Optional `anthropic-beta` can be configured with `protocolOptions.anthropicBeta`.
- The Messages path defaults to `v1/messages`; override with `protocolOptions.messagesPath`.
- Provider custom headers and endpoint query parameters are preserved.

## Response and streaming

Non-streaming responses parse text, thinking, redacted-thinking and tool-use blocks without flattening their native block representation. Usage includes input/output and cache creation/read counts. Stop reason and stop sequence are retained.

The SSE adapter handles `message_start`, `content_block_start`, `content_block_delta`, `content_block_stop`, `message_delta`, `message_stop`, and `error`. It emits typed text, thinking, signature and partial tool-input JSON deltas, while preserving unknown event payloads for forward compatibility. Coroutine cancellation cancels the active OkHttp call.

## Usage

```kotlin
val anthropic = AnthropicMessagesProvider(okHttpClient, credentialResolver)

val result = anthropic.create(providerProfile, request)

anthropic.stream(providerProfile, request) { event ->
    dispatchToAgentRuntime(event)
}
```

The provider profile must use `ProviderProtocol.ANTHROPIC_MESSAGES`. The adapter rejects other protocols and disabled providers. Raw credentials must never be placed in `ProviderProfile`; only credential references are accepted.

## Explicit scope boundaries

This module implements the Messages endpoint only. Token counting, batch processing, Files API, model listing, audio, and other Anthropic endpoints require separate adapters and contracts. Multimodal input is passed through as native content blocks; the adapter does not claim to validate or transform every image/document source representation.
