# Gemini Developer API Provider

This module implements Google's native Gemini Developer API protocol. It is not an OpenAI-compatible adapter and does not implement Vertex AI. Vertex AI has a separate protocol adapter and credential/runtime boundary.

## Endpoints

- Non-streaming: `POST /v1beta/models/{model}:generateContent`
- Streaming: `POST /v1beta/models/{model}:streamGenerateContent?alt=sse`

The API version and endpoint paths can be overridden with provider `protocolOptions` keys:

- `apiVersion` (default `v1beta`)
- `generateContentPath` (supports the `{model}` placeholder)
- `streamGenerateContentPath` (supports the `{model}` placeholder)

## Authentication

Supported modes:

- `GOOGLE_API_KEY`: resolves the credential reference and sends `x-goog-api-key` by default.
- `API_KEY_HEADER`: resolves the credential reference and sends the configured header (default `x-goog-api-key`).
- `API_KEY_QUERY`: resolves the credential reference and adds the configured query parameter (default `key`).
- `NONE`: no credential header is added.

Secrets are resolved at request time. Provider profiles contain references, not secret values. Bearer authentication is intentionally rejected for the Developer API adapter.

## Native request model

`GeminiGenerateContentRequest` retains Gemini's own `contents` / `parts` model. It accepts native system instructions, generation configuration, safety settings, tools, tool configuration, cached content and labels. Parts are retained as JSON elements so image/audio/video/file parts, function calls and future Gemini part variants are not forced into another vendor's message schema.

Unknown custom request fields can be supplied through `customBody`; they override standard fields with the same key.

## Responses and streaming

The adapter parses candidate content, text, function calls, thought signatures, finish reasons, safety ratings, prompt feedback, model version, response ID and token usage metadata. The stream adapter consumes server-sent events, emits candidate/text/function-call/usage events, aggregates candidate parts across chunks and emits a final result event.

A streamed function-call argument object is retained as the native JSON element from the corresponding Gemini chunk. The adapter does not execute tools. Tool execution and approval remain responsibilities of the Agent runtime.

## Boundaries

- Protocol: `ProviderProtocol.GEMINI` only.
- Does not serve `VERTEX_AI_GEMINI`.
- Does not execute function calls.
- Does not store API keys or log credentials.
- Multimodal request parts remain caller-provided native Gemini JSON; media acquisition and upload lifecycle are separate services.
