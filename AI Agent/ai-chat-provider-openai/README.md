# OpenAI Chat Gateway Bridge

This module adapts the existing provider implementations to the provider-neutral `:ai-agent:chat-runtime` contract.

- Chat Completions and OpenAI Compatible protocols use `OpenAiChatCompletionsProvider`.
- Responses uses the separate `OpenAiResponsesProvider` and native Responses input/event contracts.
- Text, reasoning, tool calls, usage, completion and structured HTTP failures are translated into chat runtime events.
- Tool-call argument fragments are assembled by index and parsed as JSON objects only after the provider completes the stream.
- The bridge does not execute tools. Agent Runtime owns tool authorization and execution.
- API credentials remain in the provider credential resolver; the bridge receives only a ProviderProfile reference.

The bridge intentionally does not merge the two OpenAI protocols into one request schema. Responses-specific lifecycle and function-call semantics remain in the Responses adapter.


Attachment boundary: this bridge currently sends text and structured tool history. Image/file references are rejected until the attachment resolver can turn persisted attachment metadata into protocol-valid content blocks; they are never silently dropped or replaced with local URI strings.
