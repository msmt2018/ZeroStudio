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


## Planner and evaluator integration

`DefaultAgentRuntime` accepts an `AgentPlanner` and an optional `AgentEvaluator` from `:ai-agent:planner`. The default planner publishes a bounded single-goal plan; applications can inject a task-specific planner. Every proposal is validated for unique IDs, known dependencies, acyclic dependency graphs, and the request's `maxSteps` budget before it is stored in the run snapshot.

Evaluation is opt-in. When an evaluator is configured, the runtime supplies the current plan and evidence returned by the injected `evaluationEvidenceProvider`. Completion is validated fail-closed: all plan steps must be complete and at least one supplied evidence item must be marked verified. The runtime does not automatically mark a successful tool response as verified. The application must provide an evidence provider backed by an actual verifier, such as a build/test result or a domain-specific postcondition check.

`CONTINUE` appends the assistant observation to conversation history and continues within the original run step/time budgets. `REPLAN` requests a newly validated plan with the prior plan and observations. `FAIL` terminates the run. With no evaluator configured, the existing bounded model/tool completion behavior is retained.

## Context assembly and evidence verification

Each model turn now receives a deterministic, bounded context assembled by `AgentContextAssembly`. Applications can inject workspace, project, tool-observation, or other source records through `contextSourceProvider`; the runtime also adds the current plan. Sources have stable IDs, revisions, source kinds, trust labels, and priorities. Duplicate IDs are rejected, higher-priority sources are selected first, and item/count/total-character budgets are enforced. Context content is provenance-delimited and explicitly marked as data rather than instructions. A SHA-256 digest and stable snapshot ID are generated for traceability. The default provider contributes no external workspace data, so applications must supply it.

Evidence collection and verification are separate. Applications may provide `AgentEvidenceCandidate` records to `AgentEvidencePipeline`, which rejects duplicate IDs, stale observations, failed verifier results, and source-revision mismatches. Only accepted records are exposed to evaluation as verified evidence. The verifier SPI must independently check the underlying postcondition; a successful tool call is not proof. When no evidence pipeline is configured, the legacy `evaluationEvidenceProvider` remains available and its caller is responsible for verification.

Context is assembled again at each model turn, including after process recovery; it is not treated as an immutable serialized checkpoint. Providers should return stable source IDs and content revisions (for example, a commit hash or file version). Reconstructing the same source set yields the same context snapshot ID, while a changed source revision changes that ID. This prevents stale context from being silently represented as current after a restart. The current runtime does not persist assembled context payloads or snapshot IDs in the recovery checkpoint; durable context audit history remains an application-level responsibility.
