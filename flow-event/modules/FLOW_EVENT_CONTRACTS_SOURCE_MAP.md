# Flow Event Contracts — Source File Map

> Repository: \`msmt2018/ZeroStudio\`
>
> Module: \`:flow-event:flow-event-contracts\`
>
> Package root: \`com.zerostudio.idea.flow.event.contracts\`
>
> Baseline reviewed: 2026-12-15; main HEAD \`f29baf6b745d816a4e55c054bead59c2a4348a9c\`.
>
> Normative implementation plan: [FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./FLOW_EVENT_CONTRACTS_MODULE_PLAN.md).
>
> Parent architecture: [../DEVELOPMENT_PLAN.md](../DEVELOPMENT_PLAN.md).

## 1. How to read this map

| Marker | Meaning |
|---|---|
| \`[x]\` | File exists in the reviewed main source tree |
| \`[~]\` | File exists, but its API/domain integration/acceptance is incomplete or unverified |
| \`[+]\` | Conditional future file; create only when a real producer/consumer and independent responsibility justify it |
| \`[test]\` | Test source, not production API |

A checked file means only that the file exists. It does not mean the domain is integrated, tests passed, API is final or the module is production-accepted.

## 2. Module and dependency position

\`\`\`text
ZeroStudio/
└── flow-event/
    ├── flow-event-core/             # Core Event / Topic / Envelope / Scope / delivery API
    ├── flow-event-contracts/         # This module: domain vocabulary only
    ├── flow-event-runtime/           # Hub / Domain / Scope ownership and coordination
    ├── flow-event-editor/             # Future standalone editor event module, if approved
    ├── flow-event-android/            # Lifecycle / callback / Compose platform adapters
    ├── flow-event-testing/            # Isolated test support
    ├── flow-event-benchmark/          # Isolated benchmarks
    └── flow-event-diagnostics/        # Isolated diagnostics
\`\`\`

Current Contracts Gradle dependencies:

\`\`\`text
java-library
Kotlin JVM plugin
  └── api(project(":flow-event:flow-event-core"))
testImplementation(JUnit)
\`\`\`

Forbidden production dependencies: Android SDK, Compose, Editor implementation, Runtime, Repository, database, Gradle Tooling API, PTY, Git implementation and AI provider SDK.

## 3. Exact current source tree

The following is the reviewed current module tree. These files are present in main:

\`\`\`text
flow-event-contracts/
├── build.gradle.kts
└── src/
    ├── main/kotlin/com/zerostudio/idea/flow/event/contracts/
    │   ├── common/
    │   │   └── Identifiers.kt
    │   ├── interaction/
    │   │   └── InteractionEvents.kt
    │   ├── editor/
    │   │   └── EditorEvents.kt
    │   ├── workspace/
    │   │   └── WorkspaceEvents.kt
    │   ├── project/
    │   │   └── ProjectBuildEvents.kt
    │   ├── terminal/
    │   │   └── TerminalEvents.kt
    │   ├── debugger/
    │   │   └── DebuggerEvents.kt
    │   │   ├── network/
    │   │   │   └── NetworkEvents.kt
    │   │   ├── storage/
    │   │   │   └── StorageEvents.kt
    │   │   ├── settings/
    │   │   │   └── SettingsEvents.kt
    │   │   ├── plugin/
    │   │   │   └── PluginEvents.kt
    │   │   ├── lsp/
    │   │   │   └── LanguageServerEvents.kt
    │   │   ├── git/
    │   │   │   └── GitEvents.kt
    │   │   ├── search/
    │   │   │   └── SearchEvents.kt
    │   │   ├── ai/
    │   │   │   └── AssistantEvents.kt
    │   │   ├── security/
    │   │   │   └── SecurityEvents.kt
    │   │   ├── preview/
    │   │   │   └── PreviewEvents.kt
    │   │   ├── lifecycle/
    │   │   │   └── LifecycleEvents.kt
    │   │   └── collaboration/
    │   │       └── CollaborationEvents.kt
    └── test/kotlin/com/zerostudio/idea/flow/event/contracts/
        └── DomainTopicSubscriptionTest.kt
\`\`\`

Note: the tree above is a logical outline. The 18 domain folders are siblings under \`contracts/\`; no domain folder is nested inside another domain folder.

## 4. Current file responsibilities and declarations

### 4.1 Common

| File | Existing public declarations / responsibility | Follow-up |
|---|---|---|
| \`common/Identifiers.kt\` | \`WorkspaceId\`, \`ProjectId\`, \`DocumentId\`, \`EditorInstanceId\`, \`ResourceId\`, \`TaskId\`, \`SessionId\`, \`PluginId\`, \`RequestId\`, \`FileId\`, \`OperationId\`, \`WindowId\`, \`BuildId\`, \`RepositoryId\`, \`SearchId\`, \`ConversationId\`, \`AgentId\`, \`ToolCallId\`, \`PreviewId\`, \`AccountId\`, \`PermissionId\`, \`ActorId\`, \`ServerId\`, \`CapabilityId\`, \`TransferId\`, \`BreakpointId\`, \`ConflictId\`, \`NotificationId\`, \`DiagnosticId\`, \`MessageId\`, \`ComponentId\`, \`SettingKey\`; \`WorkspacePath\`; \`FailureCode\`; \`ProgressSnapshot\`; \`ContractRevision\` alias to Core \`EventVersion\` | Audit each ID for a distinct owner/lifecycle; add no duplicate aliases. Expand path edge-case tests before treating it as filesystem security validation. |

### 4.2 Domain aggregate files

| Domain / package | File | Existing declarations (high-level) | Boundary and follow-up |
|---|---|---|---|
| 01 Interaction | \`interaction/InteractionEvents.kt\` | \`InteractionEvent\`, \`InteractionTopics\`, \`ActionTriggered\`, \`NavigationRequested\`, \`WindowTransitioned\`, \`DialogCompleted\`, \`TabSelected\`, \`MenuActionTriggered\`, \`SelectionState\` | Keep component-local callbacks local. Panel/keyboard/hover/focus events are candidates only with cross-module consumers. |
| 02 Editor | \`editor/EditorEvents.kt\` | \`EditorEvent\`, \`EditorTopics\`, \`DocumentLifecycleChanged\`, \`DocumentDirtyChanged\`, \`DocumentSaveCompleted\`, \`EditorInstanceLifecycleChanged\`, \`DocumentState\` | Coarse lifecycle and save facts only. Text deltas, transactions, revisions, cursor/selection high-frequency updates and journals belong to Editor-owned APIs. |
| 03 Workspace / File | \`workspace/WorkspaceEvents.kt\` | \`WorkspaceEvent\`, \`WorkspaceTopics\`, \`WorkspaceLifecycleChanged\`, \`FileChanged\`, \`FileOperationChanged\`, \`FileWatcherChanged\`, \`FileSystemChanged\`, \`RecentFileChanged\`, \`FileTreeState\`, \`FileTreeChanged\`, \`FileMetadataChanged\` | Real watcher, rename/delete, external modification and file-tree producers need lifecycle tests. No raw File/Path object in payloads. |
| 04 Project / Build | \`project/ProjectBuildEvents.kt\` | \`ProjectBuildEvent\`, \`ProjectBuildTopics\`, project/module lifecycle, build/task lifecycle, dependency resolution, Gradle sync, artifact, build state, compilation outcome and build environment contracts | Build logs and executor state stay with Build owner; use operation/task IDs for lifecycle. |
| 05 Terminal | \`terminal/TerminalEvents.kt\` | \`TerminalEvent\`, \`TerminalTopics\`, terminal/session lifecycle, command lifecycle, output availability metadata, PTY failure/lifecycle and device bridge status | Raw stdout/stderr and command input must use terminal-owned bounded streams, not public payloads. |
| 06 Debugger / Runtime | \`debugger/DebuggerEvents.kt\` | \`DebuggerEvent\`, \`DebuggerTopics\`, debugger state, breakpoint, inspection, profile sample batch, runtime process, performance threshold and memory pressure | Profile samples are batches; do not broadcast one large object per sample. |
| 07 Network | \`network/NetworkEvents.kt\` | \`NetworkEvent\`, \`NetworkTopics\`, connectivity/transport, HTTP request start/finish, transfer lifecycle and WebSocket state | Request IDs and safe outcomes only; redact headers, body, tokens and credential-bearing URLs. |
| 08 Storage | \`storage/StorageEvents.kt\` | \`StorageEvent\`, \`StorageTopics\`, storage availability/operation, cache transitions and snapshot restoration | Database and persistence families in the broader candidate map are not separate current source files; add only with real owners. |
| 09 Settings | \`settings/SettingsEvents.kt\` | \`SettingsEvent\`, \`SettingsTopics\`, preference changed/removed, settings snapshot, theme, configuration rejected/loaded and feature flag changed | Settings repository/state remains authoritative. Consider locale/runtime-mode only when consumers require them. |
| 10 Plugin | \`plugin/PluginEvents.kt\` | \`PluginEvent\`, \`PluginTopics\`, plugin, extension, capability, provider and service lifecycle | Expose stable plugin/provider/capability IDs, never instances or ClassLoaders. |
| 11 LSP | \`lsp/LanguageServerEvents.kt\` | \`LanguageServerEvent\`, \`LanguageServerTopics\`, server lifecycle, request outcome, language feature, diagnostics revision and capabilities | Include request/document/version identity; stale response and cancellation remain LSP/Editor-owned. |
| 12 Git | \`git/GitEvents.kt\` | \`GitEvent\`, \`GitTopics\`, repository lifecycle, branch, Git operation and stash transitions | Repository scope, operation identity and redacted remote identity. |
| 13 Search / Index | \`search/SearchEvents.kt\` | \`SearchEvent\`, \`SearchTopics\`, search lifecycle, result page availability, index lifecycle and symbol index change | Use cursor/page handles; do not embed a full index or unbounded result set. |
| 14 AI Assistant | \`ai/AssistantEvents.kt\` | \`AssistantEvent\`, \`AssistantTopics\`, conversation/message lifecycle, tool call status, approval decision, model stream progress/finish and agent lifecycle | Token chunks, prompts, tool arguments and private context remain outside general event payloads. |
| 15 Security / Notification | \`security/SecurityEvents.kt\` | \`SecurityEvent\`, \`SecurityTopics\`, permission decision, authentication outcome, security warning, account/session and notification transitions | Stable IDs and safe categories only; telemetry consent/audit candidates require privacy-owner review. |
| 16 Preview / Design | \`preview/PreviewEvents.kt\` | \`PreviewEvent\`, \`PreviewTopics\`, preview lifecycle, WebView navigation outcome, design component selection/property, resource and design mode | Never carry WebView/renderer objects or large design snapshots. |
| 17 Application / Lifecycle | \`lifecycle/LifecycleEvents.kt\` | \`LifecycleEvent\`, \`LifecycleTopics\`, application, resource and component lifecycle, system pressure and app mode | Component kind/transition values only; never retain Activity/Fragment/Service instances. |
| 18 Collaboration | \`collaboration/CollaborationEvents.kt\` | \`CollaborationEvent\`, \`CollaborationTopics\`, remote session, membership, presence, synchronization, remote document revision and conflict resolution | Do not imply CRDT/OT, vector-clock correctness or conflict merge semantics without a separate implementation. |

### 4.3 Current test source

| File | Current coverage | Required extension |
|---|---|---|
| \`src/test/.../DomainTopicSubscriptionTest.kt\` | 18 topic IDs are unique; one representative typed event is delivered for each topic through Core; selected WorkspacePath, ProgressSnapshot, save cancellation and command failure constraints | Split focused tests only when they cover real invariants; add domain transition, schema, privacy, compatibility and consumer compile coverage |

## 5. Conditional target file map

The following are **not existing files**. They are candidate split points if the corresponding aggregate becomes difficult to review or has independent owners/compatibility needs. Do not create them as empty placeholders.

| Package | Conditional candidate files | Split trigger |
|---|---|---|
| \`common/\` | \`DomainIds.kt\`, \`OperationIds.kt\`, \`WorkspacePath.kt\`, \`ProgressSnapshot.kt\`, \`FailureCode.kt\` | Common file becomes hard to review or independent validation policy emerges |
| \`interaction/\` | \`NavigationEvents.kt\`, \`WindowDialogEvents.kt\`, \`TabPanelEvents.kt\` | Independent consumer/owner and distinct compatibility cadence |
| \`editor/\` | \`DocumentLifecycleEvents.kt\`, \`DocumentState.kt\`, \`EditorInstanceEvents.kt\`, \`EditorSaveEvents.kt\` | Coarse cross-module facts expand; high-frequency editor stream still remains outside Contracts |
| \`workspace/\` | \`WorkspaceEvents.kt\`, \`FileEvents.kt\`, \`FileOperationEvents.kt\`, \`FileTreeEvents.kt\`, \`FileWatcherEvents.kt\` | File/tree/watcher owners require separate evolution |
| \`project/\` | \`ProjectEvents.kt\`, \`ModuleEvents.kt\`, \`BuildEvents.kt\`, \`GradleEvents.kt\`, \`ArtifactEvents.kt\` | Project lifecycle and build executor evolve independently |
| \`terminal/\` | \`TerminalSessionEvents.kt\`, \`CommandEvents.kt\`, \`PtyEvents.kt\`, \`DeviceBridgeEvents.kt\` | Separate terminal session, process and device bridge owners |
| \`debugger/\` | \`DebuggerEvents.kt\`, \`BreakpointEvents.kt\`, \`InspectionEvents.kt\`, \`RuntimeProcessEvents.kt\`, \`ProfileBatchEvents.kt\` | Distinct debugger/profiler APIs and payload constraints |
| \`network/\` | \`ConnectivityEvents.kt\`, \`HttpRequestEvents.kt\`, \`TransferEvents.kt\`, \`WebSocketEvents.kt\` | Independent request/transfer lifecycles |
| \`storage/\` | \`StorageEvents.kt\`, \`StorageOperationEvents.kt\`, \`CacheEvents.kt\`, \`SnapshotEvents.kt\`, \`PersistenceEvents.kt\` | Database/persistence owners supply actual event needs |
| \`settings/\` | \`PreferenceEvents.kt\`, \`ThemeEvents.kt\`, \`ConfigurationEvents.kt\`, \`FeatureFlagEvents.kt\` | Settings subdomains gain independent owners |
| \`plugin/\` | \`PluginEvents.kt\`, \`ExtensionEvents.kt\`, \`CapabilityEvents.kt\`, \`ProviderEvents.kt\`, \`ServiceEvents.kt\` | Plugin lifecycle and provider capability lifecycle diverge |
| \`lsp/\` | \`LanguageServerEvents.kt\`, \`LanguageRequestEvents.kt\`, \`DiagnosticsEvents.kt\`, \`LanguageCapabilityEvents.kt\` | Request families and diagnostics revision need independent compatibility |
| \`git/\` | \`RepositoryEvents.kt\`, \`BranchEvents.kt\`, \`GitOperationEvents.kt\`, \`ConflictEvents.kt\`, \`StashEvents.kt\` | Repository lifecycle and operation outcomes expand independently |
| \`search/\` | \`SearchEvents.kt\`, \`SearchResultPageEvents.kt\`, \`IndexEvents.kt\`, \`SymbolEvents.kt\`, \`WorkspaceScanEvents.kt\` | Search/index/scan ownership becomes distinct |
| \`ai/\` | \`ConversationEvents.kt\`, \`MessageEvents.kt\`, \`AgentEvents.kt\`, \`ToolCallEvents.kt\`, \`ApprovalEvents.kt\`, \`ModelStreamEvents.kt\` | Conversation and agent/tool lifecycles require separate evolution |
| \`security/\` | \`PermissionEvents.kt\`, \`AuthenticationEvents.kt\`, \`AccountSessionEvents.kt\`, \`NotificationEvents.kt\`, \`SecurityWarningEvents.kt\` | Separate security/privacy owners |
| \`preview/\` | \`PreviewEvents.kt\`, \`WebViewNavigationEvents.kt\`, \`DesignEvents.kt\`, \`PreviewResourceEvents.kt\` | Renderer and design owners need separate contract lifecycles |
| \`lifecycle/\` | \`ApplicationLifecycleEvents.kt\`, \`ComponentLifecycleEvents.kt\`, \`ResourceLifecycleEvents.kt\`, \`SystemPressureEvents.kt\`, \`AppModeEvents.kt\` | Application, resource and system pressure owners evolve independently |
| \`collaboration/\` | \`RemoteSessionEvents.kt\`, \`PresenceEvents.kt\`, \`SynchronizationEvents.kt\`, \`RemoteDocumentEvents.kt\`, \`ConflictEvents.kt\` | Remote session, presence and sync protocol have distinct owners |

Do not split solely by file length. A split must preserve the stable topic root, public type compatibility and domain ownership.

## 6. Source ownership and consumer map

| Source owner | Contracts surface | Expected consumers | Implementation stays outside Contracts |
|---|---|---|---|
| IDE shell / navigation | Interaction | Cross-module UI coordinators | Compose callbacks, local focus and hover state |
| Editor Runtime | Editor | Workspace/project coordinators, editor host | Text transaction, incremental delta, cursor state, journal |
| Workspace / File provider | Workspace | Editor, Project, file tree, preview | Filesystem access, watcher threads, file handles |
| Project / Build | Project | Editor, Terminal, diagnostics, UI state | Gradle Tooling API, build execution and logs |
| Terminal / Device bridge | Terminal | Editor host, device tools, UI | PTY, stdout/stderr, shell process |
| Debugger / Profiler | Debugger | Editor, diagnostics, UI | Debug protocol and high-rate sample stream |
| Network clients | Network | Git, Build, SDK, AI and transfer features | HTTP stack, socket, request body |
| Storage / Persistence | Storage | Settings, workspace, cache owners | Database and filesystem transactions |
| Settings | Settings | App, Editor, Terminal and feature modules | Preference storage and state reducer |
| Plugin runtime | Plugin | Feature registry and UI | ClassLoader, plugin instances and service executor |
| LSP | LSP | Editor and diagnostics | JSON-RPC, request cancellation, stale response gate |
| Git | Git | Project, workspace, editor UI | Git command execution and repository objects |
| Search / Index | Search | Editor, workspace and navigation | Index data and large result sets |
| AI runtime | AI | Editor, conversation UI, tool approval | Provider SDK, prompt, token stream, tool executor |
| Security / Auth | Security | App, network, plugin and notification owners | Credential store, permission platform API |
| Preview / Design | Preview | Editor and layout tooling | WebView and renderer |
| Application lifecycle | Lifecycle | Runtime, diagnostics and resource owners | Android component instances and lifecycle observer |
| Collaboration | Collaboration | Editor, workspace and remote session owners | Transport, CRDT/OT and merge engine |

## 7. Test source map target

Current:
\`\`\`text
src/test/kotlin/com/zerostudio/idea/flow/event/contracts/
└── DomainTopicSubscriptionTest.kt
\`\`\`

Conditional focused tests:
- \`common/IdentifierValidationTest.kt\`
- \`common/WorkspacePathValidationTest.kt\`
- \`common/ProgressSnapshotTest.kt\`
- \`topic/DomainTopicIdentityTest.kt\`
- \`interaction/InteractionContractTest.kt\`
- \`editor/EditorContractTest.kt\`
- \`workspace/WorkspaceContractTest.kt\`
- \`project/ProjectBuildContractTest.kt\`
- \`terminal/TerminalContractTest.kt\`
- \`debugger/DebuggerContractTest.kt\`
- \`network/NetworkContractTest.kt\`
- \`storage/StorageContractTest.kt\`
- \`settings/SettingsContractTest.kt\`
- \`plugin/PluginContractTest.kt\`
- \`lsp/LanguageServerContractTest.kt\`
- \`git/GitContractTest.kt\`
- \`search/SearchContractTest.kt\`
- \`ai/AssistantContractTest.kt\`
- \`security/SecurityContractTest.kt\`
- \`preview/PreviewContractTest.kt\`
- \`lifecycle/LifecycleContractTest.kt\`
- \`collaboration/CollaborationContractTest.kt\`
- \`compatibility/PublicApiCompatibilityTest.kt\`
- \`privacy/ContractRedactionTest.kt\`

Create focused tests only when there are invariants to test. Prefer a small number of comprehensive suites over empty one-class-per-directory scaffolding.

## 8. API review checklist for every source change

- [ ] Correct package and domain owner.
- [ ] Correct semantic category (Fact / State / Progress / Request / Outcome).
- [ ] Stable topic identity and schema version.
- [ ] Stable IDs and revision semantics.
- [ ] No duplicate Core envelope, scope, sequence or metadata model.
- [ ] No platform, implementation, mutable or oversized payload.
- [ ] Explicit cancellation/failure/terminal behavior.
- [ ] Ordering and delivery assumptions documented.
- [ ] Privacy and redaction reviewed.
- [ ] Producer/consumer evidence exists.
- [ ] Unit tests and downstream compile tests updated.
- [ ] Both this source map and the module development plan updated.

## 9. Change-control rules

1. A source map entry moves from conditional to existing only after the file is committed.
2. A source file is not marked accepted merely because it compiles.
3. A domain is not marked integrated until a real producer and consumer are connected.
4. A module is not marked complete until exact-head Gradle tests and downstream compilation pass.
5. Remove obsolete candidate entries when the owning feature chooses a different design.
6. Keep high-frequency data transport in feature-owned stream APIs.
7. Never add a placeholder class just to match the planned directory tree.
