# Anthropic Messages Chat Gateway Bridge

This module adapts the native `:ai-agent:provider-anthropic` Messages implementation to the provider-neutral `:ai-agent:chat-runtime` gateway contract.

- The Anthropic Messages protocol remains native; requests are not translated through OpenAI schemas.
- System instructions and sanitized context are sent through Anthropic's top-level `system` field. System/developer history entries are folded into that field because the Messages API accepts only user and assistant message roles.
- User and assistant history is encoded as native content blocks. Assistant tool calls become `tool_use`; tool results become user `tool_result` blocks.
- Text, thinking, tool-use, usage, finish reason and structured provider failures are mapped to chat runtime events.
- Partial tool JSON is accumulated by content-block index and must resolve to a JSON object before a tool-call event is emitted.
- A stream ending without a non-null result from the explicit `message_stop` event emits an incomplete-stream failure, never successful completion.
- This bridge does not execute tools. Agent Runtime owns tool authorization and execution.
- Image and file references are rejected until an attachment resolver can produce protocol-valid content blocks. Local content URIs are never sent as a substitute.

The current chat request contract does not carry tool definitions, so this bridge preserves historical tool calls/results but does not advertise new tools to Anthropic yet. That requires a provider-neutral tool-specification contract before the next extension.
