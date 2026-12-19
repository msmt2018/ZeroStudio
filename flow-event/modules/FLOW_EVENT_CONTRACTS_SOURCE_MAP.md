# ZeroStudio Flow Event Contracts — 完整源码文件地图

> 架构与治理规范：[FLOW_EVENT_CONTRACTS_ARCHITECTURE_AND_PLAN.md](./FLOW_EVENT_CONTRACTS_ARCHITECTURE_AND_PLAN.md)
> Gradle：`:flow-event:flow-event-contracts`
> Package：`com.zerostudio.idea.flow.event.contracts`
> Branch：`fix/subscription-group-terminal-cleanup`
> 本地图描述当前分支源码树；文件存在不代表业务双端接入、CI 验收或 ABI 冻结。

## 1. Gradle 边界

`build.gradle.kts` 使用 `java-library` + Kotlin JVM 和共享 Java Toolchain。唯一生产依赖：`api(project(":flow-event:flow-event-core"))`。唯一测试依赖：`testImplementation(libs.tests.junit)`；JUnit runner 使用 `useJUnit()`。不依赖 Android/Compose/Runtime/Editor/Repository/Database/网络/Git/PTY/LSP/AI SDK/序列化/DI/反射框架。

## 2. 当前生产源码树（51 个 Kotlin 文件）

```text
flow-event/flow-event-contracts/
├── build.gradle.kts
└── src/main/kotlin/com/zerostudio/idea/flow/event/contracts/
    ├── common/
    │   ├── IdentifierValidation.kt
    │   ├── WorkspaceIdentifiers.kt
    │   ├── ExecutionIdentifiers.kt
    │   ├── ReferenceIdentifiers.kt
    │   ├── WorkspacePath.kt
    │   ├── FailureCode.kt
    │   ├── Severity.kt
    │   ├── ProgressSnapshot.kt
    │   ├── SequenceRange.kt
    │   ├── ByteQuantity.kt
    │   ├── CollectionSnapshots.kt
    │   ├── ContractRevision.kt
    │   ├── ContractSchemaVersions.kt
    │   ├── PayloadPolicy.kt
    │   └── DomainCatalog.kt
    ├── interaction/{InteractionTopics.kt,InteractionEvents.kt}
    ├── editor/{EditorTopics.kt,EditorEvents.kt}
    ├── workspace/{WorkspaceTopics.kt,WorkspaceEvents.kt}
    ├── project/{ProjectBuildTopics.kt,ProjectBuildEvents.kt}
    ├── terminal/{TerminalTopics.kt,TerminalEvents.kt}
    ├── debugger/{DebuggerTopics.kt,DebuggerEvents.kt}
    ├── network/{NetworkTopics.kt,NetworkEvents.kt}
    ├── storage/{StorageTopics.kt,StorageEvents.kt}
    ├── settings/{SettingsTopics.kt,SettingsEvents.kt}
    ├── plugin/{PluginTopics.kt,PluginEvents.kt}
    ├── lsp/{LanguageServerTopics.kt,LanguageServerEvents.kt}
    ├── git/{GitTopics.kt,GitEvents.kt}
    ├── search/{SearchTopics.kt,SearchEvents.kt}
    ├── ai/{AssistantTopics.kt,AssistantEvents.kt}
    ├── security/{SecurityTopics.kt,SecurityEvents.kt}
    ├── preview/{PreviewTopics.kt,PreviewEvents.kt}
    ├── lifecycle/{LifecycleTopics.kt,LifecycleEvents.kt}
    └── collaboration/{CollaborationTopics.kt,CollaborationEvents.kt}
```

- `common/`：15 个文件。
- 18 个领域：每域一个独立 Topic root 文件 + 一个 Event/State 文件，共 36 个文件。
- CORE 生产源码合计：**51 个 Kotlin 文件**。

## 3. Common 文件职责

| 文件 | 主要声明 |
|---|---|
| IdentifierValidation.kt | `requireStableId`、`MAX_STABLE_ID_LENGTH`、`requireBoundedLabel` |
| WorkspaceIdentifiers.kt | Workspace/Project/Module/Document/EditorInstance/File/Repository/Window/Preview/Plugin/Extension/Server/Account/Actor/Device IDs |
| ExecutionIdentifiers.kt | Task/Build/Operation/Request/Session/Transfer/Search/Conversation/Agent/ToolCall IDs |
| ReferenceIdentifiers.kt | Resource/Capability/Permission/Breakpoint/Conflict/Notification/Diagnostic/Message/Component/SettingKey/PropertyKey/Action/Route/Snapshot/Branch/Stash/Symbol/WarningCode/Metric/DiffResource IDs |
| WorkspacePath.kt | 词法 workspace-relative path + Java 静态 `of` 工厂 |
| FailureCode.kt | 稳定、无异常正文的错误分类 |
| Severity.kt | INFO/WARNING/ERROR/CRITICAL |
| ProgressSnapshot.kt | completed/total 非负与一致性 |
| SequenceRange.kt | 非空序列区间与 Long overflow 防护 |
| ByteQuantity.kt | 非负字节数量 |
| CollectionSnapshots.kt | list/set/EnumSet 防御性不可变快照 |
| ContractRevision.kt | Core EventVersion 的业务 revision alias |
| ContractSchemaVersions.kt | 18 个 Topic 的结构版本；v2：INTERACTION/WORKSPACE/PROJECT_BUILD/TERMINAL/DEBUGGER/NETWORK/STORAGE/SETTINGS/PLUGIN/GIT/SEARCH/ASSISTANT/SECURITY/PREVIEW；v1：EDITOR/LANGUAGE_SERVER/LIFECYCLE/COLLABORATION |
| PayloadPolicy.kt | ContractKind、PrivacyTier、DomainPayloadBudget |
| DomainCatalog.kt | 18 域唯一治理目录及 O(1) domain/topic 索引 |

按“零死值类”门禁，当前仅保留至少被一个已启用 CORE 契约字段引用的 ID。专属于 E1–E9 的 ID 随扩展文件启用时再增加。

## 4. 18 个领域文件映射

| Domain | Topic file / Event file | 主要契约 |
|---|---|---|
| interaction | InteractionTopics.kt / InteractionEvents.kt | Action/Navigation/Window/Dialog/Tab/Panel/Focus/Menu/Toolbar/Selection |
| editor | EditorTopics.kt / EditorEvents.kt | Document lifecycle/dirty/save/read-only/language/encoding/EditorInstance/DocumentState |
| workspace | WorkspaceTopics.kt / WorkspaceEvents.kt | Workspace/File/FileOperation/Watcher/FileSystem/RecentFile/FileTree/FileMetadata/ExternalConflict |
| project | ProjectBuildTopics.kt / ProjectBuildEvents.kt | Project/Module/Build/Task/Dependency/GradleSync/Artifact/Compilation/BuildEnvironment/BuildState |
| terminal | TerminalTopics.kt / TerminalEvents.kt | Terminal/Session/Command/OutputResource/Pty/DeviceBridge |
| debugger | DebuggerTopics.kt / DebuggerEvents.kt | Debugger/Breakpoint/Inspection/ProfileBatch/RuntimeProcess/Threshold/MemoryPressure/StackFrame |
| network | NetworkTopics.kt / NetworkEvents.kt | Connectivity/HTTP/Transfer/WebSocket/Retry/Auth |
| storage | StorageTopics.kt / StorageEvents.kt | StorageState/Operation/Cache/Snapshot/Database/Quota |
| settings | SettingsTopics.kt / SettingsEvents.kt | Preference/SettingsSnapshot/Theme/Configuration/FeatureFlag/Appearance |
| plugin | PluginTopics.kt / PluginEvents.kt | Plugin/Extension/Capability/Provider/Service |
| lsp | LanguageServerTopics.kt / LanguageServerEvents.kt | Server/LanguageRequest/DiagnosticsRevision/DiagnosticEntry/Capabilities |
| git | GitTopics.kt / GitEvents.kt | Repository/Branch/GitOperation/Stash/RepositoryFileStatus/DiffSummary |
| search | SearchTopics.kt / SearchEvents.kt | Search/ResultPage/Index/Symbol/WorkspaceScan |
| ai | AssistantTopics.kt / AssistantEvents.kt | Conversation/Message/ToolCall/Approval/ModelStream/Agent/ModelContext |
| security | SecurityTopics.kt / SecurityEvents.kt | Permission/Authentication/SecurityWarning/AccountSession/Notification/Trust/Certificate |
| preview | PreviewTopics.kt / PreviewEvents.kt | Preview/Navigation/DesignSelection/Resource/DesignMode/ComponentProperty |
| lifecycle | LifecycleTopics.kt / LifecycleEvents.kt | Application/Resource/Component/SystemPressure/AppMode/ProcessImportance |
| collaboration | CollaborationTopics.kt / CollaborationEvents.kt | RemoteSession/Membership/Presence/Sync/RemoteRevision/ConflictResolution |

## 5. 测试源码（6 个 CORE 测试文件）

```text
src/test/kotlin/com/zerostudio/idea/flow/event/contracts/
├── CommonTypesTest.kt
├── DomainCatalogTest.kt
├── DomainTopicSubscriptionTest.kt
├── NetworkConnectivityInvariantTest.kt
├── DomainStateMachineInvariantsTest.kt
└── ContractPrivacyReflectionTest.kt
```

- CommonTypesTest：ID、WorkspacePath、ProgressSnapshot、SequenceRange、ByteQuantity、不可变集合。
- DomainCatalogTest：18 域覆盖、Topic 唯一、Schema 对齐、Scope/预算、索引一致性。
- DomainTopicSubscriptionTest：18 个 typed Topics 均验证 Core InMemoryEventBus exact 与 SELF_AND_DESCENDANTS 层级发布/订阅。
- NetworkConnectivityInvariantTest：EnumSet 防御性复制、断网全零、networkType/transport 约束。
- DomainStateMachineInvariantsTest：终态、失败、进度、冲突、可用性与数值边界。
- ContractPrivacyReflectionTest：Event 与 State 字段的禁持类型守门。

## 6. 条件扩展文件（9 个，当前未创建）

E1 CommandAndClipboardEvents.kt；E2 TestRunnerAndCoverageEvents.kt；E3 ToolchainAndSdkEvents.kt；E4 AppUpdateAndInstallEvents.kt；E5 ConsentAndEntitlementEvents.kt；E6 AccessibilityAndLocaleEvents.kt；E7 DeviceAndLogcatEvents.kt；E8 BackupTemplateAndRecoveryEvents.kt；E9 RefactoringAndDiffEvents.kt。

**创建门禁：** 每个扩展必须同时提供真实 Producer 与 Consumer 调用点，并补齐不变量测试；不得提前注册空 Topic 或创建空壳源码。

## 7. 维护与验收

同一提交同步维护事件源码、Topic、Schema、DomainCatalog、测试、架构文档与本地图。运行：

```bash
./gradlew :flow-event:flow-event-contracts:test :flow-event:flow-event-contracts:check
```

源码存在、单测通过、Core 路由联调、下游联合编译、ABI 冻结必须分开报告。当前精确 HEAD CI 仍在执行；本地图不代表 P1–P3 已 Accepted。
