# AI Chat Runtime

Provider-neutral generation orchestration. Protocol adapter modules implement `ChatModelGateway` and translate native streaming protocols into `ChatModelEvent` without flattening tool calls, reasoning, usage or finish semantics.

The runtime persists an assistant STREAMING record before opening the provider stream, applies each delta with repository backpressure, persists structured tool calls/results and usage, and finalizes the message. A stream must emit an explicit completion event; a transport that closes early is a retryable failure. Cancellation is persisted as CANCELLED inside a non-cancellable cleanup section and then rethrown to preserve coroutine cancellation semantics. Provider and runtime failures are persisted as FAILED with structured error data returned to the caller.

Only one generation per conversation is allowed per runtime instance. Applications should provide one application-scoped runtime. Tool-call events are persisted as model output but are not executed here; Agent Runtime owns validation, approval and tool execution. Context selection is delegated to ai-chat-context; PRIVATE content requires explicit sharing approval and SECRET content is excluded.
