# Legacy ChatAI → AI Agent Migration Ledger

This ledger is an implementation inventory, not a completion claim. Source paths below were enumerated from the `feat/ai-agent-platform` tree at commit `3d1dbf6aa29d1e1a11246226a3500c1ac2a043b5`. The tree query was truncated by GitHub's recursive-tree response, so the counts are scoped to the returned tree and must be refreshed when the inventory is regenerated.

## Source inventory

The filtered legacy inventory contains 747 Kotlin, Java, Gradle Kotlin DSL, XML, JSON, TOML, and Markdown files under `core/chatai/`. This includes application UI, database schemas, build configuration, and repository tooling; it is not a count of 747 AI runtime source files.

| Capability | Verified legacy source anchors | New target | Status at inspected HEAD |
|---|---|---|---|
| Provider-neutral message model | `core/chatai/ai/src/main/java/me/rerere/ai/core/{MessageRole,Reasoning,Tool,Usage}.kt` | `:ai-agent:provider-api`, `:ai-agent:chat-model` | Partial; new contracts exist, parity audit required |
| Provider implementations | `core/chatai/ai/src/main/java/me/rerere/ai/provider/` and `providers/` | `:ai-agent:provider-*` | Partial; OpenAI, Responses, Anthropic, Gemini, Vertex and compatible providers exist; behavior matrix still required |
| Provider utilities | `core/chatai/ai/src/main/java/me/rerere/ai/util/{ErrorParser,FileEncoder,Json,KeyRoulette,Request,SSE,Serializer}.kt` | Provider API/transport modules | Incomplete; shared transport and event semantics need verification |
| Model registry | `core/chatai/ai/src/main/java/me/rerere/ai/registry/{ModelDsl,ModelRegistry}.kt` | `:ai-agent:model-registry`, `:ai-agent:provider-discovery` | Partial |
| Generation orchestration | `core/chatai/app/src/main/java/me/rerere/rikkahub/data/ai/{GenerationHandler,GenerationPrompts}.kt` | `:ai-agent:chat-runtime`, `:ai-agent:agent-runtime` | Partial; feature-by-feature mapping required |
| MCP configuration and manager | `core/chatai/app/src/main/java/me/rerere/rikkahub/data/ai/mcp/{McpConfig,McpManager,McpStatus}.kt` | `:ai-agent:mcp` | SDK-backed client and manager implemented; lifecycle parity incomplete |
| MCP transports | `core/chatai/app/src/main/java/me/rerere/rikkahub/data/ai/mcp/transport/{SseClientTransport,StreamableHttpClientTransport}.kt` | `:ai-agent:mcp` transport adapters | Legacy transport files are commented-out source; use the maintained MCP SDK transport implementations rather than treating these files as active code |
| Built-in tools | `core/chatai/app/src/main/java/me/rerere/rikkahub/data/ai/tools/` | `:ai-agent:api`, `:ai-agent:tooling`, application adapters | Partial; tool registry and editor tools exist, full source inventory and parity tests pending |
| Skills | `core/chatai/app/src/main/java/me/rerere/rikkahub/data/files/{SkillManager,SkillPaths}.kt`, `data/ai/tools/SkillsTools.kt` | `:ai-agent:skills` | Missing at inspected HEAD |
| Context and prompt transforms | `data/ai/GenerationPrompts.kt`, `data/ai/transformers/`, `:ai-agent:chat-context` | `:ai-agent:context` / `:ai-agent:chat-context` | Partial; token accounting, provenance, privacy and hostile-content isolation need parity work |
| Memory | `data/ai/tools/MemoryTools.kt`, `data/db/{dao/MemoryDAO.kt,entity/MemoryEntity.kt}`, `data/repository/MemoryRepository.kt` | Agent memory subsystem | Missing/partial; legacy persistence must be mapped without importing the legacy app runtime |
| Search | `data/ai/tools/SearchTools.kt` and provider-related settings | Search extension SPI | Missing at inspected HEAD |
| Document and image processing | `data/files/FilesManager.kt`, `data/ai/transformers/{Base64ImageToLocalFileTransformer,DocumentAsPromptTransformer,OcrTransformer}.kt` | Context attachments and document adapters | Partial; workspace files must use `:core:projects`, not a second project filesystem |
| Speech | `core/chatai/speech/src/main/java/me/rerere/{asr,tts}/` | Speech provider modules | Missing at inspected HEAD |
| Conversation/session lifecycle | `data/db/{dao/ConversationDAO,dao/MessageNodeDAO}.kt`, `service/{ChatService,ConversationSession}.kt` | Agent session/runtime/storage | Partial; different IDE run semantics require explicit mapping |
| Settings and import/export | `data/datastore/`, `data/sync/importer/`, `data/export/` | Agent settings and migration adapters | Not yet inventoried in detail |

## Licensing and reuse gate

`core/chatai/LICENSE` declares a segmented dual-licensing policy: AGPL-3.0 is offered only for the stated non-commercial, personal/educational/research, or at-most-10-user conditions; other uses require a commercial license. Before copying any legacy implementation, record the applicable authorization and preserve all required notices. Where direct reuse is not authorized or technically appropriate, implement protocol-compatible behavior from public specifications and independently authored code. The repository's root license does not by itself remove the additional terms stated by the legacy subtree.

## Migration acceptance contract

Every migrated feature must record:
- Exact legacy source files and the behavior observed in those files.
- Target module, public contracts, adapters, and host integration points.
- Feature, protocol, lifecycle, error, cancellation, and persistence parity.
- Unit tests, integration tests, protocol fixtures, and dependency-boundary tests.
- Licensing disposition: `reuse-authorized`, `independent-implementation`, or `not-applicable`.

## Architecture constraints

- New Agent runtime modules must not depend on `:core:chatai` or legacy ChatAI app packages.
- Workspace listing, file reads, search, writes, and document identity must use the existing `:core:projects` APIs. Do not migrate the legacy Workspace file manager as a second filesystem.
- Provider protocol details remain in provider adapters; shared transport, event sequencing, capability negotiation, credentials, and cancellation belong in reusable protocol infrastructure.
- MCP servers are external protocol peers. Their tools must be adapted to the Agent Tool SPI, but MCP resources and prompts remain first-class MCP operations.
- Skill manifests and package lifecycle are separate from prompt text and separate from MCP server configuration.

## Current implementation batch

The first target slice is `:ai-agent:mcp`: serializable server configuration, typed connection status, a protocol connector SPI, a lifecycle-owning manager with reconcile/connect/disconnect/call operations, and tests for stale configuration, disabled servers, failures, and shutdown. The connector SPI deliberately isolates protocol SDK details so the transport adapter can be added without coupling Agent Core to the legacy app.

## SDK-backed MCP transport implementation

The new AI Agent MCP module now depends on the official MIT-licensed Kotlin MCP SDK 0.16.0 and the project Ktor CIO/SSE client engines. McpSdkProtocolConnector adapts the SDK client for Streamable HTTP, legacy SSE, and STDIO. Tool/resource/prompt catalog reads follow MCP cursors and reject repeated cursors or more than 1,000 pages. STDIO uses ProcessBuilder with an explicit argument vector and never invokes a shell. HTTP authorization is resolved from a credential reference at connection time; secrets are not persisted in serialized server config or state snapshots.

The SDK owns the protocol handshake, version negotiation, JSON-RPC framing, and request correlation. Remaining work includes manager-level reconnect/resume, resource subscriptions, notification/progress/log forwarding, task-augmented execution, approval-summary binding, and host application lifecycle wiring.