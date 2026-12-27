# Agent Runtime

Provider-neutral bounded execution engine for IDE agents.

## Responsibilities

- Starts and supervises runs without blocking the caller.
- Enforces max turns, tool calls, wall-clock duration and per-tool timeout/output limits.
- Resolves tools only through the injected registry and validates a conservative JSON Schema subset before execution.
- Routes every invocation through `AgentPermissionGate`; denied or expired approvals never execute.
- Supports pause/resume/cancel and emits sequenced run, plan, assistant, tool and approval events.
- Persists snapshots and events through `AgentRunStore`; the included in-memory store is for tests/previews only.
- Keeps provider-neutral chat orchestration independent from provider implementations and UI.

## Boundaries and known gaps

- The model gateway request currently has no provider-neutral tool declaration field. This runtime can process model-emitted tool calls, but providers cannot yet be supplied the available tool schemas before generation. Add the shared Tool Specification contract before enabling autonomous tool discovery in production.
- `InMemoryAgentRunStore` is not durable. Production startup recovery requires a Room/database-backed store and explicit recovery policy for non-terminal runs.
- Permission policy implementations must calculate actual granted capabilities and enforce workspace/path/network boundaries. The runtime passes only the descriptor's requested capability set after an ALLOW decision; tool adapters must still perform their own resource-level checks.
- The built-in JSON schema validation intentionally supports only required/properties/additionalProperties and primitive/object/array type checks. Use a complete schema validator before exposing complex tool schemas.
- Plan mode and read-only policy are expected to be enforced by the permission gate, not UI controls.

The runtime owns only child jobs and approval waiters. Its parent scope remains owned by the application.
