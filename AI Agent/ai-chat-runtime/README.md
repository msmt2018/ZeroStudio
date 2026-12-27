# AI Chat Runtime

Provider-neutral generation orchestration. Protocol adapters implement `ChatModelGateway` and translate their native streaming protocol into `ChatModelEvent` without flattening tool calls, reasoning, usage or finish semantics.

The runtime persists an assistant STREAMING record before opening the provider stream, applies each delta with repository backpressure, persists structured tool calls/results and usage, and finalizes the message. Cancellation is persisted as CANCELLED and rethrown to preserve coroutine cancellation semantics. Provider and runtime failures are persisted as FAILED with structured error data returned to the caller.

Only one generation per conversation is allowed per runtime instance. Applications should provide one application-scoped runtime and use a separate runtime instance only for intentionally isolated work. Context selection is delegated to ai-chat-context; PRIVATE content requires explicit sharing approval and SECRET content is excluded.
