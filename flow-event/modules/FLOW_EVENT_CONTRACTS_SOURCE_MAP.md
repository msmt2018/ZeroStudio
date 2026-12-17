# Flow Event Contracts — 源码文件地图

> 开发规范见 [FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./FLOW_EVENT_CONTRACTS_MODULE_PLAN.md)。
>
> Gradle project：:flow-event:flow-event-contracts
> Package：com.zerostudio.idea.flow.event.contracts
> Baseline：PR #644 base/main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`（2026-12-15）
>
> [x] 表示文件存在；不表示其 API 已冻结、业务域已接入或测试已通过。
> [+] 表示条件性候选文件，当前不存在。

## 1. 当前生产源码树

当前 PR #644 分支有 20 个生产 Kotlin 文件：18 个领域聚合文件和 2 个 common 文件。

```text
flow-event-contracts/
├── build.gradle.kts
└── src/
    ├── main/kotlin/com/zerostudio/idea/flow/event/contracts/
    │   ├── common/Identifiers.kt
    │   ├── common/ContractSchemaVersions.kt
    │   ├── interaction/InteractionEvents.kt
    │   ├── editor/EditorEvents.kt
    │   ├── workspace/WorkspaceEvents.kt
    │   ├── project/ProjectBuildEvents.kt
    │   ├── terminal/TerminalEvents.kt
    │   ├── debugger/DebuggerEvents.kt
    │   ├── network/NetworkEvents.kt
    │   ├── storage/StorageEvents.kt
    │   ├── settings/SettingsEvents.kt
    │   ├── plugin/PluginEvents.kt
    │   ├── lsp/LanguageServerEvents.kt
    │   ├── git/GitEvents.kt
    │   ├── search/SearchEvents.kt
    │   ├── ai/AssistantEvents.kt
    │   ├── security/SecurityEvents.kt
    │   ├── preview/PreviewEvents.kt
    │   ├── lifecycle/LifecycleEvents.kt
    │   └── collaboration/CollaborationEvents.kt
    └── test/kotlin/com/zerostudio/idea/flow/event/contracts/
        └── DomainTopicSubscriptionTest.kt
```

## 2. Build configuration

build.gradle.kts:
- java-library
- Kotlin JVM plugin
- shared Java toolchain
- api(project(":flow-event:flow-event-core"))
- JUnit testImplementation
- useJUnit()

禁止 Android / Compose / Runtime / Repository / Database / Gradle Tooling / PTY / Git implementation / AI provider SDK dependencies。

## 3. Common identifiers

### common/Identifiers.kt [x]

当前声明：
- WorkspaceId
- ProjectId
- DocumentId
- EditorInstanceId
- ResourceId
- TaskId
- SessionId
- PluginId
- RequestId
- FileId
- OperationId
- WindowId
- BuildId
- RepositoryId
- SearchId
- ConversationId
- AgentId
- ToolCallId
- PreviewId
- AccountId
- PermissionId
- ActorId
- ServerId
- CapabilityId
- TransferId
- BreakpointId
- ConflictId
- NotificationId
- DiagnosticId
- MessageId
- ComponentId
- SettingKey
- WorkspacePath
- FailureCode
- ProgressSnapshot
- ContractRevision typealias to Core EventVersion

规则：
- 不重复定义 Core EventId / EventSequence / ScopeId / TopicId。
- ContractRevision 是业务状态 revision，不是 delivery sequence。
- WorkspacePath 是词法相对路径校验，不等价于 filesystem canonicalization 或 symlink security。
- ID 不自动提供授权能力。

## 4. 18 个领域文件职责

| # | 文件 | Event root / Topic object | 已有契约族 |
|---:|---|---|---|
| 01 | interaction/InteractionEvents.kt | InteractionEvent / InteractionTopics | ActionTriggered、NavigationRequested、WindowTransitioned、DialogCompleted、TabSelected、MenuActionTriggered、SelectionState |
| 02 | editor/EditorEvents.kt | EditorEvent / EditorTopics | DocumentLifecycleChanged、DocumentDirtyChanged、DocumentSaveCompleted、EditorInstanceLifecycleChanged、DocumentState |
| 03 | workspace/WorkspaceEvents.kt | WorkspaceEvent / WorkspaceTopics | WorkspaceLifecycleChanged、FileChanged、FileOperationChanged、FileWatcherChanged、FileSystemChanged、RecentFileChanged、FileTreeState/Changed、FileMetadataChanged |
| 04 | project/ProjectBuildEvents.kt | ProjectBuildEvent / ProjectBuildTopics | ProjectLifecycleChanged、ModuleChanged、BuildLifecycleChanged、TaskLifecycleChanged、DependencyResolutionChanged、GradleSyncChanged、ArtifactChanged、BuildState、CompilationFinished、BuildEnvironmentChanged |
| 05 | terminal/TerminalEvents.kt | TerminalEvent / TerminalTopics | TerminalLifecycleChanged、TerminalSessionChanged、CommandLifecycleChanged、TerminalOutputAvailable、PtyFailure、PtyLifecycleChanged、DeviceBridgeChanged |
| 06 | debugger/DebuggerEvents.kt | DebuggerEvent / DebuggerTopics | DebuggerStateChanged、BreakpointChanged、InspectionLifecycleChanged、ProfileSampleBatchAvailable、RuntimeProcessChanged、PerformanceThresholdExceeded、MemoryPressureChanged |
| 07 | network/NetworkEvents.kt | NetworkEvent / NetworkTopics | ConnectivityChanged、HttpRequestStarted/Finished、TransferLifecycleChanged、WebSocketChanged |
| 08 | storage/StorageEvents.kt | StorageEvent / StorageTopics | StorageStateChanged、StorageOperationChanged、CacheChanged、SnapshotRestored |
| 09 | settings/SettingsEvents.kt | SettingsEvent / SettingsTopics | PreferenceChanged、PreferenceRemoved、SettingsSnapshotChanged、ThemeChanged、ConfigurationRejected、FeatureFlagChanged、ConfigurationLoaded |
| 10 | plugin/PluginEvents.kt | PluginEvent / PluginTopics | PluginLifecycleChanged、ExtensionLifecycleChanged、CapabilityChanged、ProviderLifecycleChanged、ServiceLifecycleChanged |
| 11 | lsp/LanguageServerEvents.kt | LanguageServerEvent / LanguageServerTopics | LanguageServerStateChanged、LanguageRequestFinished、DiagnosticsRevisionPublished、LanguageServerCapabilitiesChanged |
| 12 | git/GitEvents.kt | GitEvent / GitTopics | RepositoryLifecycleChanged、BranchChanged、GitOperationChanged、StashChanged |
| 13 | search/SearchEvents.kt | SearchEvent / SearchTopics | SearchLifecycleChanged、SearchResultPageAvailable、IndexLifecycleChanged、SymbolIndexChanged |
| 14 | ai/AssistantEvents.kt | AssistantEvent / AssistantTopics | ConversationChanged、MessageLifecycleChanged、ToolCallChanged、ApprovalDecided、ModelStreamProgress/Finished、AgentLifecycleChanged |
| 15 | security/SecurityEvents.kt | SecurityEvent / SecurityTopics | PermissionChanged、AuthenticationChanged、SecurityWarningRaised、AccountSessionChanged、NotificationChanged |
| 16 | preview/PreviewEvents.kt | PreviewEvent / PreviewTopics | PreviewLifecycleChanged、WebViewNavigationFinished、DesignComponentSelected、PreviewResourceChanged、DesignModeChanged、ComponentPropertyChanged |
| 17 | lifecycle/LifecycleEvents.kt | LifecycleEvent / LifecycleTopics | ApplicationLifecycleChanged、ResourceLifecycleChanged、ComponentLifecycleChanged、SystemPressureChanged、AppModeChanged |
| 18 | collaboration/CollaborationEvents.kt | CollaborationEvent / CollaborationTopics | RemoteSessionChanged、CollaborationMembershipChanged、PresenceChanged、SynchronizationChanged、RemoteDocumentRevisionChanged、ConflictResolved |

上述是文件中实际声明的主要类型族摘要；精确字段与枚举成员以 Kotlin 源码为准。

## 5. 当前测试源码

### DomainTopicSubscriptionTest.kt [test]

当前唯一 Contracts module test file。主要覆盖：
- 18 个 Topic ID 唯一。
- 每个 Topic 代表事件通过 Core typed publish/subscribe。
- WorkspacePath / ProgressSnapshot 代表性约束。
- 部分失败与取消语义。
- 不能替代逐域完整状态机、隐私、兼容性和业务调用点测试。

## 6. App integration references（非 Contracts module 源码）

Contracts 类型已在 app bridge 使用的已确认位置：

| Producer / Consumer source | 使用的契约 | 当前状态 |
|---|---|---|
| core/app/.../flow/event/settings/SettingsEventBridge.kt | SettingsTopics、PreferenceChanged、PreferenceRemoved、SettingsSnapshotChanged | [x] bridge source exists |
| core/app/.../flow/event/settings/SettingsEventRevisionClock.kt | ContractRevision、SettingKey、Settings event constructors | [x] |
| core/app/.../flow/event/network/ConnectivityEventBridge.kt | NetworkTopics、ConnectivityChanged、NetworkEvent、transport enums | [x] |
| core/app/.../app/IDEApplication.kt | Settings event consumer | [~] 与旧 EventBus 并行 |
| flow-event/flow-event-runtime/.../PendingRequestRegistry.kt | RequestId / request lifecycle | [x] Runtime API exists; no real business request caller confirmed |

注意：这只记录已核对的桥接源码，不表示 Contracts 的 18 个领域均已被业务模块使用。

## 7. 条件性未来拆分候选

当前 18 个领域采用 aggregate file 组织。只有文件职责膨胀、独立 owner/兼容节奏或真实 consumer 要求时才拆分。

| Domain | Candidate files (not existing) | Trigger |
|---|---|---|
| common | DomainIds.kt、OperationIds.kt、WorkspacePath.kt、ProgressSnapshot.kt、FailureCode.kt | validation policy or API ownership separates |
| interaction | NavigationEvents.kt、WindowDialogEvents.kt、TabPanelEvents.kt | independent cross-module consumers |
| editor | DocumentLifecycleEvents.kt、EditorInstanceEvents.kt、EditorSaveEvents.kt | coarse lifecycle API expands; no high-rate deltas |
| workspace | FileEvents.kt、FileOperationEvents.kt、FileTreeEvents.kt、FileWatcherEvents.kt | independent File/Tree/Watcher owner |
| project | ProjectEvents.kt、ModuleEvents.kt、BuildEvents.kt、GradleEvents.kt、ArtifactEvents.kt | project/build owner divergence |
| terminal | TerminalSessionEvents.kt、CommandEvents.kt、PtyEvents.kt、DeviceBridgeEvents.kt | independent session/process owners |
| debugger | BreakpointEvents.kt、InspectionEvents.kt、RuntimeProcessEvents.kt、ProfileBatchEvents.kt | independent debugger/profiler compatibility |
| network | ConnectivityEvents.kt、HttpRequestEvents.kt、TransferEvents.kt、WebSocketEvents.kt | separate request/transfer lifecycles |
| storage | StorageOperationEvents.kt、CacheEvents.kt、SnapshotEvents.kt、PersistenceEvents.kt | concrete persistence owner |
| settings | PreferenceEvents.kt、ThemeEvents.kt、ConfigurationEvents.kt、FeatureFlagEvents.kt | separate settings owners |
| plugin | ExtensionEvents.kt、CapabilityEvents.kt、ProviderEvents.kt、ServiceEvents.kt | separate plugin/provider lifecycle |
| lsp | LanguageRequestEvents.kt、DiagnosticsEvents.kt、LanguageCapabilityEvents.kt | request/diagnostic revisions diverge |
| git | RepositoryEvents.kt、BranchEvents.kt、GitOperationEvents.kt、ConflictEvents.kt、StashEvents.kt | separate repository operation lifecycles |
| search | SearchResultPageEvents.kt、IndexEvents.kt、SymbolEvents.kt、WorkspaceScanEvents.kt | independent search/index owners |
| ai | ConversationEvents.kt、MessageEvents.kt、AgentEvents.kt、ToolCallEvents.kt、ApprovalEvents.kt、ModelStreamEvents.kt | distinct AI lifecycle owners |
| security | PermissionEvents.kt、AuthenticationEvents.kt、AccountSessionEvents.kt、NotificationEvents.kt、SecurityWarningEvents.kt | distinct security/privacy owners |
| preview | WebViewNavigationEvents.kt、DesignEvents.kt、PreviewResourceEvents.kt | renderer/design owner divergence |
| lifecycle | ApplicationLifecycleEvents.kt、ComponentLifecycleEvents.kt、ResourceLifecycleEvents.kt、SystemPressureEvents.kt | separate lifecycle owners |
| collaboration | RemoteSessionEvents.kt、PresenceEvents.kt、SynchronizationEvents.kt、RemoteDocumentEvents.kt、ConflictEvents.kt | transport/presence/sync owners diverge |

## 8. 文件状态与验收分离

- [x] 文件存在。
- Integrated：真实 producer 和 consumer 已接线。
- Tested：对应测试在 exact-head CI 执行通过。
- Accepted：契约审查、兼容性、隐私和下游 compile 全部完成。

一个文件可以是 [x] 但尚未 Integrated / Tested / Accepted。


> **Development gate/status (2026-12-15):** Existing Contracts test source remains inventory-only until the full production source-map/plan gate closes. Do not mark the 18 domain contracts Integrated/Accepted based solely on declarations or Topic roots. The latest PR exact-head CI set for commit `cbf83e323b9c844d3ba149bbf830490773d317b0` was cancelled, so no current CI acceptance is recorded.

## 9. Event-level contract documentation audit — PR #644 (2026-12-15)

The following five aggregate files now have KDoc on their public event/state payload declarations. The KDoc records the authoritative domain owner, states that routing scope is assigned by Runtime adapters, and clarifies that high-volume/private content remains outside Contracts where applicable:

| File | Declarations documented | Status |
|---|---:|---|
| `terminal/TerminalEvents.kt` | 7 | KDoc added; producer/consumer integration unverified |
| `ai/AssistantEvents.kt` | 7 | KDoc added; producer/consumer integration unverified |
| `network/NetworkEvents.kt` | 5 | KDoc added; producer/consumer integration unverified |
| `editor/EditorEvents.kt` | 5 | KDoc added; producer/consumer integration unverified |
| `workspace/WorkspaceEvents.kt` | 9 | KDoc added; producer/consumer integration unverified |

**Not complete:** the remaining 13 aggregate domain files still require declaration-by-declaration review. KDoc additions do not prove an actual producer, consumer, event frequency budget, schema compatibility, or exact-head compilation. Existing test inventory remains unchanged; no test source or test plan was added.


## 10. Payload declaration KDoc coverage — PR #644, 2026-12-16

| Domain aggregate | File | Payload KDoc status |
|---|---|---|
| Collaboration | `collaboration/CollaborationEvents.kt` | Complete for public data classes |
| Debugger | `debugger/DebuggerEvents.kt` | Complete for public data classes |
| Git | `git/GitEvents.kt` | Complete for public data classes |
| Interaction | `interaction/InteractionEvents.kt` | Complete for public data classes |
| Lifecycle | `lifecycle/LifecycleEvents.kt` | Complete for public data classes |
| Language Server | `lsp/LanguageServerEvents.kt` | Complete for public data classes |
| Plugin | `plugin/PluginEvents.kt` | Complete for public data classes |
| Preview | `preview/PreviewEvents.kt` | Complete for public data classes |
| Project/Build | `project/ProjectBuildEvents.kt` | Complete for public data classes |
| Search | `search/SearchEvents.kt` | Complete for public data classes |
| Security | `security/SecurityEvents.kt` | Complete for public data classes |
| Settings | `settings/SettingsEvents.kt` | Complete for public data classes |
| Storage | `storage/StorageEvents.kt` | Complete for public data classes |

Combined with the earlier five-domain pass (Terminal, AI Assistant, Network, Editor, Workspace), all 18 aggregate event files have declaration-level KDoc on public data classes. This marker is documentation-only; producer/consumer call sites, per-field invariant audit, Scope mapping, event rate/payload bounds, source/binary compatibility and exact-head compilation remain independent open items. Domain integration statuses are unchanged. No test source added.

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.

## 11. Public declaration KDoc audit — 2026-12-17

- [x] All 18 domain `*Topics` objects have KDoc describing stable typed topics and Runtime scope assignment boundaries.
- [x] Every public enum declaration has KDoc identifying its domain classification role and clarifying that values are reported facts, not commands, authorization, or delivery acknowledgements.
- [x] All 32 common identifier value classes have KDoc describing opaque identity and non-authorization semantics.
- [x] Settings and Connectivity app bridge classes document their authoritative input and projection boundaries.
- [ ] C1 per-field invariants, authoritative producer/consumer call sites, Scope mapping, event frequency/burst limits, payload bounds, privacy review and compatibility remain open.
- [ ] Integration, exact-head build/test and Accepted remain separate gates.

No test source or test plan was added.


## 10. Field-boundary source audit — PR #644, 2026-12-17

The 18 existing domain aggregate files have received a production-source boundary pass. The shared `requireStableId` validator is now reused for plain-string contract identifiers in addition to inline value classes, enforcing non-blank values and a 256-character maximum. Additional checks cover optional network type labels, previous Git branch IDs, BuildState progress-state consistency and search page range overflow. Selected field KDoc clarifies revision/path/output/storage/transport/diagnostics/pressure/progress semantics.

| Area | Source result | Remaining gate |
|---|---|---|
| Common identifiers | Shared non-blank, max-256 validator documented and reused | Control-character policy and cross-domain identifier canonicalization remain separate decisions |
| Interaction / Project / Debugger / Settings / Plugin / Git / Search / AI / Security / Preview | Existing free-form identifier strings now use the bounded validator | Full field invariants, owner/call-site and event-rate audit |
| Editor / Workspace / Terminal / Storage / LSP / Lifecycle / Collaboration | Added field-level semantic notes where no unbounded identifier string was present | Full field invariants, Scope mapping, privacy/cadence and compatibility review |
| Network | Optional network type label is bounded; existing status/failure/progress invariants retained | Producer mapping and transport/networkType compatibility review |

No domain is marked Integrated, Tested or Accepted by this audit. No test source or test plan was added.


## 11. Field KDoc and identifier validation follow-up — 2026-12-17

The 18 aggregate files now document non-obvious stable identifiers, resource references, revisions, counts, progress and externally stored payload handles at field level. `requireStableId` enforces non-blank values, a 256-character maximum and rejects ISO control characters; `NotificationChanged.actionId` now uses that shared validator. `ConnectivityChanged` rejects contradictory disconnected snapshots that claim Internet capability/validation, and its optional platform network label is bounded and rejects control characters. Defensive immutability of the transport Set is now closed by the 2026-12-18 implementation tranche. Remaining issues include full state invariants, Scope ownership, rate/burst and payload budgets, privacy and schema evolution. C1 remains partial. No test source or test plan was added.

## 12. Network collection immutability — 2026-12-18

`ConnectivityChanged` now owns a defensive immutable snapshot of its `transports` set. Construction copies the supplied values into an `EnumSet` and exposes an unmodifiable wrapper, preventing mutation through the original input set or through a Java/Kotlin mutable cast after publication.

The former data-class value surface is preserved explicitly: constructor parameter names/defaults, `transports` property, seven `componentN` operators, `copy`, structural `equals`/`hashCode`, and data-class-style `toString`. This is a source-level compatibility measure; binary compatibility still requires exact compiler/API verification.

This closes the collection-ownership item for the only collection-valued field found in the 18 Contracts aggregate files. It does not close all domain state invariants, Scope mapping, rate/burst budgets, privacy review, schema evolution or C1 acceptance. No test source or test plan was added.

## 13. Current Contracts production status — 2026-12-18

The PR #644 branch Contracts tree has 20 production Kotlin files: 18 domain aggregates, `common/Identifiers.kt` and `common/ContractSchemaVersions.kt`. Earlier 19-file statements are historical checkpoints and are superseded by the canonical schema registry increment. `ConnectivityChanged.transports` now has defensive immutable collection ownership. Its source-level value surface is explicitly retained, but exact compiler/API compatibility has not been verified. All other C1 open items remain open: full state invariants, authoritative producer/consumer call sites, Scope mapping, event cadence/burst and payload bounds, privacy/redaction and schema evolution. No Contracts test source or test plan was added.

## 16. Connectivity snapshot invariant — 2026-12-17

`ConnectivityChanged.networkType` is an optional bounded platform label. When present, exactly one transport must be reported; when multiple transports apply, the `transports` set remains authoritative and `networkType` must be null. The app bridge already derives the label with `singleOrNull()`; the public contract now rejects inconsistent external construction as well.

## 14. Explicit topic schema baseline — 2026-12-18

All 18 aggregate domain topic declarations now pass an explicit schemaVersion to EventTopic.of rather than inheriting the default. The current baseline is:

| Topic | Schema version |
|---|---:|
| Interaction | 1 |
| Editor | 1 |
| Workspace | 1 |
| Project/Build | 1 |
| Terminal | 1 |
| Debugger/Profiler | 1 |
| Network | 2 (existing version retained) |
| Storage | 1 |
| Settings | 1 |
| Plugin | 1 |
| Language Server | 1 |
| Git | 1 |
| Search | 1 |
| AI Assistant | 1 |
| Security | 1 |
| Preview/Design | 1 |
| Application/Lifecycle | 1 |
| Collaboration | 1 |

This makes the current compatibility baseline explicit; it does not prove binary compatibility, wire compatibility, producer/consumer integration or schema migration support. A payload-incompatible change must deliberately advance the corresponding topic schema version and be reviewed with every real producer/consumer. C1 remains partial; Scope mapping, per-domain state invariants, cadence/burst and payload bounds, privacy/redaction and integration evidence remain open. No test source or test plan was added.


## 15. Canonical schema-version source map — 2026-12-18

| File | Responsibility | State |
|---|---|---|
| `common/ContractSchemaVersions.kt` | Canonical compile-time schema versions for all 18 aggregate Topics | [branch] SOURCE implemented; compatibility acceptance open |

All 18 aggregate Topic declarations import and reference the corresponding named constant. Baseline: 17 × version 1; Network × version 2. This removes per-file numeric version ownership but does not provide serialization, wire compatibility, persisted-event migration or producer/consumer integration. Contracts production inventory is now 20 Kotlin files (18 domain aggregates + Identifiers.kt + ContractSchemaVersions.kt). C1 remains partial; no test source or test plan was added.


## Schema evolution policy cross-reference — 2026-12-18

The canonical version registry is `common/ContractSchemaVersions.kt`; all 18 Topic roots reference its named constants (17×schema 1, Network×schema 2). The module plan now defines conservative additive/breaking change review rules. This is a policy/source-map baseline only. No serializer, persisted-event migration, cross-process wire protocol, source/binary compatibility evidence or complete producer/consumer matrix is implied. C1 remains partial. No test source or test plan was added.
