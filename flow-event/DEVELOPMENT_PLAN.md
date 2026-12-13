> **主线审计同步（2026-12-12）**：当前 main HEAD 为 `5f7c27b1cac06b3b918391f276a6c170f7d429f4`；最近一次 Editor Core 源码盘点基准为 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`，其后 10 个提交均为文档更新，未改变本次核对的 Flow Event / Editor Runtime 生产源码。Flow Event Core 为 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件；Editor-domain adapter 位于 `:editor-core:editor-runtime`（3 个生产文件、1 个测试文件），不属于独立 `:editor-core:editor-event` project。旧 EventBus 三模块仍存在，旧事件迁移未完成，settings 仍重复 include Core。当前 HEAD 的 Editor Core/Flow Event #846 已在 `:flow-event:flow-event-core:compileKotlin` 失败，Flow Event Core #322 仍在运行，APK #3352 正在运行；Core 测试未执行，不得标记通过。下方旧 HEAD 与 run 编号保留为历史审计记录。

# ZeroStudio Flow Event — 全场景开发计划与源码地图

> 状态：P1 Core 源码已合入 main，但编译验收仍阻塞；Editor-domain adapter 已存在于 `:editor-core:editor-runtime`，真实 document/session producer 尚未接线。P0 旧事件系统审计未关闭，P2 Contracts 与通用 Runtime 模块未落地；Android lifecycle adapter module 已在当前开发分支落地，尚待精确提交构建验证。
> 核对基线：2026-12-12，main HEAD `5f7c27b1cac06b3b918391f276a6c170f7d429f4`；Flow/Event/Editor 生产源码基线 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`，之后仅文档变更。
> 主线状态：PR #620 合入 P1 Core，PR #621 文档复核已合并。历史 Core Verification #308 编译失败、#309 被取消；当前 main 精确 HEAD 的 Core #322 与 Editor Core/Flow Event #846 均失败于 Core 编译，APK #3352 正在运行，尚无成功验证结论。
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

目标为 8 个正式模块；不创建旧 EventBus API 兼容桥：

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
旧 EventBus 调用方按领域直接迁移到新 API；必要的业务适配器不得暴露旧 EventBus API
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

当前 main 生产源码状态（`[x]` 表示文件存在）。核对 main 的 Core 子树共 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件。文件存在不等于代码审查、构建、测试或性能验收通过；当前 CI 验证状态见第 13 节。

```text
api/
  [x] Event.kt
  [x] EventPublisher.kt
  [x] EventSubscriber.kt
  [x] EventStream.kt
  [x] EventTopic.kt              # 含 eventClass + schemaVersion
  [x] EventSubscription.kt
  [x] ScopedEventBus.kt             # EventScope-aware publish/subscribe 与部分扇出结果
model/
  [x] EventEnvelope.kt
  [x] EventMetadata.kt
  [x] EventIdentity.kt           # EventId / CorrelationId / CausationId / ScopeId / EventSequence；当前唯一声明位置
  [x] EventVersion.kt            # 领域状态修订号；与投递序列和 schemaVersion 分离
  [x] EventOrigin.kt             # 类型化、非敏感来源标识；兼容旧 source String
scope/
  [x] EventScope.kt
  [x] EventScopeId.kt
  [x] EventScopeType.kt
  [x] EventScopeMatcher.kt       # 已接入 Registry 路由；按 ScopeId ancestry 匹配
stream/
  [x] SharedEventStream.kt
  [x] StateEventStream.kt          # MutableStateFlow；原子 set/update/CAS；状态相等合并，不承诺中间值逐条投递
  [x] ChannelEventStream.kt        # 有界 Channel；FIFO、挂起背压、竞争消费者、close drain/cancel discard
  [x] EventStreamConfig.kt
  [x] EventStreamFactory.kt        # 创建 Shared/State/Channel 三种不同语义的 stream
  [x] StreamEmissionResult.kt
delivery/
  [x] DeliveryMode.kt             # 广播、竞争消费队列、最新状态三种消费拓扑
  [x] DeliveryResult.kt
  [x] BufferPolicy.kt
  [x] OverflowPolicy.kt           # 策略声明；backend 必须验证支持并可观测 loss/reject
  [x] BackpressurePolicy.kt       # producer flow control，与 overflow 独立
  [x] ReliabilityLevel.kt          # Ephemeral/State/Ordered/Durable/Acknowledged/Replayable；声明级契约，不凭空提供能力
  [x] EventDeliveryOptions.kt       # 不可变 options；校验 mode/reliability/overflow/backpressure 组合与容量边界
dispatch/
  [x] EventDispatcher.kt          # 单事件 handler 执行契约；取消传播与失败结果边界明确
  [x] EventDispatchers.kt         # sequential / Semaphore bounded concurrency；调用者拥有协程生命周期
  [x] EventDispatchResult.kt      # 成功/失败结果保留 topic 与 event identity
subscription/
  [x] SubscriptionHandle.kt         # 支持 EventScope 层级订阅及结构化生命周期
  [x] SubscriptionOptions.kt
  [x] SubscriptionRegistry.kt     # Topic + EventScope + MatchMode 路由；不可变拓扑快照、拓扑冲突校验及引用计数释放
error/
  [x] EventErrorHandler.kt          # 订阅边界结构化失败回调；保留调用者协程上下文
  [x] EventDeliveryException.kt     # payload-free 事件身份异常包装
  [x] SubscriberFailure.kt         # 不持有 payload 的不可变失败上下文
util/
  [x] FlowExtensions.kt          # 保持 cold/sequential；不引入 dispatcher、buffer 或 detached Job
  [x] EventValidation.kt         # topic、payload runtime class、schemaVersion 与 envelope identity 校验
internal/
  [x] InMemoryEventBus.kt         # Registry 层级路由；独立分区背压/序列；旧 ScopeId API 保持精确匹配
```

模块构建文件：`flow-event/flow-event-core/build.gradle.kts`（Kotlin/JVM，导出仓库 Version Catalog 中的 Coroutines Core）。

### 7.1.1 main 当前已存在的测试源码

main 的 Core 测试树当前包含以下 20 个测试文件（文件存在，不代表已通过执行）：

```text
api/
  [x] EventStreamTest.kt
delivery/
  [x] EventDeliveryOptionsTest.kt
  [x] EventDeliveryPolicyTest.kt
dispatch/
  [x] EventDispatchersTest.kt
internal/
  [x] InMemoryEventBusContractTest.kt
  [x] InMemoryEventBusTest.kt
  [x] ScopedEventBusTest.kt
model/
  [x] EventIdentityTest.kt
  [x] EventMetadataTest.kt
  [x] EventVersionTest.kt
scope/
  [x] EventScopeMatcherTest.kt
stream/
  [x] ChannelEventStreamTest.kt
  [x] EventStreamFactoryTest.kt
  [x] SharedEventStreamTest.kt
  [x] StateEventStreamTest.kt
subscription/
  [x] EventSubscriptionTest.kt
  [x] SubscriptionOptionsTest.kt
  [x] SubscriptionRegistryTest.kt
util/
  [x] EventValidationTest.kt
  [x] FlowExtensionsTest.kt
```

测试源码覆盖 API、事件身份/元数据/版本、作用域匹配、Shared/State/Channel 三类流、Factory 配置、投递策略、分发、订阅与 Registry、ScopedEventBus、EventValidation 和 Flow 扩展。还需通过实际 CI 确认这些测试能编译并执行；当前 #308 在 `:flow-event:flow-event-core:compileKotlin` 阶段失败，因此本轮没有任何 Core 测试结果可报告为通过。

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

Gradle project: :flow-event:flow-event-android (Android Library). Package root:
com.zerostudio.idea.flow.event.android. This adapter depends on Core and AndroidX lifecycle;
it must not create another event bus or retain Activity/Fragment/View/Context in event payloads.

```text
[x] LifecycleEventStream.kt              # cold Lifecycle callback Flow; observer removed on cancellation; late collection after DESTROYED completes immediately
[x] LifecycleStateValidation.kt          # shared validation; rejects INITIALIZED/DESTROYED thresholds before launching
[x] LifecycleEventSubscription.kt        # repeatOnLifecycle-managed Flow Event subscription
lifecycle/
  [x] LifecycleEventCollector.kt         # lifecycle-gated suspend Flow collection
  [x] LifecycleSubscription.kt           # idempotent cancel / cancelAndJoin handle
  [x] LifecycleScopeProvider.kt          # LifecycleOwner-bound scope and repeat helper
  [x] LifecycleFlowExtensions.kt         # flowWithLifecycle boundary; no replay promise
compose/
  [x] CollectEventAsState.kt             # collectAsStateWithLifecycle projection
  [x] CollectEventWithLifecycle.kt       # composition + lifecycle scoped collector
  [x] EventEffect.kt                     # typed EventSubscriber topic effect
dispatcher/
  [x] AndroidEventDispatchers.kt         # Main/Main.immediate/IO/Default
  [x] MainThreadEventDispatcher.kt       # EventDispatcher implementation on Main.immediate
callback/
  [x] CallbackFlowAdapter.kt             # bounded callback bridge; overflow fails, never silently drops
  [x] ListenerRegistration.kt            # thread-safe idempotent listener teardown
util/
  [x] ActivityEventExtensions.kt         # ComponentActivity lifecycle subscription
  [x] FragmentEventExtensions.kt         # Fragment + viewLifecycleOwner subscriptions
```

Tests:
```text
[x] LifecycleEventStreamTest.kt          # per-collector observer ownership, ON_ANY filtering, destroy completion, cancellation cleanup, late-after-destroy completion
[x] LifecycleStateValidationTest.kt      # repeatOnLifecycle-compatible threshold validation
[x] callback/CallbackFlowAdapterTest.kt
[x] callback/ListenerRegistrationTest.kt    # concurrent close invokes unregister exactly once
[x] dispatcher/MainThreadEventDispatcherTest.kt
[x] lifecycle/LifecycleSubscriptionTest.kt
```

Android adapter test inventory is now six JVM test source files. The Lifecycle stream handles a late
collector explicitly: AndroidX Lifecycle does not replay an earlier ON_DESTROY callback to a newly
registered observer, so a collector attached after the owner is already DESTROYED completes
immediately instead of remaining suspended indefinitely. The event stream cannot reconstruct a
historical destroy transition and therefore emits no synthetic ON_DESTROY for late collectors.

The callback bridge is deliberately bounded. Callback sources cannot suspend, so a full buffer closes
the stream with CallbackFlowOverflowException rather than silently losing ordered events or growing
an unbounded queue. Listener teardown is idempotent and owned by awaitClose. Main-thread dispatch
controls thread affinity only; it does not claim event ordering or processing acknowledgement.

Compose adapters depend on AndroidX Lifecycle Compose and Compose Runtime. Activity/Fragment helpers
use their corresponding lifecycle scopes; view-bound Fragment work must use
subscribeWhileFragmentViewAtLeast, not the Fragment's longer-lived lifecycle.

### 7.4 flow-event-editor

**当前状态：没有独立的 `:flow-event:flow-event-editor` Gradle 模块。** Editor-domain 事件适配器已作为 `editor-runtime` 内的逻辑组件实现，真实路径为 `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/`（3 个生产 Kotlin 文件、1 个测试文件）。它通过 `:flow-event:flow-event-core` 复用统一投递；当前没有 document/session producer 接线。此处规划的 `flow-event-editor` 仅指未来可选的独立增量编辑/Journal 模块，不应重复实现 `EditorEventHub`。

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

### 7.9 旧 EventBus 兼容桥（不创建）

不建立 `flow-event-compat`、LegacyEventPublisher/Subscriber 或旧 API facade。迁移按领域和调用点分阶段直接改为 Flow Event API；确有边界需要时，只允许新 API 内部的业务适配器，不保留 `EventBus.getDefault()`、`@Subscribe`、`ThreadMode`、`EventReceiver` 等旧入口。Sora Editor 自身 EventManager 是独立机制，通过专用 adapter 选择性桥接，不与旧全局 EventBus 混为一谈。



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
3. 按领域直接迁移生产者与消费者；每次迁移保持单一发布路径，避免双重投递，不建立通用兼容桥。
4. 迁移 Settings、Project、File/FileTree。
5. 迁移 Editor；独立处理 Sora EventManager 和文档增量协议。
6. 迁移 Terminal、Build、Debugger、LSP、Tasks 等模块。
7. 全仓搜索旧 API 和依赖；运行构建、单测、集成测试。
8. 确认无调用后删除旧三模块及注解处理器配置。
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

不 include 旧 EventBus 兼容模块；迁移期间旧三模块仅因未迁移调用方而暂时保留。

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

核对基线：2026-12-12，main HEAD `5f7c27b1cac06b3b918391f276a6c170f7d429f4`；最近源码基线 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`，其后 10 个 main 提交均为文档变更。本节核对 Flow Event Tree、Gradle include/依赖、关键源码、Editor Runtime adapter 和当前 Actions 状态。GitHub Tree API 对全仓返回 truncated，因此文件数量仅按 Flow Event Core 子树精确统计；代码搜索不替代本地全仓扫描。

### 13.1 阶段状态

| 阶段 | 当前状态 | 证据与边界 |
|---|---|---|
| P0 — 旧事件系统审计 | **进行中，未关闭** | main 仍 include 旧 EventBus 三模块；app/common/projects/preferences 和 annotation processor 仍有依赖或索引配置；Code Search 仍命中旧发布/订阅路径。未完成本地 exhaustive scan、生成源码核验和运行时生命周期验证。 |
| P1 — Core | **源码已合入；当前开发分支修复待 CI** | main 盘点有 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件。分支已移除错误的 `kotlinx.coroutines.selects.onAwait` package-level 导入；`Deferred.onAwait` 使用 Deferred 成员 select clause。重新核对的 main 源树中 `EventId` 与 `EventSequence` 均只在 `EventIdentity.kt` 声明，独立 `EventId.kt` / `EventSequence.kt` 文件不存在；旧 CI duplicate 报告作为历史证据保留，当前分支仍需精确 HEAD 构建确认。 |
| P2 — Contracts | **未开始实现** | 18 个业务域仍是规划地图；没有 `:flow-event:flow-event-contracts` include。 |
| P3 — Android | **生产源码已落地于开发分支；待精确 HEAD 验收** | `:flow-event:flow-event-android` 已 include；Lifecycle、Compose、主线程 dispatcher、bounded callbackFlow、listener teardown、Activity/Fragment/viewLifecycleOwner adapters 和对应 JVM 测试源码已按 7.3 地图实现。当前仍需 CI compile/test；未验证前不标记模块完成。 |
| P4 — Editor | **部分实现：Editor-domain adapter** | `:editor-core:editor-runtime` 内有 3 个生产文件 + 1 个测试文件；依赖 Core，已实现领域 payload、typed topic、scope helpers、publish/collect/subscribe facade。真实 document/session producers 未接线；不是独立 `:flow-event:flow-event-editor` 模块，也未实现增量 Journal/resync。 |
| P5 — 通用 Runtime | **未开始实现** | EditorEventHub 仅为 editor 专属 facade；通用 Hub/Domain/Scope lifecycle/recovery/monitoring 未落地；没有 `:flow-event:flow-event-runtime` include。 |
| Testing / Benchmark / Diagnostics | **未开始实现** | 独立 Fake/contract test、benchmark、diagnostics modules 未纳入 Gradle。Core 内部已有测试源码，但当前 HEAD CI 尚未完成。 |
| Legacy retirement | **未开始** | 旧三模块仍 include；业务调用点和注解索引仍存在。 |

### 13.2 当前 main 已确认的 Core 源码

Core 子树精确包含 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件。生产层包括 `api`、`model`、`scope`、`stream`、`delivery`、`dispatch`、`subscription`、`error`、`util`、`internal`。现有实现覆盖 typed Topic/schema、Envelope/Metadata/identity、Scope ancestry、分区 SharedFlow bus、Shared/State/Channel streams、delivery policy、dispatch/error、managed subscription registry、validation 和 cold Flow extensions。

源码存在只代表 SOURCE/TEST SOURCE，不代表编译、测试、并发保证或生产迁移验收通过。

### 13.3 当前阻塞与构建证据

- Flow Event Core Verification #308（PR #620 head `15e1520b`）在 `:flow-event:flow-event-core:compileKotlin` 失败，尚未运行测试：
  - `InMemoryEventBus.kt:39`：`Unresolved reference 'onAwait'`。
  - `EventId.kt` 与 `EventIdentity.kt` 重复声明 `EventId`。
  - `EventSequence.kt` 与 `EventIdentity.kt` 重复声明 `EventSequence`。
- 合并后的 Flow Event Core main push run #309 被取消，不能视为通过。
- 当前精确 main HEAD 的 Flow Event Core Verification #322（run ID `48940781142`）与 Editor Core/Flow Event Validation #846（run ID `48940781220`）均失败于 `:flow-event:flow-event-core:compileKotlin`，报告 unresolved `onAwait` 与重复 `EventId` / `EventSequence`；两者均未进入测试执行。Build Android APK #3352（run ID `48940781165`）仍处于 in_progress。
- `settings.gradle.kts` 仍重复 include `:flow-event:flow-event-core`（约第 197、199 行）。
- 当前 HEAD 已有 #846 的复现证据，说明同一组 Core 编译阻塞仍存在；#322 的最终结论仍待完成。

### 13.4 Editor adapter 的当前真实位置与边界

- Editor 事件实现不是独立 Gradle project `:editor-core:editor-event`。main 只 include `:editor-core:editor-runtime`；Editor 事件源码位于 `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/event/`。
- 当前文件：`EditorDomainEvent.kt`、`EditorEventBus.kt`、`EditorEventHub.kt`；测试为 `editor-core/editor-runtime/src/test/kotlin/com/zerostudio/idea/editorcore/event/EditorEventHubTest.kt`。
- `EditorDomainEvent.DocumentChanged` 要求 ranges 非空或显式 full replacement；事件携带 DocumentId/DocumentVersion/ranges，不保留 snapshot/text buffer/UI object。
- `EditorEventHub` 通过 Flow Event 的 EventPublisher/EventSubscriber 和 Topic 使用共享 Core；自身只关闭 facade-local SubscriptionRegistry，不关闭共享 bus 或调用方 CoroutineScope。
- Cursor/selection/viewport 仍由 `EditorSession.stateFlow` 提供，不重复转成离散广播事件。
- 当前没有 document-model/editor-model 的真实 producer 接线。DocumentChanged 必须在 authoritative transaction 成功提交后发布；不能在 commit 前、锁内或使用 stale version 发布。
- `editor-runtime` 聚合 editor-model/editor-event/editor-command/editor-input 逻辑；不要把它误记为新增独立 `:editor-core:editor-event` project。

### 13.5 旧事件系统与迁移现状

- `settings.gradle.kts` 仍 include `:event:eventbus`、`:event:eventbus-android`、`:event:eventbus-events`，且 Core include 重复。
- `:core:app` 仍依赖旧三模块并配置 `AppEventsIndex`；`:core:common` 仍 api 依赖旧 Android/events；`:core:projects` 仍 api 依赖旧 EventBus/events 并生成 `ProjectsApiEventsIndex`；`:utilities:preferences` 仍依赖旧 events；`:annotation:processors` 仍依赖旧 EventBus。
- 当前 main Code Search 仍命中 `EventBus.getDefault`、`@Subscribe` 和 `AppEventsIndex`；具体生产者/订阅者命中清单见 `flow-event/audit/P0_EVENTBUS_AUDIT.md`。搜索结果不能替代本地完整扫描。
- `editor/impl` 源目录/Gradle 文件仍可检索到旧引用，但该模块当前未出现在 `settings.gradle.kts` include 列表；应标记为未注册/历史来源，不与当前活动 Gradle project 依赖混为一谈。
- Sora Editor EventManager、ChatAI AppEventBus、ViewModel UI Effect Flow、Gradle Tooling API、ADB/LSP/PTY 专用流按各自所有权评估，不按关键词全局替换。
- 不创建 `flow-event-compat`，不批量创建空业务事件类；按真实调用点直接迁移。

### 13.6 下一步顺序

1. 先等待并分析当前 main #322 的 Core 编译/测试结果；若失败，按实际日志修复 `onAwait`、重复 EventId/Sequence 等阻塞项。
2. 删除 `settings.gradle.kts` 重复 Core include；重新运行 Core Verification。
3. 通过 `:flow-event:flow-event-core:test` 与 `:flow-event:flow-event-core:check` 后，补齐并发关闭、Channel close/cancel/drain、多分区 tryPublish 和长时压力验收。
4. 完成 P0 本地全仓扫描、annotation processor/generated source 核验、逐调用点生命周期矩阵。
5. 完成 Editor adapter 的真实 producer 接线：定位 document transaction owner，在成功 commit 后发布 DocumentChanged；补充 commit ordering、version monotonicity、cancel/close race 测试。
6. 按审计后的真实使用优先实现 Contracts 与 Android Lifecycle adapter；不先创建无调用者的空模块。
7. 只有存在明确增量编辑需求时，再设计独立 editor stream/Journal/resync 模块；避免重复现有 EditorEventHub。
8. 所有旧 EventBus producer/consumer 迁移并通过全仓构建测试后，移除旧模块和 annotation processor 引用。

### 13.7 历史实施记录

以下 delivery、error、util、admission 实施记录保留为开发历史。记录中的分支 head、CI run 和“最新”字样均为当时上下文，不代表当前 main 的验证状态；当前状态以本节 13.1–13.6 为准。

### 13.6 历史实施记录

以下 delivery、error、util、admission 实施记录保留为 2026-12-12 合入前的开发历史。记录中的分支 head、CI run 和“最新”字样均为当时上下文，不代表当前 main 的验证状态；当前状态以本节 13.1–13.5 为准。

历史 P1 delivery 实施记录（2026-12-12；提交 6834a1ab、98c7322b、7c533fb0、302219f3、330bb992）：
- 复核确认 DeliveryMode、OverflowPolicy、BackpressurePolicy、ReliabilityLevel、EventDeliveryOptions 已有独立类型，但此前 EventStreamFactory 未消费 EventDeliveryOptions，声明的策略尚未约束真实建流路径。
- 已修改 `delivery/EventDeliveryOptions.kt`：STATE 配置严格要求 bufferCapacity=0、replay=1；StateFlow 的单一当前值语义不允许被误配成队列容量或历史回放。
- 已修改 `stream/EventStreamFactory.kt`：为 shared/state/channel 增加 EventDeliveryOptions 创建入口；将容量与 replay 映射到对应 Flow 原语，并在 backend 不支持时明确拒绝 lossy overflow、非挂起背压、ORDERED/DURABLE/ACKNOWLEDGED/REPLAYABLE 等未实现保证。SharedFlow replay 明确只是进程内缓存，不是持久回放。
- 已修改 `internal/InMemoryEventBus.kt`：增加 EventDeliveryOptions 构造入口，在 bus 创建时将支持的 BROADCAST + EPHEMERAL + SUSPEND/SUSPEND + replay=0 配置固化为 BufferPolicy；拒绝当前分区总线无法兑现的 overflow、backpressure、reliability 与 replay 请求。所有 Topic/Scope/MatchMode partition 继续共享同一不可变 bus 配置，不存在运行期分区配置漂移。
- 已扩展 `stream/EventStreamFactoryTest.kt` 与 `internal/InMemoryEventBusTest.kt`：覆盖配置映射、STATE 容量边界、bus 满缓冲行为和不支持策略拒绝。
- 当前实现仍不支持 lossy admission、ordered concurrent-producer contract、durable/ACK/replay。新增源码与测试尚未在当前 HEAD 的 pinned Gradle workflow 上验证，因此 P1 仍未验收。

历史 error 契约实施记录（提交 cec3dd4e、1989d62e、37e79cf5、3d814ed3、601e3957、fc71ba08、82bac3c8）：
- 新增 `error/SubscriberFailure.kt`：构建不可变、payload-free 的订阅失败上下文，保留 topicId、eventId、scopeId、来源、事件时间、失败时间和原始 Exception；不持有事件负载，避免诊断记录延长业务对象生命周期或泄露敏感负载。允许跨时钟来源时间偏差，不错误要求 failedAt 必须晚于 occurredAt。
- 新增 `error/EventDeliveryException.kt`：提供异常式边界包装，保留原始 handler Exception 为 cause，并暴露 topic/event 稳定身份；明确它不是持久化 ACK 或其他消费者完成证明。
- 新增 `error/EventErrorHandler.kt`：提供 suspend 函数式错误处理契约；不创建脱离结构化并发的后台任务，不隐式规定日志、重试或持久化策略。
- 修改 `subscription/SubscriptionOptions.kt` 与 `SubscriptionHandle.kt`：增加可选 EventErrorHandler，并在兼容的 onFailure 回调之后调用结构化 handler；普通 Exception 仍遵循 CANCEL/CONTINUE，错误处理回调自身异常终止订阅并保留原始故障为 suppressed；CancellationException 原样传播，JVM Error 不被捕获。
- 扩展 `subscription/SubscriptionOptionsTest.kt`：覆盖结构化失败报告、事件身份/作用域/来源、原始异常保留、EventDeliveryException cause 以及 CONTINUE 行为。
- 本轮生产实现涉及 5 个文件（3 个新增 error 契约 + 2 个订阅集成修改）；测试扩展 1 个文件。尚未在当前 HEAD 的 GitHub Actions/Gradle 验证通过，不能标记验收完成。


本轮 util 层实施记录（2026-12-12；提交 fb279cab、477f50f1、52fdb93d、dcf693d2）：
- 新增 `util/EventValidation.kt`：集中校验 Topic ID、payload runtime class、metadata schemaVersion 与 envelope topic identity；不序列化或反射遍历 payload，也不将领域级约束错误放进通用 core。作用域匹配仍由 router 负责，以兼容祖先订阅接收后代 scope 的既定语义。
- 新增 `util/FlowExtensions.kt`：提供 `validateFor`、`mapPayload`、`filterPayload`、`filterScope`、`onEachPayload`。所有操作保持 cold Flow 的顺序收集与上游背压；不启动新 Job、不切 dispatcher、不额外 buffer，不吞取消异常；校验失败显式向 collector 抛出，而不是静默丢弃。
- 修改 `internal/InMemoryEventBus.kt`：publish/tryPublish 在 admission 前调用统一 EventValidation；事件离开分区进入 collector 前再次验证 envelope，避免不匹配 payload 在投递后才由单个订阅者发现。
- 新增 `util/FlowExtensionsTest.kt`：覆盖 payload/scope 过滤与映射、suspending payload side-effect、匹配 topic/schema 成功、topic/schema 不匹配 fail-fast。
- 以上源码已按 P1 源码地图勾选；当前最新 workflow run #283 尚待完成。此轮没有声称 CI 或压力测试通过。


本轮 P1 并发关闭与 admission 修复记录（2026-12-12；提交 da7f8479、2246718f、e69b3626、e97baae7、817c88ed、9bdbfb43、ac2edd46）：
- 复核 `InMemoryEventBus.tryPublishInternal` 时发现它仍调用已不存在的 `validateMetadataSchema` 路径，而不是本轮已统一的 `EventValidation`；这会造成源码编译缺口，并且未覆盖 erased generic 边界下的 payload runtime class 校验。现已统一改为 `EventValidation.validate(topic, event, metadata)`，publish 与 tryPublish 使用相同的 Topic/payload/schema admission contract。
- 修复挂起发布的 shutdown 退出路径：常见可立即接纳路径先在 bus lock 下执行 `tryEmit`，不为每条正常事件创建额外协程；只有缓冲区满、确实需要挂起时才建立结构化子协程，并通过 partition `closedSignal` 与 emission completion 竞速。bus close 会取消仍挂起的 emission 子任务并释放 partition publish mutex；调用者的 publisher Job 不会被 bus 直接取消。事件若已完成 emission，则按已完成结果计入接纳。
- 将 tryPublish 的闭合检查与立即 admission 放入同一 bus lock 临界区，避免 close 与 tryEmit 之间出现“已关闭后仍新接纳”的非线性窗口；无匹配分区但并发 close 已发生时返回 CLOSED，而不是错误报告 NoSubscribers。
- 新增/扩展 `internal/InMemoryEventBusTest.kt`：覆盖 tryPublish 的 erased generic runtime payload mismatch，以及满缓冲 publish 在 bus close 时被解除挂起并返回 CLOSED，同时验证 collector owner Job 正常结束。
- Registry 的 immutable routing snapshot、registration lease 幂等 close、拓扑引用计数及回调锁外执行已复核；当前未发现需要修改其公开契约的理由。本轮不为满足文件数量而改动 Registry 或 Channel 源码。
- Core Verification #290 在插件解析时遇到 Maven Central HTTP 429（`com.gradle.plugin-publish:2.2.1` 等依赖），没有到达 Kotlin compile/test 步骤；这是当前可确认的基础设施限流，不是源码测试通过/失败结论。最新提交仍必须等待新的完整 Core Verification。

历史实施记录中的下一步建议已由本节 13.5 的 mainline 顺序取代。

## 14. 专属开发分支与 Pull Request 规范

所有 Flow Event 实现统一通过专属开发分支和 PR 进入主线，不直接向 `main` 提交功能代码。

- 分支前缀：`feat/flow-event-`；阶段性修复使用 `fix/flow-event-`；文档审计使用 `docs/flow-event-`。
- 每个可独立审查的阶段建立独立 PR，例如 P0 审计、P1 Core、P2 Contracts、P3 Runtime、P4 Android、P5 Editor。
- PR 描述必须包含：目标与范围、修改文件、架构决策、兼容性影响、测试/构建结果、未完成项和风险。
- 初始 PR 以 Draft 打开；阶段测试与审查完成后再标记 Ready。
- 不将未验证的构建状态写成通过；不能因 PR 已创建就视为阶段完成。
- PR 合并后以最新 main 为基线创建下一阶段分支，避免多个长期分支产生不必要冲突。
- P0 审计 PR 只提交审计文档、计划状态和必要的审计脚本；不提前修改旧业务调用点。
- 旧 EventBus 只有在所有生产者/订阅者迁移、生成索引移除、全仓零引用且构建测试通过后才删除。


## 15. 2026-12-13 Editor / Android / File event extension status

The editor-specific increment adds typed domain payloads and Android lifecycle integration without changing Flow Event Core delivery ownership.

### 15.1 Added editor-domain contracts

- `EditorTextEvent.TransactionCommitted`: committed transaction metadata, stable transaction ID, document ID/version, canonical UTF-8 changed ranges, edit counts/byte deltas and origin. No text payload. Producers must publish after commit and after transaction-lock release.
- `EditorFileEvent.ResourceChanged`: provider/resource URI change fact with optional document/version and provider revision.
- `EditorFileEvent.OperationCompleted`: terminal copy/move/create/delete/rename/import/export/refresh result with bounded affected URI list and explicit failure code for failed/cancelled operations.
- `AndroidHostLifecycleChanged`: opaque host ID plus lifecycle transition. It does not retain Android UI objects.

These types are delivered through the existing editor-domain topic. `EditorEventHub.DOMAIN_TOPIC` schema version is advanced to 2. Scope helpers now include workspace, opaque file identity and host partitions in addition to document/application scopes.

### 15.2 Android adapter status

`editor-core/editor-runtime/event/AndroidEditorLifecycleEvents.kt` adds:
- LifecycleEventObserver mapping of ON_CREATE/START/RESUME/PAUSE/STOP/DESTROY.
- Non-blocking `tryPublish` with an explicit callback for the actual DeliveryResult; the adapter does not claim that admission equals consumer acknowledgement.
- `subscribeWhileStarted`, which uses repeatOnLifecycle and joins the managed SubscriptionHandle on cancellation.
- Lifecycle runtime KTX dependency through the version catalog.

The generic `:flow-event:flow-event-android` module is now present on the active development branch. It provides:
- `Lifecycle.asEventFlow()`: a cold callback Flow with one observer per collector, bounded callbackFlow buffering, ON_ANY filtering, ON_DESTROY completion and guaranteed observer removal on cancellation.
- `EventSubscriber.subscribeWhileAtLeast()`: lifecycle-state-scoped managed subscriptions using the core `subscribeIn` contract; each inactive transition cancels and joins the subscription before releasing the lifecycle block.
- Lifecycle stream contract tests for registration, event ordering, destroy completion and observer teardown.

The editor-host adapter remains in `:editor-core:editor-runtime` because it publishes editor-specific host facts to the editor topic. The generic module contains no second bus and no editor business types. It is included in `settings.gradle.kts` and exports only the Flow Event Core, AndroidX Lifecycle and Coroutines APIs required by its public surface. Compose UI state collection should continue to use AndroidX Lifecycle Compose APIs rather than adding a competing state bridge here.

Application-wide Android event domains (connectivity, permissions, activity/process lifecycle, intents, storage/media and service state) remain unimplemented and must be added only with concrete producers and consumers.

### 15.3 File and text producer status

The event contracts exist; source producers are not yet wired. Document transaction publication must use the authoritative transaction result and occur after lock release. File events must originate from actual provider/watch/operation outcomes, not from UI button clicks or operation requests. High-rate cursor/selection/viewport remain state/conflation streams rather than discrete event floods.

### 15.4 Validation

New event contract tests are source only. The current mainline Flow Event Core compile failure (duplicate EventId/EventSequence and unresolved onAwait, as recorded in the mainline audit) remains a hard validation blocker. No test or build success is claimed for this increment.


### 15.5 Post-commit document producer increment

`EditorDocumentEventBinding` now subscribes to the public `EditorDocument.addChangeListener` contract and publishes the existing coarse `EditorDomainEvent.DocumentChanged` fact. The underlying document contract guarantees that listeners run after commit and outside the mutation lock. Delivery results and callback failures are surfaced to the binding owner.

The richer `EditorTextEvent.TransactionCommitted` is not yet emitted: the current `EditResult` lacks a stable transaction ID, inserted/deleted UTF-8 byte counts and original edit origin. Those fields must be added to the authoritative transaction receipt before publishing the richer payload. Do not infer them from changed ranges.


### 15.6 Generic Android module implementation increment

The new `:flow-event:flow-event-android` module is included in the active branch:
- `LifecycleEventStream.kt` exposes a cold Lifecycle callback stream with per-collector observer ownership and deterministic teardown.
- `LifecycleEventSubscription.kt` scopes managed topic subscriptions to a minimum Lifecycle state and joins the handle when the lifecycle falls below that state.
- `LifecycleEventStreamTest.kt` verifies observer registration/removal, ordered transitions, ON_ANY filtering and ON_DESTROY completion.

The generic module deliberately does not duplicate the editor-domain adapter. Its APIs are transport-neutral over the existing EventSubscriber/EventTopic contracts. BUILD and UNIT_TEST remain unverified until the exact-head workflow completes.


### 15.7 Typed editor-domain subscription surfaces

`EditorEventSubscriptions.kt` adds production typed subscriptions over the existing `EditorEventHub.DOMAIN_TOPIC` and scope model:

- Cold Flow projections: `textEventsFor(documentId)`, `documentChangesFor(documentId)`, `fileEventsForWorkspace(workspaceId)`, `fileEventsForFile(fileId)`, and `hostLifecycleEventsFor(hostId)`.
- Managed subscriptions: `subscribeTextEvents`, `subscribeWorkspaceFileEvents`, `subscribeFileEvents`, and `subscribeHostLifecycleEvents`. Managed handlers receive the typed payload plus the original `EventMetadata`; their `SubscriptionHandle` remains owned by the existing hub registry and caller scope.
- Filtering is performed on the existing typed domain topic. The implementation adds no second bus, unbounded queue, hidden scope owner or alternate delivery guarantee. Cold Flow collectors preserve Flow Event cancellation and backpressure.
- Document, workspace, opaque file ID and opaque Android host ID remain separate scopes. File IDs are not raw paths/URIs. Producers must publish into the matching scope.
- `EditorEventSubscriptionsTest.kt` covers typed payload delivery, independent workspace/file scope routing and host lifecycle filtering.

This completes the typed subscription API surface, not the authoritative producer pipeline. The rich text event still requires a transaction receipt containing stable transaction ID, origin and UTF-8 byte deltas; file events still require actual provider/watch/operation outcomes. No producer facts are synthesized from UI requests or changed-range guesses. Exact-head BUILD / UNIT_TEST results remain pending.


### 15.8 Envelope-preserving and session lifecycle subscriptions

The typed editor subscription facade now includes envelope-preserving cold streams for text transactions, coarse document changes, workspace/file events and Android host lifecycle facts. Consumers that need only the domain payload can use the corresponding payload-only Flow projections. Event metadata remains available for correlation, source attribution and schema-aware diagnostics without requiring every consumer to subscribe to the untyped domain topic.

Document-scoped session lifecycle subscriptions are also exposed through `sessionLifecycleEventsFor` and `subscribeSessionLifecycleEvents`. Managed coarse document-change subscriptions are available through `subscribeDocumentChanges`. Both managed adapters preserve the original `EventMetadata` and use the existing `EditorEventHub` registry.

The generic Android module remains responsible for `Lifecycle.asEventFlow` and lifecycle-state-scoped Flow Event subscriptions. `AndroidEditorLifecycleEventObserver` remains the editor-domain producer adapter: it translates real AndroidX lifecycle callbacks into host facts without retaining Activity/Fragment/View/Context objects. Application connectivity, permission and storage event families are not synthesized; they require concrete platform producers and consumers.

JVM tests now cover session lifecycle payload routing, envelope metadata preservation and managed document/session subscriptions. Exact-head BUILD / UNIT_TEST status remains pending.


### 15.9 Core scoped sequence retention and lifecycle diagnostics

The in-memory scoped bus now retains each topic/scope/matching-mode sequence cursor after its idle upstream partition is evicted. Recreating a collector in the same scope therefore continues the monotonic sequence instead of restarting at zero. `releaseScope(scopeId)` explicitly clears retained sequence cursors only after all active partitions for that scope have ended; it returns false while any collector remains active. `activeUpstreamCount`, `activePartitionCount()` and `retainedSequenceCount` expose bounded lifecycle diagnostics for tests and runtime inspection. Bus close clears all retained state. These are in-memory diagnostics and sequence continuity only; they do not add persistence, replay or durable delivery.

The Core contract tests cover collector cancellation, active-scope release rejection, sequence continuity across idle partition eviction, explicit scope release and bus-close cleanup. Exact-head Core compile/test status must be established by CI; do not mark these contracts verified before the new branch head passes.

### 15.10 Android callback and Compose event adapters

The Android adapter now has distinct production surfaces for listener/callback conversion, main-thread dispatch, AndroidX Lifecycle collection, Activity/Fragment lifecycle conveniences and Compose collection/effects. The Compose APIs are in the `compose` package (`CollectEventAsState`, `CollectEventWithLifecycle`, `EventEffect`); they bind collection to the supplied lifecycle/owner and keep callback registration and cancellation in the adapter layer. The generic adapter does not retain Activity, Fragment, View or Context in event payloads and does not create a parallel bus.

The editor-specific `AndroidEditorLifecycleEventObserver` remains a producer adapter that converts actual host lifecycle callbacks into typed host-scope events. Generic Android collection and editor-specific event payloads remain separate layers. Unit tests and Android instrumentation must validate observer removal, lifecycle transitions, cancellation, dispatcher affinity and Compose recomposition behavior; source presence alone is not runtime verification.


### 13.7 当前开发分支增量（PR #634）

本节记录 `feat/editor-renderer-flow-event-expansion` 的实际分支状态，不覆盖上文 main 审计基线。当前分支的 `settings.gradle.kts` 已只保留一个 `:flow-event:flow-event-core` include，并 include `:flow-event:flow-event-android`。

- Core：`InMemoryEventBus.kt` 已移除无效的 `kotlinx.coroutines.selects.onAwait` 导入；`Deferred.onAwait` 作为成员 select clause 使用。只有精确 HEAD 的 Gradle 结果才能证明 Core 编译通过。
- Identity：main 源树中 `EventId`、`EventSequence` 定义于同一个 `model/EventIdentity.kt`。源码地图不再把它们虚构为两个独立源码文件。旧 workflow duplicate 报告仍保留为历史构建证据，需通过本轮 workflow 确认是否仍可复现。
- Android：本分支已完成 16 个生产 Kotlin 源文件及 6 个测试源码文件。文件状态为 SOURCE / TEST SOURCE；当前没有声称测试已执行通过。
- Callback bridge 使用有界缓冲。Android callback 无法挂起，因此缓冲满时以 `CallbackFlowOverflowException` 终止当前流；不会静默 DROP 或创建无界队列。ListenerRegistration 的 close 是线程安全幂等的。
- Lifecycle subscription 的停止路径使用 `repeatOnLifecycle`，离开活动状态时取消并 join 当前 Core SubscriptionHandle；Fragment view 订阅单独绑定 `viewLifecycleOwner`。`Lifecycle.asEventFlow()` 对已经 DESTROYED 的 owner 在注册后立即完成，避免 Lifecycle 不重放历史 ON_DESTROY 导致冷流永久挂起；测试覆盖 late collection 与取消时 observer 清理。所有 `repeatOnLifecycle` / `flowWithLifecycle` / Compose collection 入口统一拒绝 INITIALIZED 与 DESTROYED 阈值，避免 AndroidX 内部启动后才抛出参数错误。
- MainThreadEventDispatcher 只承诺 handler 在注入的主线程 dispatcher 执行，不承诺跨生产者全局顺序或 ACK。
- 本分支 Android 模块待执行：`./gradlew :flow-event:flow-event-android:testDebugUnitTest :flow-event:flow-event-android:compileDebugKotlin`；Core 验收：`./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check`。


### Exact-head compile correction — 2026-12-13

The prior Editor Core and Flow Event run on head `37b505332595c5b398c138b456d840078a51fd39` failed in `:flow-event:flow-event-core:compileKotlin` because `kotlinx.coroutines.selects.onAwait` could not be resolved. The branch now removes that invalid package-level import and uses the existing `Deferred.onAwait` member clause. The duplicate Core Gradle include is already absent on this branch (one `:flow-event:flow-event-core` entry remains). This is a source correction only; exact-head Core and Editor Core workflows must still execute before BUILD / UNIT_TEST can be marked successful.
