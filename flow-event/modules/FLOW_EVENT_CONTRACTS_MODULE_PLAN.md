# Flow Event Contracts — 18 业务域事件与状态契约开发计划 / 源码地图

> 规范来源：`DEVELOPMENT_PLAN.md` 第 3、4、5、6、7.2、10、11、12、14.2、14.3、14.4 节。
> 状态：P2 首批实现进行中；18 域强类型 Topic 与基础契约源码已加入工作分支，模块验收和真实 producer/consumer 闭环尚未完成。
> Gradle project：`:flow-event:flow-event-contracts`；Package：`com.zerostudio.idea.flow.event.contracts`。
> 依赖：Core 中实际使用的稳定类型；不依赖 Android、Compose、Editor implementation、Runtime、Repository、数据库、Gradle runtime、PTY、Git 或 AI provider SDK。

## 1. 目标和严格边界

Contracts 定义 18 个业务域的稳定词汇：已发生事实（Fact）、当前状态快照（State）、命令输入/结果（Command/Outcome，仅有真实协调需求时）、进度（Progress）。它不执行命令、不发送网络请求、不写数据库、不调度 Flow、不注册订阅、不实现 UI callback。

必须遵守父计划的覆盖原则：18 域是业务地图，不是要求一次性创建所有事件类。每个契约须有 producer、consumer、scope、频率、payload 大小、顺序、可靠性、取消/恢复和隐私证据；没有双端证据的候选类型保持文档规划，不创建空壳。

### 1.1 当前实现源码地图

以下为已落地文件，不代表相应域已完成业务接入或完整验收。18 个域各自拥有稳定的 `EventTopic` 和事实契约根类型；`common/Identifiers.kt` 集中维护强类型 ID、workspace 相对路径、失败码与进度快照。

```text
src/main/kotlin/com/zerostudio/idea/flow/event/contracts/
├── common/Identifiers.kt
├── interaction/InteractionEvents.kt
├── editor/EditorEvents.kt
├── workspace/WorkspaceEvents.kt
├── project/ProjectBuildEvents.kt
├── terminal/TerminalEvents.kt
├── debugger/DebuggerEvents.kt
├── network/NetworkEvents.kt
├── storage/StorageEvents.kt
├── settings/SettingsEvents.kt
├── plugin/PluginEvents.kt
├── lsp/LanguageServerEvents.kt
├── git/GitEvents.kt
├── search/SearchEvents.kt
├── ai/AssistantEvents.kt
├── security/SecurityEvents.kt
├── preview/PreviewEvents.kt
├── lifecycle/LifecycleEvents.kt
└── collaboration/CollaborationEvents.kt

src/test/kotlin/com/zerostudio/idea/flow/event/contracts/
└── DomainTopicSubscriptionTest.kt
```

首批验收测试在 Core `InMemoryEventBus` 上验证 18 个 Topic ID 唯一，并逐域发布/订阅带类型的代表事件；同时覆盖相对路径、进度及失败/取消终态约束。使用 Gradle 发行版 Kotlin 2.3.21、缓存 Coroutines 1.8.0 与本地 JUnit 兼容运行器，对 Core/Contracts/Runtime 生产源码离线编译并执行 25 项 Contracts/Runtime 测试通过；这不替代项目锁定 Kotlin 2.4.21 的正式 Gradle/JUnit 验证，根 Gradle 任务当前被 AGP 9.5.0 无法解析阻塞。当前工作树检索确认 18 域 Topic 在业务生产源码中尚无发布/订阅调用点，只有契约声明及测试引用；因此 Contracts 尚未完成真实 producer/consumer 闭环，也不能宣称 18 域业务订阅已完成。下一步需要按业务 owner 逐域迁移真实调用点，并在每个调用点具备双端语义证据后再扩展契约。

## 2. 18 个业务域的契约地图（逐项对应父计划第 3 节）

### 01 IDE 基础交互域
- 候选类型：UiInteractionEvents、NavigationEvents、WindowEvents、DialogEvents、TabEvents、PanelEvents。
- 覆盖 Click/LongClick/DoubleClick/Hover/Focus/Blur；TextInput/KeyInput/Shortcut/Paste/Copy/Cut；SelectionChanged/ItemSelected/MultiSelectionChanged；Navigate/Back/Forward/RouteChanged；Window Created/Closed/Focused/Resized；Dialog Opened/Closed/Confirmed/Cancelled/Dismissed；Tab Created/Closed/Selected/Moved；Panel Opened/Closed/Resized；Toolbar/Menu ActionTriggered/MenuOpened/MenuItemSelected。
- 约束：局部组件交互优先 callback；仅跨模块协调事件进入公共契约。Hover/Resize/Selection 应区分状态与事实。

### 02 Editor 编辑器域
- 候选类型：DocumentEvents、DocumentState、DocumentChange、CursorEvents、SelectionEvents、EditorLifecycleEvents、EditorViewportEvents、LanguageModeEvents、CodeAnalysisEvents、EditorSearchEvents、EditorReplaceEvents、EditorFormatEvents。
- 覆盖 Document Created/Opened/Closed/Renamed/Deleted/DirtyChanged/ReadOnlyChanged；Content Insert/Delete/Replace/BatchChange/TransactionCommitted；Undo/Redo/HistoryChanged；Cursor/Selection/Viewport/VisibleRange/Scroll；EditorInstance Created/Disposed/Focused/Blurred；Language/SyntaxMode/Encoding/LineEnding；Format/Search/Replace/Completion/Folding/CodeAction；Diagnostic Added/Removed/Updated；Save Requested/Started/Completed/Failed。
- 约束：高频 DocumentChange 的完整数据结构和 revision gate 归 Editor 模块；Contracts 只放跨模块稳定的粗粒度事实和 ID，不能复制 Editor 的增量实现。

### 03 File、Directory、File Tree、Workspace 域
- 候选类型：FileEvents、FileOperationEvents、FileMetadata、FileTreeEvents、FileTreeState、FileTreeRefreshEvents、WorkspaceEvents、WorkspaceState。
- 覆盖 File/Directory Created/Deleted/Moved/Renamed/Modified；FileSystem Mounted/Unmounted/Changed/Unavailable；FileTree Expanded/Collapsed/Selected/Refreshed/NodeChanged；Workspace Opened/Closed/Switched/Restored；RecentFiles Added/Removed/Cleared；FileWatcher Started/Stopped/Failed/Reconnected；Copy/Move/Delete/Rename/Compress/Extract；MetadataChanged/PermissionsChanged/Loaded/Released/Unavailable。
- 边缘契约：外部进程修改/删除、编辑冲突、大目录增量刷新、watcher reconnect、rename 后 editor/tab 同步。

### 04 Project、Module、Gradle、Build 域
- 候选类型：ProjectEvents/State、ModuleEvents、GradleEvents、BuildEvents、CompilationEvents、BuildState、BuildProgress、ArtifactEvents。
- 覆盖 Project Initialized/Opened/Closed/Switched/Reloaded；Module Added/Removed/Changed/SyncStarted/SyncCompleted；Gradle SyncStarted/Progress/Completed/Failed；Build/Compilation Started/Progress/Completed/Failed/Cancelled；Task Queued/Started/Progress/Completed/Failed/Cancelled；Dependency Resolved/Failed/Changed；Artifact Created/Updated/Deleted；SDK/JDK/NDK changed/environment invalid。
- 约束：operation/task ID 与 terminal outcome 分离；日志不放在事件 payload 中。

### 05 Terminal、Shell、ADB、Fastboot 域
- 候选类型：TerminalEvents/State/Output、CommandEvents、PtyEvents、DeviceBridgeEvents。
- 覆盖 Terminal Created/Closed/Focused/Resized；Session Started/Attached/Detached/Exited；Command Submitted/Started/Completed/Failed/Cancelled；Stdout/Stderr/OutputChunk/OutputTruncated；Input Received/Sent；Shell/Process/PTY Started/Exited/Error/Created/Resized/Closed；ADB/Fastboot DeviceConnected/Disconnected/CommandStarted/Completed/Failed。
- 约束：输出 chunk 走 Editor/Terminal 专用 stream，公共契约只暴露必要的 chunk metadata/handle；命令终态不可与普通可丢日志混为一类。

### 06 Debugger、Profiler、Runtime、Inspection 域
- 候选类型：DebuggerEvents/State、BreakpointEvents、RuntimeEvents、ProfilerEvents、InspectionEvents、PerformanceEvents。
- 覆盖 Debugger Started/Stopped/Paused/Resumed/Step/BreakpointHit/StackChanged/VariableChanged；SamplingStarted/Stopped、CPU/Memory/Network/Frame samples；ProcessStarted/Exited/Crash/Exception/ANR；Inspection Started/Progress/Completed/Failed/FindingAdded；MemoryPressure/GcObserved/SnapshotCreated/FrameJank/LatencyExceeded。
- 约束：高频 sample 只定义批次/时间/来源元数据，不设计每 sample 的大对象广播。

### 07 Network、HTTP、WebSocket 域
- 候选类型：NetworkEvents、HttpEvents、TransferEvents、WebSocketEvents、ApiOutcome。
- 覆盖 Connected/Disconnected/Unavailable/ConnectivityChanged/NetworkTypeChanged；RequestStarted/Completed/Failed；WebSocket Connected/Disconnected/MessageReceived/Error；Download/Upload Started/Progress/Completed/Failed/Cancelled；RetryScheduled/RetryExhausted/Authenticated/Unauthenticated/TokenExpired/ApiCallFailed。
- 使用域：Git、Gradle dependency、SDK download、plugin update、AI API、remote file、debug connection。
- 约束：requestId/correlationId 关联；绝不携带 Authorization、Token、cookie 或凭据。

### 08 Database、Storage、Cache、Persistence 域
- 候选类型：DatabaseEvents、StorageEvents、CacheEvents、PersistenceEvents、SnapshotEvents、MigrationEvents。
- 覆盖 Database Opened/Closed/TransactionStarted/Committed/Failed；Storage Mounted/Unavailable/Full/PermissionChanged；Cache Hit/Miss/Invalidated/Cleared；Persistence SaveStarted/Completed/Failed；Migration Started/Completed/Failed；Sync/Snapshot Started/Completed/Conflict/Created/Restored/Expired。
- 约束：契约只表达结果/状态，不替代数据库事务或 Repository；持久化事件本身不等于 Durable message delivery。

### 09 Settings、Configuration、Theme 域
- 候选类型：SettingsEvents、SettingsState、ThemeEvents、ConfigurationEvents、FeatureFlagEvents、RuntimeModeEvents。
- 覆盖 PreferenceChanged/Removed、ConfigurationLoaded/Reloaded/Invalid、Theme/DynamicColor/Font/EditorAppearance changed、ShortcutChanged、FeatureFlagChanged、LanguageChanged、ConfigurationReset；locale/RTL、accessibility/font scale、developer/safe mode 仅在跨模块需要时建约。
- 约束：当前值由 State/Repository 持有；变更事件不是配置权威存储。

### 10 Plugin、Extension、Service、Provider 域
- 候选类型：PluginEvents、ExtensionEvents、ServiceEvents、CapabilityEvents、ProviderEvents。
- 覆盖 Plugin Installed/Uninstalled/Enabled/Disabled/Loaded/Unloaded/InitializationFailed；Extension Registered/Unregistered/Activated/Deactivated；Service Started/Stopped/Restarted/Unavailable；Capability Registered/Revoked/Changed；Provider/Integration Registered/Removed/Connected/Disconnected/Failed。
- 约束：只暴露稳定 plugin/provider ID 与 capability 描述，不携带 ClassLoader、实例对象或凭据。

### 11 LSP、Language Server、Code Intelligence 域
- 候选类型：LanguageServerEvents、LanguageRequestEvents、LanguageResultEvents、DiagnosticEvents、SemanticTokenEvents。
- 覆盖 Server Started/Stopped/Crashed/Restarted/Initialized/CapabilitiesChanged；Completion/Hover/Definition/References/Rename/CodeAction/Formatting requests/results；Diagnostics Published/Cleared/Updated；SemanticTokens Requested/Updated。
- 约束：requestId、documentId、documentVersion 必须关联；stale response gate 和取消执行归 LSP/Editor owner。

### 12 Git、Version Control 域
- 候选类型：GitRepositoryEvents、GitOperationEvents、GitStatusEvents。
- 覆盖 Repository Opened/Closed/Discovered；Branch Changed/Created/Deleted；Commit Started/Completed/Failed；Fetch/Pull/Push Started/Completed/Failed；Merge/Rebase Started/Completed/Conflict；FileStatus Changed/DiffUpdated；Stash Created/Applied/Dropped。
- 约束：repository scope、operation ID、终态与 conflict ID；remote URL 凭据脱敏。

### 13 Search、Index、Symbol、Workspace Scan 域
- 候选类型：SearchEvents、IndexEvents、SymbolEvents、WorkspaceScanEvents、ReferenceIndexEvents。
- 覆盖 Search Started/Progress/Completed/Failed/Cancelled/ResultAdded/ResultRemoved；Index BuildStarted/Progress/Completed/Failed/Invalidated；Symbol Discovered/Updated/Removed；ReferenceIndex Updated/Invalidated；WorkspaceScan Started/Progress/Completed/Failed。
- 约束：大结果分页/增量交付，契约携带 cursor/range/handle，不携带全量索引。

### 14 AI Assistant、Conversation、Agent、Tool 域
- 候选类型：ConversationEvents、AgentEvents、ToolCallEvents、ApprovalEvents、ModelContextEvents。
- 覆盖 Conversation Created/Closed/Selected；Message Submitted/Received/Updated/Failed；Stream ChunkReceived/Completed/Cancelled/Failed；Tool CallStarted/CallCompleted/CallFailed/ApprovalRequested；Agent Started/Progress/Completed/Failed/Cancelled；Context/Model changed、RequestCancelled；Approval Requested/Granted/Denied。
- 约束：token chunk 用会话级专用流；correlation/causation ID 连接审批和工具执行；prompt、token、私密上下文不进入公共事件。

### 15 Notification、Permission、Authentication、Security 域
- 候选类型：NotificationEvents、PermissionEvents、AuthenticationEvents、SecurityEvents、AccountEvents、SessionEvents、InAppNotificationEvents、TelemetryConsentEvents、AuditEvents。
- 覆盖 Notification Created/Updated/Dismissed/ActionInvoked；Permission Requested/Granted/Denied/Revoked；Authentication Required/Succeeded/Failed/Expired；Security WarningRaised/CertificateChanged/TrustStateChanged。
- 横切补充归属：Account/Profile/session/tenant identity、capability grant/revoke、telemetry consent 与审计元数据可放本域或由对应 owner 维护；只传稳定 ID，不传 credential/raw PII。In-app notification 事件不替代持久通知仓库。

### 16 Preview、WebView、Design、Layout 域
- 候选类型：PreviewEvents、WebViewEvents、DesignEvents、PreviewResourceEvents。
- 覆盖 Preview Started/Updated/Stopped/Failed/Reloaded；WebView Loaded/Failed/NavigationChanged/MessageReceived；Design ModeChanged/LayoutChanged/ComponentSelected/ComponentPropertyChanged；Resource Reloaded/Missing/Resolved。
- 约束：Preview instance ID 与资源引用；不携带 WebView/renderer/platform 对象。

### 17 Application、Lifecycle、Resource 域
- 候选类型：ApplicationLifecycleEvents、ResourceLifecycleEvents、SystemPressureEvents、AppModeEvents、OperationEvents/State/Progress/Outcome（仅跨域 operation lifecycle 有实际共享消费者时）。
- 覆盖 Application Started/Stopping/ConfigurationChanged/Foreground/Background；Activity/Fragment Created/Started/Resumed/Paused/Stopped/Destroyed；Service Connected/Disconnected/Started/Stopped；System MemoryPressure/LowStorage/ProcessImportanceChanged；Resource Created/Disposed/Released/Unavailable；Subscription Created/Paused/Resumed/Cancelled/Failed。
- 约束：平台生命周期对象不进入契约；operation state machine 由 Runtime 协调、业务 executor 执行。

### 18 Collaboration、Remote、Synchronization 域
- 候选类型：RemoteSessionEvents、CollaborationEvents、SyncEvents、PresenceEvents、ConflictEvents。
- 覆盖 RemoteSession Connected/Disconnected/Reconnected/Failed；Collaboration Joined/Left/PresenceChanged；RemoteDocument Changed/CursorChanged/SelectionChanged；Sync Started/Progress/Completed/Conflict/Resolved。
- 约束：source/actor identity、revision/vector/operation ID 和 conflict resolution strategy 是扩展字段候选；不宣称实现 CRDT/OT。

## 3. 跨 18 域契约分类和字段规范

每个公开类型在 KDoc 中标记 Fact、State snapshot、Command request、Progress 或 Terminal outcome。不得把请求命名成 Completed 事实。

按需字段：
- 稳定 ID：workspace/project/document/editorInstance/file/task/session/repository/plugin/request/operation。
- correlationId/causationId：串联业务流程；不代表顺序或授权。
- revision/version：领域状态版本；与 Core EventSequence/schemaVersion 区分。
- 时间：业务 instant 用 UTC wall clock；耗时/deadline 用 monotonic clock。
- 分页/批次：cursor、offset/range、chunkIndex、batchId、isTerminal；大结果用 resource handle。
- 错误：稳定 error category/code + safe message；不把 Throwable 或 payload 放入公共事件。
- 隐私：禁止 password/private key/access token/cookie/Authorization/raw credential；AI prompt、文档正文、终端原始输出、完整 HTTP header 默认不进入公共事件和诊断。

不要为所有事件强制引入一个巨型 EventEnvelope；优先复用 Core envelope 与稳定 identity，领域专属字段保持局部。

## 4. 七个横切契约族如何归入原 18 域

父计划 14.3 的 account、operation、resource、configuration、telemetry、system、messaging 是**横切契约族**，不是新增七个业务域：
- account/session → 15 Security/Auth；tenant/workspace switch 由 03/04/18 owner 引用稳定 ID；
- operation → 04 Build、05 Terminal、07 Network、08 Storage、12 Git、14 AI 等具体业务域的操作生命周期，跨域通用 OperationOutcome 才在 17/Runtime 边界定义；
- resource → 03 File/Workspace、08 Storage、16 Preview、17 Lifecycle 的资源事实；
- configuration/feature flag/runtime mode → 09 Settings；
- telemetry consent/audit → 15 Security/Privacy，系统运行诊断指标由 Diagnostics；
- system pressure/app mode → 06 Runtime/Performance 与 17 Application/Lifecycle；
- messaging/in-app notification → 15 Notification。
不得把 18 域扩张成 25 域，也不得把横切契约集中成无 owner 的全局事件集合。

## 5. 目标源码地图

```text
flow-event-contracts/src/main/kotlin/com/zerostudio/idea/flow/event/contracts/
├── common/        WorkspaceId.kt, ProjectId.kt, DocumentId.kt,
│                 EditorInstanceId.kt, ResourceId.kt, TaskId.kt,
│                 SessionId.kt, PluginId.kt, RequestId.kt
├── interaction/   UiInteractionEvents.kt, NavigationEvents.kt,
│                 WindowEvents.kt, DialogEvents.kt, TabEvents.kt, PanelEvents.kt
├── editor/        DocumentEvents.kt, DocumentState.kt, DocumentChange.kt,
│                 CursorEvents.kt, SelectionEvents.kt, EditorLifecycleEvents.kt
├── file/          FileEvents.kt, FileOperationEvents.kt, FileMetadata.kt
├── filetree/      FileTreeEvents.kt, FileTreeState.kt, FileTreeRefreshEvents.kt
├── workspace/     WorkspaceEvents.kt, WorkspaceState.kt
├── project/       ProjectEvents.kt, ProjectState.kt, ModuleEvents.kt
├── build/         GradleEvents.kt, BuildEvents.kt, CompilationEvents.kt,
│                 BuildState.kt, BuildProgress.kt, ArtifactEvents.kt
├── terminal/      TerminalEvents.kt, TerminalState.kt, TerminalOutput.kt,
│                 CommandEvents.kt, PtyEvents.kt, DeviceBridgeEvents.kt
├── debugger/      DebuggerEvents.kt, DebuggerState.kt, BreakpointEvents.kt,
│                 RuntimeEvents.kt, ProfilerEvents.kt
├── network/       NetworkEvents.kt, HttpEvents.kt, TransferEvents.kt
├── storage/       DatabaseEvents.kt, StorageEvents.kt, CacheEvents.kt,
│                 PersistenceEvents.kt, SnapshotEvents.kt
├── settings/      SettingsEvents.kt, SettingsState.kt, ThemeEvents.kt,
│                 ConfigurationEvents.kt, FeatureFlagEvents.kt, RuntimeModeEvents.kt
├── plugin/        PluginEvents.kt, ExtensionEvents.kt, ServiceEvents.kt, CapabilityEvents.kt
├── lsp/           LanguageServerEvents.kt, LanguageRequestEvents.kt,
│                 LanguageResultEvents.kt, DiagnosticEvents.kt
├── git/           GitRepositoryEvents.kt, GitOperationEvents.kt, GitStatusEvents.kt
├── search/        SearchEvents.kt, IndexEvents.kt, SymbolEvents.kt
├── ai/            ConversationEvents.kt, AgentEvents.kt, ToolCallEvents.kt
├── security/      NotificationEvents.kt, PermissionEvents.kt,
│                 AuthenticationEvents.kt, SecurityEvents.kt, AccountEvents.kt, SessionEvents.kt
├── preview/       PreviewEvents.kt, WebViewEvents.kt, DesignEvents.kt
├── lifecycle/     ApplicationLifecycleEvents.kt, ResourceLifecycleEvents.kt,
│                 OperationEvents.kt, SystemPressureEvents.kt, AppModeEvents.kt
└── collaboration/ RemoteSessionEvents.kt, CollaborationEvents.kt, SyncEvents.kt
```

上述是候选职责地图。若真实类型只由一个 feature 使用，应留在 feature；先审计再决定公共化。不要因目录存在就创建空文件。

## 6. 与其余七模块的协作

- Core：只依赖稳定 Event/Topic/ID/Scope 类型；不复制 envelope/sequence。
- Android：提供平台对象外的纯 Kotlin 事件与状态，adapter 不得把 Activity/Context/Intent/Uri 放入 payload。
- Editor：Contracts 提供 document/project ID 与粗粒度事实；高频 delta/revision/Journal 属 Editor。
- Runtime：Contracts 提供 operation/request/result 的稳定名词；Runtime 管协调、timeout、cancel、late response。
- Testing：按真实契约字段验证顺序、重复、终态、redaction 和 schema compatibility。
- Benchmark：只提供轻量 payload/sample；不定义性能指标。
- Diagnostics：只允许安全 ID/状态元数据；不允许输出正文或凭据。

## 7. 实施顺序与门禁

1. 18 域调用点审计：producer/consumer、现有类型、thread/lifecycle、频率、payload、失败终态、隐私。
2. 基础域：03 Workspace/File、04 Project/Build、09 Settings、17 Lifecycle；形成真实 producer-consumer 闭环。
3. 操作域：05 Terminal、07 Network、08 Storage、12 Git、13 Search；明确 operationId/progress/outcome/cancel。
4. 复杂域：02 Editor、06 Debugger、10 Plugin、11 LSP、14 AI、15 Security、16 Preview、18 Collaboration。
5. 每个类型完成 API/KDoc/schema/source compatibility、依赖图和 redaction review。
6. Kotlin/JVM compile/test、consumer compile、API surface、exact-head CI；同步父计划逐文件状态。

禁止宣称 Contracts 已提供 IPC、持久化、离线补发、ACK、Exactly-once、CRDT/OT 或业务命令执行。
