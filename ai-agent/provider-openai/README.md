# OpenAI Protocol Adapters

This module independently implements two distinct OpenAI-family protocols. It does not depend on `core/chatai/ai`.

## Chat Completions

- Configurable Chat Completions path (default `chat/completions`).
- Bearer and configurable API-key header/query authentication through credential references.
- Custom headers and query parameters.
- Messages request format, sampling, token limit, reasoning effort, tools, tool choice, response format and custom body fields.
- Non-streaming response parsing, usage and tool-call extraction.
- SSE text, reasoning, tool-call argument deltas, finish reason, usage and completion.
- Coroutine cancellation is connected to OkHttp call cancellation.

## Responses API

- Separate `OpenAiResponsesProvider`; accepts only `OPENAI_RESPONSES`.
- Configurable `responsesPath` (default `responses`).
- Native `input`, `instructions`, `max_output_tokens`, `reasoning`, `include`, `tools`, `tool_choice`, `metadata` and `store` fields.
- Function-call input/output items remain Responses-native JSON supplied through the input contract.
- Non-streaming output parsing for message text, refusal text, reasoning summaries, function calls and token usage.
- Responses SSE lifecycle events, text deltas, reasoning-summary deltas, function-call start/argument/completion events, completion payload and provider-specific pass-through events.
- Bearer and configurable API-key header/query authentication use credential references; raw credentials are not stored in provider profiles.
- Coroutine cancellation cancels the underlying OkHttp call. Streaming read/call timeouts are disabled while connect timeout remains configured.

## Usage

```kotlin
val chatCompletions = OpenAiChatCompletionsProvider(okHttpClient, credentialResolver)
val chatResult = chatCompletions.complete(chatProfile, chatRequest)

val responses = OpenAiResponsesProvider(okHttpClient, credentialResolver)
val response = responses.create(responsesProfile, responsesRequest)
responses.stream(responsesProfile, responsesRequest) { event ->
    forwardToAgentEventStream(event)
}
```

A provider profile must select its exact protocol. The Responses adapter does not accept Chat Completions or OpenAI-compatible profiles, and the Chat Completions adapter does not accept Responses profiles.

## Explicit scope boundaries

Neither adapter claims support for image/audio generation endpoints, embeddings, file uploads, batch APIs, or the complete set of vendor-specific extensions. These remain separate capabilities requiring dedicated contracts and tests.
