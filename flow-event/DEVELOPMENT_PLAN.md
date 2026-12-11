# ZeroStudio Flow Event — 全场景开发计划与源码地图

> 状态：P1 Core 开发中；实现进度、源码差异与验证门槛以第 13 节为准。
> 目标：为 ZeroStudio 建立统一、强类型、可组合、可观测、可测试的 Kotlin Flow 事件基础设施，覆盖 IDE 当前业务与未来扩展场景。
> 约束：简单场景保持简单；复杂场景按需引入隔离、背压、顺序、持久化和恢复能力。事件系统不替代 UI 回调、Repository、数据库事务、任务执行器或 IPC。

## 1. 设计目标与边界

### 1.1 目标

- 覆盖应用内跨组件、跨模块、跨项目、跨文档、跨编辑器实例的事件通信。
- 提供广播、状态、单消费者队列、外部回调桥接、派生流和可靠消息等不同语义。
- 明确事件顺序、缓冲、背压、溢出、取消、异常隔离和资源释放规则。
- 支持 Android Lifecycle、Compose、后台服务、编辑器、终端、构建、LSP、Git、插件和 AI 等业务域。
- 为调试提供订阅拓扑、事件追踪、延迟、丢弃、队列深度和泄漏诊断。
- 允许业务模块只依赖所需的最小 API，避免所有业务都依赖复杂全局 Hub。

### 1.2 非目标与边界

- 普通 Compose 组件内部点击、状态提升和局部交互优先使用回调、State hoisting，不强制发布全局事件。
- UI 状态的权威来源仍由 ViewModel/Store/Repository 持有；StateFlow 用于暴露状态，不替代数据层。
- 数据库提交成功必须由数据库事务结果确认，不能以事件发布成功代替。
- Channel 适合进程内工作交接，不等于持久化任务队列。
- SharedFlow 不提供持久化、逐消费者 ACK、断线补发或自动重试。
- 不把大对象、Activity、View、Context、凭据、私钥或完整文档快照塞进通用事件。
- 不以“事件类数量”作为覆盖率目标；先定义语义和契约，再按真实调用场景增加事件。

## 2. 总体模块地图

最终建议 8 个正式模块，另有一个迁移期兼容模块：

```text
ZeroStudio/
├── event/                              # 旧 EventBus，迁移期间保留
└── flow-event/
    ├── flow-event-core/                # 纯 Kotlin 核心 API 与投递语义
    ├── flow-event-contracts/           # IDE 业务事件与状态契约
    ├── flow-event-android/             # Lifecycle、Compose、Android 回调适配
    ├── flow-event-editor/              # 编辑器增量事件、版本和 Journal
    ├── flow-event-runtime/             # Hub、Domain、Scope、订阅生命周期
    ├── flow-event-testing/             # Fake、测试工具和契约测试
    ├── flow-event-benchmark/           # 性能与压力基准
    ├── flow-event-diagnostics/         # 诊断、追踪、拓扑、泄漏检测
    ├── flow-event-compat/              # 临时旧 EventBus 兼容桥，最终删除
    ├── DEVELOPMENT_PLAN.md             # 本计划与源码地图
    └── README.md                       # 模块使用、依赖和迁移说明
```

正式模块依赖方向：

```text
flow-event-core
   ↑          ↑
contracts   android
   ↑          ↑
editor     runtime
   ↑          ↑
testing   diagnostics
   ↑
benchmark（测试/基准，不进入普通 APK runtime）
compat → core + contracts + 旧 event（仅迁移期）
```

建议依赖规则：
- core：Kotlin/JVM，无 Android、Compose、业务模块依赖。
- contracts：Kotlin/JVM，依赖 core 中的基础事件标记/ID；不依赖 Android。
- editor：核心增量模型优先 Kotlin/JVM；只有 Sora/Android 适配部分才依赖 Android API，必要时拆出 adapter source set 或放入 android 集成层。
- android：Android Library，依赖 core；按需使用 Lifecycle 与 Compose 相关库。
- runtime：运行时组装层，依赖 core、contracts；Android 生命周期桥接按实际需要依赖 android。
- testing：测试工具模块，不进入生产 APK。
- benchmark：独立基准模块，不进入生产 APK。
- diagnostics：可选依赖，不强制普通业务模块引入。
- compat：仅迁移期存在，不能成为新业务 API。

## 3. 全场景业务事件地图（18 个业务域）

以下是覆盖地图，不代表每个事件都必须立刻实现。每项事件应明确：产生者、消费者、作用域、可靠性等级、顺序要求、负载大小、频率、取消/恢复策略。

### 01. IDE 基础交互域
- UI Interaction：Click、LongClick、DoubleClick、Hover、Focus、Blur。
- Input：TextInput、KeyInput、Shortcut、Paste、Copy、Cut。
- Selection：SelectionChanged、ItemSelected、MultiSelectionChanged。
- Navigation：Navigate、Back、Forward、RouteChanged。
- Window：WindowCreated、WindowClosed、WindowFocused、WindowResized。
- Dialog/Popup：Opened、Closed、Confirmed、Cancelled、Dismissed。
- Tab/Panel：TabCreated、TabClosed、TabSelected、TabMoved、PanelOpened、PanelClosed、PanelResized。
- Toolbar/Menu：ActionTriggered、MenuOpened、MenuItemSelected。
- 规则：组件内部交互优先回调；跨模块动作、全局快捷键和导航协调才使用事件。

### 02. Editor 编辑器域
- Document：Created、Opened、Closed、Renamed、Deleted、DirtyChanged、ReadOnlyChanged。
- Content：Insert、Delete、Replace、BatchChange、TransactionCommitted。
- History：Undo、Redo、HistoryChanged。
- Cursor/Selection：CursorMoved、SelectionChanged、SelectionCleared。
- Viewport：ViewportChanged、VisibleRangeChanged、ScrollChanged。
- Editor Instance：Created、Disposed、Focused、Blurred。
- Language：LanguageChanged、SyntaxModeChanged、EncodingChanged、LineEndingChanged。
- Editing Features：Format、Search、Replace、Completion、Folding、CodeAction。
- Diagnostics：DiagnosticAdded、Removed、Updated。
- Save：Requested、Started、Completed、Failed。
- 规则：内容修改走有序增量流；光标/选择/视口走状态流或 conflate；补全/分析最新请求用 flatMapLatest；历史记录独立 Journal；不广播整份文档。

### 03. File、Directory、File Tree、Workspace 域
- File/Directory：Created、Deleted、Moved、Renamed、Modified。
- FileSystem：Mounted、Unmounted、Changed、Unavailable。
- FileTree：Expanded、Collapsed、Selected、Refreshed、NodeChanged。
- Workspace：Opened、Closed、Switched、Restored。
- RecentFiles：Added、Removed、Cleared。
- FileWatcher：Started、Stopped、Failed、Reconnected。
- FileOperation：Copy、Move、Delete、Rename、Compress、Extract。
- Metadata/Resource：MetadataChanged、PermissionsChanged、Loaded、Released、Unavailable。
- 边缘情况：外部进程修改/删除文件、编辑中外部冲突、大目录增量刷新、监听器断开恢复、重命名后编辑器和标签页同步。

### 04. Project、Module、Gradle、Build 域
- Project：Initialized、Opened、Closed、Switched、Reloaded。
- Module：Added、Removed、Changed、SyncStarted、SyncCompleted。
- Gradle：SyncStarted、SyncProgress、SyncCompleted、SyncFailed。
- Build/Compilation：Started、Progress、Completed、Failed、Cancelled。
- Task：Queued、Started、Progress、Completed、Failed、Cancelled。
- Dependency：Resolved、Failed、Changed。
- Artifact：Created、Updated、Deleted。
- Environment：SDKChanged、JDKChanged、NDKChanged、EnvironmentInvalid。
- 规则：构建任务有独立 Task/Build 状态与日志流；日志批量传输；取消必须连接实际 Job/进程。

### 05. Terminal、Shell、ADB、Fastboot 域
- Terminal：Created、Closed、Focused、Resized。
- Session：Started、Attached、Detached、Exited。
- Command：Submitted、Started、Completed、Failed、Cancelled。
- Output：Stdout、Stderr、OutputChunk、OutputTruncated。
- Input：Received、Sent。
- Shell/Process/PTY：Started、Exited、Error、Created、Resized、Closed。
- ADB/Fastboot：DeviceConnected、DeviceDisconnected、CommandStarted、CommandCompleted、CommandFailed。
- 规则：按数据块而非字符发布；输出缓冲有界；UI 可合并渲染帧但不能静默丢失命令终态；断开时释放 Session、PTY 和订阅。

### 06. Debugger、Profiler、Runtime、Inspection 域
- Debugger：Started、Stopped、Paused、Resumed、Step、BreakpointHit、StackChanged、VariableChanged。
- Profiler：SamplingStarted、SamplingStopped、CpuSample、MemorySample、NetworkSample、FrameSample。
- Runtime：ProcessStarted、ProcessExited、Crash、Exception、ANR。
- Inspection：Started、Progress、Completed、Failed、FindingAdded。
- Memory/Performance：MemoryPressure、GcObserved、SnapshotCreated、FrameJank、LatencyExceeded。
- 规则：高频采样使用采样、聚合和批量通道，避免逐样本全局广播。

### 07. Network、HTTP、WebSocket 域
- Network：Connected、Disconnected、Unavailable、ConnectivityChanged、NetworkTypeChanged。
- HTTP：RequestStarted、RequestCompleted、RequestFailed。
- WebSocket：Connected、Disconnected、MessageReceived、Error。
- Transfer：Download/Upload Started、Progress、Completed、Failed、Cancelled。
- Retry/Auth/API：RetryScheduled、RetryExhausted、Authenticated、Unauthenticated、TokenExpired、ApiCallFailed。
- 使用场景：Git、Gradle 依赖、SDK 下载、插件更新、AI API、远程文件和调试连接。
- 规则：请求/响应关联 requestId；敏感头、Token 和凭据不进入事件负载。

### 08. Database、Storage、Cache、Persistence 域
- Database：Opened、Closed、TransactionStarted、Committed、Failed。
- Storage：Mounted、Unavailable、Full、PermissionChanged。
- Cache：Hit、Miss、Invalidated、Cleared。
- Persistence：SaveStarted、SaveCompleted、SaveFailed。
- Migration：Started、Completed、Failed。
- Sync/Snapshot：SyncStarted、SyncCompleted、SyncConflict、SnapshotCreated、Restored、Expired。
- 规则：事件只通知结果，不替代事务、Repository 或持久化事实来源。

### 09. Settings、Configuration、Theme 域
- PreferenceChanged、PreferenceRemoved、ConfigurationLoaded、Reloaded、Invalid。
- ThemeChanged、DynamicColorChanged、FontChanged、EditorAppearanceChanged。
- ShortcutChanged、FeatureFlagChanged、LanguageChanged、ConfigurationReset。
- 规则：当前配置用 StateFlow；变更通知可用 SharedFlow；持久化由 Repository 管理。

### 10. Plugin、Extension、Service、Provider 域
- Plugin：Installed、Uninstalled、Enabled、Disabled、Loaded、Unloaded、InitializationFailed。
- Extension：Registered、Unregistered、Activated、Deactivated。
- Service：Started、Stopped、Restarted、Unavailable。
- Capability：Registered、Revoked、Changed。
- Provider/Integration：Registered、Removed、Connected、Disconnected、Failed。
- 规则：插件卸载必须释放其订阅、Job、监听器和资源；不能由宿主永久持有插件类对象。

### 11. LSP、Language Server、Code Intelligence 域
- Server：Started、Stopped、Crashed、Restarted、Initialized、CapabilitiesChanged。
- Requests：Completion、Hover、Definition、References、Rename、CodeAction、Formatting。
- Results：对应 Received/Completed/Failed/Cancelled。
- Diagnostics：Published、Cleared、Updated。
- Semantic Tokens：Requested、Updated。
- 规则：requestId、documentId、documentVersion 必须关联；过期响应不得覆盖新版本；请求取消应传播到实际协程/协议请求。

### 12. Git、Version Control 域
- Repository：Opened、Closed、Discovered。
- Branch：Changed、Created、Deleted。
- Commit：Started、Completed、Failed。
- Remote：Fetch、Pull、Push Started/Completed/Failed。
- Merge/Rebase：Started、Completed、Conflict。
- File Status：Changed、DiffUpdated。
- Stash：Created、Applied、Dropped。
- 规则：仓库作用域隔离；操作进度与最终结果分开；冲突结果保留可追踪 ID。

### 13. Search、Index、Symbol、Workspace Scan 域
- Search：Started、Progress、Completed、Failed、Cancelled、ResultAdded、ResultRemoved。
- Index：BuildStarted、BuildProgress、BuildCompleted、BuildFailed、Invalidated。
- Symbol：Discovered、Updated、Removed。
- ReferenceIndex：Updated、Invalidated。
- WorkspaceScan：Started、Progress、Completed、Failed。
- 规则：大型结果分页/增量交付；索引数据本身由索引服务持有，不广播全量索引。

### 14. AI Assistant、Conversation、Agent、Tool 域
- Conversation：Created、Closed、Selected。
- Message：Submitted、Received、Updated、Failed。
- Stream：ChunkReceived、Completed、Cancelled、Failed。
- Tool：CallStarted、CallCompleted、CallFailed、ApprovalRequested。
- Agent：Started、Progress、Completed、Failed、Cancelled。
- Context/Model：ContextChanged、ModelChanged、RequestCancelled。
- Approval：Requested、Granted、Denied。
- 规则：Token/Chunk 使用会话级流；工具调用用 correlationId；敏感上下文需权限边界和脱敏。

### 15. Notification、Permission、Authentication、Security 域
- Notification：Created、Updated、Dismissed、ActionInvoked。
- Permission：Requested、Granted、Denied、Revoked。
- Authentication：Required、Succeeded、Failed、Expired。
- Security：WarningRaised、CertificateChanged、TrustStateChanged。
- 规则：不得广播密码、私钥、访问令牌、完整凭据或其他敏感材料。

### 16. Preview、WebView、Design、Layout 域
- Preview：Started、Updated、Stopped、Failed、Reloaded。
- WebView：Loaded、Failed、NavigationChanged、MessageReceived。
- Design：ModeChanged、LayoutChanged、ComponentSelected、ComponentPropertyChanged。
- Resource：Reloaded、Missing、Resolved。
- 规则：预览实例独立作用域；频繁布局变更可合并，只保留必要状态。

### 17. Application、Lifecycle、Resource 域
- Application：Started、Stopping、ConfigurationChanged、Foreground、Background。
- Activity/Fragment：Created、Started、Resumed、Paused、Stopped、Destroyed。
- Service：Connected、Disconnected、Started、Stopped。
- System：MemoryPressure、LowStorage、ProcessImportanceChanged。
- Resource：Created、Disposed、Released、Unavailable。
- Subscription：Created、Paused、Resumed、Cancelled、Failed。
- 规则：生命周期收集取消不等于事件补发；恢复后状态由 StateFlow 重新获取；可靠后台工作不绑定短生命周期 UI。

### 18. Collaboration、Remote、Synchronization 域
- RemoteSession：Connected、Disconnected、Reconnected、Failed。
- Collaboration：Joined、Left、PresenceChanged。
- RemoteDocument：Changed、CursorChanged、SelectionChanged。
- Sync：Started、Progress、Completed、Conflict、Resolved。
- 规则：预留 source/actor identity、版本和冲突模型；首期只定义扩展边界，不要求实现完整协作编辑。

## 4. 通用事件语义与 API 分级

### 4.1 四级使用模型

- L1 简单事件：模块内轻量广播/状态，直接使用 SharedFlow/StateFlow；不要求 Domain、Registry 或复杂配置。
- L2 普通业务事件：跨模块、按类型/项目/文档过滤，使用 EventTopic、EventScope、SubscriptionHandle。
- L3 高频/有序流：编辑器修改、终端输出、构建日志、LSP 流，使用专用流、Channel、有界缓冲、序列/版本校验和恢复策略。
- L4 可靠事件：需要持久化、确认、重试、去重、回放或跨进程传递时使用 Journal/持久化队列/消息适配器，不伪装成 SharedFlow 保证。

### 4.2 基础 API 目标

API 应提供简单入口和显式高级入口，签名最终由实现阶段验证：

```kotlin
interface Event

interface EventPublisher {
    suspend fun <T : Event> publish(topic: EventTopic<T>, event: T): DeliveryResult
    fun <T : Event> tryPublish(topic: EventTopic<T>, event: T): DeliveryResult
}

interface EventSubscriber {
    fun <T : Event> events(topic: EventTopic<T>): Flow<EventEnvelope<T>>
}

interface EventStateStore {
    fun <T : Any> state(key: StateKey<T>): StateFlow<T>
}
```

目标用法示意：

```kotlin
eventHub.publish(SettingsChanged(...))
eventHub.events<SettingsChanged>().collect { event -> /* handle */ }
projectEvents(projectId).collect { event -> /* handle project events */ }
searchRequests.flatMapLatest(::search).collect(::renderResults)
taskQueue.send(task)
```

注意：
- tryPublish 的成功只表示按定义成功接纳/发出，不表示所有消费者已处理完成。
- publish 的挂起/返回语义必须写入契约，不能在不同实现中含义不一致。
- 对广播消费者是否隔离队列必须显式定义；不能默认 SharedFlow 会给每个消费者提供独立背压隔离。
- 取消异常必须继续传播；不能吞掉 CancellationException；禁止 GlobalScope。
- 普通消费者异常在消费者边界隔离，但不能破坏结构化并发取消语义。

### 4.3 Flow 原语选型

| 场景 | 首选机制 | 注意事项 |
|---|---|---|
| 多订阅者广播 | SharedFlow | 共享缓冲语义，不是持久消息队列 |
| 最新状态 | StateFlow | 状态合并，适合当前值 |
| 单消费者工作队列 | Channel | 明确容量、关闭、取消和所有权 |
| 外部回调 | callbackFlow | awaitClose 中注销监听器 |
| 派生状态 | combine | 注意上游生命周期 |
| 多源合并 | merge | 需要定义顺序是否有意义 |
| 最新请求 | flatMapLatest | 取消旧请求并传播取消 |
| 高频 UI 状态 | conflate | 仅适用于允许跳过中间状态的场景 |
| 输入防抖 | debounce | 不适合必须逐条保留的操作 |
| 有界缓冲 | buffer | 明确容量和溢出策略 |

### 4.4 投递、可靠性与溢出策略

业务层定义：
- SUSPEND：生产者等待容量。
- DROP_OLDEST：丢弃最旧数据，仅用于允许丢失的状态/采样。
- DROP_LATEST：拒绝最新数据。
- CONFLATE：仅保留最新状态。
- REJECT：立即拒绝并显式返回。
- RESYNC：检测缺口后请求快照/重同步，是业务恢复策略，不是 Flow 内置 overflow 常量。

可靠性等级：
- Ephemeral：短暂通知，不保证重放。
- State：当前状态可重新读取。
- Ordered：同一 key/partition 内有序。
- Durable：持久化后可恢复。
- Acknowledged：消费者显式确认，必要时有限重试。
- Replayable：可按游标重放历史。

不要对文本编辑增量、关键命令终态或不可逆操作结果使用静默 DROP_OLDEST。可靠事件需定义幂等键、ACK、重试上限、死信/失败记录、过期策略和恢复行为。

## 5. 作用域、隔离与生命周期

作用域层级：

```text
Application
  └── Workspace
      └── Project
          ├── Document
          │   ├── EditorInstance A
          │   └── EditorInstance B
          ├── TerminalSession
          ├── Build/Task
          ├── DebugSession
          └── Plugin/LanguageServer
```

关键语义：
- 同一 Document 的内容版本和增量变更是共享资源。
- 同一 Document 的多个 EditorInstance 各自拥有光标、选择、滚动和视口状态。
- Workspace/Project 关闭时，子作用域订阅和任务按策略取消/收尾。
- UI 生命周期停止时取消 UI 收集；状态通过 StateFlow 恢复，不能假定短暂事件自动补发。
- 插件卸载、LSP 退出、终端断开时必须释放订阅、回调、Job、队列和资源。
- 跨项目事件必须携带稳定 ID 并经过 scope matcher，禁止仅依赖全局默认 Hub 隐式广播。

## 6. 统一事件元数据与契约规范

通用元数据建议包含：
- eventId：事件唯一标识。
- correlationId：同一业务操作的关联 ID。
- causationId：触发当前事件的上游事件 ID。
- source：模块、进程或外部系统来源。
- scopeId：所属作用域。
- timestamp：产生时间。
- sequence：同一有序分区内的序列号。
- schemaVersion：契约版本。

事件负载规范：
- 不可变、强类型、可序列化边界清晰。
- 使用 DocumentId、ProjectId、WorkspaceId、EditorInstanceId、TaskId 等稳定标识。
- 不携带 Activity、View、Context、可变集合或不受控 Any?。
- 大数据通过 ID/句柄/专用数据流读取，不重复复制到事件。
- 对跨进程/持久化事件定义 schema version 和兼容策略。
- 高频场景可使用批次元数据或轻量内部 envelope，避免每条事件过度分配。

## 7. 源码地图

### 7.1 flow-event-core

包：`com.zerostudio.idea.flow.event.core`

```text
api/
  Event.kt
  EventPublisher.kt
  EventSubscriber.kt
  EventStream.kt
  EventTopic.kt
  EventSubscription.kt
model/
  EventEnvelope.kt
  EventMetadata.kt
  EventId.kt
  EventSequence.kt
  EventVersion.kt
  EventOrigin.kt
scope/
  EventScope.kt
  EventScopeId.kt
  EventScopeType.kt
  EventScopeMatcher.kt
stream/
  SharedEventStream.kt
  StateEventStream.kt
  ChannelEventStream.kt
  EventStreamConfig.kt
  EventStreamFactory.kt
delivery/
  DeliveryMode.kt
  DeliveryResult.kt
  BufferPolicy.kt
  OverflowPolicy.kt
  BackpressurePolicy.kt
  ReliabilityLevel.kt
  EventDeliveryOptions.kt
dispatch/
  EventDispatcher.kt
  EventDispatchers.kt
  EventDispatchResult.kt
subscription/
  SubscriptionHandle.kt
  SubscriptionOptions.kt
  SubscriptionRegistry.kt
error/
  EventErrorHandler.kt
  EventDeliveryException.kt
  SubscriberFailure.kt
util/
  FlowExtensions.kt
  EventValidation.kt
```

### 7.2 flow-event-contracts

包：`com.zerostudio.idea.flow.event.contracts`

```text
common/
  WorkspaceId.kt  ProjectId.kt  DocumentId.kt
  EditorInstanceId.kt  ResourceId.kt  TaskId.kt
  SessionId.kt  PluginId.kt  RequestId.kt
interaction/
  UiInteractionEvents.kt  NavigationEvents.kt
  WindowEvents.kt  DialogEvents.kt  TabEvents.kt  PanelEvents.kt
editor/
  DocumentEvents.kt  DocumentState.kt  DocumentChange.kt
  CursorEvents.kt  SelectionEvents.kt  EditorLifecycleEvents.kt
file/
  FileEvents.kt  FileOperationEvents.kt  FileMetadata.kt
filetree/
  FileTreeEvents.kt  FileTreeState.kt  FileTreeRefreshEvents.kt
workspace/
  WorkspaceEvents.kt  WorkspaceState.kt
project/
  ProjectEvents.kt  ProjectState.kt  ModuleEvents.kt
build/
  GradleEvents.kt  BuildEvents.kt  CompilationEvents.kt
  BuildState.kt  BuildProgress.kt  ArtifactEvents.kt
terminal/
  TerminalEvents.kt  TerminalState.kt  TerminalOutput.kt
  CommandEvents.kt  PtyEvents.kt  DeviceBridgeEvents.kt
debugger/
  DebuggerEvents.kt  DebuggerState.kt  BreakpointEvents.kt
  RuntimeEvents.kt  ProfilerEvents.kt
network/
  NetworkEvents.kt  HttpEvents.kt  TransferEvents.kt
storage/
  DatabaseEvents.kt  StorageEvents.kt  CacheEvents.kt
  PersistenceEvents.kt  SnapshotEvents.kt
settings/
  SettingsEvents.kt  SettingsState.kt  ThemeEvents.kt
plugin/
  PluginEvents.kt  ExtensionEvents.kt  ServiceEvents.kt
lsp/
  LanguageServerEvents.kt  LanguageRequestEvents.kt
  LanguageResultEvents.kt  DiagnosticEvents.kt
git/
  GitRepositoryEvents.kt  GitOperationEvents.kt  GitStatusEvents.kt
search/
  SearchEvents.kt  IndexEvents.kt  SymbolEvents.kt
ai/
  ConversationEvents.kt  AgentEvents.kt  ToolCallEvents.kt
security/
  NotificationEvents.kt  PermissionEvents.kt  AuthenticationEvents.kt
  SecurityEvents.kt
preview/
  PreviewEvents.kt  WebViewEvents.kt  DesignEvents.kt
lifecycle/
  ApplicationLifecycleEvents.kt  ResourceLifecycleEvents.kt
collaboration/
  RemoteSessionEvents.kt  CollaborationEvents.kt  SyncEvents.kt
```

### 7.3 flow-event-android

```text
lifecycle/
  LifecycleEventCollector.kt  LifecycleSubscription.kt
  LifecycleScopeProvider.kt  LifecycleFlowExtensions.kt
compose/
  CollectEventAsState.kt  CollectEventWithLifecycle.kt
  EventEffect.kt
dispatcher/
  AndroidEventDispatchers.kt  MainThreadEventDispatcher.kt
callback/
  CallbackFlowAdapter.kt  ListenerRegistration.kt
util/
  ActivityEventExtensions.kt  FragmentEventExtensions.kt
```

### 7.4 flow-event-editor

包：`com.zerostudio.idea.flow.event.editor`

```text
api/
  DocumentEventPublisher.kt  DocumentEventSubscriber.kt
  EditorEventAdapter.kt
model/
  DocumentChange.kt  DocumentSnapshot.kt  DocumentRevision.kt
  DocumentVersion.kt  DocumentTransaction.kt
  TextRange.kt  TextEdit.kt  CursorPosition.kt  SelectionRange.kt
change/
  IncrementalChangeStream.kt  DocumentChangeProcessor.kt
  DocumentChangeMerger.kt  DocumentVersionValidator.kt
  DocumentResyncController.kt  DocumentChangeSequencer.kt
state/
  DocumentStateStore.kt  EditorStateStore.kt
  CursorStateStore.kt  SelectionStateStore.kt
journal/
  DocumentChangeJournal.kt  InMemoryChangeJournal.kt
  JournalEntry.kt  JournalCursor.kt  JournalReplay.kt
adapter/
  SoraEditorEventAdapter.kt  DocumentProviderAdapter.kt
  EditorInstanceRegistry.kt
isolation/
  DocumentEventScope.kt  EditorInstanceScope.kt
  DocumentScopeRegistry.kt
internal/
  ChangeBuffer.kt  ChangeBatch.kt  VersionGapDetector.kt
interaction/
  EditorInteractionEvents.kt  EditorViewportEvents.kt
language/
  LanguageModeEvents.kt  SyntaxHighlightEvents.kt
  CodeAnalysisEvents.kt
search/
  EditorSearchEvents.kt  EditorReplaceEvents.kt
formatting/
  EditorFormatEvents.kt
```

DocumentChange 至少携带 documentId、projectId、editorInstanceId/source、beforeVersion、afterVersion、编辑范围、删除长度、插入内容或不可变 TextEdit 列表、transactionId。真实模型应支持一次 transaction 多个 TextEdit、复合编辑、undo/redo、操作顺序和版本统一来源。慢消费者出现版本缺口时必须触发 resync/snapshot，而不是静默继续。

### 7.5 flow-event-runtime

```text
hub/
  FlowEventHub.kt  EventHubFactory.kt
  EventHubRegistry.kt  EventHubConfig.kt
domain/
  EventDomain.kt  EventDomainRegistry.kt
  EditorEventDomain.kt  ProjectEventDomain.kt
  FileEventDomain.kt  TerminalEventDomain.kt
  DebuggerEventDomain.kt  BuildEventDomain.kt
scope/
  WorkspaceScopeManager.kt  ProjectScopeManager.kt
  DocumentScopeManager.kt  ScopeLifecycleManager.kt
subscription/
  SubscriptionManager.kt  SubscriptionGroup.kt
  SubscriptionDisposer.kt  SubscriptionDiagnostics.kt
monitoring/
  EventMetrics.kt  EventTrace.kt  EventMonitor.kt
  EventLatencyTracker.kt  EventDropCounter.kt
recovery/
  EventRecoveryManager.kt  StateResynchronizer.kt
  ConsumerHealthMonitor.kt
internal/
  DomainRegistryImpl.kt  ScopedEventHub.kt  RuntimeShutdown.kt
```

### 7.6 flow-event-testing

```text
FakeEventPublisher.kt
FakeEventSubscriber.kt
FakeEventClock.kt
TestEventDispatcher.kt
EventTestScope.kt
EventAssertions.kt
EventSequenceVerifier.kt
TestDocumentEventSource.kt
tests/
  core/ delivery/ backpressure/ subscription/
  lifecycle/ isolation/ editor/ recovery/ concurrency/
  reliability/ replay/ cancellation/
```

### 7.7 flow-event-benchmark

```text
EventPublishBenchmark.kt
EventFanOutBenchmark.kt
EventLatencyBenchmark.kt
EditorChangeBenchmark.kt
EventMemoryBenchmark.kt
BackpressureBenchmark.kt
SubscriptionBenchmark.kt
ConcurrentPublishBenchmark.kt
```

指标：吞吐量、publish/receive/process latency、P50/P95/P99、分配量、GC、内存、丢弃数、队列深度、取消延迟。区分发布成功、消费者接收和业务处理完成。先测目标设备 baseline，再定义预算，不凭空设阈值。

### 7.8 flow-event-diagnostics

```text
inspector/
  EventStreamInspector.kt  SubscriptionInspector.kt
  EventDomainInspector.kt  EventScopeInspector.kt
tracing/
  EventTraceCollector.kt  EventCorrelationTracker.kt
  EventTimeline.kt
metrics/
  EventMetricsCollector.kt  EventLatencyAnalyzer.kt
  EventDropAnalyzer.kt
leak/
  SubscriptionLeakDetector.kt  CoroutineLeakDetector.kt
  ResourceLeakTracker.kt
export/
  EventDiagnosticsExporter.kt  EventDiagnosticsReport.kt
internal/
  DiagnosticsRegistry.kt
```

诊断模块可选启用；默认生产模式控制采样和开销；导出报告必须脱敏。

### 7.9 flow-event-compat（临时）

```text
legacy/
  LegacyEventAdapter.kt
  LegacyEventPublisher.kt
  LegacyEventSubscriber.kt
  LegacySubscriptionBridge.kt
```

需要方向控制、来源标识、去重和循环检测，防止新旧系统双向桥接造成重复事件。Sora Editor 自身 EventManager 是独立机制，通过 Editor Adapter 接入，不与旧全局 EventBus 混为一谈。

## 8. 旧 EventBus 迁移地图

旧模块：
- `:event:eventbus`
- `:event:eventbus-android`
- `:event:eventbus-events`

已知旧机制包括 @Subscribe、POSTING/MAIN/BACKGROUND/ASYNC、优先级、注册/注销、Sticky Event、异常处理、订阅索引/反射查找及 Android 主线程 Handler。旧业务契约覆盖 Editor、File、File Tree、Project、Settings、Lifecycle 等。

已知调用点示例包括 BaseIDEActivity、FileTreeFragment、DataFileTreeFragment、BaseFileTreeAction、FileTreeActionHandler、InstallationResultReceiver、PreferenceManager、IDEEditor、EventReceiver 等。此列表是当前已发现样例，不代表全仓审计完成。

迁移步骤：
1. 全仓搜索 EventBus.getDefault、@Subscribe、EventReceiver、register/unregister/post、ThreadMode、Sticky、Event.get/put；记录每个生产者/消费者、线程语义和生命周期。
2. 按调用点建立迁移清单和事件契约映射；检查是否有反射注册、粘性事件、优先级依赖。
3. 实现 compat 桥，先保证新旧系统可分阶段迁移，防止重复投递和循环。
4. 迁移 Settings、Project、File/FileTree。
5. 迁移 Editor；独立处理 Sora EventManager 和文档增量协议。
6. 迁移 Terminal、Build、Debugger、LSP、Tasks 等模块。
7. 全仓搜索旧 API 和依赖；运行构建、单测、集成测试。
8. 确认无调用后删除旧三模块及 compat。
9. 清理 settings.gradle.kts、Version Catalog、依赖声明和文档。

不能在迁移初期直接删除旧模块，否则现有注册/发布代码会构建失败或运行时失效。

## 9. Gradle 与工程约束

计划 include：
```kotlin
include(
    ":flow-event:flow-event-core",
    ":flow-event:flow-event-contracts",
    ":flow-event:flow-event-android",
    ":flow-event:flow-event-editor",
    ":flow-event:flow-event-runtime",
    ":flow-event:flow-event-testing",
    ":flow-event:flow-event-benchmark",
    ":flow-event:flow-event-diagnostics",
)
```

迁移阶段再临时 include `:flow-event:flow-event-compat`。

- 优先使用仓库现有 Version Catalog 和 Convention Plugins。
- core/contracts/editor 核心/testing 优先 Kotlin/JVM + java-library。
- android/runtime/diagnostics 按实际 Android API 使用情况选择 Android Library 或 JVM。
- benchmark 使用仓库现有 Android Benchmark 配置。
- 不重复硬编码 Kotlin、Coroutines、Lifecycle、Compose、AGP 版本。
- 以仓库当前 Gradle、SDK 和插件约定为准，创建模块前检查根 settings、libs.versions.toml、build-logic/convention plugins。
- 测试与 benchmark 不能成为普通 app 的 runtime 依赖。

## 10. 测试与验收矩阵

必须覆盖：
- 0/1/100/1000 订阅者；扇出、重复订阅、重复发布。
- 并发发布、顺序保证、序列缺口、乱序和去重。
- 慢消费者、满缓冲、每种 overflow 策略、生产者挂起与拒绝。
- 一个订阅者抛异常时其他订阅者继续；CancellationException 正确传播。
- 订阅中途取消、重复取消、父作用域取消、资源释放。
- Activity/Fragment 重建不重复订阅；停止/恢复时状态正确。
- 多项目同时打开不串流；同一文档多编辑器共享内容但视图状态隔离。
- Project/Document/Terminal/Plugin/LSP 关闭后无订阅与协程泄漏。
- 事件循环、递归发布、兼容桥重复投递。
- 进程重启后 durable 任务恢复、ACK/重试/幂等/过期/死信语义。
- 编辑器多编辑操作、复合 transaction、undo/redo、版本跳跃和 snapshot resync。
- Terminal/Build 高速输出、队列上限、UI 合并和命令终态保留。
- LSP 旧版本响应丢弃、请求取消、server crash/restart。
- 长时间压力下内存、GC、队列深度和订阅数量稳定。

性能指标先建立真实设备基线，再制定 P50/P95/P99、内存、吞吐和取消时延目标。不得把 benchmark 的单机结果当作所有设备的固定阈值。

## 11. 实施阶段与交付门槛

- P0 全仓旧 EventBus 调用审计：产出调用清单、线程语义、事件映射和迁移风险。
- P1 Core：实现强类型 API、Topic、Envelope、Scope、订阅句柄、投递结果、缓冲和错误契约。
- P2 Contracts：按 18 个业务域建立契约目录；优先落地当前仓库真实使用的事件，未来域先定义边界不强行实现空壳。
- P3 Runtime：Hub、Domain、Scope 生命周期、订阅管理和 shutdown。
- P4 Android：Lifecycle、Compose、主线程 dispatcher、callbackFlow 适配。
- P5 Editor：增量变更、版本校验、transaction、状态流、Journal、Sora adapter。
- P6 Testing：并发、背压、异常、取消、隔离、可靠性测试。
- P7 迁移基础业务：Settings、Project、File、FileTree。
- P8 迁移高复杂业务：Terminal、Build、Debugger、LSP、Git、Search。
- P9 扩展业务：Network、Storage、Plugin、AI、Security、Preview、Collaboration。
- P10 Diagnostics + Benchmark：拓扑、追踪、泄漏、性能基线。
- P11 Durable/Replay：仅为明确需要可靠保证的业务引入持久化队列、ACK、重试和回放。
- P12 清除旧 EventBus：全仓零引用、构建与测试通过后移除旧模块和 compat。

每阶段交付：源码、API 文档、测试、构建验证、迁移记录和已知限制。不得以只创建空目录/空类作为阶段完成。

## 12. 完成定义（Definition of Done）

- 18 个业务域均有分类、适用范围、事件语义和实现优先级；未实现域明确标记为规划/预留。
- 简单事件可通过轻量 API 使用，不需要配置完整运行时。
- 复杂事件有明确顺序、背压、恢复和生命周期契约。
- 多项目、多文档、多编辑器实例隔离测试通过。
- 生命周期取消、异常隔离、资源释放和泄漏检测通过。
- Editor 增量协议能检测版本缺口并恢复，不丢失必要编辑操作。
- Durable 语义只在真正持久化和 ACK 实现后才对外宣称。
- Diagnostics 可选且有开销控制、数据脱敏。
- 所有新业务逐步迁移；旧 EventBus 全仓零引用后才删除。
- 依赖方向无环，核心模块无不必要 Android/UI 依赖。
- 构建、单元测试、集成测试和基准测试均有可复现结果。

## 13. 当前状态与下一步

- P0 审计基线已通过 PR #593 合并；审计报告仍保留本地完整 checkout 的 exhaustive ripgrep、生成索引/依赖扫描、逐调用点生命周期运行验证及主工程基线构建等未完成项。GitHub Code Search 不能替代这些本地验证。
- P1 flow-event-core 已在专属分支 feat/flow-event-p1-core 建立 Kotlin/JVM 模块并注册到 settings.gradle.kts，复用 Version Catalog 的 Coroutines 依赖和 BuildConfig Java toolchain。
- 已实现强类型 Event/Topic（topic ID 绑定事件类与 schemaVersion）、不可变 Envelope/Metadata、EventId/EventSequence/EventVersion/EventOrigin 值类型、EventScopeId 规范 value class（model.ScopeId 兼容别名）、运行时 payload/envelope/metadata 校验、scope 分区 SharedFlow 广播、有界 SUSPEND 背压、非阻塞发布结果、分区内串行发布与连续序列、关闭时释放上游订阅及阻塞发布者。EventId 与 EventSequence 已按源码地图拆分为独立文件；EventIdentity.kt 仅保留 CorrelationId、CausationId 和 ScopeId 兼容别名。
- 已补充 EventScope/EventScopeId/EventScopeType/EventScopeMatcher、EventDispatcher/EventDispatchers、SubscriberFailure/ErrorHandler、SubscriptionOptions、SubscriptionRegistry 和受父 Job 管理的 subscribe API；EventScopeId 是 scope 包中的规范 value class；model.ScopeId 保留为兼容类型别名，避免重复的作用域标识模型，同时按源码地图拆分 scope 文件；新增对应 scope/registry/subscriber contract tests。
- 已补充 stream API：SharedEventStream（共享广播与显式背压）、StateEventStream（原子状态更新）、ChannelEventStream（多消费者竞争式工作队列）及 EventStreamFactory；新增对应流语义测试。共享广播明确不是逐消费者隔离队列，Channel 明确不是广播或持久队列。
- InMemoryEventBus 已改为按 collection 创建分区、通过 operation lease 保证并发安全，并在最后一个 collector/operation 退出后回收 SharedFlow 分区；序列计数在分区空闲回收后保留。Bus close 直接取消受控 upstream Job 集合，不再为每个订阅额外启动 close-watcher 协程；activeUpstreamCount 用于验证关闭清理。发布路径优先使用 tryEmit 完成无挂起快速接纳；缓冲满时才创建受控 emission child，并与 bus close signal 竞争，关闭仅取消该内部 emission child、返回 CLOSED，不取消调用者作用域。Scope 所有者可在所有子订阅与发布操作结束后调用 releaseScope 清除序列元数据，释放成功后不得复用该 ScopeId。 分区数与保留序列计数均提供诊断读取；close 前创建但尚未 collect 的 Flow，在 close 后 collect 时正常完成而不重新分配分区。
- 已增加并发关闭/发布和订阅注册/Registry close 压力测试，父 Job 取消、handler/custom dispatcher CancellationException 传播及 fatal Error 不被 Continue 策略吞掉的测试，并拆分分区 collector 生命周期处理以降低核心方法复杂度；SharedEventStream 额外验证容量加法溢出拒绝。新增测试必须在当前 HEAD 的仓库 Gradle workflow 中执行后才能计入验收。
- 发布到没有活跃订阅分区的 scope 不再创建 SharedFlow 分区；增加 activePartitionCount 诊断和 1,000 个空闲 scope 的无分区分配测试。新增分区回收、序列连续性、scope release 及 1,000 订阅者 fan-out 测试。
- 初始 core foundation 的 CI run 48797098708 已成功；后续 CI run 48815198789 在 SHA 0a83da3306a75b0336d156b0a358e0acddaf9fee 成功，但仍早于后续注册表、stream primitives、1,000 fan-out 和分区 lease/eviction 修改。当前 HEAD 必须重新通过仓库 Gradle test/check；不能据旧运行宣称当前全量测试通过。新 stream 源码及其核心行为已用本地 Kotlin 编译器和附带 Coroutines runtime 做隔离编译/运行 smoke check，但这不替代仓库 pinned Gradle 构建。
- CI run #90（SHA 8ef7a5a8）执行了 56 项测试，其中 2 项失败：慢消费者背压下 close 未释放挂起发布者；fatal dispatcher 测试错误地依赖 CoroutineExceptionHandler 回调观察 Error。前者已改为 close signal + 可取消的内部 emission child，并为常见非阻塞发布增加 tryEmit 快速路径；后者改为验证失败订阅终止、注册表释放、兄弟订阅与父作用域不受影响。CI run #98 在 checkout 阶段被取消，未执行 Gradle；上述修复及 scope 源码地图调整后的当前 HEAD 仍须完整 test/check。当前 PR #594 仍为 Draft。P1 尚未 phase-complete：需在当前 HEAD 上完成仓库 Gradle 验证，补齐分区回收与 close/publish/subscribe 竞态压力测试，并完成 API/文档审查。P0 剩余验证门槛未关闭前，不得将 PR 标记 Ready 或启动 P2。
- 尚未实现：business contracts、Android Lifecycle/Compose adapters、Editor incremental protocol、durable/ACK/retry/replay、per-consumer isolated queues、diagnostics/benchmark 和旧 EventBus 迁移。

下一步：继续补齐 P1 delivery 源码地图，先定义并落实 DeliveryMode、OverflowPolicy、BackpressurePolicy、ReliabilityLevel 与 EventDeliveryOptions 的一致语义，再将选项接入 SharedEventStream/InMemoryEventBus 的实际接纳路径并覆盖组合、边界和并发测试；同时验证当前 HEAD 的仓库 Gradle test/check，并行关闭 P0 剩余本地审计和构建基线任务。P1 完成后再从更新后的 main 建立 P2 分支。不得提前批量生成 18 个业务域空壳或迁移旧业务。
