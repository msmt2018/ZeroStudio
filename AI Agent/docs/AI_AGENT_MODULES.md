# AI Agent Module Responsibilities

The root directory is `AI Agent/`. Gradle project paths use stable lowercase identifiers and explicit `projectDir` mappings so the human-facing folder name does not leak into Kotlin packages or project accessors.

## Target module map

| Module | Responsibility | Runtime boundary |
|---|---|---|
| `:ai-agent:api` | Stable run, event, tool, permission and model gateway contracts | Pure Kotlin/JVM |
| `:ai-agent:core` | Run coordinator, state machine, execution loop and cancellation | Kotlin/JVM |
| `:ai-agent:planner` | Plan representation, decomposition and replanning | Kotlin/JVM |
| `:ai-agent:models` | Provider-neutral model capability and request/response contracts | Kotlin/JVM |
| `:ai-agent:providers` | Provider-neutral adapter grouping in the target architecture | Android/JVM adapter boundary |
| `:ai-agent:credential` | Opaque credential references, AES-GCM vault and ProviderCredentialResolver bridge | Pure Kotlin/JVM |
| `:ai-agent:credential-android` | Android Keystore key management and AtomicFile ciphertext persistence | Android library |
| `:ai-agent:credential-google` | Google OAuth PKCE/token exchange, refresh-token rotation and host ADC | Host JVM only |
| `:ai-agent:provider-vertex-adc` | Host-only bridge from Google ADC to Vertex token SPI | Host JVM only |
| `:ai-agent:provider-openai` | Native OpenAI Chat Completions and Responses | Kotlin/JVM |
| `:ai-agent:provider-compatible` | Third-party OpenAI-compatible Chat Completions | Kotlin/JVM |
| `:ai-agent:provider-anthropic` | Native Anthropic Messages | Kotlin/JVM |
| `:ai-agent:provider-gemini` | Gemini Developer API GenerateContent | Kotlin/JVM |
| `:ai-agent:provider-vertex` | Vertex AI Gemini GenerateContent and OAuth token boundary | Kotlin/JVM |
| `:ai-agent:protocols` | MCP, OpenAI-compatible tool schema, provider streaming and future A2A adapters | Transport adapters |
| `:ai-agent:tools-api` | Tool descriptors, invocation/result contract and registry SPI | Pure Kotlin/JVM |
| `:ai-agent:tools-workspace` | Read/search/write/patch and project navigation tools | Workspace adapter |
| `:ai-agent:tools-terminal` | Terminal Runtime command/build/session tools | Terminal Runtime client only |
| `:ai-agent:tools-editor` | Editor, LSP, diagnostics, refactor and navigation tools | Editor API adapters |
| `:ai-agent:tools-gradle` | Gradle sync/model/task/test/diagnostic tools | Gradle Tooling adapters |
| `:ai-agent:tools-git` | Status, diff, branch, commit and review operations | Git API adapter |
| `:ai-agent:tools-debugger` | Breakpoint, stack, variable and debug session tools | Debugger API adapter |
| `:ai-agent:injection` | Context assembly, instruction layers, templates and provenance | Pure Kotlin/JVM |
| `:ai-agent:skills` | Skill manifest, discovery, validation, versioning and activation | Pure Kotlin/JVM |
| `:ai-agent:memory` | Run memory, project facts and retrieval policies | Storage adapter |
| `:ai-agent:workspace` | Workspace snapshots, ignore rules, file metadata and project graph | Project services adapter |
| `:ai-agent:indexing` | Symbol/file/chunk retrieval and hybrid ranking | Indexing API adapter |
| `:ai-agent:permissions` | Policy evaluation, approval requests and capability grants | Pure Kotlin/JVM |
| `:ai-agent:sandbox` | Execution isolation profiles and resource limits | Platform adapters |
| `:ai-agent:orchestration` | Delegation, specialist agents, concurrency and handoff | Agent core |
| `:ai-agent:observability` | Trace, audit, metrics, replay and redaction | Logging/event adapters |
| `:ai-agent:storage` | Conversation/run/plan/tool event persistence and migrations | Database adapter |
| `:ai-agent:ui` | Compose chat, task plan, tool timeline, diff approval and run controls | Android UI |
| `:ai-agent:testing` | Contract tests, tool simulators, replay and evaluation suites | Test only |

## Dependency rules

1. `:api` has no Android, Compose, provider SDK, MCP transport or terminal implementation dependency.
2. `:core` depends on `:api`, `:tools-api`, `:permissions` and small runtime SPIs only.
3. Provider and protocol modules depend inward on public contracts; core does not depend on a specific provider. Credential implementations stay behind opaque references and the ProviderCredentialResolver SPI; no provider profile stores secret material.
4. Tool adapters depend on the public API of the target ZeroStudio subsystem. They must not reach into Activity or UI internals.
5. `:ui` depends on facade/state contracts and must not own execution or process lifecycles.
6. `:sandbox` defines policy and adapter contracts; Terminal Runtime remains the owner of Linux process/session execution.
7. Avoid one-module-per-class or empty placeholder modules. Create a module when its API, ownership, tests and independent release/build boundary are justified.

## Existing subsystem integration

- `:core:chatai:ai`: reuse provider/model implementations through adapters; do not fork network clients.
- `:core:chatai:app`: migrate or bridge existing chat orchestration and message UI gradually; Agent core must not depend on this module.
- `:modules:zero-mcp-server` and existing MCP client support: adapt MCP tools into the unified tool registry.
- `:terminal:runtime`: authoritative Linux command/session owner.
- `:editor-core:editor-api`, `:editor-core:editor-lsp`: editor and language-service tools.
- `:gradle-tooling`: Gradle sync, task, model and diagnostics tools.
- `:core:git`: Git operations and diff/status integration.
