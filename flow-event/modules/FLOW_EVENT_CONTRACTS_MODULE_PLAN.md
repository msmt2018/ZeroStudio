# Flow Event Contracts — Detailed Module Plan & Source Map

> Status: DESIGN ONLY. This document defines the next independent module after Core. It does not claim that files exist or that the design has been implemented or verified.
> Target project: `msmt2018/ZeroStudio`
> Development branch: `feat/flow-event-production`; continue the existing PR #631.
> Owner module: `:flow-event:flow-event-contracts`
> Package root: `com.zerostudio.idea.flow.event.contracts`
> Dependency: `:flow-event:flow-event-core` only. No Android, Compose, editor implementation, repository, database, or runtime dependency.

## 1. Purpose and module boundary

Contracts defines stable, typed domain vocabulary shared by producers and consumers across ZeroStudio. It describes **what happened / what state is represented**, not how an event is delivered.

It must support IDE-wide domains (interaction, workspace/project, editor/document, filesystem, build, terminal, debugger, network, storage, settings, plugins, LSP, Git, search/index, AI/agent, security/permissions, preview/WebView/design, lifecycle/resources, collaboration/sync) while preserving domain-specific meaning and avoiding a monolithic global event namespace.

Contracts MUST NOT:
- implement or instantiate an EventHub, bus, Flow, Channel, registry, dispatcher, subscription, lifecycle collector, retry loop, or persistence engine;
- depend on Android classes (Activity, Context, LifecycleOwner), Compose, Sora editor, Gradle runtime, terminal PTY, Git implementation, database implementation, or AI provider SDKs;
- declare UI widget click callbacks as global events when local callbacks suffice;
- publish credentials, tokens, private keys, passwords, raw auth headers, or unnecessarily large payloads;
- promise delivery, ordering, replay, durability, acknowledgement, or processing completion. Those are Core/Runtime policy and are not implied by a contract type.

Domain contracts may be used over Core typed streams, StateFlow/Repository interfaces, IPC adapters, test fakes, or future transports; such use does not turn this module into a transport abstraction.

## 2. Contract design rules

### 2.1 Event and state distinction
- Events are immutable facts or requests with explicit names: past-tense facts (e.g. `WorkspaceOpened`) and intent/request types (e.g. `BuildRequested`) must not be conflated.
- State types represent current snapshots and may be exposed by owning stores/repositories; contracts alone do not own mutable state.
- Progress is a snapshot/event with explicit operation identity and normalized progress semantics; it must not be modeled as a stream of ambiguous integers.
- Result types carry terminal outcome explicitly (completed/failed/cancelled), with typed failure summaries where safe. Cancellation is not silently mapped to failure.

### 2.2 Identity, provenance, correlation
- Reuse Core's canonical identity types when their semantics fit. Do not define competing EventId/EventSequence types.
- Domain identity wrappers (WorkspaceId, ProjectId, DocumentId, EditorInstanceId, ResourceId, TaskId, SessionId, PluginId, RequestId) must be opaque/value-based, immutable, equality-safe, serializable only if an explicit serializer strategy is selected.
- Event payloads may include source/actor identity, correlationId, causationId, operationId, and domain revision when needed. Do not add a universal envelope duplicating Core metadata.
- IDs are not secrets or access-control tokens. Scope membership does not authorize an operation.

### 2.3 Payload and compatibility
- Payloads must be immutable and bounded. Large output, document bodies, complete symbol indexes, screenshots, heap dumps, logs, or transfer chunks belong in an owning resource/stream API; contracts carry handles, ranges, summaries, or bounded deltas.
- Public contracts should prefer stable primitive/value fields and explicit enums/sealed types over implementation classes.
- Avoid exposing internal library types (Gradle internal models, PSI, Sora classes, Android framework objects).
- Version fields are required only where an evolving wire/document protocol needs them; do not mechanically put a version property on every event.
- Additive evolution: new optional/defaulted fields or new event types where source/binary compatibility permits; never silently change units, nullability, identity meaning, or event semantics. Breaking changes require migration notes and compatibility tests.
- Timestamps use a documented clock domain; monotonic durations and wall-clock timestamps must not be mixed.

### 2.4 Naming and organization
- Event types use domain-qualified package folders and descriptive nouns/verbs; avoid catch-all `MiscEvents`, `GlobalEvent`, and untyped string topic names.
- One file groups a cohesive contract family; file splitting is guided by public API ownership, not arbitrary event count.
- Event types should be small data classes or sealed hierarchies. Sealed hierarchies are used only when the set is intentionally closed.
- Do not use mutable collections in public payloads; defensively copy at construction boundaries if a collection can be mutated externally.

## 3. Detailed source map (planned files)

All paths below are planned, not current source inventory.

```text
flow-event/flow-event-contracts/
├── build.gradle.kts
├── README.md
└── src/
    ├── main/kotlin/com/zerostudio/idea/flow/event/contracts/
    │   ├── common/
    │   │   ├── WorkspaceId.kt
    │   │   ├── ProjectId.kt
    │   │   ├── DocumentId.kt
    │   │   ├── EditorInstanceId.kt
    │   │   ├── ResourceId.kt
    │   │   ├── TaskId.kt
    │   │   ├── SessionId.kt
    │   │   ├── PluginId.kt
    │   │   └── RequestId.kt
    │   ├── interaction/
    │   │   ├── UiInteractionEvents.kt
    │   │   ├── NavigationEvents.kt
    │   │   ├── WindowEvents.kt
    │   │   ├── DialogEvents.kt
    │   │   ├── TabEvents.kt
    │   │   └── PanelEvents.kt
    │   ├── editor/
    │   │   ├── DocumentEvents.kt
    │   │   ├── DocumentState.kt
    │   │   ├── DocumentChange.kt
    │   │   ├── CursorEvents.kt
    │   │   ├── SelectionEvents.kt
    │   │   └── EditorLifecycleEvents.kt
    │   ├── file/
    │   │   ├── FileEvents.kt
    │   │   ├── FileOperationEvents.kt
    │   │   └── FileMetadata.kt
    │   ├── filetree/
    │   │   ├── FileTreeEvents.kt
    │   │   ├── FileTreeState.kt
    │   │   └── FileTreeRefreshEvents.kt
    │   ├── workspace/
    │   │   ├── WorkspaceEvents.kt
    │   │   └── WorkspaceState.kt
    │   ├── project/
    │   │   ├── ProjectEvents.kt
    │   │   ├── ProjectState.kt
    │   │   └── ModuleEvents.kt
    │   ├── build/
    │   │   ├── GradleEvents.kt
    │   │   ├── BuildEvents.kt
    │   │   ├── CompilationEvents.kt
    │   │   ├── BuildState.kt
    │   │   ├── BuildProgress.kt
    │   │   └── ArtifactEvents.kt
    │   ├── terminal/
    │   │   ├── TerminalEvents.kt
    │   │   ├── TerminalState.kt
    │   │   ├── TerminalOutput.kt
    │   │   ├── CommandEvents.kt
    │   │   ├── PtyEvents.kt
    │   │   └── DeviceBridgeEvents.kt
    │   ├── debugger/
    │   │   ├── DebuggerEvents.kt
    │   │   ├── DebuggerState.kt
    │   │   ├── BreakpointEvents.kt
    │   │   ├── RuntimeEvents.kt
    │   │   └── ProfilerEvents.kt
    │   ├── network/
    │   │   ├── NetworkEvents.kt
    │   │   ├── HttpEvents.kt
    │   │   └── TransferEvents.kt
    │   ├── storage/
    │   │   ├── DatabaseEvents.kt
    │   │   ├── StorageEvents.kt
    │   │   ├── CacheEvents.kt
    │   │   ├── PersistenceEvents.kt
    │   │   └── SnapshotEvents.kt
    │   ├── settings/
    │   │   ├── SettingsEvents.kt
    │   │   ├── SettingsState.kt
    │   │   └── ThemeEvents.kt
    │   ├── plugin/
    │   │   ├── PluginEvents.kt
    │   │   ├── ExtensionEvents.kt
    │   │   └── ServiceEvents.kt
    │   ├── lsp/
    │   │   ├── LanguageServerEvents.kt
    │   │   ├── LanguageRequestEvents.kt
    │   │   ├── LanguageResultEvents.kt
    │   │   └── DiagnosticEvents.kt
    │   ├── git/
    │   │   ├── GitRepositoryEvents.kt
    │   │   ├── GitOperationEvents.kt
    │   │   └── GitStatusEvents.kt
    │   ├── search/
    │   │   ├── SearchEvents.kt
    │   │   ├── IndexEvents.kt
    │   │   └── SymbolEvents.kt
    │   ├── ai/
    │   │   ├── ConversationEvents.kt
    │   │   ├── AgentEvents.kt
    │   │   └── ToolCallEvents.kt
    │   ├── security/
    │   │   ├── NotificationEvents.kt
    │   │   ├── PermissionEvents.kt
    │   │   ├── AuthenticationEvents.kt
    │   │   └── SecurityEvents.kt
    │   ├── preview/
    │   │   ├── PreviewEvents.kt
    │   │   ├── WebViewEvents.kt
    │   │   └── DesignEvents.kt
    │   ├── lifecycle/
    │   │   ├── ApplicationLifecycleEvents.kt
    │   │   └── ResourceLifecycleEvents.kt
    │   └── collaboration/
    │       ├── RemoteSessionEvents.kt
    │       ├── CollaborationEvents.kt
    │       └── SyncEvents.kt
    └── test/kotlin/com/zerostudio/idea/flow/event/contracts/
        ├── common/DomainIdContractTest.kt
        ├── common/DomainIdValidationTest.kt
        ├── interaction/InteractionContractTest.kt
        ├── editor/DocumentContractTest.kt
        ├── file/FileContractTest.kt
        ├── filetree/FileTreeContractTest.kt
        ├── workspace/WorkspaceContractTest.kt
        ├── project/ProjectContractTest.kt
        ├── build/BuildContractTest.kt
        ├── terminal/TerminalContractTest.kt
        ├── debugger/DebuggerContractTest.kt
        ├── network/NetworkContractTest.kt
        ├── storage/StorageContractTest.kt
        ├── settings/SettingsContractTest.kt
        ├── plugin/PluginContractTest.kt
        ├── lsp/LanguageContractTest.kt
        ├── git/GitContractTest.kt
        ├── search/SearchContractTest.kt
        ├── ai/AiContractTest.kt
        ├── security/SecurityContractTest.kt
        ├── preview/PreviewContractTest.kt
        ├── lifecycle/LifecycleContractTest.kt
        └── collaboration/CollaborationContractTest.kt
```

## 4. File-level responsibility matrix

| Package | Contract responsibility | Important constraints |
|---|---|---|
| common | Stable domain IDs and shared lightweight references | No competing Core EventId/sequence; validate blank/invalid identifiers consistently |
| interaction | Cross-component navigation/window/tab/panel intents and facts | Local gestures/clicks remain callbacks unless cross-domain coordination is needed |
| editor | Document lifecycle, revision/change summary, cursor/selection and editor instance facts | Full document text and edit journal mechanics remain in editor module |
| file/filetree | Filesystem facts, operation outcomes, metadata summaries, tree refresh deltas | No File/Document full content or platform file handles in common contract |
| workspace/project | Workspace/project/module lifecycle and snapshots | State source of truth remains owning repository/store |
| build | Gradle sync/build/task/compilation/artifact status and progress | No Gradle internal classes; process control is Runtime/Build executor |
| terminal | Terminal/session/command lifecycle, bounded output chunks and PTY/device bridge facts | Output chunk limits/encoding explicitly documented; sensitive command content policy |
| debugger | Debug state, breakpoints, runtime exceptions and profiling summaries | High-frequency samples aggregate; avoid exposing implementation-specific debugger objects |
| network | Connectivity/request/transfer lifecycle with correlation IDs | Redact credentials and sensitive URLs/query parameters |
| storage | DB/storage/cache/persistence/snapshot outcomes | Event notifications do not imply transaction semantics |
| settings | Preference/config/theme changes and current-state snapshots | Avoid duplicating preference storage |
| plugin | Plugin/extension/service lifecycle and capability change | Contracts must not retain plugin classloader-bound instances |
| lsp | Server lifecycle, request/result, diagnostics and document version references | requestId/documentVersion pairing; stale-result policy documented |
| git | Repository/status/branch and operation outcome | No internal Git library objects; redact remote credential data |
| search | Search/index/symbol lifecycle and incremental result metadata | Large result sets paged or resource-referenced |
| ai | Conversation/message/agent/tool call states | Correlation and approval identity; redact prompt/context secrets |
| security | Notifications, permission/auth outcomes and trust changes | Never include tokens/passwords/private keys |
| preview | Preview/WebView/design state and bounded messages | Platform WebView objects remain in adapter |
| lifecycle | Application/resource lifecycle facts | Lifecycle owners/Context are never payloads |
| collaboration | Remote session/presence/document sync facts | Actor identity, revision and conflict references explicit; no implicit CRDT guarantee |

## 5. Gradle and dependency design

- Kotlin/JVM module aligned with Core's existing convention and repository Version Catalog.
- Export only Core API elements genuinely referenced by public contracts. Prefer contract-only types if no Core class is needed; do not force a dependency merely to inherit an Event marker.
- Keep serialization opt-in: select kotlinx.serialization only if repository catalog and cross-module consumers require stable wire payloads. Do not add JSON serialization as an assumed universal contract.
- No Android plugin, Android SDK configuration, Compose BOM, Lifecycle dependencies, or application plugin.
- Include module in settings only after its complete source + tests + documentation are ready for a buildable module.
- Dependency graph must remain acyclic: contracts -> core; core must not depend back on contracts.

## 6. Test strategy and acceptance gates

### Contract tests
- ID equality/hash/validation, copy semantics and prohibited blank identifiers.
- Event field semantics: IDs, source, operation/correlation identifiers, document versions, units, bounds.
- State vs event distinctions and terminal outcome representation.
- Payload immutability or defensive copying where collections are accepted.
- Compatibility checks for public event names/fields; no accidental semantic changes.
- Sensitive-field audit: credentials are absent from payload models; logs/toString are not allowed to leak secret material.
- Domain-level tests for every source-map package, with tests based on contracts rather than implementation details.
- Kotlin/JVM compile, unit test, API surface review, Gradle dependency verification, and whole-repository module dependency checks.

### Acceptance gates
1. Every public contract has KDoc specifying meaning, units, nullability, identity/correlation, and any bounds.
2. Every event is categorized as fact, request, progress, state snapshot, or terminal result.
3. No Android/platform/provider/internal implementation type leaks into public API.
4. No duplicate identity types or universal envelope duplication.
5. Tests compile and run on the exact branch HEAD; report CI evidence by SHA/run.
6. README and parent DEVELOPMENT_PLAN source map accurately reflect files and status.
7. No business producer migration is performed until Core and Contracts pass required CI.
8. Mark the module complete only after code review and CI—not by source-file presence.

## 7. Implementation sequencing (within this module)

1. Establish module Gradle wiring and package conventions; verify Core's canonical identity and Event marker APIs first.
2. Implement common domain IDs and tests.
3. Implement contracts in dependency-neutral domains first: workspace/project/file/filetree/settings/lifecycle.
4. Implement operation-heavy domains: build/terminal/network/storage/git/search/plugin.
5. Implement editor/LSP/debugger/AI/security/preview/collaboration contracts with domain-specific version/correlation and payload constraints.
6. Review API surface, serialization choices, toString/secret exposure, event-vs-state/request classification.
7. Add full test coverage and README examples that are contract illustrations only (no demo application).
8. Wire module into Gradle, execute targeted tests/check and downstream compile checks.
9. Update the parent source map and status table with actual files and exact CI evidence.

## 8. Risks and open decisions

- **Core API compatibility:** Core may have overlapping Event metadata/identity declarations; Contracts must not cement a duplicate or unresolved API.
- **Scope taxonomy:** Domain IDs are identifiers, not scope authorization. Runtime will define scope tree and matcher separately.
- **Serialization:** Avoid selecting a serialization format before real consumer needs and version policy are established.
- **Event explosion:** Domain map is broad but event families must be justified by producer/consumer scenarios; don't implement every listed noun as a separate event prematurely.
- **Ordering/reliability:** Contracts declare semantics, Core/Runtime enforce delivery behavior; no implicit exactly-once or durable delivery.
- **Privacy:** payload schemas and diagnostic output need redaction policy before AI, security, network and terminal events are wired.
- **Legacy migration:** there is no `flow-event-compat` module. Old EventBus callers are migrated directly by owning feature modules under the parent plan's audited migration procedure.

## 9. Definition of done

Contracts is done only when the module is buildable, all contract source files and tests are reviewed, public API and compatibility semantics are documented, module dependency constraints are verified, downstream consumers compile, exact-head CI is green, and the parent plan/source map is updated with actual implementation status. Design-only checklist completion is not implementation completion.


## 10. Parent-plan audit additions — expanded contract coverage

The parent `flow-event/DEVELOPMENT_PLAN.md` review identified application-wide scenarios not yet represented as explicit Contracts source families. These remain conditional on a repository producer/consumer audit; do not generate empty event classes simply to fill this map.

### Additional planned contract packages

```text
account/
  AccountEvents.kt
  AccountState.kt
  SessionEvents.kt
operation/
  OperationEvents.kt
  OperationState.kt
  OperationProgress.kt
  OperationOutcome.kt
resource/
  ResourceLeaseEvents.kt
  ResourceAvailabilityEvents.kt
configuration/
  ConfigurationEvents.kt
  FeatureFlagEvents.kt
  RuntimeModeEvents.kt
telemetry/
  AuditEvents.kt
  TelemetryConsentEvents.kt
system/
  SystemPressureEvents.kt
  AppModeEvents.kt
messaging/
  InAppNotificationEvents.kt
```

### Contract scenario requirements

- **Account/session/tenant switching:** stable non-secret IDs, account/workspace context and session lifecycle; never carry authentication credentials or tokens.
- **Long-running operation/workflow:** operationId, requested/queued/running/paused/resume/cancel-requested/cancelled/completed/failed/partial outcome; step/compensation details only if an actual workflow owner defines them. Event notifications do not themselves implement a saga engine.
- **Resource lifecycle:** lease/resource identity, owner reference, acquire/release/unavailable/recreated; event contract is not a substitute for the resource's close/dispose interface.
- **Configuration/feature flag/runtime mode:** config revision, source and validation result; state snapshot is owned by configuration store. Avoid mutable global event-driven config with unclear atomicity.
- **Audit/telemetry consent:** explicit consent and sanitized audit facts; telemetry must not be coupled to business delivery and payloads must be minimized/redacted.
- **System pressure/app mode:** low-memory/storage, foreground/background, degraded/safe/developer mode; rates and thresholds must be documented and platform values normalized.
- **In-app notification:** action intent and notification state only if durable notification owner exists; event delivery must not imply persistence/read receipt.
- **Cross-cutting identity:** when necessary, use stable account/session/window/operation identity, but do not add a universal metadata envelope duplicating Core EventMetadata.
- **Command vs query vs event:** commands express intent and have an owner/terminal outcome; queries use direct suspend/Repository APIs unless a real asynchronous correlation pattern is justified; events express immutable facts. Contracts cannot make a command's execution successful merely because the request event was admitted.
- **Request/response:** RequestId alone is not a request coordinator. Define timeout, cancellation, late response, stale response, single completion and result typing in Runtime; Contracts may define request/result payload types only after Core/Runtime API review.
- **Multi-process/offline:** schema version and stable IDs may make a payload serializable, but do not imply IPC, durable queue, replay, ACK or process-death recovery. These require explicit transport/storage adapters and separate acceptance tests.

### Additional contract test map

```text
account/AccountContractTest.kt
operation/OperationContractTest.kt
resource/ResourceContractTest.kt
configuration/ConfigurationContractTest.kt
telemetry/TelemetryContractTest.kt
system/SystemContractTest.kt
messaging/NotificationContractTest.kt
compatibility/PublicContractEvolutionTest.kt
security/ContractPayloadRedactionTest.kt
```

Tests must assert semantics and safe payload shape, not delivery guarantees owned by Core/Runtime. Public contracts should have KDoc for lifecycle, identity, units, bounds, nullability, privacy and terminal outcomes. Each new family is added to the parent map and acceptance table only after concrete use cases are audited.


## 11. 全 18 业务域的 Contracts 源码地图

Contracts 只定义跨模块稳定共享的业务事实、状态快照、命令参数/结果类型（若确有异步协调需要），不实现事件投递和业务动作。按领域拆包，避免一个全局 Events.kt：

```text
flow-event-contracts/src/main/kotlin/com/zerostudio/idea/flow/event/contracts/
├── interaction/   InteractionEvents.kt, NavigationEvents.kt, WindowEvents.kt
├── editor/        DocumentLifecycleEvents.kt, EditorState.kt
├── filesystem/    FileSystemEvents.kt, FileOperationContracts.kt
├── workspace/     WorkspaceEvents.kt, ProjectEvents.kt, ModuleEvents.kt
├── build/         BuildEvents.kt, BuildState.kt, BuildOutcome.kt
├── terminal/      TerminalEvents.kt, SessionEvents.kt, CommandOutcome.kt
├── debugger/      DebugSessionEvents.kt, RuntimeFailureEvents.kt
├── network/       ConnectivityState.kt, TransferEvents.kt, RequestOutcome.kt
├── storage/       StorageEvents.kt, PersistenceOutcome.kt
├── settings/      ConfigurationEvents.kt, ThemeEvents.kt
├── plugin/        PluginLifecycleEvents.kt, CapabilityEvents.kt
├── lsp/           LanguageServerEvents.kt, LanguageRequestContracts.kt
├── git/           RepositoryEvents.kt, VcsOperationOutcome.kt
├── search/        SearchEvents.kt, IndexEvents.kt
├── ai/            ConversationEvents.kt, ToolCallContracts.kt, ApprovalEvents.kt
├── security/      PermissionEvents.kt, AuthenticationState.kt, TrustEvents.kt
├── preview/       PreviewEvents.kt, DesignState.kt
├── lifecycle/     ApplicationState.kt, ResourceEvents.kt
├── collaboration/ RemoteSessionEvents.kt, PresenceEvents.kt, SyncConflict.kt
├── account/       AccountEvents.kt, SessionEvents.kt
├── operation/     OperationEvents.kt, OperationOutcome.kt
├── resource/      ResourceLeaseEvents.kt
├── configuration/ FeatureFlagEvents.kt, RuntimeModeEvents.kt
├── telemetry/     AuditEvents.kt, TelemetryConsentEvents.kt
├── system/        SystemPressureEvents.kt, AppModeEvents.kt
└── messaging/     InAppNotificationEvents.kt
```

上图是候选职责归属。若现有仓库已有稳定契约，应复用/迁移而非复制；如果一个类型只被单一 feature 使用，则留在该 feature，不因地图存在就提升为公共 API。

## 12. 事件分类、身份与字段规范

每个公开类型必须在 KDoc 中标记以下类别之一：**Fact**（已发生事实）、**State snapshot**（当前状态）、**Command**（请求执行）、**Progress**（进度）、**Terminal outcome**（终态结果）。不得把命令请求误命名为已完成事实。

通用字段按真实需求选择，不做所有事件强制携带的巨型 envelope：
- 稳定业务 ID：document/project/repository/session/operation 等。
- correlation/request ID：只用于关联；超时、取消、late response 和 exactly-one completion 由 Runtime 协调器负责。
- revision/sequence：只在领域顺序有意义时提供；注明作用域、起点、单调性和单位。
- 时间：若需业务时间使用明确 UTC instant；性能耗时使用 monotonic clock，不能混用。
- payload：小型、不可变、边界明确；大结果使用分页 token/resource reference。
- 隐私：禁止 token/password/private key/完整 credential；AI prompt、文档正文、终端原始输出、HTTP header 默认不进入公共事件和日志。

## 13. 与其余七模块的协作合同

| 协作方 | Contracts 提供 | Contracts 不负责 |
|---|---|---|
| Core | 只使用 Core 稳定的 Event/Topic/ID API（若确实需要） | 投递、缓冲、背压、取消 |
| Android | 可供 adapter 发布的纯 Kotlin 状态/事实 | Activity/Context/Intent/Uri 平台对象 |
| Editor | Document/Workspace 业务身份和粗粒度事实 | 高频 delta、revision gate、Journal 算法 |
| Runtime | 事件类型、命令结果、operation 状态名 | Domain/Scope/handler 生命周期、request timeout |
| Testing | 可断言的稳定字段与语义 | Fake bus/clock/collector 实现 |
| Benchmark | 轻量 payload/事件类型样本 | 性能数据和测量结论 |
| Diagnostics | 可安全观测的 ID/状态语义 | tracing backend、metrics 和泄漏扫描 |

## 14. 实施分批与验收

1. **契约审计**：对 18 域逐个记录 producer、consumer、现有类型、线程/生命周期、调用频率、payload 大小、失败终态、隐私分类；没有双端证据的候选类型不实现。
2. **基础域**：workspace/project/file/settings/lifecycle；先确定 ID、状态快照和事实边界。
3. **操作域**：build/terminal/network/storage/git/search；明确 operationId、progress、terminal outcome 和取消语义。
4. **复杂域**：editor/LSP/debugger/plugin/AI/security/preview/collaboration；增加 revision、correlation、redaction、stale result 和冲突字段。
5. **扩展域**：account/operation/resource/configuration/telemetry/system/messaging；只在真实调用点审计支持时实现。
6. **公共 API 审查**：重复 ID、重复 envelope、序列化承诺、二进制兼容、toString/log 泄漏和平台类型泄漏。
7. **验证**：Kotlin/JVM compile/test、API surface、dependency graph、consumer compile、exact-head CI；同步父计划的逐文件状态。

不得在 Contracts 阶段宣称 IPC、持久化、离线补发、ACK、Exactly-once、CRDT 或业务命令执行已具备。