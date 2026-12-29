## Implemented modules

| Module | Responsibility | Runtime boundary |
|---|---|---|
| `:ai-agent:api` | Stable run, event, tool, permission and model gateway contracts | Pure Kotlin/JVM |
| `:ai-agent:agent-runtime` | Bounded model/tool loop, permission gate, approvals, run events and persistence SPI | Pure Kotlin/JVM |
| `:ai-agent:planner` | Validated planning and evidence-based evaluation SPIs | Pure Kotlin/JVM |
| `:ai-agent:provider-api` | Provider profiles, protocol, model discovery and credential resolver contracts | Pure Kotlin/JVM |
| `:ai-agent:credential` | Opaque credential references, AES-GCM vault and refresh resolver | Pure Kotlin/JVM |
| `:ai-agent:credential-android` | Android Keystore key management and AtomicFile ciphertext persistence | Android library |
| `:ai-agent:credential-google` | Google OAuth PKCE/token exchange, refresh-token rotation and host ADC | Host JVM only |
| `:ai-agent:provider-vertex-adc` | Host-only bridge from Google ADC to Vertex token SPI | Host JVM only |
| `:ai-agent:provider-discovery` | Provider model discovery and catalog synchronization | Kotlin/JVM |
| `:ai-agent:model-registry` | Provider-neutral model capability registry | Kotlin/JVM |
| `:ai-agent:provider-openai` | Native OpenAI Chat Completions and Responses | Kotlin/JVM |
| `:ai-agent:provider-compatible` | Third-party OpenAI-compatible Chat Completions | Kotlin/JVM |
| `:ai-agent:provider-anthropic` | Native Anthropic Messages | Kotlin/JVM |
| `:ai-agent:provider-gemini` | Gemini Developer API GenerateContent | Kotlin/JVM |
| `:ai-agent:provider-vertex` | Vertex AI Gemini GenerateContent and OAuth token boundary | Kotlin/JVM |
| `:ai-agent:chat-model` | Conversation, message parts, lifecycle, usage, attachment and paging models | Pure Kotlin/JVM |
| `:ai-agent:chat-storage` | Chat repository contract and deterministic in-memory implementation | Pure Kotlin/JVM |
| `:ai-agent:chat-storage-android` | Room database, indexed entities/DAOs, transactional repository and interrupted-stream recovery | Android library |
| `:ai-agent:chat-context` | Provenance-aware context selection, privacy filtering, token budgets, deduplication and safe rendering | Pure Kotlin/JVM |
| `:ai-agent:chat-runtime` | Provider-neutral streaming generation, tool declaration/choice contracts, message persistence, cancellation and failure recovery | Pure Kotlin/JVM |
| `:ai-agent:chat-provider-openai` | OpenAI Chat Completions and Responses gateway bridges into chat runtime | Pure Kotlin/JVM |
| `:ai-agent:chat-provider-anthropic` | Anthropic Messages gateway bridge into chat runtime | Pure Kotlin/JVM |
| `:ai-agent:chat-provider-gemini` | Gemini Developer API GenerateContent gateway bridge into chat runtime | Pure Kotlin/JVM |
| `:ai-agent:chat-provider-vertex` | Vertex AI Gemini GenerateContent gateway bridge with independent Vertex OAuth transport | Pure Kotlin/JVM |

## Target modules

| Module | Responsibility | Runtime boundary |
|---|---|---|
| `:ai-agent:core` | Higher-level run coordination, durable recovery policy and orchestration | Kotlin/JVM |
| `:ai-agent:planner` | Plan representation, decomposition and replanning | Kotlin/JVM |
| `:ai-agent:ui` | Compose chat, task plan, tool timeline, diff approval and run controls | Android UI |

## Dependency rules

1. Provider-neutral chat models must not depend on Android, Compose, a provider adapter or a database.
2. Chat storage contracts depend on chat models only; database engines are implementation details behind the repository.
3. Provider adapters depend inward on public contracts; core does not depend on a specific provider. Credential implementations stay behind opaque references.
4. Tool adapters depend on public APIs of target ZeroStudio subsystems and must not reach into Activity or UI internals.
5. UI depends on facade/state contracts and must not own execution or process lifecycles.
6. Terminal Runtime remains the authoritative Linux command/session owner.
7. Avoid empty placeholder modules; create modules when their API, ownership, tests and independent build boundary are justified.

## Existing subsystem integration

- `:core:chatai:ai`: behavioral reference only; do not copy/move sources or add it as a dependency of the new Agent runtime.
- `:core:chatai:app`: migrate or bridge chat orchestration and message UI gradually; Agent core must not depend on it.
- `:modules:zero-mcp-server` and existing MCP client support: adapt MCP tools into the unified tool registry.
- `:terminal:runtime`: authoritative Linux command/session owner.
- `:editor-core:editor-api`, `:editor-core:editor-lsp`: editor and language-service tools.
- `:gradle-tooling`: Gradle sync, task, model and diagnostics tools.
- `:core:git`: Git operations and diff/status integration.
