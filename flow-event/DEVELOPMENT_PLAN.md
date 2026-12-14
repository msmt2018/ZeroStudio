> **本轮组合 Flow 托管订阅（2026-12-14）**：Core 新增 `Flow<EventEnvelope<T>>.subscribeIn`，将组合后的 cold event Flow 交给一个 owner child Job/SubscriptionHandle 管理；原 `EventSubscriber` 与 `ScopedEventBus` 托管入口复用同一过滤、失败、Lazy start 和取消实现。源码地图与 Core 模块计划已同步；新增测试覆盖 Lazy start、单次上游收集、过滤顺序和 owner cancellation。按模块顺序，本轮不扩展独立 Benchmark Gradle 模块；该 API 的生命周期性能比较留待 Core 验收通过后在 Benchmark 模块实现。当前验证受构建环境阻塞：Nyx 无法识别 linked worktree；使用仓库提供的 `ZEROSTUDIO_SKIP_NYX=true` 后，Gradle 又无法解析 Kotlin JVM 插件 `2.4.21`。因此本地 test/check 尚未通过或执行，不宣称本轮验证通过，也不宣称性能提升。

> **Core 批量订阅注册扩展（2026-12-13）**：在现有单条 SubscriptionRegistry.register API 之外，新增 SubscriptionSpec、SubscriptionRegistrationGroup 和 registerAll/removeAll。整批 topic/scope topology 在写入前完成预检；注册只发布一次 immutable routing snapshot；组句柄关闭时批量移除并只发布一次新快照。新增 1,024 条批量注册、批次内/对现有拓扑冲突全量回滚、exact/descendant 顺序和幂等 teardown 测试；Registry JMH 增加 registerBatchAndUnregister，与逐条注册对照。该扩展优化生命周期写路径，不改变 lock-free snapshot dispatch、SharedFlow partition 或事件顺序语义。新源码尚待 exact-head CI；JMH 原始结果未采集，不宣称性能提升。

> **本轮订阅生命周期基准扩展（2026-12-13）**：继续沿用 `feat/flow-event-production` 与 PR #631。新增 `ManagedSubscriptionLifecycleBenchmark`，在 1/8/32/128 个稳定 collector 的同一广播分区中反复创建、注册、取消并 join 临时托管订阅；每轮通过 subscriber/upstream 计数屏障确认回到基线，不使用固定 sleep。新增 JUnit 生命周期 churn 与幂等 teardown 测试。JMH 任务现在输出 GC profiler + JSON 原始报告；Flow Event 验证工作流增加仅在手动 dispatch 时运行的 1/4/8 worker JMH matrix，并上传结果和环境元数据。当前新提交尚未获得 CI/JMH 结果，不宣称编译通过或性能提升。

> **本轮开发同步（2026-12-13）**：沿用 `feat/flow-event-production` 与现有 PR #631，不创建新分支或 PR。head `54d7a0ea738199b52352c256cf24c13cc33db1d5` 的 Workflow Run #49052901052（run #499）已通过，覆盖当前工作流中的 Core/Contracts/Editor/Runtime/Android/Benchmark 测试与编译检查。本轮继续补齐 Benchmark 分区规模生命周期基准：1/8/32/128 个稳定分区下创建临时分区、接收事件、取消订阅并释放 sequence 状态；新增确定性 1/32/128 分区清理测试。源码与地图已同步提交。长时 heap-retention/JMH 原始测量尚未执行，不宣称内存稳定或性能提升。

> **分支开发同步（2026-12-13）**：继续沿用 `feat/flow-event-production` 与 PR #631（Open/Draft），最近一次已通过 CI 的基线 `e1d6744e89be78edf13d12af6d5ffe6175690e66`，不创建新分支或 PR。Run #49012382176 在 head `5469a456a5333e38bb96d9e2d89c6accb7a343ff` 上通过 Core 验证，覆盖 6-worker Registry 并发压力测试（6,000 次 dispatch、4,000 次注册/注销）。多 publisher / 多 matching partition 完整性测试、Registry JMH 微基准及 EventScope Java 互操作工厂已加入。Run #49023094437 曾因 Java 无法直接访问 Kotlin value-class 构造器失败；已用 `EventScope.of` 修复。端到端 EventBus JMH 基准现已加入：覆盖 1/8/32 collectors 的批量 publish admission 和每个 collector 收齐批次的 fan-out receipt。Run #49026362874 在 head `e1d6744e89be78edf13d12af6d5ffe6175690e66` 上完成并通过 Flow Event JVM/Android module verification。已补共享状态多 publisher 单分区 contention 与多层祖先分区 fan-out 基准源码；这些基准尚未运行采集结果。P50/P95/P99、取消延迟、慢消费者、长时资源压力和 P0 旧 EventBus 调用点审计仍未验收。

> **主线审计同步（2026-12-12）**：当前 Editor Core 与仓库源码基线统一以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](../docs/Development-Plan/editor/MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为准。该审计所记录的源代码基准为 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`；本次后续文档提交没有改动 Flow Event 生产源码。当前 `:flow-event:flow-event-core` 在 Git Tree 中有 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件；旧 EventBus 三模块仍存在，旧事件迁移未完成。当前 `settings.gradle.kts` 仍有重复 `:flow-event:flow-event-core` include。Actions Core/Editor Core 验证 #844 仍在较早 SHA `45553273682ff50803efd12446d24bc37d466adf` 上运行，不能作为当前 main HEAD 的通过证据。下方旧 HEAD 与 run 编号保留为历史审计记录，不再代表最新主线。

# ZeroStudio Flow Event — 全场景开发计划与源码地图

> 状态：沿用 `didactic-system` 与当前开放 PR #638，不创建并行分支/PR。Runtime 已提交 Hub/Domain/订阅与资源租赁、Hub Registry、非挂起域发布、子域管理、operation lifecycle 与 request/response lifecycle；Android 已开始 Lifecycle 托管 Flow/Core subscription、有界 callbackFlow adapter 与 ConnectivityManager 状态源，并将 onboarding 网络状态 UI 迁移到 application bridge 提供的共享 StateFlow。Settings 域现接入 `PreferenceManager` 的 value-free typed event bridge，并由 `IDEApplication` 消费 PreferenceChanged/PreferenceRemoved 后读取当前值更新日志、主题和 locale；Network 域由 application-scope bridge 将 Android Connectivity 快照发布到 `NetworkTopics.events`，并为 onboarding 提供当前快照 StateFlow；event topic 本身仍为瞬时流、没有重放保证。旧 EventBus 仍为未迁移消费者提供兼容通路。Runtime、Android 全计划与整体验收仍未完成。根 Gradle 验证受 Google Maven AGP 9.5.0 解析阻塞；Runtime 本轮用 Gradle 自带 Kotlin 2.3.21、缓存 Coroutines 1.8.0 离线编译 Core/Contracts/Runtime 全部生产源码，并运行 8 项 Request lifecycle 测试通过；Android callback adapter 生产源码已由同一离线编译器编译，7 项 callback adapter/registration tests 通过本地 JUnit 兼容运行器；Connectivity 实现和 12 项 JVM tests 也已用本地 JUnit 兼容运行器通过，其中 Android API 编译使用临时签名 stub，不能视为 SDK 验证。Settings 的 Core/Contracts/Runtime 与 bridge 离线兼容 harness 已通过 changed/removed 事件传递和 sink 取消清理检查；其 JUnit 测试、应用级编译/运行尚未验证。Android Lifecycle tests 也尚未执行。这些离线检查不等同项目 Kotlin 2.4.21 的正式 Gradle/JUnit 验证。18 域中目前 Settings 已形成真实 producer/consumer 接线，Network 已形成应用级 producer 和生命周期 StateFlow consumer 接线，但 `NetworkTopics` 尚无业务 subscriber；另 16 域及 Settings 其余契约族仍未完成。P0 旧事件系统迁移审计与 P1 Core 压力/性能验收也仍未全部关闭。主线历史状态如下：P1 Core 基础实现已合入 main，PR #631 的 Core test/check 曾通过；Editor 与其余模块仍待后续阶段。
> 核对基线：2026-12-12，main HEAD `c37d5a7af99b0a9f47a031bb46d8914cd07b8c2e`。Flow Event 源码、Gradle 配置和代码搜索在前一 main HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7` 核验；其后 main 仅新增 Editor 源码地图文档提交，未改变本次核对的 Flow Event 源码/配置。
> 最新主线核对：PR #620 于 `11438aaac1497f63c52409a4dac027c45144ad9e` 合入 P1 Core；PR #597 随后合并的额外差异仅为 `settings.gradle.kts` 再次 include `:flow-event:flow-event-core`，当前文件存在重复声明。Flow Event Core Verification #308 在编译阶段失败，main push run #309 被取消；当前没有可确认通过的 mainline Core 验证。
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

最终固定为 8 个正式模块；不设置 `flow-event-compat` 迁移桥模块。旧 EventBus 迁移通过逐调用点直接适配与阶段性双轨验证完成，不能增加 compat 模块：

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

当前 main 生产源码状态（`[x]` 表示文件存在）。以 P0 审计基线核对，Core 主线有 45 个生产 Kotlin 文件、20 个测试 Kotlin 文件；PR #636 在此基础上新增 16 个 Core 测试文件，当前分支源码地图为 45 个生产文件、36 个测试文件。文件存在不等于代码审查、构建、测试或性能验收通过；当前 CI 验证状态见第 13 节。

```text
api/
  [x] Event.kt
  [x] EventPublisher.kt
  [x] EventSubscriber.kt
  [x] EventStream.kt
  [x] EventTopic.kt              # 含 eventClass + schemaVersion
  [x] EventSubscription.kt          # 显式 start() 支持 CoroutineStart.LAZY；join/cancelAndJoin/close 生命周期语义
  [x] ScopedEventBus.kt             # EventScope-aware publish/subscribe 与部分扇出结果
model/
  [x] EventEnvelope.kt
  [x] EventMetadata.kt           # legacy source + typed EventOrigin view; schemaVersion remains distinct from EventVersion
  [x] EventId.kt                 # 单个事件实例的稳定标识
  [x] EventIdentity.kt           # CorrelationId / CausationId / ScopeId
  [x] EventSequence.kt           # topic/scope partition 内的投递序号
  [x] EventVersion.kt            # 领域状态修订号；与投递序列和 schemaVersion 分离
  [x] EventOrigin.kt             # 类型化、非敏感来源标识；兼容旧 source String
scope/
  [x] EventScope.kt
  [x] EventScopeId.kt
  [x] EventScopeType.kt
  [x] EventScopeMatcher.kt       # 已接入 Registry 路由；按 ScopeId ancestry 匹配
stream/
  [x] SharedEventStream.kt
  [x] StateEventStream.kt          # MutableStateFlow；原子 set/update/CAS；flow/state 只读别名；状态相等合并，不承诺中间值逐条投递
  [x] ChannelEventStream.kt        # 有界 Channel；FIFO、挂起背压、竞争消费者、close drain/cancel discard；支持 BufferPolicy 与容量构造、undelivered callback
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
  [x] ManagedFlowSubscription.kt    # 组合多个 cold event Flow，由单一 Job/句柄管理并保留取消、背压与失败语义
  [x] SubscriptionRegistry.kt     # Topic + EventScope + MatchMode 路由；不可变拓扑快照、拓扑冲突校验及引用计数释放
  [x] SubscriptionSpec.kt         # 批量注册的不可变 topic/scope/mode/value 规格
  [x] SubscriptionRegistrationGroup.kt # 批量注册的单一幂等生命周期 lease
error/
  [x] EventErrorHandler.kt          # 订阅边界结构化失败回调；保留调用者协程上下文
  [x] EventDeliveryException.kt     # payload-free 事件身份异常包装
  [x] SubscriberFailure.kt         # 不持有 payload 的不可变失败上下文
util/
  [x] FlowExtensions.kt          # 保持 cold/sequential；不引入 dispatcher、buffer 或 detached Job
  [x] EventValidation.kt         # topic、payload runtime class、schemaVersion 与 envelope identity 校验；提供独立 payload/metadata 校验入口
internal/
  [x] InMemoryEventBus.kt         # Registry 层级路由；独立分区背压；upstream/publisher scope 计数；当前分区身份 lease；sequence 释放防旧 snapshot 回写；旧 ScopeId API 保持精确匹配
```

模块构建文件：`flow-event/flow-event-core/build.gradle.kts`（Kotlin/JVM，导出仓库 Version Catalog 中的 Coroutines Core）。

### 7.1.1 main 当前已存在的测试源码

main 的 Core 测试树在 2026-12-12 审计基线包含 20 个测试文件；PR #636 在此基础上新增 16 个 Core 测试文件，当前分支源码地图合计 36 个 Core 测试文件。文件存在不代表已通过执行，CI 状态必须按 exact head 记录：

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
  [x] InMemoryEventBusPublisherLeaseTest.kt # 当前 PR 新增：publisher lease、背压竞争、取消清理与 Scope 隔离
  [x] InMemoryEventBusCloseLeaseTest.kt # 本轮新增：close 期间挂起 publisher 的 CLOSED 与 lease teardown
  [x] InMemoryEventBusScopeReleaseTest.kt # 本轮新增：live partition 生命周期阻止 sequence 回收
  [x] InMemoryEventBusSequenceReclamationTest.kt # 本轮新增：owner 显式 release 后 sequence 重置边界
  [x] InMemoryEventBusTryPublishLeaseTest.kt # 本轮新增：tryPublish accepted lease 即时回收
  [x] InMemoryEventBusTryPublishBackpressureLeaseTest.kt # 本轮新增：BUFFER_FULL reject lease 即时回收
  [x] InMemoryEventBusCallerCancellationCloseRaceTest.kt # 本轮新增：caller cancellation 优先于后续 bus close
  [x] InMemoryEventBusScopeIndexTest.kt # 本轮新增：owner-local partition counts 与幂等 scope release
  [x] InMemoryEventBusSequenceIndexTest.kt # 本轮新增：跨 Scope sequence key 隔离与幂等回收
  [x] InMemoryEventBusScopeIndexStressTest.kt # 本轮新增：48 Scope / 96 partitions 交错注销
  [x] InMemoryEventBusSequenceIndexStressTest.kt # 本轮新增：24 Scope / 96 keys 反序回收
  [x] InMemoryEventBusIndexCloseTest.kt # 本轮新增：close 清理索引与 publisher lease 诊断
  [x] ScopedEventBusTest.kt
error/
  [x] EventErrorHandlerTest.kt # callback exception and CancellationException propagation
  [x] EventDeliveryExceptionTest.kt # stable event identity and original cause
  [x] SubscriberFailureTest.kt # payload-free context construction and cancellation classification
  [x] InMemoryEventBusCallerCancellationCloseRaceTest.kt # caller cancellation precedence when close follows cancellation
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
  [x] ManagedFlowSubscriptionTest.kt # composed cold Flow 的 lazy start、单次收集、过滤顺序与 owner cancellation
  [x] SubscriptionOptionsTest.kt
  [x] SubscriptionRegistryTest.kt
  [x] SubscriptionRegistryBatchTest.kt # 分支新增：批量拓扑预检、无部分 mutation、1,024 条注册与 group teardown
util/
  [x] EventValidationTest.kt
  [x] FlowExtensionsTest.kt
```

测试源码覆盖 API、事件身份/元数据/版本、作用域匹配、Shared/State/Channel 三类流、Factory 配置、投递策略、分发、订阅与 Registry、ScopedEventBus、publisher lease 生命周期、EventValidation 和 Flow 扩展。还需通过实际 CI 确认这些测试能编译并执行；此前 exact-head #790/#791 在 `:flow-event:flow-event-benchmark:compileKotlin` 阶段因 `lateinit ScopeId` 失败；该编译错误已修正，修订 head 的 exact-head CI 仍需确认。未通过的 CI 不能计作测试通过。

### 7.2 flow-event-contracts

包：`com.zerostudio.idea.flow.event.contracts`
当前实现按 18 个业务域聚合文件，避免按候选清单创建空壳文件。下表是工作分支中的实际源码地图；文件存在不代表对应域已完成 producer/consumer 审计或接受验收。

```text
src/main/kotlin/com/zerostudio/idea/flow/event/contracts/
  common/Identifiers.kt
  interaction/InteractionEvents.kt
  editor/EditorEvents.kt
  workspace/WorkspaceEvents.kt
  project/ProjectBuildEvents.kt
  terminal/TerminalEvents.kt
  debugger/DebuggerEvents.kt
  network/NetworkEvents.kt
  storage/StorageEvents.kt
  settings/SettingsEvents.kt
  plugin/PluginEvents.kt
  lsp/LanguageServerEvents.kt
  git/GitEvents.kt
  search/SearchEvents.kt
  ai/AssistantEvents.kt
  security/SecurityEvents.kt
  preview/PreviewEvents.kt
  lifecycle/LifecycleEvents.kt
  collaboration/CollaborationEvents.kt
src/test/kotlin/com/zerostudio/idea/flow/event/contracts/
  DomainTopicSubscriptionTest.kt
```

这批 API 为 18 个域提供了强类型 Topic 和基础事实/状态/进度契约；测试覆盖 Topic ID 唯一性、逐域 Core 发布/订阅和代表性字段约束。各域详细候选类型、尚缺事件族和后续拆分建议见 [Contracts 模块计划](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md)；Core/Contracts exact-head Gradle 验收通过前不得标记为完成。

### 7.3 flow-event-android

```text
lifecycle/
  [x] LifecycleEventCollector.kt  [x] LifecycleSubscription.kt
  [x] LifecycleFlowExtensions.kt  [x] LifecycleSubscriberExtensions.kt
  [x] LifecycleScopedEventBusExtensions.kt
compose/          # Reuse collectAsStateWithLifecycle/flowWithLifecycle; keep UI effects local
dispatcher/       # Reuse standard CoroutineDispatchers; avoid wrapper-only API
callback/
  [x] CallbackFlowAdapter.kt  [x] ListenerRegistration.kt
  [x] CallbackRegistrationGuard.kt  [x] CallbackBufferOverflowException.kt
connectivity/
  [x] AndroidConnectivityPlatform.kt  [x] ConnectivityMonitor.kt
  [x] ConnectivityPlatform.kt  [x] NetworkConnectivityState.kt
  [x] NetworkTransport.kt
tests/
  [x] CallbackFlowAdapterTest.kt  [x] CallbackRegistrationGuardTest.kt
  [x] ConnectivityMonitorTest.kt  [x] NetworkConnectivityStateTest.kt
  [x] ConnectivityLifecycleTest.kt (stop/restart; execution pending)
util/
  # Activity/Fragment LifecycleOwner and Core EventScope APIs need no wrappers
src/test/
  [x] LifecycleFlowExtensionsTest.kt
```

`ConnectivityMonitor` exposes current Android default-network capability snapshots as a cold, conflated Flow and unregisters one listener per active collection. It does not publish Network contracts itself; callers map the platform-neutral state into an appropriately scoped business event. Ten Connectivity JVM tests pass through the offline Kotlin/JVM compatibility harness; Android API source compilation used temporary signature stubs and is not Android SDK/API compatibility validation. Official Android Gradle/JUnit testing remains blocked by AGP 9.5.0 resolution.

`core:app` now owns a singleton `ConnectivityEventBridge` that maps each monitor snapshot to a `ConnectivityChanged` contract, publishes it through the application root domain, and projects the typed event through an owned Runtime subscription into a read-only latest-state StateFlow. The onboarding network consumers collect that StateFlow with Lifecycle ownership, so they share one platform listener instead of registering one listener per screen. Source failures are logged and retried with capped exponential backoff; the event topic itself remains transient and has no replay, and conflated platform updates are not an audit log. No other domain currently subscribes to `NetworkTopics`.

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

当前工作分支已新增 Hub/Domain/订阅与资源 lease 生命周期基础，但尚未完成模块验收，不能将 Runtime 标记为完成：

```text
flow-event-runtime/src/main/kotlin/com/zerostudio/idea/flow/event/runtime/
├── [x] ApplicationEventRuntime.kt
├── hub/
│   ├── [x] FlowEventHub.kt
│   └── [x] HubState.kt
├── domain/
│   ├── [x] EventDomain.kt
│   └── [x] DomainState.kt
├── subscription/
│   └── [x] SubscriptionGroup.kt
├── resource/
│   ├── [x] ResourceLease.kt
│   ├── [x] ResourceLeaseRegistry.kt
│   └── [x] ResourceLeaseState.kt
└── internal/
    └── [x] JobOwnership.kt
flow-event-runtime/src/test/kotlin/com/zerostudio/idea/flow/event/runtime/
├── [x] FlowEventHubTest.kt
├── [x] ApplicationEventRuntimeTest.kt
├── resource/
│   └── [x] ResourceLeaseRegistryTest.kt
└── subscription/
    └── [x] SubscriptionGroupTest.kt
core/app/src/main/java/com/zerostudio/idea/flow/event/di/
├── [x] FlowEventRuntimeQualifier.kt
└── [x] FlowEventRuntimeModule.kt
core/app/src/main/java/com/zerostudio/idea/flow/event/settings/
├── [x] SettingsEventBridge.kt
└── [x] SettingsEventRevisionClock.kt
core/app/src/test/java/com/zerostudio/idea/flow/event/settings/
├── [x] SettingsEventRevisionClockTest.kt # 尚未获正式 Gradle/JUnit 验证
└── [x] SettingsEventBridgeTest.kt # Runtime 发布/订阅和 sink 清理；尚未获正式执行
core/common/src/main/java/com/zerostudio/idea/managers/
└── [x] PreferenceFlowEventSink.java
    [~] PreferenceManager.java # 同时通知旧 EventBus 与 typed sink；无偏好值进入新契约
core/app/src/main/java/com/zerostudio/idea/app/
└── [~] IDEApplication.kt # 启动 application-scope bridge 并消费 Settings Flow
core/app/build.gradle.kts
└── [x] flow-event-runtime dependency

后续源码地图和逐域责任见 [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./modules/FLOW_EVENT_RUNTIME_MODULE_PLAN.md)；Hub registry、Scope managers、request/operation lifecycle 已在详细地图中实现。Settings 与 Network 已开始真实业务 producer/consumer 接线，仍待应用级编译、行为测试及整体 recovery/health 验收；其余业务域的真实 producer/consumer、startup rollback 与 domain-specific facades 仍未实现或接入。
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

当前已实现的 JVM 基准源码：

```text
src/main/java/com/zerostudio/idea/flow/event/benchmark/
  [x] SubscriptionRegistryBenchmark.java
      # JMH：不可变路由快照 dispatch 与 register/unregister 快照重建
  [x] InMemoryEventBusBenchmark.java
      # JMH：批量 publish admission 与多 collector 完整 receipt fan-out
  [x] ConcurrentPublishEventBusBenchmark.java
      # JMH：共享 bus 的多 publisher 并发 admission / partition contention
  [x] ScopedPartitionEventBusBenchmark.java
      # JMH：从叶子 scope 发布，扇出至多个祖先 SELF_AND_DESCENDANTS 独立分区
  [x] EventBusLatencyBenchmark.java
      # JMH SampleTime：单事件 publish + 所有 collector receipt，输出延迟分布
  [x] BackpressureLifecycleBenchmark.java
      # JMH SampleTime：确定性慢消费者饱和后测量解除背压与 bus close 唤醒 publisher 的延迟
  [x] MultiPartitionConcurrentPublishEventBusBenchmark.java
      # JMH：多 publisher 在多个独立祖先分区并发发布并等待每个 collector 的精确事件 receipt
  [x] PartitionLifecycleEventBusBenchmark.java
      # JMH：1/8/32/128 个稳定分区下的临时分区创建、投递、注销与 sequence 状态释放
  [x] ManagedSubscriptionLifecycleBenchmark.java
      # JMH：1/8/32/128 个稳定 collector 下创建并取消一个 managed subscription，验证回到订阅基线
src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/
  [x] InMemoryEventBusBenchmarkSupport.kt
      # lifecycle/协程执行支持；JMH 注解位于 Java entry point，由标准 annotation processor 生成 BenchmarkList
      # 共享支持单事件并发发布、单事件完整 receipt；teardown 关闭 collector 子 Job 与专属 parent Job
  [x] ScopedPartitionEventBusBenchmarkSupport.kt
      # 多层 EventScope 链；每个祖先独立订阅分区；每次发布等待所有 collector receipt
  [x] BackpressureLifecycleBenchmarkSupport.kt
      # 每个 JMH invocation 创建独立 BufferPolicy.Rendezvous；阻塞首个 handler 后启动第二个 publisher，以零 extra buffer 的 SharedFlow rendezvous 保证其挂起，再用 PUBLISH_IN_PROGRESS 确认 mutex 持有
      # 分别测量释放 handler 后 publisher 接纳完成、close 后 publisher 返回 CLOSED、caller cancellation 后 publisher 与 bus-owned emitter 终止；teardown 完整取消协程树
      # 恢复路径逐事件记录成功 admission 的 event ID，检查 collector receipt ID 集合完整且总 receipt 数与唯一 ID 数一致，以检测遗漏与重复
  [x] MultiPartitionConcurrentPublishBenchmarkSupport.kt
      # 多 publisher / 多祖先分区；逐事件 receipt barrier 覆盖全部分区 collector，测试模式可校验每个 collector 的完整事件 ID 集合
  [x] PartitionLifecycleBenchmarkSupport.kt
      # 保持 1–128 个稳定分区；每轮创建临时分区、接收单事件、取消 collector、校验活跃分区/upstream 回到基线并显式释放 sequence 状态
  [x] ManagedSubscriptionLifecycleBenchmarkSupport.kt
      # 保持 1/8/32/128 个稳定 collector；每轮新增 managed subscription，等待注册屏障，cancelAndJoin 并验证 upstream 数回到基线
src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/
  [x] BackpressureLifecycleBenchmarkSupportTest.kt
      # JUnit 回归验证慢消费者释放、bus close、caller cancellation 三条背压退出路径
  [ ] BackpressureLifecycleBenchmarkSupportStressTest.kt
      # 12 轮重复 cancellation/close，验证 fixture 无 lease 残留与跨轮状态污染
  [x] MultiPartitionConcurrentPublishBenchmarkSupportTest.kt
      # 并发 publisher 对每个祖先分区/collector 的事件 ID 完整性与无重复校验
  [x] PartitionLifecycleBenchmarkSupportTest.kt
      # JUnit 在 1/32/128 个稳定分区规模下重复生命周期 churn 并验证每轮资源计数回到基线
  [x] ManagedSubscriptionLifecycleBenchmarkSupportTest.kt
      # JUnit 在 1/8/32/128 个稳定 collector 下重复 managed subscription 创建/取消并验证 teardown 幂等
build.gradle.kts
  [x] Kotlin/JVM + 独立 JMH 运行入口（jmh task）；不进入普通 APK runtime
```

已实现端到端 publish admission、单分区多 collector receipt fan-out、共享单分区多 publisher contention、多层祖先分区 fan-out、多分区并发 publisher、独立 SampleTime 事件延迟、确定性慢消费者背压退出，以及分区规模生命周期 churn 基准。单分区 subscriber 参数为 1/8/32；并发 publisher worker 通过 `-PjmhThreads=1|4|8` 配置；层级 fan-out 参数为 depth 1/4/8、每分区 collector 1/4；分区生命周期基准保持 1/8/32/128 个稳定 exact-scope 分区。事件 SampleTime 基准每个样本发布一个事件并等待所有 collector receipt；背压基准每个 invocation 使用 capacity=1 的新 bus，首个 collector handler 被 gate 阻塞，setup 通过 `tryPublish` 持续填充全部在途容量直到 `BUFFER_FULL`（包括 SharedFlow extra buffer 与下游 rendezvous hand-off），随后启动挂起 publisher 并通过 `PUBLISH_IN_PROGRESS` 探针确认真实挂起，再测量 gate 释放到 publisher Accepted、close 到 publisher CLOSED、以及 caller cancellation 的时延。分区生命周期基准每轮创建临时分区、接收事件、取消并 join collector、验证 active partition/upstream 数回到稳定基线，再调用 `releaseScope` 回收序列计数。receipt 仍不代表任意业务 handler 完成。当前 head 的 Workflow Run #49052901052 已通过工作流定义的测试/编译检查；尚未采集任何 JMH 实测结果。剩余基准缺口：长时 allocation/heap-retention profiling 与 Android 设备侧性能。当前 CI 执行 benchmark fixture JUnit 测试并验证 benchmark 编译，不等于 JMH 性能验收。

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
3. 对迁移中的调用点制定明确的单向生产/消费切换与灰度验证步骤；不得建立统一 compat 桥模块或双向转发机制。
4. 迁移 Settings、Project、File/FileTree。
5. 迁移 Editor；独立处理 Sora EventManager 和文档增量协议。
6. 迁移 Terminal、Build、Debugger、LSP、Tasks 等模块。
7. 全仓搜索旧 API 和依赖；运行构建、单测、集成测试。
8. 确认无调用后删除旧三模块及其生成索引/依赖。
9. 清理 settings.gradle.kts、Version Catalog、依赖声明和文档。

不能在迁移初期直接删除旧模块，否则现有注册/发布代码会构建失败或运行时失效。

## 9. Gradle 与工程约束

当前生产开发分支 `feat/flow-event-production` 已注册以下生产模块；该清单不代表各阶段生产 API 已完成：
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

不 include compat 模块；迁移通过旧调用点的直接替换、明确的临时局部适配代码（限定在所属业务模块且有删除期限）及逐阶段验证完成。

- 优先使用仓库现有 Version Catalog 和 Convention Plugins。
- core/contracts/editor 核心/testing 优先 Kotlin/JVM + java-library。
- android/runtime/diagnostics 按实际 Android API 使用情况选择 Android Library 或 JVM。
- Core JVM microbenchmark 使用仓库 Version Catalog 已有 JMH 1.37；Android 端性能测量后续再使用 AndroidX Benchmark。Benchmark 模块不进入普通 app runtime。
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
- P12 清除旧 EventBus：全仓零引用、生成索引移除、构建与测试通过后移除旧模块。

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

核对基线：2026-12-12，main HEAD `c37d5a7af99b0a9f47a031bb46d8914cd07b8c2e`；Flow Event 源码与配置证据采集于前一 main HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`，其后仅有 Editor 源码地图文档变更。以下状态以 main 当前文件树、Gradle 配置、GitHub 代码搜索和 Actions 运行记录为依据；未执行本地工作树 exhaustive scan，不把索引搜索当作全仓零引用证明。

### 13.1 阶段状态

| 阶段 | 当前状态 | 证据与边界 |
|---|---|---|
| P0 — 旧事件系统审计 | **进行中，未关闭** | GitHub 索引仍命中旧 EventBus 生产者、订阅者和注册入口；`:core/app`、`:core/common`、`:editor/impl` 仍有旧模块依赖，`AppEventsIndex` 仍由 app 的 kapt 配置生成。缺本地 exhaustive scan、generated source 核验、完整构建基线和运行时生命周期测试。 |
| P1 — Core | **基础测试/检查已通过；并发与性能验收仍进行中** | 最近一次已通过的 Flow Event JVM/Android module verification 是 Run #49052901052，验证 head `54d7a0ea738199b52352c256cf24c13cc33db1d5`。后续 Run #49058154821 已取消，不计为验证。当前 managed subscription benchmark、JSON JMH 报告和手动 1/4/8 worker workflow 的最新提交正在等待 exact-head CI；JMH 原始性能测量、长时堆保留、Android 设备性能和 P0 旧 EventBus 调用点审计仍未完成。 |
| P2 — Contracts | **18 域首批契约与订阅测试已实现；验收未完成** | 工作分支新增 18 个强类型 Topic、共享 ID/错误/进度契约及跨域 Core 发布/订阅测试；CodeFactor `detekt.UnnecessaryParentheses` 问题已清理，最新已推送 head 检查通过。Gradle 测试仍被根构建 AGP `9.5.0` 插件解析阻塞（`dl.google.com` DNS 不可达）；producer/consumer 迁移、逐域覆盖审计与 exact-head CI 仍未完成。 |
| P3 — Android | **Lifecycle/callback/connectivity 首批生产 API 已实现；模块验收未完成** | 已有 Lifecycle 托管 Flow/Core/Runtime EventDomain subscription、有界 callbackFlow adapter，以及可注入测试的 Android ConnectivityManager 状态源；两个 onboarding 网络消费者已切换为 lifecycle-owned Flow collector，并保留 metered/background-data 状态。Compose、ProcessLifecycle、ViewModel scope 和标准 dispatchers 决定复用官方 API，不创建薄包装；SAF/permission/storage/process callback、Android SDK compile/device test 与 exact-head 验证仍待实现。Connectivity JVM tests 已通过离线兼容运行器，但新增 Lifecycle tests 尚未正式 Gradle/JUnit 验证。 |
| P4 — Editor | **Gradle 模块已注册；生产 API 未开始** | `:flow-event:flow-event-editor` 已作为 Kotlin/JVM library include，并依赖 Core 与 Contracts；DocumentChange、版本校验、事务、增量合并、重同步、Journal 和 adapter 仍待实现。 |
| P5 — Runtime | **Hub/Domain/订阅与 resource lease 生命周期基础进行中；模块验收未完成** | 已有 Hub registry、Scope managers、request/operation lifecycle 与有序域关闭；增加进程级 `ApplicationEventRuntime`、并发安全的 application root domain、Hilt Singleton 装配和 Android `EventDomain` 生命周期订阅边界。Settings 首条应用级 producer/consumer 已接入；Network bridge 先建立 Runtime subscription，再将 connectivity typed event 发布到 application root，由订阅处理器更新 StateFlow，两个 onboarding screen 按 Lifecycle 收集该状态并共享单个 ConnectivityManager listener。当前没有其他业务域直接订阅 `NetworkTopics`。Settings 离线兼容 harness 验证了 changed/removed 发布订阅和 sink 清理；Connectivity bridge 新增 Runtime/StateFlow 集成测试与应用编译尚未验证。应用只拥有根域，workspace/account/window 等业务子域仍由各自 owner 创建和关闭。Recovery/health monitoring、startup rollback 与逐域 producer/consumer 审计仍待实现。当前 Gradle 验证被根构建 AGP 9.5.0 插件解析阻塞（`dl.google.com` DNS 不可达）；跳过 Nyx 仅用于定位该阻塞，不构成测试通过。 |
| Testing / Benchmark / Diagnostics | **Benchmark 主体源码已完成，原始测量待执行；Testing 与 Diagnostics 未开始** | `:flow-event:flow-event-benchmark` 已有 Registry、端到端 admission/receipt、并发 publisher、多分区、延迟、背压、partition lifecycle 和 managed subscription lifecycle 基准及 JUnit fixture。JMH 手动工作流现提供 1/4/8 worker JSON + GC profiler 报告；新批次尚待 CI，长时 heap-retention 与 Android 设备测量仍缺失。 |
| Legacy retirement | **未开始** | 旧 EventBus 三模块仍 include，业务依赖和调用点仍存在。 |

### 13.2 当前 main 已确认的 Core 源码

Core 包含 `api`、`model`、`scope`、`stream`、`delivery`、`dispatch`、`subscription`、`error`、`util`、`internal` 十个源码层。已实现的源码契约包括强类型 Topic/schema、Envelope/Metadata/identity、Scope ancestry、分区 SharedFlow bus、Shared/State/Channel stream、投递策略配置、结构化 dispatch/error、托管订阅 Registry、EventValidation 与 cold Flow 扩展。

这些内容只表示源码进入 main，不代表 API 已稳定、并发语义已完成验收或可供旧业务迁移。当前源文件数量和测试文件清单见第 7.1 节。InMemoryEventBus 还需对照 publisher lease 修订验证：每个匹配分区必须在当前 stream identity 仍有效时取得 scope-local publisher lease；releaseScope 必须等待该 scope 的 upstream 与 publisher lease 全部释放。

### 13.3 当前阻塞与构建证据

**PR #631 当前分支状态（2026-12-12）：**
- 首轮分支 Core Verification Run #340（commit `2d869ff8`）失败，日志定位到 `InMemoryEventBus.activeUpstreamCount` 未实现。该失败发生在编译阶段，尚未运行单元测试。
- 对照既有 `InMemoryEventBusContractTest.kt`，发现当前 bus 源码还缺少契约要求的 `releaseScope`、`retainedSequenceCount`、`activeUpstreamCount` 与 `activePartitionCount` 属性；同时原分区被最后一个 collector 释放后会丢失 sequence，导致同一作用域重新订阅时序号从 0 重置。
- 已修改 `internal/InMemoryEventBus.kt`：按实际冷 Flow 收集生命周期统计上游 collector 数量及每个 ScopeId 的活跃数；最后一个 collector 退出时只释放 SharedFlow partition/Registry lease，按 topic/scope/mode 保留下一个 sequence；`releaseScope` 仅在该 scope 没有活跃 upstream/partition 时回收所有序列状态；增加 `retainedSequenceCount`、`activeUpstreamCount`、`activePartitionCount` 查询；bus close 清空 retained sequence 并通过 close signal 结束上游收集，不取消 collector 的调用者 Job。
- 扩展 `InMemoryEventBusContractTest.kt`：明确验证 collector 活跃期间 upstream 计数为 1，取消或 bus close 后计数归零；保留原有序列跨 idle eviction、releaseScope 后重置的回归测试，并清除重复断言。
- Run #344（commit `38def812`）已完成但失败于 `:flow-event:flow-event-core:compileTestKotlin`，生产 `compileKotlin` 与 jar 已成功。测试编译暴露多处测试/API 版本漂移：EventMetadata 的 typed origin/version 断言、ChannelEventStream 的 capacity/undelivered callback 入口、StateEventStream 的 state 别名、EventValidation 的 payload/metadata 独立校验，以及 EventSubscriptionTest 仍使用旧 subscribe/registry/dispatcher API。失败未进入测试执行。
- 当前分支已补齐生产 API 中合理且不改变核心语义的入口：EventMetadata.origin 是 source 的类型化视图；ChannelEventStream 支持 BufferPolicy 与 capacity 构造并透传 onUndeliveredElement；StateEventStream.state 作为 flow 的只读别名；EventValidation 拆分 validatePayload/validateMetadata 并由 validate 统一组合。EventVersion 与 schemaVersion 保持不同语义，不将 topic schema 错当作领域状态修订号。
- 已将 EventMetadataTest 与 EventSubscriptionTest 改为当前 API 语义，并修正 ChannelEventStreamTest 的回调类型歧义。以上修复尚未获得新 head 的 CI 结果，不得标记 BUILD/UNIT_TEST 通过。
- Core Verification Run #48962877122（head `f4153022`）已通过生产与测试源码编译并执行 115 项测试，剩余 2 项关闭/背压测试失败：`InMemoryEventBusContractTest.closeReleasesPublisherSuspendedBySlowCollector` 与 `InMemoryEventBusTest.closingBusUnblocksPublisherSuspendedByFullPartitionBuffer`。此前 5 项失败中的 schema 诊断断言已通过，关闭问题仍未解决。
- 复核发现关闭仅依赖挂起发布者选择 `closedSignal` 与 SharedFlow emission 竞速，未对分区当前正在执行的 emitter Job 建立直接的 shutdown 控制路径。已修改 `internal/InMemoryEventBus.kt`：每个分区记录唯一的 in-flight emitter（发布由 `publishMutex` 串行化）；close 先完成 close signal，再直接取消 emitter；发布端仅在确认分区已关闭时将该子任务取消转换为 `CLOSED`，调用者主动取消仍原样传播；在 emitter 完全停止前不释放 publish mutex。该变更已提交为 `d008376a`，等待最新 CI 验证。
- `SubscriptionRegistry.forEachMatchingSuspending` 与 `InMemoryEventBus.publishInternal` 已改为直接遍历不可变路由快照，去除每次 publish 构造匹配分区临时 `ArrayList` 的分配；快照期间允许 action 挂起但不持有 Registry writer lock。新增测试覆盖挂起遍历期间并发注销时本次 dispatch 保留原快照、下一次 dispatch 采用新快照。该路径仍需压力测试验证延迟与分配表现，当前不宣称量化性能提升。
- Run #48963716243（head `44ce8bb0`）已完成，生产源码与测试源码编译成功并执行 115 项测试，但仍有 2 项关闭/背压测试失败：`InMemoryEventBusContractTest.closeReleasesPublisherSuspendedBySlowCollector` 与 `InMemoryEventBusTest.closingBusUnblocksPublisherSuspendedByFullPartitionBuffer`。失败均为 `TimeoutCancellationException`，表明原有在 publisher 的局部 `coroutineScope` 内创建 emitter、再等待其取消完成的关闭路径仍不能保证及时退出。
- 后续修复提交 `a065e13f`：将挂起的 SharedFlow emitter 改为由 bus 生命周期持有的 `SupervisorJob` 管理，创建 emitter 时继承发布者 dispatcher/context 但替换 caller Job；publisher 通过 close signal/emitter completion 竞速，caller cancellation 时主动取消并等待 emitter，bus close 时只发出取消、不在 publisher 路径 join emitter，避免关闭因子协程退出迟滞而阻塞。该隔离不使用 GlobalScope，所有 emitter 仍由 bus-owned Job 统一管理。
- 提交 `f1c37684` 新增 caller cancellation 回归测试，验证挂起发布者主动取消后 partition publish mutex 被释放，tryPublish 返回真实 BUFFER_FULL 而非 PUBLISH_IN_PROGRESS。
- 提交 `decc6b89` 补充 close 时取消整个 bus-owned emission SupervisorJob，覆盖 close 与 emitter 注册并发的窗口；close signal 先完成，再取消分区 emitter 和 bus owner。
- Run #48965090099（head `90725346`）在 `:flow-event:flow-event-core:compileKotlin` 阶段失败，尚未进入测试执行；编译器定位 `InMemoryEventBus.kt:463` 的 `Missing return statement`。已修复为显式返回 select 结果，并在 CancellationException 分支调用当前 publisher context 的 `ensureActive()`，保证 caller cancellation 与 close 同时发生时仍由 caller cancellation 优先。
- 后续提交 `fee8344b` 调整 select 子句顺序：当 emitter 已完成、同时 close signal 也已完成时优先采用已完成的 emission 结果；若 close 取消 emitter，`Deferred.await` 仍进入取消分支，再根据 caller Job 与 close signal 判断是否转换为 CLOSED。此语义需要由竞态测试/CI 验证。
- Run #48965594371（head `8898bfa384c6fc90e98972ebcd3a3b95a9194497`）完成生产/测试源码编译并执行 116 项测试，3 项关闭/背压测试超时，另有 1 项订阅完成状态断言失败。随后 Run #48966473818（head `6ecd81bf9854d3e7c29af1f37e48f7cf03090850`）启用 FULL 测试异常输出后确认：3 个 `TimeoutCancellationException` 均发生在测试等待 `tryPublish` 观察到 `PUBLISH_IN_PROGRESS` 的轮询阶段（ContractTest.kt:230、InMemoryEventBusTest.kt:527、:578），并非等待 bus.close 后发布者退出或等待 upstream release；订阅测试则在 upstream subscriberCount 归零后立即断言 `handle.isCompleted`，命中清理完成与 Job 完成之间的合法调度窗口（EventSubscriptionTest.kt:134）。因此前述 CI 不能作为 emitter shutdown 语义失败的证据，测试前置同步本身不确定。现将三个背压测试的 blocked publisher 改为 `CoroutineStart.UNDISPATCHED`，使测试在调用线程内进入挂起点后再断言 Job active/触发 close 或 cancellation；订阅测试显式 `handle.join()` 后再断言完成。Run #48967587115 在 head `0493c9f23658482a10e11c1f0d83affeaae0f6be` 上成功，日志确认 `:flow-event:flow-event-core:test` 与 `:flow-event:flow-event-core:check` 均成功，Gradle 输出 `BUILD SUCCESSFUL`。这验证了上述确定性关闭/主动取消测试路径，但不是并发压力和性能验收的替代。

### 13.4 旧事件系统与迁移现状

- 旧模块仍在 `settings.gradle.kts`：`:event:eventbus`、`:event:eventbus-android`、`:event:eventbus-events`。
- `core/app/build.gradle.kts` 仍依赖上述三个模块，并保留 `AppEventsIndex` 的 kapt 参数；`core/common` 和 `editor/impl` 也仍依赖旧 EventBus Android/events 模块。
- 当前 main 的 GitHub 代码搜索仍命中 `IDEApplication`、`BaseIDEActivity`、`FileTreeFragment`、`DataFileTreeFragment`、`FileTreeActionHandler`、`BaseFileTreeAction`、`PreferenceManager`、`EditorEventDispatcher`、`IDEEditor`、`ProjectManagerImpl`、`InstallationResultReceiver` 等旧事件路径。
- Sora Editor EventManager、ChatAI AppEventBus、ViewModel UI Effect Flow、构建/ADB/LSP 等专用流仍需按各自所有权和语义独立评估，不因引入 Core 而整体替换。
- 不创建 18 个业务域空事件类，不开始批量迁移；先完成 P1 验收与 P0 调用点审计。

### 13.5 下一步顺序

1. Channel close/cancel、scoped fan-out 关闭期间部分接纳、并发 close 幂等及关闭后发布拒绝均已有对应回归测试；Run #48999069359 与 Run #49012382176 分别通过 scoped close 和 Registry 并发压力覆盖。多 publisher / 多 matching partition 完整性测试已提交；首次 Java 编译暴露 EventScope 构造器互操作问题；已增加 Java 静态工厂并将基准迁移至该工厂。新增端到端 JMH 基准与 Kotlin coroutine support，JMH 注解留在 Java entry point，避免依赖 Kotlin annotation processor。当前 Run #49025874045 排队中，尚待编译/测试结果。
2. 继续验证 InMemoryEventBus 并发 close、多分区 tryPublish 部分接纳、异常/取消竞态、长时压力和资源计数；当前新增多 publisher / 多 partition 全量投递测试，任何失败继续在同一 `feat/flow-event-production` 分支修复，不创建第二个分支或 PR。
3. 已建立独立 JMH benchmark 模块，包含 Registry 微基准、EventBus 批量 admission/receipt、共享状态多 publisher contention、多 scope hierarchy fan-out、SampleTime 事件延迟、慢消费者背压退出、多分区并发 publisher、分区 lifecycle churn，以及 1/8/32/128 稳定 collector 下的 managed subscription lifecycle。验证工作流增加手动触发的 1/4/8 worker JMH matrix，输出 JSON 与 GC profiler 原始报告；新批次尚待 exact-head CI。下一步运行 JMH 并分析原始数据，再补长时 allocation/heap-retention profiling；Android 设备性能需在目标设备上另行测量。没有原始测量结果不宣称性能提升。
4. 完成 P0 本地全仓扫描、注解处理器/generated source 核验、生产者/订阅者逐调用点生命周期审查与构建基线。
5. P1 Core 完成压力/性能验收并关闭后，设计并实现 Contracts；按 Settings、Project、File、FileTree 等已审计真实场景逐域推进，明确稳定 ID、payload、schema、scope 和 state/command/event 区别。
6. 再实现 Android/Runtime 适配，随后实现 Editor 增量协议与 Journal。
7. 旧 EventBus 只有在所有生产者/订阅者迁移、生成索引移除、全仓零引用且构建测试通过后才删除；继续复用 PR #631，不创建多个并行分支/PR。

### 13.6 历史实施记录

以下 delivery、error、util、admission 实施记录保留为 2026-12-12 合入前的开发历史。记录中的分支 head、CI run 和“最新”字样均为当时上下文，不代表当前 main 的验证状态；当前状态以本节 13.1–13.5 为准。

本轮 P1 delivery 实施记录（2026-12-12；提交 6834a1ab、98c7322b、7c533fb0、302219f3、330bb992）：
- 复核确认 DeliveryMode、OverflowPolicy、BackpressurePolicy、ReliabilityLevel、EventDeliveryOptions 已有独立类型，但此前 EventStreamFactory 未消费 EventDeliveryOptions，声明的策略尚未约束真实建流路径。
- 已修改 `delivery/EventDeliveryOptions.kt`：STATE 配置严格要求 bufferCapacity=0、replay=1；StateFlow 的单一当前值语义不允许被误配成队列容量或历史回放。
- 已修改 `stream/EventStreamFactory.kt`：为 shared/state/channel 增加 EventDeliveryOptions 创建入口；将容量与 replay 映射到对应 Flow 原语，并在 backend 不支持时明确拒绝 lossy overflow、非挂起背压、ORDERED/DURABLE/ACKNOWLEDGED/REPLAYABLE 等未实现保证。SharedFlow replay 明确只是进程内缓存，不是持久回放。
- 已修改 `internal/InMemoryEventBus.kt`：增加 EventDeliveryOptions 构造入口，在 bus 创建时将支持的 BROADCAST + EPHEMERAL + SUSPEND/SUSPEND + replay=0 配置固化为 BufferPolicy；拒绝当前分区总线无法兑现的 overflow、backpressure、reliability 与 replay 请求。所有 Topic/Scope/MatchMode partition 继续共享同一不可变 bus 配置，不存在运行期分区配置漂移。
- 已扩展 `stream/EventStreamFactoryTest.kt` 与 `internal/InMemoryEventBusTest.kt`：覆盖配置映射、STATE 容量边界、bus 满缓冲行为和不支持策略拒绝。
- 当前实现仍不支持 lossy admission、ordered concurrent-producer contract、durable/ACK/replay。新增源码与测试尚未在当前 HEAD 的 pinned Gradle workflow 上验证，因此 P1 仍未验收。

本轮 error 契约实施记录（提交 cec3dd4e、1989d62e、37e79cf5、3d814ed3、601e3957、fc71ba08、82bac3c8）：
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

本轮 P1 并发投递与基准设施（2026-12-13；提交 c1bf582e、7e588bd8、34df2f79、2f5c4023、5368e259、264ec48e、5cad789c、c2f73220、a73e05b5）：
- 扩展 ScopedEventBusTest.kt：4 个并发 publisher 共发布 1,000 个事件，分别经 workspace descendant 与 project exact 两个独立分区接收；校验两个分区都收到完整事件集合且无重复。
- 新增独立 :flow-event:flow-event-benchmark JVM 模块，采用 Version Catalog 中已有 JMH 1.37，不引入 JMH 依赖到 Core，也不进入 app runtime。
- 新增 SubscriptionRegistryBenchmark.java，测量 1/8/32/128 个 registration 下的不可变快照 dispatch 与 register/unregister 快照重建；配置 JMH warmup、measurement、fork 与 GC profiler。
- 新增 benchmark README，明确该基准只测 Registry 微路径，不代表端到端 EventBus/Android 性能，并规定可复现结果记录要求。
- 更新 settings、Flow Event 验证工作流、README 与本源码地图；CI 增加 :flow-event:flow-event-benchmark:classes。
- 最新 head 的测试执行与 Java/JMH annotation processing 编译仍待 CI 结果；未生成或声称任何性能数字。

本轮 P1 基准与生命周期完善（2026-12-13；提交 123473b6、8935b00d、6f3b9233、1d1bab6a、630f9c91）：
- 修改 `InMemoryEventBusBenchmarkSupport.kt`：teardown 在关闭 bus、取消并等待 collector launch 后，进一步取消并等待专属 parent `SupervisorJob`，确保基准 fixture 的协程所有权树完整释放；增加线程安全单事件发布入口，供共享状态并发基准调用。
- 新增 `ConcurrentPublishEventBusBenchmark.java`：使用 `@State(Scope.Benchmark)` 让 JMH worker 共享同一个 bus、topic 和 exact-scope partition，测量多 publisher 争用同一分区 admission 锁的吞吐；继续覆盖 1/8/32 collectors。
- 修改 benchmark Gradle task：通过 `-PjmhThreads=N` 映射 JMH `-t N`，可复现运行 1/4/8 publisher worker 对照组。
- 更新 benchmark README 与本源码地图，说明该基准只覆盖单分区 contention，不代表多分区、慢消费者或端到端业务处理性能。
- 本轮源码尚待 GitHub Actions 对最新提交完成编译与测试；没有采集 JMH 原始结果，不作性能提升结论。


本轮 P1 多分区路由基准开发（2026-12-13；提交 fa29de51、b1fc87be、02ac865a）：
- 新增 `ScopedPartitionEventBusBenchmarkSupport.kt`：构建显式父子 EventScope 链；每个祖先节点均创建独立的 `SELF_AND_DESCENDANTS` 分区订阅；从叶子 scope 发布时检查所有分区的接纳结果，并等待每一个 collector 收到该事件。对每次操作等待 receipt，避免仅测 admission 时长期积累未消费事件。
- 新增 `ScopedPartitionEventBusBenchmark.java`：JMH 参数覆盖层级深度 1/4/8、每分区 collector 数 1/4，测量从叶子 scope 到多个祖先分区的完整路由与 collector receipt 路径。
- 更新 benchmark README 与本节源码地图；明确当前基准只覆盖单发布者层级 fan-out，不覆盖多分区并发 publisher、慢消费者饱和或 tail latency。
- 以上是基准源码开发，不代表已获得性能结果；等待最新分支 CI 验证编译和测试后，再决定下一项源码开发。


本轮 P1 多分区与延迟基准扩展（2026-12-13；提交 b6296cb4、e8ede220、19e8cc8b）：
- 扩展 `InMemoryEventBusBenchmarkSupport.kt`：增加单事件完整 receipt 方法；一个 JMH 样本包含 publish admission 与所有配置 collector 的接收确认。
- 新增 `EventBusLatencyBenchmark.java`：采用 JMH `Mode.SampleTime`，覆盖 1/8/32 collectors，输出样本延迟分布；避免将 Throughput 模式均值误报为 P50/P95/P99。
- 更新 benchmark README 与源码地图，说明延迟口径是 collector receipt，不是业务 handler 完成；不把协程桥接、路由、调度等子阶段延迟混称为纯 bus 内核耗时。
- 当前 benchmark 仍需真实运行并保存 JMH JSON 原始结果；取消/关闭时延、慢消费者背压和长期堆保留仍未覆盖。



本轮 P1 背压与关闭延迟基准（2026-12-13；提交 47f20c7e、d3b6cedf、ecdf758c）：
- 新增 `BackpressureLifecycleBenchmarkSupport.kt`：每次 JMH invocation 创建独立的 capacity=1 `InMemoryEventBus`，启动单个 collector 并在首个 handler 中等待 gate；第二个事件占据唯一额外缓冲槽；第三个 publisher 以 `CoroutineStart.UNDISPATCHED` 启动，随后通过 `tryPublish == Rejected(PUBLISH_IN_PROGRESS)` 验证它确实已持有分区发布路径并挂起，避免依赖 sleep 或不确定时序。
- 新增 `BackpressureLifecycleBenchmark.java`：JMH SampleTime 分别测量释放慢消费者后 publisher 从挂起恢复并完成接纳/collector receipt 的时延、关闭饱和 bus 后 publisher 观察到 CLOSED 的时延，以及 caller cancellation 到 publisher 和 bus-owned emitter 完全终止的时延。invocation fixture 建立与销毁不计入 benchmark method 样本；样本仍包含协程恢复与调度成本，不代表纯内部指令耗时。
- 更新 benchmark README 与本节源码地图；明确当前尚未覆盖 caller cancellation、多分区并发 publisher 和长时堆保留分析。
- 本轮源码尚待最新 CI 编译验证；未运行 JMH，未生成性能数据，也不宣称性能提升。


本轮 P1 背压基准确定性测试与 CI 接入（2026-12-13；提交 4abdf600、5c07dd3e、9c5b3542）：
- 为 benchmark 模块增加 JUnit 4 测试依赖与 `test` 任务配置；新增 `BackpressureLifecycleBenchmarkSupportTest.kt`，分别验证释放慢消费者后挂起 publisher 成功接纳且三条事件均被 collector 收到，以及关闭饱和 bus 后挂起 publisher 返回 CLOSED。
- 将 `:flow-event:flow-event-benchmark:test` 纳入 `.github/workflows/flow-event-validation.yml`，避免只检查 JMH Java/Kotlin 源码能否编译，而不执行背压 fixture 的行为断言。
- 最新 head 的 Actions 尚待执行；本轮测试源码不能在 CI 结束前标记通过，JMH 仍未实测。


本轮 P1 caller cancellation 背压延迟覆盖（2026-12-13；提交 4284a515、400da0ad、619e53c3、5f77703b）：
- 扩展 `BackpressureLifecycleBenchmarkSupport.kt`：在确定性饱和分区状态下主动取消 publisher owner Job，并 `cancelAndJoin`，测量 caller cancellation 传播及 bus-owned suspended emitter 清理完成时间；校验 caller Job 保持 cancelled 状态。
- 扩展 `BackpressureLifecycleBenchmark.java`：增加 `cancelPublisherAndReleaseEmitter` SampleTime 入口。
- 扩展 JUnit 回归测试，验证主动取消路径正常结束；更新 README 和源码地图。P1 基准目前覆盖慢消费者释放、bus close 与 caller cancellation 三类背压退出路径。
- 多分区并发 publisher、分区规模扩展、长时内存/堆保留仍未覆盖；JMH 尚未运行，不能将 benchmark 源码覆盖等同于性能验收。


本轮背压 fixture CI 失败诊断与修正（2026-12-13；提交 1b82c02e、94512232）：
- 最新验证 #49033461202 在 `:flow-event:flow-event-benchmark:test` 中 3 项测试有 2 项失败：close-unblock 与 caller-cancellation 两条路径。进一步对照 Core 已有 `closingBusUnblocksPublisherSuspendedByFullPartitionBuffer` 测试发现，Core 的订阅上游经过 `channelFlow` 和 `Channel.RENDEZVOUS` 下游交接，故在 SharedFlow extraBufferCapacity=1 时，实际在途容量不等于“首事件处理中 + 第二事件占用缓冲”这一简化假设；第三次发布可能仍被接纳，导致基准并未进入真实挂起状态。
- 修正 `BackpressureLifecycleBenchmarkSupport.kt`：setup 不再假设固定事件数量，而是重复 `tryPublish` 直到得到 `BUFFER_FULL`，并对最大在途事件数设置上限；随后以 undispatched publisher 进入 suspend 路径，并用 `PUBLISH_IN_PROGRESS` 探针确认 mutex 真实持有。恢复路径等待按 setup 实际接纳数计算的全部 receipt。
- README 与源码地图同步更新实际容量构造机制。该修正尚待新 CI 验证；不得将失败 run 计为通过。


本轮 CI 编译失败诊断与修复（2026-12-13；提交 4dc3a0e9）：
- Run #49045534638 在 `:flow-event:flow-event-benchmark:compileKotlin` 阶段失败，唯一明确的 Kotlin 编译诊断为 `BackpressureLifecycleBenchmarkSupport.kt:98` 引用了未声明的 `PROBE_EVENT_ID`。Core 与其它后续任务未能因该编译阻塞得到完整验证结论；此 run 不计为通过。
- 已在 benchmark support 的 companion object 中定义专用探针事件 ID（`Long.MIN_VALUE`），与正向递增的 setup/publisher 事件 ID 空间隔离，避免探针复用真实投递事件标识；饱和状态与 `PUBLISH_IN_PROGRESS` 断言逻辑保持不变。
- 修复提交后必须重新运行完整模块验证；在新 run 通过前，背压 fixture、benchmark 模块和 P1 Core 均保持待验证/未验收状态。下一项仍为多分区并发 publisher 基准，不提前进入 Contracts 生产 API 实现。


本轮 P1 多分区并发 publisher 完整性与基准（2026-12-13）：
- 新增 `flow-event-benchmark/src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/MultiPartitionConcurrentPublishBenchmarkSupport.kt`：构建 1–8 层不可变 EventScope 链，每个祖先层拥有独立的 `SELF_AND_DESCENDANTS` 分区及 1–4 个 collector；多个并发 publisher 从叶子 scope 发布，逐事件等待全部分区 collector receipt。每个事件使用独立的 `CompletableDeferred` receipt barrier 与原子计数，不以全局累计计数或后续事件的 receipt 掩盖缺失事件；JMH 默认关闭事件 ID 留存，测试开启逐 collector ID 集合校验。
- 新增 `flow-event-benchmark/src/main/java/com/zerostudio/idea/flow/event/benchmark/MultiPartitionConcurrentPublishEventBusBenchmark.java`：JMH shared benchmark state，worker 共享同一 EventBus，参数覆盖层级深度 1/4/8、每分区 collector 数 1/4；测量并发发布、祖先路由、独立分区 admission 与全部 collector receipt 的完整路径。
- 新增 `flow-event-benchmark/src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/MultiPartitionConcurrentPublishBenchmarkSupportTest.kt`：4 个 publisher 并发执行完整投递，在 1/4/8 层及不同 collector 拓扑下核验每个 collector 收到完整且无重复的事件 ID 集合；每次操作等待逐事件 receipt，避免测试本身积累未消费事件。
- 更新 benchmark README：新增多分区并发基准的参数、度量边界、事件 receipt 语义与测试覆盖；剩余缺口收敛为分区规模扩展和长时 allocation/heap-retention 压力。
- 本轮只扩展 benchmark 与测试设施，没有更改 Core 生产 API 或改变现有 SharedFlow/Channel 背压契约。CI 尚未对本轮 head 验证；JMH 尚未采集原始数据，P1 Core 仍未完成性能验收，不能进入 Contracts 实现阶段。
- 源码地图新增文件：
  - Production benchmark support：`MultiPartitionConcurrentPublishBenchmarkSupport.kt`
  - JMH entry point：`MultiPartitionConcurrentPublishEventBusBenchmark.java`
  - Deterministic integrity test：`MultiPartitionConcurrentPublishBenchmarkSupportTest.kt`

## Follow-up — deterministic benchmark backpressure fixture (2026-12-13)

- Latest branch head before this correction: `f343542bd06da9a15af62a3503d6fba7e40f0e92`. Flow Event Modules Verification run `49052048083` failed only in `:flow-event:flow-event-benchmark:test`: `BackpressureLifecycleBenchmarkSupportTest.closingSaturatedBusUnblocksPublisherWithClosedResult` and `callerCancellationTerminatesSuspendedPublisherAndEmitter` both threw `IllegalStateException` during fixture setup. Core production/test compilation and the preceding module tasks completed; this run is not a green module verification.
- Root cause isolation: both failing cases share the same fixture setup path, which used a one-shot `tryPublish` probe and assumed the partition publish mutex would already be observable as `PUBLISH_IN_PROGRESS` immediately after starting the publisher. That assertion was not sufficiently robust against the asynchronous collector/dispatcher scheduling boundary.
- Updated `BackpressureLifecycleBenchmarkSupport.setUp()` to use a bounded, timeout-protected probe loop. It distinguishes accepted probe events, `BUFFER_FULL`, and `PUBLISH_IN_PROGRESS`; every accepted probe is counted in the expected receipt total, and unexpected delivery results fail with an explicit diagnostic. The fixture additionally verifies that the publisher remains active and its result is still pending once contention is observed. Probe event IDs advance monotonically from `Long.MIN_VALUE`, avoiding decrement overflow while keeping setup probes distinct from the positive benchmark event IDs.
- This changes benchmark fixture synchronization only; it does not weaken the production bus contract or infer delivery from a timing sleep. Re-run the exact branch head before accepting the correction. No benchmark performance measurements or P1 performance acceptance are claimed.


## Follow-up — partition-scale lifecycle benchmark (2026-12-13)

- 新增 `flow-event-benchmark/src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/PartitionLifecycleBenchmarkSupport.kt`：每个 JMH worker 独立拥有 bus 和 SupervisorJob；setup 建立 1–128 个稳定 exact-scope 分区。每次操作创建唯一 ephemeral ScopeId 与 collector，等待订阅注册，publish 一个唯一事件并等待该 collector 的精确 receipt，随后 cancelAndJoin、等待 active partition/upstream 计数回到稳定基线，并调用 `releaseScope` 清除该 scope 的 retained sequence counter。
- 新增 `PartitionLifecycleEventBusBenchmark.java`：JMH Throughput 参数覆盖 1/8/32/128 个稳定分区，使用 thread-scoped state 避免多个 JMH worker 误共享同一个非并发 fixture；测量范围是注册/投递/注销/sequence release 的完整生命周期，不将其称为 heap-retention 测量。
- 新增 `PartitionLifecycleBenchmarkSupportTest.kt`：在 1、32、128 个稳定分区下分别重复 128 次临时分区生命周期，验证每轮 active partition、upstream 和 retained sequence 状态均回到基线；teardown 关闭 bus 并 join 所有 collector/owner Job。
- 更新 Benchmark README 与本节源码地图。CI 对新增源码的最新验证尚待执行；长时 allocation/heap-retention profiling 与 Android 设备测量仍未实现/验收。未运行 JMH，不宣称性能提升或内存稳定。


## Follow-up — managed Flow subscription lifecycle benchmark (2026-12-13)

- 新增 `ManagedSubscriptionLifecycleBenchmarkSupport.kt`：每个 JMH worker 独立拥有 InMemoryEventBus、SupervisorJob 和 CoroutineScope；setup 建立 1/8/32/128 个稳定 collector。
- 新增 `ManagedSubscriptionLifecycleBenchmark.java`：测量在稳定 fan-out 负载下创建一个临时托管订阅、等待实际 upstream 注册、取消并 join、再等待 subscriber/upstream 数回到基线的完整生命周期。
- 新增 `ManagedSubscriptionLifecycleBenchmarkSupportTest.kt`：对 1/8/32/128 个稳定 collector 各重复 64 次生命周期 churn，并验证 teardown 幂等。所有同步使用 subscriberCount/upstream 计数屏障和有界 timeout，不使用固定 sleep。
- 修改 benchmark Gradle task：输出 `build/reports/jmh/flow-event-jmh.json`，包含 JMH JSON 结果与 GC profiler 指标。
- 修改 `.github/workflows/flow-event-validation.yml`：常规 push/PR 保持快速验证；手动 workflow_dispatch 额外运行 1/4/8 worker JMH matrix，并上传 JSON 结果和 JDK/CPU/commit 元数据。
- 本批源码地图、Benchmark README 和开发计划已同步。新批次尚未获得 exact-head CI 或 JMH 原始测量结果；不宣称性能提升、内存稳定或全部 Core 性能验收通过。


## Follow-up — explicit lazy subscription lifecycle control (2026-12-13)

- 修复托管订阅 API 的生命周期缺口：`SubscriptionOptions.start` 已公开接受 `CoroutineStart.LAZY`，但此前 `EventSubscription` 没有任何启动操作，调用方只能得到一个永远不开始收集的 Job。
- 在 `EventSubscription` 增加 `start(): Boolean` 生命周期操作，并由 `JobSubscriptionHandle` 委托到真实 Job 的 `start()`。只有从 New 状态成功转换为已启动时返回 true；重复启动、非 LAZY 已启动订阅、已完成或已取消订阅返回 false。
- 新增 `EventSubscriptionTest.lazySubscriptionStartsOnlyWhenExplicitlyRequested`：验证 LAZY 创建后无 upstream registration、显式 start 后完成注册、事件能够被消费、重复 start 不产生二次启动、取消后再次 start 被拒绝。
- 该修复只扩展 Core subscription lifecycle API，不改变 SharedFlow 分区缓冲、广播顺序、背压或异常隔离语义。最新验证 Run #49069409931（run #671）在本次源码提交 head `d672ec97b0b4203850866969e5f1c4eb9b934b9e` 上排队；源码地图已同步，最终文档提交后的 exact-head CI 仍需复核。


## Follow-up — exact event receipt accounting in backpressure lifecycle fixture (2026-12-13)

- CI Run #49069479718 (workflow run #680) failed in `:flow-event:flow-event-benchmark:test` at `BackpressureLifecycleBenchmarkSupportTest.releasingSlowConsumerResumesPublisherAndDrainsAllReceipts` with a `TimeoutCancellationException`. The available job log does not expose a more specific assertion/root-cause stack, so the timeout is recorded as a verified symptom rather than a proven underlying bus defect.
- Updated `BackpressureLifecycleBenchmarkSupport.kt` to replace the aggregate expected-receipt count as the sole completion barrier with explicit admission/receipt event-ID sets. Setup and probe IDs are recorded only after `tryPublish` returns Accepted; the blocked publisher's event ID is included and release-path completion requires all admitted IDs to be present in collector receipts and total receipt count to equal the unique expected ID count. This detects both missing receipts and duplicate deliveries while avoiding a brittle count estimate. The bounded receipt wait now reports missing IDs and observed/expected totals directly on timeout rather than yielding only a generic timeout stack.
- Updated the benchmark README and this source map to describe the exact receipt invariant. Removed a duplicate test-map entry for `ManagedSubscriptionLifecycleBenchmarkSupportTest.kt`.
- The fix is committed on the existing `feat/flow-event-production` branch as part of PR #631. It has not yet been validated by an exact-head workflow run. No JMH raw measurements or performance improvement are claimed.


## 14. 全面场景复核与补充设计（2026-12-13）

本节是在既有 18 个业务域、Core API 与各模块地图基础上的缺口审查。它**扩展原计划**，不把所有能力宣称为 Core 已支持；所有新增能力必须按下述语义归属、优先级和验收逐项实现。模块总数仍固定为 8，明确不建立 `:flow-event-compat`。

### 14.1 复核结论：原计划已覆盖主业务面，但下列横切使用场景尚需明确

| 缺口/易被误用的场景 | 必须明确的设计与使用规则 | 主要归属 |
|---|---|---|
| Request/Response 与异步命令 | requestId、响应类型、超时、取消传播、请求者生命周期、late response/stale response、单次完成与错误结果；事件广播不替代直接 suspend API | Core contracts + Runtime + Testing |
| Command/Query/Event 分离 | 命令有执行者与终态，Query 优先直接 API/Repository，Event 表示事实；禁止把三者混成万能 Event | Contracts/Runtime |
| 幂等、重复、重放、乱序 | 幂等键域、去重窗口/存储边界、sequence/key ordering、重复处理语义；Core 现有 sequence 不等于去重或全局顺序 | Core/Runtime/Testing |
| 事件循环与递归发布 | causation/correlation 链、深度/循环诊断、禁止隐式同步递归；明确 dispatcher/handler re-entrancy | Core/Runtime/Diagnostics |
| 多进程、IPC、跨设备 | 传输协议与 Core 内存 bus 分层；序列化 schema、身份、权限、断连、重连、缓冲、ACK、兼容性与安全边界；不宣称 SharedFlow 可跨进程 | 未来 adapter/Contracts；不强加新模块 |
| Offline-first 与进程死亡 | 进程内事件与持久任务区分；恢复点、事务 outbox/inbox、durable ACK、重试、过期、死信、崩溃窗口与数据一致性 | Runtime + Contracts，必要时由 Repository/WorkManager/DB |
| UI 单次 effect 与状态恢复 | Snackbar/navigation/permission prompt 等一次性 effect 与 state 区分；重建/旋转/后台返回后是否重播须由业务定义；Lifecycle STOP/START 不自动补发 | Android + Contracts + Testing |
| 多窗口、多实例、多用户/账户 | Application/Workspace/Project/Document/Editor/Window/Session/Account 的身份边界，防止同类型事件跨实例泄漏 | Contracts + Runtime + Android |
| 插件动态卸载与 classloader | unload 后取消订阅、Job、listener、缓存引用；避免 event type Class/serializer 对插件 ClassLoader 的永久持有 | Core Registry + Runtime + Diagnostics |
| 背压隔离与优先级 | shared buffer 与 per-subscriber isolation 明确；关键终态与低优先级 telemetry 不应竞争同一无限制通道；priority 不得暗中破坏顺序 | Core/Runtime/Testing |
| 数据安全、隐私与审计 | payload classification、redaction、allowlist、PII/secret policy、permission boundary、audit event retention/export; 诊断不导出敏感 payload | Contracts + Diagnostics + Security-owning services |
| 可观测性与 tracing context | traceId/spanId/correlationId propagation、跨 coroutine boundary 的 context 规则、采样、clock source、trace completeness | Core/Runtime/Diagnostics |
| 系统资源压力与降级 | memory pressure、queue saturation、low storage、app background restrictions、producer throttling、degraded mode 与 recovery | Android + Runtime + Diagnostics |
| Accessibility/localization/theme | 无障碍动作、语言/locale、RTL、字体缩放、主题/动态色变化若确需跨模块协调才作为 contract；局部 UI 变化保持 State/Callback | Contracts + Android |
| Workflow/Saga 与多步骤操作 | operationId、step state、compensation、partial failure、cancel/timeout、resume semantics；事件通知不是 workflow engine | Runtime + business operation owner |
| Cache invalidation 与资源所有权 | cache key/domain/version、invalidate reason、resource lease/dispose、owner identity；事件不可替代资源 owner 的 dispose API | Contracts + Runtime |
| 实时/高频数据 | frame/sample batching, rate limit, conflate policy, bounded memory, sequence/gap, downstream demand; 仅允许可损失数据用 lossy policy | Core/Testing/Benchmark |
| 数据批量、分页与大负载 | chunk id, offset/range, batch boundaries, bounded payload, terminal marker; 文件/日志/搜索输出通过专用 stream/handle，不作为巨型事件 | Contracts + Editor/Runtime |
| 外部系统集成与 callback failure | callback registration/unregistration idempotence, callback threading, adapter close, callback exception mapping | Android adapters + Testing |
| Clock、时间和期限 | monotonic duration vs wall-clock instant, deadlines, timeout propagation, fake clock; no reliance on sleeps | Core/Testing |
| Schema/API evolution | event compatibility matrix, source/binary/wire evolution, deprecation window, serializer version, unknown-field/unknown-event behavior | Contracts + Testing |
| Shutdown 与 partial startup | ordered close phases, await vs nonblocking close, startup rollback, child ownership, repeated close, publish during close semantics | Core + Runtime + Testing |
| Configuration/feature flags | runtime configuration snapshot/version, atomic configuration change, validation failure, rollout toggles; do not make config bus mutable implicitly | Contracts + Runtime |
| Error taxonomy | validation/admission/handler/transport/timeout/cancel/recovery errors distinguished; preserve original cause and avoid payload-retaining exception | Core/Runtime/Diagnostics |
| Observability cost | metrics cardinality limit, sampling, trace buffers bounds, opt-in debug, no per-event string allocation assumed free | Diagnostics + Benchmark |

### 14.2 业务域地图补充（不扩张为“每种 UI 操作一个全局事件”）

既有 18 域中，建议明确覆盖以下真实应用情况，事件按具体业务需要落地：
- **账户与会话**：account/profile selected/changed, session expired/re-authentication required, tenant/workspace switching。身份数据仅传稳定 ID，不携带认证凭据。
- **多窗口/多编辑器**：window focus and active workspace transitions; document shared model vs editor-instance-local viewport/cursor/selection.
- **权限与能力**：capability grant/revoke, permission prompt outcome, plugin/service capability availability; permission checking remains at actual operation boundary.
- **应用配置与运行模式**：locale/RTL, accessibility/font scale, theme, feature flags, developer mode, safe mode, configuration reload/rejection.
- **任务编排**：operation lifecycle, queued/running/paused/resumed/cancel requested/cancelled/completed/partial failure; each long-running operation has stable operationId and terminal result.
- **资源管理**：resource lease acquired/released, owner disposed, resource unavailable/recreated; avoid events as substitute for close/dispose.
- **离线/恢复/同步**：connectivity state, sync cursor, conflict detected/resolved, stale data and resync request; distinguish online connectivity from operation success.
- **应用内消息/通知**：notification action intent, delivery/read/dismissed state if business needs it; avoid using global event to persist notifications.
- **Telemetry/audit**：explicit opt-in telemetry lifecycle, sanitized audit facts, bounded dimensions; do not couple product analytics to business bus or leak private source data.
- **Accessibility**：cross-component semantic action only if coordination required; standard accessibility semantics remain UI toolkit responsibility.
- **Resource pressure**：memory/CPU/queue/storage pressure, degraded operation, recovery; rate-limited diagnostic channels.
- **External integrations**：provider/plugin adapter readiness, handshake, capability update, rate limit, retry exhausted, disconnect/reconnect.
- **Data conflict**：local-vs-external file modification, revision conflict, merge required, resolution applied; editor resync and file watcher are separate contracts coordinated by operationId/document revision.
- **Build/terminal interoperation**：build task starts terminal process, process streams output, operation cancel/exit terminal result correlated; never rely on event ordering across independent topics unless explicit barrier exists.
- **AI tool approval**：request/approval/deny/timeout/revocation and tool execution outcome linked with causation/correlation; approval UI is not a trusted authority by itself.
- **Collaboration**：actor identity, presence expiry, document revision/vector/operation IDs and conflict resolution strategy; no guarantee of CRDT/OT unless editor collaboration engine implements it.

### 14.3 模块职责及源码地图补充（planned additions）

以下是源码地图的**补充候选文件**。实际创建前须在各模块独立设计文档中确认是否必要、与既有文件合并/拆分及依赖方向。不得为了清单数量创建空文件。

#### flow-event-core — semantics and primitives
```text
api/
  EventRequest.kt                 # request/response contract abstraction only if Core existing API justifies it
  EventPublisherCapabilities.kt    # report supported semantics, not promise unimplemented features
model/
  EventTraceContext.kt            # optional trace/span correlation context, bounded and non-sensitive
delivery/
  PartitionOrdering.kt             # per-key/partition ordering contract; distinguish admission sequence from processing order
  EventPriority.kt                 # only if priority is designed without weakening fairness/ordering
error/
  EventTimeoutException.kt         # explicit timeout category; cancellation remains CancellationException
internal/
  ReentrantPublishGuard.kt         # optional loop/depth detection with deterministic policy
```
Review gate: Core currently only provides in-memory ephemeral delivery. Request-response, dedupe, durable ACK, priority scheduling, IPC and replay are not implied by these planned files; implement only after API review and contract tests.

#### flow-event-contracts — additional cohesive contract families
```text
account/
  AccountEvents.kt  AccountState.kt  SessionEvents.kt
operation/
  OperationEvents.kt  OperationState.kt  OperationProgress.kt  OperationOutcome.kt
resource/
  ResourceLeaseEvents.kt  ResourceAvailabilityEvents.kt
configuration/
  ConfigurationEvents.kt  FeatureFlagEvents.kt  RuntimeModeEvents.kt
telemetry/
  AuditEvents.kt  TelemetryConsentEvents.kt
system/
  SystemPressureEvents.kt  AppModeEvents.kt
messaging/
  InAppNotificationEvents.kt
```
These are only added if there are audited producers/consumers. Credentials and raw PII remain forbidden.

#### flow-event-android — lifecycle and platform edge cases
```text
lifecycle/
  ProcessLifecycleEventCollector.kt  ViewModelLifecycleScopeProvider.kt
compose/
  CollectEventEffect.kt  CollectEventWithLifecycle.kt
dispatcher/
  AndroidDispatchersProvider.kt
callback/
  CallbackRegistrationGuard.kt
util/
  SavedStateEventPolicy.kt  MultiWindowEventScope.kt
```
Add tests for Activity/Fragment recreation, lifecycle START/STOP repeated transitions, ViewModel clearing, process foreground/background, callback unregister-on-close, Main dispatcher confinement and multi-window isolation. SavedState handles only explicitly selected UI state/effect policy, not arbitrary event queues.

#### flow-event-editor — revision and conflict robustness
```text
change/
  DocumentTransactionValidator.kt  DocumentConflictResolver.kt
recovery/
  DocumentSnapshotProvider.kt  DocumentResyncSession.kt  ExternalModificationReconciler.kt
journal/
  JournalRetentionPolicy.kt  JournalIntegrityVerifier.kt
state/
  DocumentDirtyStateTracker.kt  DocumentSaveStateStore.kt
adapter/
  FileWatcherDocumentAdapter.kt
```
Acceptance: edits are transaction ordered, multi-edit ranges have unambiguous coordinate basis, undo/redo and save results correlate to revision, external file modification produces conflict/resync, journal retention and truncation are explicit, no silent edit loss.

#### flow-event-runtime — lifecycle orchestration and operational correctness
```text
hub/
  EventHubLifecycle.kt  EventHubShutdownCoordinator.kt
domain/
  DomainCapabilities.kt  DomainHealth.kt
scope/
  AccountScopeManager.kt  WindowScopeManager.kt  SessionScopeManager.kt
subscription/
  SubscriptionOwnership.kt  SubscriptionPolicyResolver.kt
recovery/
  RecoveryCheckpoint.kt  RetryPolicy.kt  IdempotencyCoordinator.kt
request/
  [x] RequestState.kt  [x] RequestResult.kt  [x] RequestSnapshot.kt
  [x] MonotonicClock.kt  [x] PendingRequest.kt  [x] PendingRequestRegistry.kt
  RequestResponseCoordinator.kt
operation/
  OperationCoordinator.kt  OperationLifecycleRegistry.kt
internal/
  StartupRollback.kt  ClosePhase.kt
```
The Domain-owned request registry provides correlation, monotonic deadlines, transport cancellation, and late/duplicate response rejection; it does not send requests, retry, or guarantee remote outcomes. Remaining Runtime work includes partial startup rollback, policy resolution, capability-based rejection of unsupported semantics, and business producer/consumer integration. Durable recovery is only provided if storage-backed implementation is actually integrated.

#### flow-event-testing — deterministic and broad verification
```text
assertions/
  EventContractAssertions.kt  EventOrderingAssertions.kt  EventOutcomeAssertions.kt
clock/
  TestDeadlineController.kt
concurrency/
  RaceScenarioRunner.kt  CoroutineLeakAssertions.kt
property/
  EventSequencePropertyTest.kt  ScopeIsolationPropertyTest.kt
compatibility/
  EventSchemaCompatibilityTest.kt
integration/
  RequestResponseIntegrationTest.kt  MultiWindowIsolationTest.kt  ProcessRecoveryContractTest.kt
```
Required techniques: kotlinx-coroutines-test virtual time; no arbitrary sleep; property-based generators where repository dependency policy permits; stress/race runs separated from deterministic unit tests; fault injection for publisher/collector cancellation, partial close, callback failures, clock/deadline and recovery. Process-restart tests require an actual storage adapter, not in-memory fake claims.

#### flow-event-benchmark — fill missing measurement classes
```text
src/main/java/.../benchmark/
  AllocationRateBenchmark.java  LongRunningRetentionBenchmark.java
  FanOutIsolationBenchmark.java  HighFrequencyBatchBenchmark.java
src/androidTest/.../
  EventAndroidBenchmark.kt
```
Measure allocation/op, GC, retained heap after churn, subscriber isolation under slow collector, batch size/rate, cancellation and close latency; AndroidX Benchmark/Macrobenchmark on explicitly identified device/build. JMH output includes raw JSON and environment. CI compile/test is not performance evidence.

#### flow-event-diagnostics — complete observability without leaking data
```text
metrics/
  EventQueueDepthTracker.kt  EventAdmissionMetrics.kt  EventProcessingMetrics.kt
  EventCardinalityLimiter.kt
tracing/
  EventTraceContextPropagator.kt  EventSpanRecorder.kt
health/
  EventRuntimeHealth.kt  EventBackpressureHealth.kt
redaction/
  EventDiagnosticRedactor.kt  DiagnosticDataPolicy.kt
export/
  DiagnosticExportLimiter.kt
```
Diagnostics must distinguish publish admission, collector receipt, handler start/completion and durable acknowledgement. Use bounded metric labels, sampled spans, opt-in detailed traces, redaction by allowlist, and bounded export. No payload dumps by default.

### 14.4 Support matrix: what is built-in vs business-owned vs future

| Capability | Core built-in current scope | Runtime/module/business responsibility | Must not claim absent implementation |
|---|---|---|---|
| typed in-process publish/subscribe | yes, subject to current Core verification | Domain/topic assembly and policy | cross-process delivery |
| SharedFlow broadcast / StateFlow state / Channel work queue | primitives exist | select correct semantic and own lifetime | durable queue or per-consumer isolated broadcast by default |
| scoped ancestry matching | Core scope matcher and scoped bus | construct domain tree, close scopes | authorization/security boundary |
| bounded backpressure / suspend / try admission | Core supports implemented buffer behavior | per-domain capacity and overload policy | unlimited capacity or universal overflow modes |
| subscriber cancellation / managed lifecycle | Core handle/registry APIs | Android lifecycle ownership and runtime disposer | automatic Activity/Process lifecycle awareness in Core |
| event metadata and sequence | Core has identity/metadata/partition sequence | correlation across operations, revision protocols | global order, idempotency, duplicate suppression |
| handler failure context | Core failure APIs | retry/recovery, health and diagnostics integration | automatic retry or dead letter |
| editor revision resync/journal | not Core | Editor module + document store | lossless edit journal from generic bus alone |
| durable, ACK, replay | not currently built-in | storage-backed implementation and explicit protocol | SharedFlow replay == durable replay |
| request-response | not currently built-in | Runtime coordinator with timeout/cancel tests | response guaranteed on publish |
| Android Lifecycle/Compose | not Core | Android module | lifecycle cancellation from plain JVM Core |
| observability and leak detection | not Core built-in | Diagnostics optional module | zero-overhead / complete tracing |
| compatibility migration | no compat module | direct per-callsite migration plan | global bridge module |

### 14.5 Revised fixed module tree and dependency policy

```text
flow-event/
├── flow-event-core/
├── flow-event-contracts/
├── flow-event-android/
├── flow-event-editor/
├── flow-event-runtime/
├── flow-event-testing/
├── flow-event-benchmark/
├── flow-event-diagnostics/
├── DEVELOPMENT_PLAN.md
└── README.md
```

Dependency direction:
- core: pure Kotlin/JVM.
- contracts: core only when canonical Core types are actually referenced.
- android: core + Android lifecycle/Compose adapters; no business runtime dependency.
- editor: core + contracts; editor platform adapters only through explicitly bounded adapter dependencies.
- runtime: core + contracts; android dependency optional only when concrete lifecycle integration requires it.
- testing: test-only support; must not be a production APK dependency.
- benchmark: Core benchmark dependencies isolated; Android benchmark is separately configured and never app runtime.
- diagnostics: optional; depends on core and runtime public interfaces only, no reverse dependency from core.
- No cycles. No compat module.

### 14.6 Updated acceptance checklist and audit method

Before any domain or module is marked complete:
1. List concrete producers, consumers, payload ownership, scope, frequency and whether operation is request/command/fact/state.
2. Specify admission vs receipt vs handler completion vs durable ACK semantics.
3. Define ordering key, idempotency/dedupe boundary, cancellation, timeout, retry, resync and shutdown behavior where relevant.
4. Identify lifecycle owner and who releases subscription, Job, callback, resource and classloader references.
5. Declare privacy classification, payload size limit, redaction, metric cardinality and export policy.
6. Cover normal path plus no-subscriber, duplicate, stale/late, out-of-order, overload, cancellation, exception, partial shutdown, restart/recovery and multi-scope isolation as applicable.
7. Add deterministic unit tests and exact-head CI evidence; stress/benchmark evidence is separate.
8. Update module-specific design/source map and the parent DEVELOPMENT_PLAN; planned, implemented, tested, benchmarked and accepted statuses are distinct.
9. Use repository source audit to derive concrete usage: full grep/AST call-site inventory, Gradle dependency graph, generated source/kapt inspection, callback ownership and runtime lifecycle walkthrough. Domain lists are hypotheses until producer/consumer evidence is found.
10. No compat bridge: migrate each old EventBus call site to its target contract and owner. If a temporary local adapter is unavoidable, keep it inside the owning feature module, single-direction, explicitly time-bounded, covered by tests, and delete it in the same migration phase or documented follow-up.

### 14.7 Revised implementation priorities

- P0: complete exhaustive old EventBus audit and baseline; include generated EventBus index/kapt, thread mode, priority, sticky behavior, subscriber lifetimes, and dedicated event systems (Sora/ChatAI/UI effects) classification.
- P1: Core exact-head compile/test, concurrency/shutdown/partition correctness, deterministic race suite, then performance baseline; no unimplemented guarantees in API.
- P2: Contracts module design review then implement only audited first-use domains; add contract families in 14.3 only when justified.
- P3: Runtime module design and implementation with scope ownership, lifecycle, request-response, shutdown, recovery policy.
- P4: Android lifecycle/Compose/callback integration, recreation/multi-window/foreground/background.
- P5: Editor revision/transaction/journal/resync plus external file conflict.
- P6: Testing module virtual-time, property/stress/race, contract fixtures.
- P7/P8/P9: migrate audited business domains in increasing complexity; local direct adapters only, no compat module.
- P10: Diagnostics + benchmark, redaction and measured baselines.
- P11: durable/ACK/replay/IPC only where business requirements and storage/protocol implementation exist.
- P12: remove legacy EventBus and generated index after zero-reference exhaustive evidence.

### 14.8 Scope of this review

This review broadens the design to cover plausible application conditions and the system-wide functional dimensions. It does not claim that any additional event types, Core primitives, Runtime APIs, Android adapters, durable transports, IPC, or collaboration engine already exist. The next design/implementation unit remains one module at a time, with its own detailed plan, source map, dependency review, tests and acceptance evidence.


## 15. 八模块独立源码地图与开发计划索引（2026-12-13）

本节将本文件的 18 个业务域地图落到八个正式 Gradle library 模块的独立设计文档。每份文档均包含模块边界、18 域职责映射、候选源码树、模块协作、依赖/Gradle 约束、实施顺序、测试与验收。源码树中的文件名均为**目标地图/候选文件**，不是“文件已存在”或“功能已实现”的证明。

### 15.1 八份模块计划

| 模块 | 独立开发计划与源码地图 | 核心交付边界 |
|---|---|---|
| Core | [FLOW_EVENT_CORE_MODULE_PLAN.md](./modules/FLOW_EVENT_CORE_MODULE_PLAN.md) | 纯 Kotlin 事件身份、Topic、Scope、广播/状态/队列、投递与订阅语义 |
| Contracts | [FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md) | 18 域业务事实、状态、命令结果及稳定类型契约 |
| Android | [FLOW_EVENT_ANDROID_MODULE_PLAN.md](./modules/FLOW_EVENT_ANDROID_MODULE_PLAN.md) | Lifecycle、Compose 收集、平台回调注册/释放 |
| Editor | [FLOW_EVENT_EDITOR_MODULE_PLAN.md](./modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md) | 文档增量、事务、revision、Journal、重同步与外部修改冲突 |
| Runtime | [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./modules/FLOW_EVENT_RUNTIME_MODULE_PLAN.md) | Hub、Domain、Scope ownership、订阅管理、请求/操作生命周期和 shutdown |
| Testing | [FLOW_EVENT_TESTING_MODULE_PLAN.md](./modules/FLOW_EVENT_TESTING_MODULE_PLAN.md) | Fake、虚拟时钟、契约断言、竞态/压力 fixture |
| Benchmark | [FLOW_EVENT_BENCHMARK_MODULE_PLAN.md](./modules/FLOW_EVENT_BENCHMARK_MODULE_PLAN.md) | JMH、吞吐/延迟/分配/GC、生命周期 churn 与压力基准 |
| Diagnostics | [FLOW_EVENT_DIAGNOSTICS_MODULE_PLAN.md](./modules/FLOW_EVENT_DIAGNOSTICS_MODULE_PLAN.md) | Observer、追踪、拓扑、背压指标、脱敏和泄漏检测 |

### 15.2 18 个业务域的模块责任矩阵

符号说明：**主** = 该模块拥有该域的核心专属模型/能力；**适** = 提供适配或通用支撑；**测** = 提供测试/测量/观测；**—** = 不应承接业务实现。每个业务域都必须由 feature owner 提供 producer/consumer 证据，矩阵不是强制每个模块都实现该域。

| # / 业务域 | Core | Contracts | Android | Editor | Runtime | Testing | Benchmark | Diagnostics |
|---|---|---|---|---|---|---|---|---|
| 01 IDE 交互 | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 02 Editor | 适 | 适 | 适 | 主 | 适 | 测 | 测 | 测 |
| 03 File/Directory/Workspace | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 04 Project/Module/Gradle/Build | 适 | 主 | 适 | — | 适 | 测 | 测 | 测 |
| 05 Terminal/Shell/ADB/Fastboot | 适 | 主 | 适 | — | 适 | 测 | 测 | 测 |
| 06 Debugger/Profiler/Runtime | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 07 Network/HTTP/WebSocket | 适 | 主 | 适 | — | 适 | 测 | 测 | 测 |
| 08 Database/Storage/Cache | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 09 Settings/Configuration/Theme | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 10 Plugin/Extension/Provider | 适 | 主 | 适 | 适 | 主 | 测 | 测 | 测 |
| 11 LSP/Language Server | 适 | 主 | 适 | 主（版本关联） | 适 | 测 | 测 | 测 |
| 12 Git/VCS | 适 | 主 | — | 适 | 适 | 测 | 测 | 测 |
| 13 Search/Index/Symbol | 适 | 主 | 适 | 适 | 适 | 测 | 测 | 测 |
| 14 AI/Conversation/Agent/Tool | 适 | 主 | 适 | 适（patch/revision） | 适 | 测 | 测 | 测 |
| 15 Notification/Permission/Auth/Security | 适 | 主 | 主（平台权限适配） | — | 适 | 测 | 测 | 主（脱敏审计） |
| 16 Preview/WebView/Design/Layout | 适 | 主 | 主（平台回调） | 适（revision/source map） | 适 | 测 | 测 | 测 |
| 17 Application/Lifecycle/Resource | 适 | 主 | 主（Android lifecycle） | 适（editor instance） | 主（domain teardown） | 测 | 测 | 主（leak diagnostics） |
| 18 Collaboration/Remote/Sync | 适 | 主 | 适（connectivity） | 主（document revision/conflict） | 主（session scope） | 测 | 测 | 测 |

### 15.3 跨模块协作与依赖规则

```text
                         ┌────────────────────────────┐
                         │ feature owners / producers │
                         └─────────────┬──────────────┘
                                       │ publish/consume
                    ┌──────────────────▼──────────────────┐
                    │ Contracts: stable business meanings │
                    └──────────────────┬──────────────────┘
                                       │
                    ┌──────────────────▼──────────────────┐
                    │ Runtime: Hub / Domain / Scope owner │
                    └──────────────────┬──────────────────┘
                                       │ uses primitives
                    ┌──────────────────▼──────────────────┐
                    │ Core: typed Flow delivery semantics │
                    └─────────────────────────────────────┘

 Android adapters ─────┐        Editor delta/journal ──┐
 Testing fixtures ─────┼─ validate│ Benchmark suite ──┼─ measure
 Diagnostics observer ─┘        feature integrations ─┘
```

正式依赖规则：
- Core 不依赖任何其余七模块。
- Contracts 只依赖 Core 中实际需要的稳定公共类型；若无需 Core 类型则不强制依赖。
- Android 依赖 Core；平台生命周期与 Compose 是可选边界，避免为了少量 API 强制引入 UI runtime。
- Editor 依赖必要的 Contracts/Core 类型；其增量和 Journal 不由通用 Runtime 替代。
- Runtime 依赖 Core + Contracts；不依赖具体 feature 实现。
- Testing 仅作为 testImplementation/测试 fixture 使用，禁止进入生产 APK。
- Benchmark 独立 JVM/JMH，不进入生产 APK。
- Diagnostics 是可选依赖，通过 observer SPI 接入；默认关闭，不阻塞发布路径。
- 禁止循环依赖；禁止将八模块变成一个巨型 API facade。

### 15.4 是否新增 Gradle library 模块的决策

当前八模块已经覆盖 Core、业务契约、平台适配、编辑器专属高频协议、运行时组装、测试、性能和诊断八类边界。**本轮不新增第九个 Gradle 模块**，也不创建 `flow-event-compat`。

仅在以下条件同时或大部分成立时才提出新模块 ADR：
1. 存在可明确描述的独立职责，不是为了拆文件/目录。
2. 有独立依赖隔离需求（例如 Android API、数据库/持久化、IPC transport、特定平台 SDK）。
3. 至少两个真实消费者，或有独立发布/版本治理需求。
4. 单独模块能减少依赖泄漏/构建成本，而非增加循环依赖。
5. 有可执行的测试矩阵、维护 owner 和迁移路径。
6. 已审计真实 producer/consumer，证明不是预留空壳。
候选未来边界（如 durable transport/IPC）暂留在 ADR，不预建模块；若最终落地，再判断是否成为独立 library。

### 15.5 全模块实施门禁与状态同步

1. **Core first**：修复并验证 Core 的编译、投递语义、并发、取消、资源清理和精确 CI。
2. **Contracts second**：完成 18 域调用点审计后，按首个真实 producer/consumer 闭环实施，不批量生成空事件类型。
3. **Runtime third**：先做显式 Hub/Domain/Scope ownership，再做订阅 teardown；request-response 仅在真实调用点支持时实现。
4. **Android / Editor**：Android 生命周期适配与 Editor revision/Journal 分别验收，不互相泄漏平台类型。
5. **Testing**：为每个生产模块同步建立 deterministic tests；测试工具不得反向成为生产依赖。
6. **Benchmark / Diagnostics**：功能正确后建立基线；原始结果和脱敏审查齐全才可标记完成。
7. **Business migration**：按 18 域逐个迁移旧 EventBus 调用点；每次迁移需有 producer/consumer 清单、语义映射、线程/优先级/sticky 对照和回滚方案。
8. **Legacy removal**：全仓源码、生成代码、反射/注解处理和运行时注册均为零引用后才删除旧 EventBus。

每个模块维护独立状态：`DESIGN`、`IMPLEMENTING`、`TESTED`、`CI_VERIFIED`、`ACCEPTED`。文档存在、Gradle include 存在或文件数量不能单独提升状态。CI 状态必须写明准确 commit SHA、workflow run 和覆盖任务。


## 16. 八模块计划与 18 业务域逐项对齐修订（2026-12-13）

> 本节是对上一版第 15.2/15.3 简化矩阵的纠偏和细化。若第 15 节的概括性矩阵与本节或八份模块计划存在粒度差异，以第 3 节原始 18 域事件清单、第 4–6 节通用语义、第 7 节既定源码地图及本节的逐域职责说明为准。不得用“主/适/测”标签代替事件子场景设计。

### 16.1 纠偏原则

上一版八份独立计划虽然列出了 18 个域，但没有充分把第 3 节每个域的子场景映射到模块 API、流类型、生命周期、失败恢复、测试和观测。现已重写八份计划，修订原则如下：

1. **18 个业务域仍严格为 18 个**：不把 account、operation、resource、configuration、telemetry、system、messaging 等横切契约族扩张为第 19–25 个业务域。它们按职责并入原 18 域（第 16.3 节）。
2. **原始子场景不得丢失**：01–18 每域的事件类别/示例仍以第 3 节原文为覆盖清单；八模块计划逐项说明各自提供的原语、契约、平台适配、专用协议、生命周期、测试、测量或诊断职责。
3. **四级模型是共同约束**：L1 简单事件、L2 普通业务事件、L3 高频/有序流、L4 可靠事件在每个模块都要有对应边界，不得把所有业务都送入统一复杂 Hub。
4. **Flow operator 与投递策略必须匹配数据语义**：SharedFlow/StateFlow/Channel/callbackFlow/combine/merge/flatMapLatest/conflate/debounce/buffer，以及 SUSPEND/DROP_OLDEST/DROP_LATEST/CONFLATE/REJECT/RESYNC 必须说明使用位置与禁止位置。
5. **可靠性等级必须逐层声明**：Ephemeral、State、Ordered、Durable、Acknowledged、Replayable；Core 的 in-memory admission/receipt 不得写成业务 handler 完成或持久化 ACK。
6. **统一作用域模型**：Application/Workspace/Project/Document/EditorInstance 与 TerminalSession、Build/Task、DebugSession、Plugin/LanguageServer 等必须按实际 owner 隔离；Scope 不是授权机制。
7. **源码地图是候选职责地图，不是空文件生成清单**：以第 7 节已有源码地图为基础，新增候选文件按第 14.3 节 review gate 决定；不为满足文件数量而创建空壳。
8. **验收遵循第 10–12、14.6 节**：producer/consumer、payload、scope、频率、顺序、取消/恢复、隐私、测试和 exact-head CI 必须有证据。

### 16.2 八份模块计划的正确阅读顺序与责任

| 模块 | 对 18 域的实际职责 | 计划文档 |
|---|---|---|
| Core | 18 域共享的事件身份、Topic、Scope、广播/状态/队列、背压、取消、订阅、投递阶段语义；不定义业务事件 | [FLOW_EVENT_CORE_MODULE_PLAN.md](./modules/FLOW_EVENT_CORE_MODULE_PLAN.md) |
| Contracts | 按 18 域定义业务 Fact/State/Command/Progress/Outcome 类型、稳定 ID、revision/correlation、隐私和 schema 规则 | [FLOW_EVENT_CONTRACTS_MODULE_PLAN.md](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md) |
| Android | 只处理 18 域中确实来自 Android 的 Lifecycle、Compose collector、window/IME/permission/network/system callback 注册与释放 | [FLOW_EVENT_ANDROID_MODULE_PLAN.md](./modules/FLOW_EVENT_ANDROID_MODULE_PLAN.md) |
| Editor | 拥有 Editor 内容增量、transaction、revision、Journal、snapshot/resync、EditorInstance 状态；协调 File/LSP/Git/AI/Preview/Collaboration 版本边界 | [FLOW_EVENT_EDITOR_MODULE_PLAN.md](./modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md) |
| Runtime | 拥有 Hub/Domain/Scope、订阅 owner、跨域 operation/request correlation、shutdown、startup rollback、resource lease 和恢复策略组装 | [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./modules/FLOW_EVENT_RUNTIME_MODULE_PLAN.md) |
| Testing | 为 18 域提供 fake/fixture、契约、并发、生命周期、fault injection、property、device 与真实 durable adapter 测试分层 | [FLOW_EVENT_TESTING_MODULE_PLAN.md](./modules/FLOW_EVENT_TESTING_MODULE_PLAN.md) |
| Benchmark | 为 18 域的通用投递、专用流、状态、生命周期、分配、背压和 adapter 成本建立可复现测量；不把 JVM 结果等同 Android 性能 | [FLOW_EVENT_BENCHMARK_MODULE_PLAN.md](./modules/FLOW_EVENT_BENCHMARK_MODULE_PLAN.md) |
| Diagnostics | 对 18 域观测 admission/receipt/processing/ACK、lag、错误、scope、生命周期、泄漏、隐私和 cardinality | [FLOW_EVENT_DIAGNOSTICS_MODULE_PLAN.md](./modules/FLOW_EVENT_DIAGNOSTICS_MODULE_PLAN.md) |

### 16.3 七个横切契约族并入原 18 域的归属

| 横切族 | 主要归属域 | 说明 |
|---|---|---|
| Account/Profile/Session/Tenant | 15 Security/Auth；03 Workspace；04 Project；18 Collaboration | 仅稳定 ID 和状态，不携带 credential；多账号隔离由 Runtime scope + 授权层共同保证 |
| Operation/Workflow | 04 Build、05 Terminal、07 Network、08 Storage、12 Git、14 AI；通用跨域状态归 17/Runtime | 每个业务操作有 operationId、progress、terminal outcome；Runtime 不执行实际业务，也不等同 Saga engine |
| Resource lease/availability | 03 File/Workspace、08 Storage、16 Preview、17 Lifecycle/Resource | 事件通知不能替代 close/dispose/lease owner |
| Configuration/Feature flag/Runtime mode | 09 Settings/Configuration/Theme | immutable snapshot + revision；Repository 为权威来源 |
| Telemetry consent/Audit | 15 Security/Privacy；运行诊断由 Diagnostics | consent 与业务事件投递解耦；audit allowlist/redaction/retention 由安全 owner 定义 |
| System pressure/App mode | 06 Debugger/Profiler/Runtime；17 Application/Lifecycle | memory/CPU/queue/storage pressure、degraded mode、recovery；Android callback 由 Android adapter |
| In-app messaging/notification | 15 Notification/Permission/Auth/Security | 通知持久化仍由通知 Repository 管理，不用全局 EventBus 代替通知系统 |

### 16.4 18 域跨模块端到端映射

下表不是要求八模块都为每个域创建类，而是给出每个域从产生到消费的模块边界。没有真实 producer/consumer 的场景仍保持规划状态。

| # / 业务域 | Contracts 语义 | Core 投递模型 | Android / Editor / Runtime 责任 | Testing / Benchmark / Diagnostics 重点 |
|---|---|---|---|---|
| 01 IDE 基础交互 | Interaction/Navigation/Window/Dialog/Tab/Panel facts 与必要 state | L1 callback/state；跨模块 L2 topic/scope | Android window/back/IME；Runtime window scope；局部交互不入总线 | callback 不误发布、重复订阅、window routing、dispatch latency |
| 02 Editor | Document lifecycle/save/dirty 等粗粒度事实 | L2 facts；L3 document delta 专用流；L4 Journal 需存储实现 | Editor 管 transaction/revision/journal/resync；Android 输入适配；Runtime 管 document/editor scopes | transaction/gap/resync/undo/redo、delta batch、revision lag、正文脱敏 |
| 03 File/Directory/FileTree/Workspace | File/Directory/Watcher/Tree/Workspace/Operation contracts | L2 scoped facts；tree state 用 State；大结果分页 | Android SAF permission；Runtime workspace/project scope；Editor 外部修改协调 | watcher reconnect、external conflict、tree batch、path redaction |
| 04 Project/Module/Gradle/Build | Project/Module/Gradle/Build/Task/Artifact/Environment facts/state/outcome | L2 scope + L3 progress/log；终态可靠性由 owner 定义 | Runtime project/build/task scope 与 operation correlation；Android 前后台只影响 UI collector | task terminal outcome、cancel、progress fan-out、日志批量、stalls |
| 05 Terminal/Shell/ADB/Fastboot | Terminal/Session/Command/Output/Pty/DeviceBridge | L2 lifecycle facts + L3 bounded output stream | Runtime terminal session scope/teardown；Android IME/Insets；PTY owner 执行命令 | slow collector、chunk loss marker、命令终态、disconnect cleanup |
| 06 Debugger/Profiler/Runtime/Inspection | Debugger/Profiler/Process/Crash/Inspection/Performance | L2 facts/state；L3 sampled/batched stream | Runtime DebugSession scope；Android memory pressure adapter | sampling/lag/frame jank、crash terminal fact、allocation |
| 07 Network/HTTP/WebSocket | Connectivity/Request/Transfer/Retry/Auth outcome | L1 connectivity state；L2 operation facts；L3 transfer progress | Android Connectivity callback；Runtime request deadline/correlation；网络 owner 执行请求 | timeout/late response/retry、header redaction、in-flight cost |
| 08 Database/Storage/Cache/Persistence | Database/Storage/Cache/Persistence/Migration/Snapshot outcomes | State + L2 facts；L4 需真实 storage | Runtime persistence operation ownership；Android storage availability；数据库 owner 管事务 | transaction failure、storage full、migration fault、仅真实 adapter 测持久化 |
| 09 Settings/Configuration/Theme | Preference/config/theme/shortcut/feature flag/language state/facts | StateFlow 当前值 + L2 change facts | Android locale/font scale/dynamic color adapter；Runtime config snapshot revision | atomic update、invalid config、state contention、敏感 preference redaction |
| 10 Plugin/Extension/Service/Provider | Plugin/Extension/Service/Capability/Provider lifecycle facts | L2 plugin scope topic | Runtime unload/ownership cleanup；Android service bind/unbind | classloader GC、callback/subscription cleanup、capability revoke |
| 11 LSP/Language Server | Server/request/result/diagnostic/semantic token | L2 lifecycle + L3 request/result stream | Runtime server/document request scope；Editor documentVersion gate；Android UI collector | stale response、cancel/late response、server crash/restart |
| 12 Git/VCS | Repository/Branch/Commit/Remote/Merge/Stash/Status | L2 repository scope + operation progress/outcome | Runtime operation correlation；Editor merge conflict/version apply | repo isolation、conflict IDs、remote credential redaction |
| 13 Search/Index/Symbol/Workspace Scan | Search/Index/Symbol/ReferenceIndex/WorkspaceScan | L2 lifecycle + L3 paged/incremental results | Runtime operation scope；Editor version invalidation | page throughput、cancel、index backlog、query redaction |
| 14 AI/Conversation/Agent/Tool | Conversation/Message/Stream/Tool/Agent/Approval/Model | L2 conversation scope + L3 token chunks；approval fact/result | Runtime correlation/operation; Editor patch expectedRevision; Android UI collector | chunk order/batch、approval timeout/revoke、partial outcome、prompt redaction |
| 15 Notification/Permission/Auth/Security | Notification/Permission/Auth/Security/Account/Session/Audit/Consent | L1 current state + L2 security facts | Android permission/system auth callback；Runtime account/session isolation；安全 owner 再授权 | permission revoke/auth expiry、audit redaction、secret leakage |
| 16 Preview/WebView/Design/Layout | Preview/WebView/Design/Resource facts/state | L2 preview scope；layout state 可 conflate | Android WebView/window adapter；Runtime preview scope；Editor source revision | reload failure、preview teardown、renderer callback cost |
| 17 Application/Lifecycle/Resource | Application/Activity/Service/Resource/Subscription/SystemPressure/Operation | State + L2 lifecycle facts；diagnostics bounded | Android Lifecycle/process callback；Runtime startup/shutdown/lease/degraded mode | recreate/start-stop/partial rollback/leaks/pressure recovery |
| 18 Collaboration/Remote/Sync | RemoteSession/Collaboration/Presence/RemoteDocument/Sync/Conflict | L2 session scope；L3 ordered revision stream；L4 durability requires storage/transport | Runtime session isolation；Editor revision/conflict integration；Android connectivity adapter | disconnect/reconnect/resync/actor revision lag；不虚称 CRDT/OT |

### 16.5 对第 4–6 节的强制落地映射

- L1：模块内部轻量 SharedFlow/StateFlow 或 callback；不强制 Runtime。
- L2：跨模块 Topic + Scope + SubscriptionHandle；必须提供 scope owner 和 teardown。
- L3：Editor delta、Terminal output、Build log、LSP stream、AI token chunk 等专用有界流；明确 sequence/version、batch、buffer、slow consumer 和 resync。
- L4：Journal/持久化队列/ACK/retry/replay/IPC 只能在 storage/transport adapter 与 protocol 真正存在时实现和宣称。

所有模块计划中的 Flow 原语选型必须遵循第 4.3 节：SharedFlow 广播、StateFlow 最新状态、Channel 单消费者队列、callbackFlow 外部 callback、combine/merge 派生组合、flatMapLatest 最新请求、conflate 可合并状态、debounce 可丢弃中间输入、buffer 有界缓冲。DROP_OLDEST/DROP_LATEST 仅用于业务允许损失的数据；RESYNC 是业务恢复策略，不是 Flow overflow 常量。

### 16.6 本轮文档修订范围与实现状态边界

本轮重写了八份独立计划，补齐各模块 18 域责任、L1–L4、Flow 原语/策略、作用域、模块协作、源码候选树、测试/测量/诊断与验收。该提交只更新计划文档；不代表 Contracts/Android/Editor/Runtime/Testing/Diagnostics 已实现，也不改变父计划 P0–P12 的实施门槛。Core 与 Benchmark 的既有实现/验证状态仍以第 13 节 exact SHA 和 workflow evidence 为准。


## 2026-12-14 benchmark source-map delta — Scope release

The Benchmark module now includes:

- `flow-event-benchmark/src/main/java/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseEventBusBenchmark.java`
- `flow-event-benchmark/src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseBenchmarkSupport.kt`
- `flow-event-benchmark/src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseBenchmarkSupportTest.kt` — fixture topology, invocation-state and parameter validation.
- `flow-event-benchmark/src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseBenchmarkSupportStressTest.kt` — maximum 128-owner/16-key topology and repeated invocation reclamation.
- `flow-event-benchmark/src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/BenchmarkFixtureTestSupport.kt` — preserves the primary test/setup failure and attaches teardown failures as suppressed exceptions.


This JMH SampleTime benchmark varies unrelated retained owners (1/8/32/128) and target-scope retained topic keys (1/4/16). It prepares state outside the measured invocation, measures only `releaseScope(targetScope)`, and verifies unrelated owner state remains unchanged. The manual JMH workflow must collect raw JSON and environment metadata before any performance conclusion. The benchmark has not yet been run.


## Editor production implementation track — 2026-12-15

The Editor module is now an explicit production implementation track, separate from the existing Core/Contracts/Runtime work. The canonical plan is [FLOW_EVENT_EDITOR_MODULE_PLAN.md](./modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md); detailed protocol, stream/backpressure, integration, source-map ledger and phase roadmap are maintained under [modules/editor/](./modules/editor/).

Repository audit findings that constrain implementation:

- `:flow-event:flow-event-editor` is registered as a Kotlin/JVM library and currently depends on Core + Contracts.
- Existing editor-api contracts already define UTF-8 byte-offset `Long` coordinates, half-open `TextRange`, immutable snapshots, atomic `EditTransaction`, monotonically increasing `DocumentVersion`, committed `EditResult`, save results and session `StateFlow`. Do not redefine these concepts in Flow Event Editor or introduce UTF-16/Int offsets as canonical.
- Contracts already owns stable `DocumentId` and `ProjectId`. Reuse these IDs in the event module. Existing editor-api value classes are bridged at the editor integration boundary; Flow Event Editor must remain Kotlin/JVM and must not depend on the Android editor-api library solely for shared models.
- `:editor-core:editor-runtime` already contains a coarse editor Flow Event facade (`EditorDomainEvent`, `EditorEventBus`, `EditorEventHub`). It is not the ordered incremental protocol. New work must integrate with this facade and migrate the committed-change producer rather than create another global bus/hub.
- Core EventSequence is partition-local delivery order; EventVersion/schemaVersion/journal cursor/document revision remain distinct concepts.

Current Editor gate: design/source-map expansion complete for this increment; production sources not yet implemented; no Editor test sources are added until all production source-map and plan items are complete. The source map is a target contract, not evidence of file existence. Mark implementation only after the actual production file is committed.


### Editor E1 production increment — 2026-12-15

The Editor production branch `feat/flow-event-editor-production` / draft PR #639 now contains the first 11 Editor protocol production files (typed revision/sequence/generation/transaction identity, Contracts identity bridge, UTF-8 byte ranges, immutable edit descriptors, payload references, commit origin and typed DocumentChange topic). The plan/source-map ledger records these as `IMPLEMENTED_SOURCE_UNVERIFIED`; no Gradle compile or tests are claimed. Editor test-source planning remains blocked until all production source-map entries are implemented and reviewed.


E1 follow-up: the inline text payload ceiling is now 64 KiB; oversized replacements must use immutable payload references. UTF-8 byte length is counted without an intermediate ByteArray, and committed ranges are validated for order/non-overlap. The additional sources are tracked in the Editor source-map ledger. These changes are committed but remain compile-unverified; no tests were added or run.


Editor E1 follow-up: the transaction boundary now has an immutable committed input, mapper, validator, deterministic range-order helper, aggregate payload-budget accounting and a bounded DocumentChangeBatch. Large edit sets can use an EDIT_BATCH resource reference rather than expanding an unbounded inline list. Batches preserve transaction boundaries and require contiguous document sequence/revision chains. These production sources are committed but not compile-verified; Editor tests remain blocked by the source-map gate.


Editor integration boundary clarification: `:flow-event:flow-event-editor` is strictly Kotlin/JVM and does not own Android/Sora/editor-api adapters. The concrete EditorDocument/EditorSession bridge belongs in `:editor-core:editor-runtime`; DocumentProvider/FileWatcher adapters belong to the file/workspace owner; platform callback adapters belong to Android/Sora integration. The source-map ledger separates protocol-module production files from external integration targets.


Editor consumer processor increment: the first revision/sequence continuity gate and serialized projection processor are now committed. A consumer cursor advances only after atomic projection apply; a gap pauses the consumer; cancellation/failure marks it OUT_OF_SYNC; snapshot installation must cover the recorded gap. These sources are not compile-verified and no Editor test sources were added.


Editor snapshot recovery increment: the production source now defines bounded snapshot leases, correlated recovery requests, a legal recovery state machine, generation/revision/sequence validation, timeout handling and guaranteed lease-close ownership. Consumer recovery requirements are exposed by the processor, and only a validated installed snapshot can resume the stream. These sources remain compile-unverified; no Editor tests were added.


Editor interaction/rendering increment: committed per-instance view revisions, cursor/selection/viewport/IME event contracts, typed visual topics, layout/render revision gates, render invalidation coalescing and visible-range Flow projection. Existing EditorSession remains the latest-state owner; ephemeral facts are not persisted. Inline IME and cursor/selection payloads are bounded. No Editor tests or test planning were added; source remains compile-unverified.


Editor language/search/history/save/file increment: committed versioned lexer/parser/highlight/semantic-token/diagnostic contracts and stale-result gate; query-text-free search lifecycle; committed replace/index invalidation; history/undo/redo/checkpoint facts; exact-revision save events and serialized save coordinator; formatting transaction facts; and external file association/change/rename/delete/reconciliation facts. Dirty state is derived from current vs last saved revision. These sources remain unverified and no Editor test planning/source was added.


Editor generic subscription increment: added typed scoped publisher/subscriber adapters and EditorInstance scope mapping; document-specific change APIs now delegate to the generic adapters. This keeps all Editor topic delivery on the existing Core bus and reuses Core-managed SubscriptionHandle ownership. Sources remain unverified; no tests were added.


Editor code-intelligence/structure increment: added versioned completion, hover, definition, references and code-action facts; committed action results are correlated to Document Transaction IDs and before/after revisions. Folding, symbol outline, breadcrumbs and navigation history now have typed event contracts. Request Job lifecycle remains owned by Flow Event Runtime PendingRequestRegistry. No Editor tests were added; sources remain unverified.


Editor L3 stream increment: added bounded per-document SharedFlow delta streams, byte/count configuration, explicit suspend/tryPublish backpressure results, per-consumer registration/cursor acknowledgements, stream lifecycle/registry and snapshot cursor rebasing. New collectors require a snapshot at the exact stream head; a lagging consumer resumes only after a validated snapshot matches that head. No unbounded per-subscriber queues are used. Sources remain unverified; no Editor tests were added.


Editor Journal increment: committed bounded cursor-addressable journal, SHA-256 event integrity, retention, replay pages, checkpoint contract, in-memory volatile implementation and durable storage SPI. Dispatcher writes the journal before live delivery; append failure fails closed and forces snapshot recovery. The in-memory implementation is not durable and no durable backend is complete. No Editor tests were added; sources remain unverified.

## Editor 分支与源码状态复核（2026-12-15）

本节更正历史 Editor 状态描述。main 当前已注册 :flow-event:flow-event-editor Gradle project，但模块目录只有 build.gradle.kts，尚无 Editor src/main 源码。独立分支 feat/editor-renderer-flow-event-expansion 的 flow-event/ 树仅含总体计划、README、audit、Core 和 Android，未发现 Editor 模块或 Editor 生产源码。

专用分支 feat/flow-event-editor-production 的 PR #639 目前未合并，文件清单包含 128 个 Kotlin 生产源码文件。源码已覆盖 typed publisher/subscriber、DocumentChange stream、identity/revision/transaction、payload limits、consumer continuity、snapshot resync、in-memory Journal、interaction、render/layout、language/search/history/save/formatting/file/code intelligence/structure。逐文件清单与状态见 modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md，跨分支证据见 modules/editor/BRANCH_AUDIT_2026-12-15.md。

准确状态：源码存在于 PR 分支，但未合并、未完成精确 head 编译验收。PR #639 对应的 Flow Event Modules Verification run 结果为 cancelled，不是通过。真实 editor-api/Sora/DocumentProvider/FileWatcher producer 接线、Runtime scope owner 生命周期、durable Journal Storage adapter、真实 renderer visible-range 消费及 parser/LSP 请求取消接线仍未完成。测试源码规划与开发继续延后，直到完整生产源码地图和专项计划实现完毕。
Editor journal replay increment: added bounded replay requests, explicit replay outcomes and an integrity-checked coordinator. Replay applies entries through the same processor continuity gate, is permitted only for recoverable gaps, and completes only at the exact live stream head. Otherwise it requires snapshot recovery or further paging. The live collector must be paused during replay. No Editor tests were added; sources remain unverified.

Editor adapter/lifecycle increment: added protocol capability declarations, contiguous transaction batching, editor-api committed-transaction adapter, lifecycle-owned stream collector, external-file reconciliation orchestration, undo/redo bridge, save lifecycle bridge and independent metadata revision. These adapters do not become authoritative document storage; editor-api remains the transaction owner. No Editor tests were added; sources remain unverified.


Editor stream gap-monitor increment: EditorStreamHandle merges the ordered delta Flow with DocumentStreamState so backpressure, journal failure and cancelled publication cannot leave a consumer silently waiting for a later event. Recovery is serialized with projection application and validates the rebased cursor before continuing; buffered events covered by a snapshot are skipped. Sources remain unverified; no test source was added.


Editor stream-generation replacement increment: DocumentStreamRegistry can replace a logical document stream only with a strictly newer StreamGeneration after the runtime owner retires old collectors and subscription jobs. Producer-lifetime changes are handled by replacing the stream/registration, not by reopening an old generation.


Editor journal cursor mapping increment: replay can now resolve a consumer's last applied DocumentRevision/DocumentSequence to a retained JournalCursor. This removes the need for a separately persisted consumer journal cursor; positions outside retention fall back to snapshot recovery.

Editor external payload increment: payload references now carry a mandatory SHA-256 digest and use a bounded ChangePayloadStore lease/read contract. Journal integrity binds the digest reference; projection appliers verify actual external bytes before applying. External payload retention/quota remains owned by the payload store and durable journal adapter.


Editor stream memory-budget increment: stream buffers now separately bound inline payload bytes and edit/range structural-item counts. TransactionBatcher flushes on both thresholds; protocol capability declarations validate aggregate buffer products. External referenced payloads remain outside the shared Flow buffer and are governed by bounded leases.


Editor Android integration increment: added bounded callback-to-Flow source for authoritative post-commit transaction records, lifecycle-owned transaction stream adapter with fresh adapter/batcher per active interval and lifecycle-gated read-only EditorSession state projection. The Android module exposes the Editor protocol dependency. Sora ContentListener callbacks are explicitly not treated as authoritative commit records; transaction identity/revision/sequence must come from editor-api commit owner. Android integration source map is `modules/editor/EDITOR_ANDROID_INTEGRATION_SOURCE_MAP.md`. Compile verification remains pending; no Editor tests or test planning were added.
