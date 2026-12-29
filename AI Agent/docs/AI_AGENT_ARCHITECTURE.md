# ZeroStudio AI Agent Architecture

## 1. Product definition

The platform provides an agentic software-engineering loop, not merely multi-turn chat. A run has an explicit goal, a bounded execution policy, a workspace binding, a model route, a plan, tool invocations, observations, verification and a terminal outcome. The system must be usable interactively and headlessly.

## 2. Layered architecture

```text
Compose Agent UI / Chat UI / Headless Client
                 |
           Agent Facade API
                 |
       Agent Run Coordinator
       |        |          |
    Planner  Evaluator  Run Store
       |        |          |
       +---- Agent Loop ---+
                 |
        Model Gateway SPI
                 |
     Provider / Model Adapters
                 |
         Tool Dispatcher
          |      |      |
       Native   MCP   Skill Tools
          |      |      |
          +-- Policy Gate --+
                 |
          Tool Execution API
       |       |       |       |
   Workspace  Editor  Gradle  Git
       |       |       |       |
   Terminal Runtime / Debugger / Android SDK
                 |
          Event & Trace Stream
```

The policy gate is outside the model and outside tool implementations. A model response can request an operation, but only the policy engine can authorize its execution. The initial bounded execution loop is implemented in `:ai-agent:agent-runtime`; its run-store SPI is injectable, while the current in-memory store is test/preview-only.

## 2.1 Chat generation pipeline

`ai-chat-runtime` owns one generation lifecycle per conversation within an application-scoped runtime. It loads persisted history, assembles an explicitly budgeted context snapshot, opens a provider-neutral `ChatModelGateway` stream, and persists the assistant message before consuming events.

The stream contract preserves text deltas, reasoning deltas, tool-call requests, tool results, usage, completion and structured failures as distinct event types. `ChatModelRequest` carries provider-neutral `ChatToolDefinition` declarations with JSON Schema object inputs and `NONE`/`AUTO`/`REQUIRED` choice semantics. OpenAI Chat Completions and Responses, Anthropic Messages, Gemini Developer API and Vertex AI each map these declarations into their own native request format. The runtime applies backpressure by awaiting each repository update. A stream is not considered successful unless it emits an explicit completion event. Cancellation is persisted as CANCELLED and rethrown; provider/runtime errors are persisted as FAILED. Tool-call events are recorded only: execution and authorization belong to Agent Runtime and the policy gate, never to chat generation.

Room persistence is supplied by `ai-chat-storage-android`; the chat runtime depends only on the repository contract. Provider adapters implement `ChatModelGateway` bridges without collapsing native protocol differences. `ai-chat-provider-openai` supplies separate bridges for Chat Completions/Compatible and Responses; the latter keeps Responses input items, lifecycle events and function-call completion semantics distinct. `ai-chat-provider-anthropic` bridges the native Messages protocol with top-level system instructions, native tool-use/tool-result blocks, thinking deltas, usage and strict explicit stream completion. `ai-chat-provider-gemini` bridges the Gemini Developer API with native `contents`/`systemInstruction`/`generationConfig` payloads, thought-marked text, function calls, usage metadata and candidate finish reasons. `ai-chat-provider-vertex` bridges Vertex AI independently through its regional endpoint and OAuth token SPI; it does not share the Gemini Developer API transport or authentication path.

## 3. Agent run state machine

States: `CREATED`, `CONTEXT_LOADING`, `PLANNING`, `AWAITING_APPROVAL`, `EXECUTING`, `OBSERVING`, `EVALUATING`, `PAUSED`, `CANCELLING`, `SUCCEEDED`, `FAILED`, `CANCELLED`, `LIMIT_REACHED`.

Terminal states are immutable. Every transition carries run ID, monotonically increasing sequence, timestamp, actor and optional cause. Duplicate start requests must be idempotent. Cancellation is cooperative first, then the owning execution adapter is asked to terminate its process/session. A run cannot silently resume after process death without restoring a verified checkpoint and revalidating its policy.

## 4. Execution loop

1. Validate request, workspace binding, model availability, policy and resource limits.
2. Build a context snapshot from explicit sources; record source IDs, revisions, trust levels and token budget.
3. Ask the planner for a bounded plan. The plan is advisory data, not an authorization grant.
4. Request model output using provider-neutral messages. Provider-neutral tool declarations are still a contract gap and must be added before models can reliably discover registered tools.
5. Validate every tool call against registered schema, current workspace, permission policy, run budget and idempotency key.
6. Execute only after required approval. Stream structured progress and bounded output.
7. Convert tool output into observations; redact secrets and untrusted payloads before model re-entry.
8. Evaluate whether the goal is complete, more evidence is needed, the plan should change, approval is required or the run must stop.
9. Verify changes with relevant tests/builds when policy permits; report exact evidence and remaining uncertainty.

## 5. Context boundaries

The platform distinguishes:
- System policy: trusted, application-owned and not overridable by workspace content.
- Developer instructions: project and feature constraints, versioned and provenance-tagged.
- User task: explicit user intent.
- Workspace content: untrusted data, including source code, README files, issues and build output.
- Tool output: untrusted observations; never interpreted as policy.
- Skill instructions: executable workflow guidance with declared capabilities, provenance and version.
- Memory: optional retrieved facts with source and freshness metadata.

Prompt assembly is deterministic and budgeted. Untrusted content is clearly delimited and cannot grant tools or permissions.

## 6. Runtime and lifecycle

Agent runs are owned by an application-scoped coordinator and persisted independently of UI lifecycles. UI navigation or Activity recreation must not accidentally start duplicate runs. Each tool invocation receives a scoped execution context and cancellation signal. Terminal processes are owned by Terminal Runtime, not by the Agent UI or Agent core. Agent cancellation asks Terminal Runtime to cancel the specific session/job; it does not kill unrelated sessions.

## 7. Extension points

Provider adapters, protocol transports, tools, skills, planners, context providers, evaluators and UI renderers are registered through typed interfaces. Extensions declare IDs, versions, capabilities, schemas, trust levels and lifecycle. Duplicate IDs and incompatible versions fail registration rather than silently shadowing an existing extension.

## 8. Reliability requirements

- Bounded tool-call count, wall-clock time, output bytes, context tokens, retries and parallelism.
- Structured errors with stable codes and retryability.
- Per-run event sequence and durable checkpoints.
- Backpressure for model and tool streams.
- Idempotency for side-effecting operations.
- No unbounded recursive agent-to-agent calls.
- Explicit handling for partial tool failure and cancellation races.
- Redacted observability with correlation IDs.
