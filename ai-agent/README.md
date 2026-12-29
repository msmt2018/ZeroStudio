# ZeroStudio AI Agent Platform

ZeroStudio AI Agent is the project-owned agentic development platform. It is not a replacement chat screen and it is not a second copy of the existing model-provider stack. It adds the planning, tool execution, workspace understanding, policy enforcement, skill, orchestration and developer interaction layers required for reliable autonomous engineering workflows.

## Product goals

- Implement independent model-provider and protocol adapters. Use `:core:chatai:ai` only as a behavioral reference; do not copy/move its sources or add it as a runtime dependency.
- Provide a deterministic agent run lifecycle: plan, execute, observe, evaluate, continue, request approval, cancel and finish.
- Unify native tools, MCP tools and future protocol adapters behind one tool contract.
- Make ZeroStudio project files, Editor/LSP, Git, Gradle Tooling, Android SDK/NDK, Debugger and Terminal Runtime available through capability-scoped tools.
- Execute Linux commands through `:terminal:runtime` sessions, never through an ad-hoc Android `sh` process.
- Treat workspace context, prompt injection, skills and memory as versioned inputs with provenance and budgets.
- Require explicit policy decisions for destructive, external, privileged or otherwise high-impact operations.
- Expose the same run and event model to Compose UI, automation and future headless clients.

## Existing project capabilities to reuse

The repository contains legacy model/provider behavior in `:core:chatai:ai`, chat orchestration and UI in `:core:chatai:app`, workspace tools in the ChatAI app, MCP support in ChatAI and `:modules:zero-mcp-server`, and the independent Terminal Runtime initiative. The Agent platform studies the legacy request formats, model metadata, error handling and business behavior, then independently implements them behind its own API. The legacy ChatAI modules remain outside the new Agent runtime dependency graph.

## Architecture documents

- [Platform architecture](docs/AI_AGENT_ARCHITECTURE.md)
- [Module responsibilities](docs/AI_AGENT_MODULES.md)
- [Protocol and provider integration](docs/AI_AGENT_PROTOCOLS.md)
- [Security and execution policy](docs/AI_AGENT_SECURITY.md)
- [Context and injection model](docs/AI_AGENT_CONTEXT.md)
- [Skills and tool system](docs/AI_AGENT_TOOLS_AND_SKILLS.md)
- [Compose interaction design](docs/AI_AGENT_UI.md)
- [Development roadmap](docs/AI_AGENT_ROADMAP.md)

## Current implementation status

The initial public Kotlin/JVM contracts are in `:ai-agent:api` and `:ai-agent:provider-api`. Model discovery is implemented in `:ai-agent:provider-discovery`; capability inference is in `:ai-agent:model-registry`; OpenAI Chat Completions and native Responses are implemented in `:ai-agent:provider-openai`; Anthropic Messages is implemented in `:ai-agent:provider-anthropic`; the native Gemini Developer API is implemented in `:ai-agent:provider-gemini`; Vertex AI Gemini has an independent adapter in `:ai-agent:provider-vertex`. Focused unit tests have been added for these adapters, but the current branch still requires a successful repository CI build before they can be treated as build-verified. OpenAI-compatible chat isolation is implemented in `:ai-agent:provider-compatible`; AES-GCM credential vault contracts and encrypted storage are implemented in `:ai-agent:credential`, with Android Keystore and AtomicFile integration in `:ai-agent:credential-android`. Generic single-flight OAuth token refresh and rotation persistence are implemented in the credential vault; Google OAuth authorization-code/PKCE exchange, refresh-token rotation, and host-JVM ADC integration are implemented in `:ai-agent:credential-google`; Vertex AI can consume host ADC through `GoogleAdcVertexAccessTokenProvider`. Provider-neutral chat domain models and the ChatRepository contract are implemented in ai-chat-model and ai-chat-storage, including streaming delta updates, paging, attachment metadata, search, and an in-memory test implementation. Room-backed Android persistence is implemented in ai-chat-storage-android with indexed conversation/message/attachment tables, transactional message updates and interrupted-stream recovery. Provenance-aware context assembly is implemented in ai-chat-context with output-token reservation, deduplication, privacy filtering and safe untrusted-content rendering. Provider-neutral chat generation is now implemented in `:ai-agent:chat-runtime`: it creates durable streaming assistant messages, maps text/reasoning/tool/usage events, applies context privacy and token budgets, persists terminal outcomes, and handles cancellation and incomplete provider streams. OpenAI Chat Completions, OpenAI Compatible and native Responses streams are now bridged into `:ai-agent:chat-runtime` by `:ai-agent:chat-provider-openai`, with text/reasoning/tool/usage/completion mapping and protocol-specific request construction. The Anthropic Messages gateway bridge is implemented in `:ai-agent:chat-provider-anthropic`; the Gemini Developer API bridge is implemented in `:ai-agent:chat-provider-gemini`; the Vertex AI Gemini bridge is implemented independently in `:ai-agent:chat-provider-vertex`. The initial bounded Agent execution loop is implemented in `:ai-agent:agent-runtime`, including registry/schema checks, permission-profile evaluation, explicit capability grants, approval wait, bounded tool execution, sequenced run events and pause/resume/cancel controls. Its current in-memory run store is test/preview-only; durable persistence/recovery, production policy implementations, planner/evaluator and Android/Compose authorization UI remain pending. The chat request contract now carries provider-neutral JSON Schema tool declarations and NONE/AUTO/REQUIRED choice semantics; OpenAI Chat Completions/Responses, Anthropic Messages, Gemini Developer API and Vertex AI gateways map these declarations into native provider payloads. Agent Runtime advertises registered INLINE tools and still enforces schema validation, permission decisions, explicit capability grants and approval before execution.

## Provider implementation map

- [Legacy ChatAI behavior map](docs/AI_PROVIDER_LEGACY_BEHAVIOR_MAP.md)
- [Provider discovery and model catalog](ai-provider-discovery/README.md)
- [Model capability registry](ai-model-registry/README.md)
- [OpenAI Chat Completions and Responses adapters](ai-provider-openai/README.md)
- [OpenAI chat runtime bridge](ai-chat-provider-openai/README.md)
- [Anthropic chat runtime bridge](ai-chat-provider-anthropic/README.md)
- [Gemini Developer API chat runtime bridge](ai-chat-provider-gemini/README.md)
- [Vertex AI Gemini chat runtime bridge](ai-chat-provider-vertex/README.md)
- [Agent Runtime execution engine](ai-agent-runtime/README.md)
- [Anthropic Messages adapter](ai-provider-anthropic/README.md)
- [Gemini Developer API adapter](ai-provider-gemini/README.md)
- [Google OAuth and ADC credentials](ai-credential-google/README.md)
- [Vertex AI adapter](ai-provider-vertex/README.md)
- [Vertex host ADC bridge](ai-provider-vertex-adc/README.md)

## Non-goals

- Do not embed model weights or require a single model vendor.
- Do not make an LLM the authority for permission checks.
- Do not run arbitrary model-generated shell text directly in the Android host process.
- Do not place provider secrets in prompts, tool outputs, logs or persisted run events.
- Do not couple core agent execution to Compose, Activity, ViewModel or a specific chat screen.


## Native Compose UI

The `:ai-agent:ui` module (`AI Agent/ai-agent-ui`) contains the embedded Material 3 Agent Workbench presentation layer. It depends on presentation contracts and Compose only; the IDE host owns runtime sessions, provider gateways, workspace adapters, and permission policy. See [ai-agent-ui/README.md](ai-agent-ui/README.md) for the current compact chat slice and host integration boundary.
