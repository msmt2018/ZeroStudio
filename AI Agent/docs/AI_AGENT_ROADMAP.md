# ZeroStudio AI Agent Development Roadmap

## Phase 0 — Repository and architecture baseline

- Audit existing ChatAI model/provider, tool, MCP, workspace, prompt transformer and UI code.
- Define public API and dependency rules.
- Register the first pure Kotlin/JVM API module.
- Add architecture, protocol, security, context, tools/skills, UI and roadmap documents.

Acceptance: API compiles independently of Android UI and existing ChatAI application implementation; no duplicated provider client.

## Phase 1 — Agent core

Implemented initial `:ai-agent:agent-runtime` execution slice:
- Bounded model/tool turns, max steps, max tool calls, run deadline, per-tool timeout and UTF-8 output limits.
- Registry lookup, conservative JSON argument validation, permission-profile routing, explicit capability grants and approval expiry.
- Run status, plan, assistant, tool, usage and completion events with sequence numbers.
- Pause/resume/cancel API and `AgentRunStore` persistence SPI; in-memory reference store for tests.
- Focused fake model/tool tests for tool continuation, denial, approval and schema rejection.

Implemented planner/evaluator contracts in `:ai-agent:planner`: bounded DAG plan validation, deterministic single-goal fallback, evidence-reference validation and fail-closed completion validation. The module is not yet wired into the runtime loop; the current execution loop retains its existing bounded model-turn behavior.

Remaining Phase 1 work: atomic event/snapshot commits, idempotent start keys, runtime-loop planner/evaluator integration and broader cancellation/race tests.

Acceptance: complete testable plan -> tool -> observation -> evaluation loop, including approval pause, cancellation, timeout, failure and step budget.

## Phase 2 — Model gateway and protocol adapters

- Adapt existing OpenAI, Anthropic and Google providers.
- Normalize streaming and tool calls.
- Add schema validation, partial-call buffering, provider capability negotiation and usage tracking.

Current implementation: OpenAI Chat Completions/Responses, Anthropic Messages, Gemini Developer API and Vertex AI Gemini have independent chat-runtime gateways. Vertex uses its own regional publisher-model endpoint and OAuth token SPI; its host ADC bridge remains outside Android provider modules. `ChatModelRequest` now carries provider-neutral JSON Schema tool declarations and NONE/AUTO/REQUIRED choice semantics; all four gateways map declarations into their native protocol payloads. Agent Runtime advertises registered INLINE tools only, and every returned call still passes through schema validation, permission evaluation, explicit capability grants and approval policy.

Acceptance: contract tests for supported provider capabilities and malformed/partial stream handling.

## Phase 3 — Tool registry and policy

- Implement tool registry, schema validation, dispatcher and policy engine.
- Add approval digest, expiry, audit record and scoped grants.
- Adapt existing workspace and MCP tools.

Initial runtime now requires registry resolution, supported schema validation, policy decision and explicit capability grants before tool execution. Remaining acceptance work includes policy audit persistence, complete JSON Schema support, approval digests and real workspace/resource-scoped policy implementations.

## Phase 4 — ZeroStudio engineering tools

- Workspace and file patch tools.
- Editor/LSP and diagnostics tools.
- Git tools.
- Gradle Tooling tools.
- Android SDK/NDK tools.
- Debugger tools.
- Terminal Runtime command/build adapter.

Acceptance: real end-to-end coding task in a disposable workspace, with tests/build evidence and cancellation.

## Phase 5 — Context, injection, memory and skills

- Context providers and token budgeting.
- Trust labels, provenance, injection defenses and context inspector.
- Skill manifest/discovery/validation/activation.
- Run, conversation and project memory with user controls.

Acceptance: deterministic context snapshot, safe skill activation and inspectable memory provenance.

## Phase 6 — Compose Agent UI

- Conversation and task input.
- Plan and activity timeline.
- Tool approval and diff review.
- Terminal/build output.
- Context inspector and settings.

Acceptance: UI survives navigation/process recreation without duplicate execution and reflects actual backend state.

## Phase 7 — Multi-Agent orchestration and evaluation

- Specialist agents and bounded delegation.
- Shared task graph with explicit ownership.
- Replayable evaluation suites, regression datasets and performance budgets.

Acceptance: no unbounded delegation; all child runs inherit or narrow parent policy and budgets.

## Definition of done

A feature is complete only when production implementation, API documentation, unit/contract tests, integration wiring, failure handling, permission behavior and observable evidence are present. Documentation or a compiling interface alone is not completion.
