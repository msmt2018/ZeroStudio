# OpenAI Chat Completions Provider

This module independently implements the OpenAI Chat Completions HTTP protocol. It is not a wrapper around core/chatai/ai.

## Supported in this slice

- Configurable Chat Completions path (protocolOptions.chatCompletionsPath, default chat/completions).
- Bearer and configurable API-key header/query authentication through credential references.
- Custom headers and query parameters.
- JSON request construction with model, messages, sampling, output token limit, reasoning effort, tools, tool choice, response format and custom body fields.
- Non-streaming response parsing, usage and tool-call extraction.
- Server-Sent Events parsing for text, reasoning, tool-call argument deltas, finish reason, usage and [DONE].
- Request cancellation is connected to coroutine cancellation.
- Streaming requests disable read/call timeout so long-running generations are not cut off; connect timeout remains configured.

## Usage

    val provider = OpenAiChatCompletionsProvider(okHttpClient, credentialResolver)
    val result = provider.complete(profile, request)
    provider.stream(profile, request) { event -> forwardToAgentEventStream(event) }

Set protocol to OPENAI_COMPATIBLE when constructing the same adapter for a compatible gateway. Each instance accepts only the exact protocol identity configured in its constructor.

## Scope not claimed

This module does not implement the distinct OpenAI Responses protocol, image/audio generation endpoints, embeddings, file uploads, batch APIs, or provider-specific custom reasoning parameters. Those require separate adapters and tests.
