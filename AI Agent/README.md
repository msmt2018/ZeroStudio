# ZeroStudio AI Agent Platform

ZeroStudio AI Agent is the project-owned agentic development platform. It is not a replacement chat screen and it is not a second copy of the existing model-provider stack. It adds the planning, tool execution, workspace understanding, policy enforcement, skill, orchestration and developer interaction layers required for reliable autonomous engineering workflows.

## Product goals

- Support model providers and model capabilities through adapters; reuse the existing `:core:chatai:ai` provider implementations where their contracts are suitable.
- Provide a deterministic agent run lifecycle: plan, execute, observe, evaluate, continue, request approval, cancel and finish.
- Unify native tools, MCP tools and future protocol adapters behind one tool contract.
- Make ZeroStudio project files, Editor/LSP, Git, Gradle Tooling, Android SDK/NDK, Debugger and Terminal Runtime available through capability-scoped tools.
- Execute Linux commands through `:terminal:runtime` sessions, never through an ad-hoc Android `sh` process.
- Treat workspace context, prompt injection, skills and memory as versioned inputs with provenance and budgets.
- Require explicit policy decisions for destructive, external, privileged or otherwise high-impact operations.
- Expose the same run and event model to Compose UI, automation and future headless clients.

## Existing project capabilities to reuse

The repository already contains model/provider contracts and OpenAI/Claude/Google integrations in `:core:chatai:ai`; chat orchestration and UI in `:core:chatai:app`; workspace tools in the ChatAI app; MCP support in ChatAI and `:modules:zero-mcp-server`; and the independent Terminal Runtime initiative. The Agent platform must adapt these capabilities behind its own API rather than copy provider clients or bind its core to the legacy ChatAI UI.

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

The first implementation slice establishes the public Kotlin/JVM API contracts in `:ai-agent:api`. The execution engine, provider adapters, tool registry, policy engine, persistence, Terminal Runtime adapter and Compose UI are subsequent implementation slices. A documented target module is not considered implemented until it has production code, tests and an integration path.

## Non-goals

- Do not embed model weights or require a single model vendor.
- Do not make an LLM the authority for permission checks.
- Do not run arbitrary model-generated shell text directly in the Android host process.
- Do not place provider secrets in prompts, tool outputs, logs or persisted run events.
- Do not couple core agent execution to Compose, Activity, ViewModel or a specific chat screen.
