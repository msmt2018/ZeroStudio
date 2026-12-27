# Agent Runtime

Provider-neutral bounded execution engine for IDE agents.

## Responsibilities

- Starts and supervises runs without blocking the caller.
- Enforces max turns, tool calls, wall-clock duration and per-tool timeout/output limits.
- Resolves tools only through the injected registry, verifies descriptor identity and validates a conservative JSON Schema subset before execution. Unsupported BACKGROUND/STREAMING modes fail closed; this slice executes INLINE tools only.
- Routes every invocation through the selected permission profile. A DENY is final, required capabilities must be explicitly granted, descriptor-level approval requirements cannot be bypassed, and denied/expired approvals never execute.
- Supports cooperative pause/resume/cancel at model/tool boundaries and emits sequenced run, plan, assistant, tool and approval events. Model streams must emit exactly one explicit completion event.
- Persists snapshots and events through `AgentRunStore`; the included in-memory store is for tests/previews only.
- Keeps provider-neutral chat orchestration independent from provider implementations and UI.

## Boundaries and known gaps

- The model gateway request currently has no provider-neutral tool declaration field. This runtime can process model-emitted tool calls, but providers cannot yet be supplied the available tool schemas before generation. Add the shared Tool Specification contract before enabling autonomous tool discovery in production.
- `InMemoryAgentRunStore` is not durable. Production startup recovery requires a Room/database-backed store and explicit recovery policy for non-terminal runs. `AgentRunStore.append` must atomically persist the event and advance the snapshot sequence/timestamp in one transaction.
- Permission policy implementations must calculate actual granted capabilities and enforce workspace/path/network boundaries. The runtime passes only the capability set returned by the gate; tool adapters must still perform their own resource-level checks.
- The built-in JSON schema validation intentionally supports only required/properties/additionalProperties and primitive/object/array type checks. Unsupported schema types fail closed. Use a complete schema validator before exposing complex tool schemas.
- Plan mode and read-only policy are expected to be enforced by the permission gate, not UI controls. Pause is cooperative and takes effect at model event/tool boundaries; it does not forcibly suspend an in-flight provider HTTP request or native tool process.

The runtime owns only child jobs and approval waiters. Its parent scope remains owned by the application.
