> **Runtime Startup Rollback composition-root integration（2026-12-15，PR #644）**：将既有 RuntimeStartupTransaction 接入 IDEApplication 的真实启动序列。Application Domain、Settings bridge、Connectivity bridge 按依赖顺序启动；Settings 在订阅建立且 preference sink attach 后报告 ready，Connectivity 在平台 monitor 首个快照进入 collector 后报告 ready。每个 bridge 启动步骤在补偿句柄返回前失败或被取消时自行 cancel/join；后续步骤失败时事务按逆序 cancel/join 已启动 bridge，最后关闭 Application Runtime。Runtime JVM module 不引入 Android/Hilt 依赖。当前未新增测试源码；exact-head compile/CI 尚未验证，不宣称构建通过。

> **Gradle plugin repository rate-limit fallback（2026-12-15，PR #644）**：根据 PR #644 的 Flow Event/Core 验证日志，Gradle 在 root project classpath configuration 阶段访问 Maven Central 时收到 HTTP 429，尚未进入 Kotlin compile。为避免单一 Central hostname 的限流中断插件解析，在 root `pluginManagement`、root `buildscript` / dependency repositories，以及 included `composite-builds/build-logic` 的 plugin/dependency repositories 中，将 `https://repo1.maven.org/maven2/` 作为独立备用 endpoint 放在 `mavenCentral()` 之前；保留 Google Storage Central mirror、Gradle Plugin Portal 与原仓库。该改动不绕过依赖解析、不跳过任务、不降级插件；等待 exact-head Actions Core、Flow Event 和 Editor Core workflows 验证，不宣称修复已通过。

> **Runtime Startup Rollback 首批生产实现（2026-12-15，PR #644）**：在 `flow-event-runtime` 新增 5 个生产 Kotlin 文件：`RuntimeStartupState`、`RuntimeStartupCompensation`、`RuntimeStartupStep`、`RuntimeStartupException`、`RuntimeStartupTransaction`。事务在执行任何步骤前验证 step ID 唯一；成功步骤返回补偿句柄；失败时按逆序在 `NonCancellable` context 执行全部补偿并聚合失败；保留原始 startup cause；调用方取消时完成 rollback 后原样传播 `CancellationException`，并附加 rollback failures。事务是 one-shot，不覆盖失败步骤未返回补偿前的部分资源，失败步骤必须自行清理。当前未接入 ApplicationEventRuntime/Hilt/IDEApplication，未添加测试源码，未宣称 exact-head 编译通过。Runtime branch 生产文件数由 38 增至 43；Runtime plan/source map 已同步。

> **Runtime Health Snapshot 首批生产实现（2026-12-15，PR #644）**：在既有 Runtime owner/counter 基础上，新增 `DomainHealthSnapshot`、`HubHealthSnapshot`、`EventHubRegistryHealthSnapshot`，并在 `EventDomain`、`FlowEventHub`、`EventHubRegistry`、`ApplicationEventRuntime` 暴露按需读取 API。快照只包含 scope identity/type、生命周期状态和 publish/subscription/operation/request/resource 数量，不包含事件 payload、异常正文或敏感业务数据；Hub/Registry 列表采用防御性复制。计数是独立采样的 best-effort 诊断信息，不可用于 admission control、同步或正确性判断。本批只完成 R9 的只读快照基础，不代表 metrics、observer、trace、周期采样或 Diagnostics 集成完成。新增 3 个生产 Kotlin 文件，修改 4 个既有生产文件；不新增测试源码，遵守生产源码/地图先行门槛。PR #644 exact-head compile 尚未验证，不宣称构建通过。

> **AGP plugin marker resolution repair（2026-12-15，PR #640）**：Flow Event workflow 在 Gradle project configuration 阶段、任何模块源码编译前，无法解析 `com.android.application:9.5.0`。AGP 9.5.0 的官方发布说明要求 Gradle 9.6.0，当前 wrapper 已是 9.6.0，因此不降级 AGP；将权威 `google()` plugin repository 前置，避免先经过 Central/Plugin Portal 镜像造成 Android plugin marker 解析失败。需以 exact-head 重跑确认。

> **Android Lifecycle adapter compile repair（2026-12-15，PR #640）**：`LifecycleEventCollector` 曾把未公开、未使用的 AtomicBoolean 状态额外传入只接受 Job 的 `LifecycleSubscription`，现移除无效状态并保留 repeatOnLifecycle collection/cancellation 语义。`:flow-event:flow-event-android` 的 `LifecycleEventDomainExtensions` 使用 Runtime 的 `EventDomain`，但 Android 模块未声明 Runtime 依赖；现添加 `api(project(":flow-event:flow-event-runtime"))`，使公开扩展 API 的类型依赖正确传递。等待 exact-head CI 验证。

> **Flow Event / Sora build blocker repair（2026-12-15，PR #640）**：从 main exact-head 的 CI 日志定位到 `InMemoryEventBus.kt` 中两套 scope/sequence reclamation 实现被重复合并，造成重复属性、重复 `releaseScope` 和重复 `TopicStream.initialSequence` 构造参数；已保留按 scope 反向索引回收的实现并移除旧重复实现。Sora module 缺少公开 API 所需的 `androidx.collection` 依赖，且 11 个源码文件仍引用旧 namespace 的 `io.github.rosemoe.sora.R`；已将 collection 作为 API 依赖并统一到 module namespace `com.zerostudio.idea.editorcore.sora.R`。以上为源码修复，不代表构建已通过，必须等待 PR exact-head CI。

> **Editor 生产源码首批落地（2026-12-15）**：以 main HEAD `2bcecc0bca818846692dd226b0e533bb47b2791e` 为基线，新建 `feat/flow-event-editor-foundation` 开发分支。审计确认 `:flow-event:flow-event-editor` 原先只有 Gradle 配置，没有 `src/main` 生产源码；旧 `:editor-core:editor-runtime` 中已有的 EditorEventHub/DocumentEventBinding 是 Core adapter，不等于 Editor 专项协议实现。本批新增 15 个生产 Kotlin 文件，覆盖 DocumentRevision/Sequence、UTF-16 TextRange/TextEdit、原坐标 Transaction、DocumentChange、Snapshot descriptor、version validator、sequencer、batch、atomic processor、in-memory journal、Core publisher/subscriber adapter、EditorInstance-local StateFlow。不新增测试源码。Journal 明确为进程内非持久化实现；Processor 原子性依赖 DocumentChangeApplier 契约；尚未宣称接入真实 Document engine。下一阶段继续完成 snapshot/resync、持久化 Journal SPI、外部文件变更协调、Sora/DocumentProvider adapter、save/history/language/search/format/diagnostics 协议和真实生产者接线。当前 main exact-head 的 Flow Event/Core、Editor Core、Renderer 三条验证均失败，尚未把任何失败标记为通过。

> **本轮组合 Flow 托管订阅（2026-12-14）**：Core 新增 `Flow<EventEnvelope<T>>.subscribeIn`，将组合后的 cold event Flow 交给一个 owner child Job/SubscriptionHandle 管理；原 `EventSubscriber` 与 `ScopedEventBus` 托管入口复用同一过滤、失败、Lazy start 和取消实现。源码地图与 Core 模块计划已同步；新增测试覆盖 Lazy start、单次上游收集、过滤顺序和 owner cancellation。按模块顺序，本轮不扩展独立 Benchmark Gradle 模块；该 API 的生命周期性能比较留待 Core 验收通过后在 Benchmark 模块实现。当前验证受构建环境阻塞：Nyx 无法识别 linked worktree；使用仓库提供的 `ZEROSTUDIO_SKIP_NYX=true` 后，Gradle 又无法解析 Kotlin JVM 插件 `2.4.21`。因此本地 test/check 尚未通过或执行，不宣称本轮验证通过，也不宣称性能提升。

> **Core 批量订阅注册扩展（2026-12-13）**：在现有单条 SubscriptionRegistry.register API 之外，新增 SubscriptionSpec、SubscriptionRegistrationGroup 和 registerAll/removeAll。整批 topic/scope topology 在写入前完成预检；注册只发布一次 immutable routing snapshot；组句柄关闭时批量移除并只发布一次新快照。新增 1,024 条批量注册、批次内/对现有拓扑冲突全量回滚、exact/descendant 顺序和幂等 teardown 测试；Registry JMH 增加 registerBatchAndUnregister，与逐条注册对照。该扩展优化生命周期写路径，不改变 lock-free snapshot dispatch、SharedFlow partition 或事件顺序语义。新源码尚待 exact-head CI；JMH 原始结果未采集，不宣称性能提升。

> **本轮订阅生命周期基准扩展（2026-12-13）**：继续沿用 `feat/flow-event-production` 与 PR #631。新增 `ManagedSubscriptionLifecycleBenchmark`，在 1/8/32/128 个稳定 collector 的同一广播分区中反复创建、注册、取消并 join 临时托管订阅；每轮通过 subscriber/upstream 计数屏障确认回到基线，不使用固定 sleep。新增 JUnit 生命周期 churn 与幂等 teardown 测试。JMH 任务现在输出 GC profiler + JSON 原始报告；Flow Event 验证工作流增加仅在手动 dispatch 时运行的 1/4/8 worker JMH matrix，并上传结果和环境元数据。当前新提交尚未获得 CI/JMH 结果，不宣称编译通过或性能提升。

> **本轮开发同步（2026-12-13）**：沿用 `feat/flow-event-production` 与现有 PR #631，不创建新分支或 PR。head `54d7a0ea738199b52352c256cf24c13cc33db1d5` 的 Workflow Run #49052901052（run #499）已通过，覆盖当前工作流中的 Core/Contracts/Editor/Runtime/Android/Benchmark 测试与编译检查。本轮继续补齐 Benchmark 分区规模生命周期基准：1/8/32/128 个稳定分区下创建临时分区、接收事件、取消订阅并释放 sequence 状态；新增确定性 1/32/128 分区清理测试。源码与地图已同步提交。长时 heap-retention/JMH 原始测量尚未执行，不宣称内存稳定或性能提升。

> **分支开发同步（2026-12-13）**：继续沿用 `feat/flow-event-production` 与 PR #631（Open/Draft），最近一次已通过 CI 的基线 `e1d6744e89be78edf13d12af6d5ffe6175690e66`，不创建新分支或 PR。Run #49012382176 在 head `5469a456a5333e38bb96d9e2d89c6accb7a343ff` 上通过 Core 验证，覆盖 6-worker Registry 并发压力测试（6,000 次 dispatch、4,000 次注册/注销）。多 publisher / 多 matching partition 完整性测试、Registry JMH 微基准及 EventScope Java 互操作工厂已加入。Run #49023094437 曾因 Java 无法直接访问 Kotlin value-class 构造器失败；已用 `EventScope.of` 修复。端到端 EventBus JMH 基准现已加入：覆盖 1/8/32 collectors 的批量 publish admission 和每个 collector 收齐批次的 fan-out receipt。Run #49026362874 在 head `e1d6744e89be78edf13d12af6d5ffe6175690e66` 上完成并通过 Flow Event JVM/Android module verification。已补共享状态多 publisher 单分区 contention 与多层祖先分区 fan-out 基准源码；这些基准尚未运行采集结果。P50/P95/P99、取消延迟、慢消费者、长时资源压力和 P0 旧 EventBus 调用点审计仍未验收。

> **主线审计同步（2026-12-12）**：当前 Editor Core 与仓库源码基线统一以 [MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md](../docs/Development-Plan/editor/MAIN_BRANCH_SOURCE_AUDIT_2026-12-12.md) 为准。该审计所记录的源代码基准为 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`；本次后续文档提交没有改动 Flow Event 生产源码。当前 `:flow-event:flow-event-core` 在 Git Tree 中有 43 个生产 Kotlin 文件、20 个测试 Kotlin 文件；旧 EventBus 三模块仍存在，旧事件迁移未完成。当前 `settings.gradle.kts` 仍有重复 `:flow-event:flow-event-core` include。Actions Core/Editor Core 验证 #844 仍在较早 SHA `45553273682ff50803efd12446d24bc37d466adf` 上运行，不能作为当前 main HEAD 的通过证据。下方旧 HEAD 与 run 编号保留为历史审计记录，不再代表最新主线。

# ZeroStudio Flow Event — 全场景开发计划与源码地图

> 当前状态（2026-12-18，PR #644 branch `docs/flow-event-editor-mainline-audit`）：PR #644 仍 open/unmerged。Runtime 当前 63 个生产 Kotlin 文件（35 base + 28 branch-only，其中 Monitoring 20 个）；Contracts 当前 20 个生产 Kotlin 文件（18 域 + Identifiers + ContractSchemaVersions）。R8 startup transaction 与 bridge supervision 已接入，但 fault-injection/teardown acceptance 未关闭。R9 sampler、Core aggregate diagnostics、consent-gated exporter、default-off consent、bounded in-memory retention 与 Hilt/IDEApplication composition source 已接线；Settings UI consent consumer、device callback-cost evidence、exact-head Gradle/API verification 未完成。Editor 主线已有 transaction callback、document stream/journal 等生产增量，但真实消费者迁移与 acceptance 仍按 editor 专项地图推进。未新增测试源码或测试计划；前一源码 head `f5d0942e21bc335b4f87850411a4bbe498a484ae` 的 Flow Event Modules Verification run `50106730766` 正在执行；本次计划文档更新形成新的 PR head，仍须以新 head 的 Actions 结果验收，不宣称构建或测试通过。Contracts C1 仍 partial：per-domain state invariants、producer/consumer call-site evidence、Scope mapping、rate/burst/payload bounds、privacy/redaction 和 compatibility verification 仍待完成。
> 核对基线：PR #644 base/main `d40762ae98356eecf7f81cf79d2f54a6780157fb`；Editor main baseline subtree `051479ed5a98e23a811332370ab1d11595ed7c70`（140 blobs）；PR branch 当前 Editor subtree `bbac90587e458ec63083d8be8715e3eae9c7f306`（129 blobs）。
> 验证状态：main exact HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb` 的 Flow Event Modules Verification、Editor Core/Flow Event Validation、Build Android APK 均曾失败。PR #644 先前 Core job 在 root project classpath dependency resolution 阶段遇到 Maven Central HTTP 429（Protobuf / Gradle Plugin Publish marker），未进入 Core Kotlin 编译；当前分支已增加 repo1.maven.org 备用仓库顺序，等待新一轮 exact-head Flow Event、Editor Core、Renderer、APK 与 Actions Core workflows。不得把外部仓库限流写成源码编译错误，也不得宣称当前分支通过。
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

Gradle project：:flow-event:flow-event-contracts；package：com.zerostudio.idea.flow.event.contracts。

当前 PR #644 Contracts 树有 20 个生产 Kotlin 文件（18 个业务域聚合文件 + common/Identifiers.kt + common/ContractSchemaVersions.kt）和 1 个既有 Contracts 测试文件。18 个 Topic root 已存在，但不等于 18 个领域均已接入业务 Producer/Consumer。

- [Contracts 生产级开发计划](./modules/FLOW_EVENT_CONTRACTS_MODULE_PLAN.md)
- [Contracts 独立源码文件地图](./modules/FLOW_EVENT_CONTRACTS_SOURCE_MAP.md)

开发计划定义 Fact / State / Progress / Request / Terminal Outcome、Topic/schema、ID/revision、payload/privacy、producer/consumer 准入、API 兼容、测试和实施门禁。源码地图逐项记录当前 PR 分支 20 个生产文件、1 个既有测试文件、契约族和条件性拆分候选。

当前已确认的业务接线主要是 Settings 与 Network connectivity 的 app bridges；其余领域仍需真实调用点审计。Contracts 依赖 Core；Runtime 依赖 Core + Contracts，依赖方向不得反转。文件存在、业务接入、测试通过和模块 Accepted 必须分开标记。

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

Gradle project：:flow-event:flow-event-runtime；package：com.zerostudio.idea.flow.event.runtime。

当前 main 已有 35 个 Runtime 生产 Kotlin 文件和 8 个 Runtime 测试文件。基础 Hub / Domain / Scope / Subscription / Resource Lease / Operation / Pending Request 实现已存在；Settings 与 Network connectivity 已有首批 app-level producer/consumer bridges。Health/Monitoring 已有按需快照及 bounded observer/metrics/trace/latency/drop 源码；Startup Rollback 已有 one-shot transaction 并接入 IDEApplication，但 R8/R9 均未 Accepted。Recovery 与领域专用 Facade 仍未实现或未接入。

- [Runtime 生产级开发计划](./modules/FLOW_EVENT_RUNTIME_MODULE_PLAN.md)
- [Runtime 独立源码文件地图](./modules/FLOW_EVENT_RUNTIME_SOURCE_MAP.md)

Runtime 的 Gradle API 依赖为 Core + Contracts；Runtime 不依赖 Android/Compose/业务执行实现。App Hilt composition root 和 Settings/Network bridges 位于 core/app、core/common，不属于 Runtime JVM module，但纳入独立源码地图追踪。

当前源码存在不代表 exact-head Gradle/JUnit 通过，也不代表 18 个业务域全部接入。最近可核对的 Flow Event Modules Verification run #49383409420 运行在旧 head 2bcecc0bca818846692dd226b0e533bb47b2791e，失败于 Core compile 的 activeUpstreamCount 重复声明；当前 main HEAD f29baf6b745d816a4e55c054bead59c2a4348a9c 没有对应 Flow Event 专项 workflow run。必须对当前 exact head 重新执行 Core、Contracts、Runtime 和 app integration 验证。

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

核对基线：main HEAD f29baf6b745d816a4e55c054bead59c2a4348a9c（2026-12-14）；模块源码树、Gradle 文件、Runtime/Contracts plans、P0 audit 与可查询 Actions runs 于 2026-12-15 复核。此表区分源码存在、业务接入和正式验收。

| 阶段 | 当前状态 | 证据与边界 |
|---|---|---|
| P0 — 旧事件系统审计 | **进行中，未关闭** | 旧 EventBus 三模块仍 include；app/common/projects/preferences 及 annotation processor 仍有依赖或索引配置；P0 文档明确本地 exhaustive scan、generated source、构建和逐调用点生命周期核验未完成。 |
| P1 — Core | **生产源码存在；当前 main exact-head Flow Event 验证待补** | Core 已有完整生产/测试源码。最近可定位的 Flow Event Modules Verification #49383409420 在旧 head 2bcecc0b 失败于 Core compile（重复声明 activeUpstreamCount）；当前 main SHA f29baf6b745d816a4e55c054bead59c2a4348a9c 未找到 Flow Event 专项 run，不能将旧 run 当作当前 head 结果。 |
| P2 — Contracts | **首批源码已在 main；真实业务闭环和验收未完成** | PR #644 当前 20 个生产 Kotlin 文件、1 个既有测试文件；18 个 typed Topic roots。已确认 Settings / Network app bridge 使用，其他域不能仅凭 Topic 声明标记已集成。 |
| P3 — Android | **模块源码已存在；exact-head 验收待补** | flow-event-android 已存在 Lifecycle、Compose、dispatcher、callback/listener adapters 和测试；不代表 app bridge 或 Android module 当前 exact-head CI 已通过。 |
| P4 — Editor | **部分实现** | editor-core/editor-runtime 有 Editor-specific typed events/adapters；文档与实际 editor source map 描述的 document/session producer 接线仍需逐项核对，不能当作通用 Runtime。 |
| P5 — Runtime | **基础实现已存在；模块验收未完成** | 35 个生产 Kotlin 文件、8 个模块测试文件；Hub/Domain/Scope managers、SubscriptionGroup、Resource Lease、Operation lifecycle、Pending Request 已实现。Settings / Network 两条 app bridge 已接入。Recovery、Health/Monitoring、Startup Rollback、domain facade 和其他业务域接入仍待开发。 |
| Testing / Benchmark / Diagnostics | **部分基础设施存在** | flow-event-benchmark 目录存在；独立 flow-event-testing 与 flow-event-diagnostics 模块目录当前未见。Core/Runtime 内已有测试源码，不等于测试模块或 exact-head CI 已验收。 |
| Legacy retirement | **未开始** | 旧三模块仍 include；旧发布/订阅和注解索引仍在。P0 关闭及全量迁移前不得删除。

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

1. **Exact-head 基线验证**：以 main HEAD f29baf6b745d816a4e55c054bead59c2a4348a9c 重新运行 Flow Event 专项工作流；分别确认 Core、Contracts、Runtime 和 Android/app integration 的 compile/test/check 任务。旧 head 的失败不能直接归因当前 main，离线编译也不能替代 pinned Gradle。
2. **Core gate**：若 exact-head CI 复现编译/测试失败，先修复 Core；通过后再把结果记录到 Core plan 和父计划。
3. **Contracts gate**：核对 18 个 Topic、Identifiers、schema/revision 和 payload/privacy 规则；运行 Contracts test/check；编译 Runtime consumer。
4. **Runtime module gate**：按 Runtime source map 核对 35 个生产文件和 8 个测试文件；优先验证 Hub/Registry close、Domain/Scope cascade、subscription ownership、Operation、Request、Resource Lease 并发与取消语义。
5. **App integration gate**：正式执行 SettingsEventRevisionClockTest、SettingsEventBridgeTest、ConnectivityEventBridgeTest，并编译 core:app；验证 sink/listener teardown、overflow snapshot、subscriber-before-publish 和 application lifecycle。
6. **P0 旧 EventBus audit**：在完整本地 checkout 执行全仓扫描、generated source / annotation processor 核验、逐 producer/consumer 注册注销审查和构建基线。P0 未关闭前不做批量删除或宣称迁移完成。
7. **按真实业务逐域接入**：优先 Workspace/File、Project/Build、Settings 余项，再按 Terminal、Git、Search、LSP、Debugger 等实际 owner 逐批接入。每个域必须有真实 producer、consumer、scope、取消/终态和测试证据。
8. **Runtime 后续能力**：在真实需求驱动下再实现 Domain Facade、Startup Rollback、Health/Monitoring、Recovery/Resynchronization。没有 authoritative storage/transport adapter 时不实现 Durable/ACK/Replay 承诺。
9. **Legacy retirement**：所有旧生产者/订阅者迁移、生成索引移除、全仓零引用、构建与测试通过后才移除旧 EventBus 模块。

P0 是生产迁移和旧模块退役的硬门禁；它不妨碍继续完善 Core / Contracts / Runtime 自身的测试、文档和基础实现。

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

This JMH SampleTime benchmark varies unrelated retained owners (1/8/32/128) and target-scope retained topic keys (1/4/16). It prepares state outside the measured invocation, measures only `releaseScope(targetScope)`, and verifies unrelated owner state remains unchanged. The manual JMH workflow must collect raw JSON and environment metadata before any performance conclusion. The benchmark has not yet been run.


## Editor production implementation track — 2026-12-15

The Editor module is now an explicit production implementation track, separate from the existing Core/Contracts/Runtime work. The canonical plan is [FLOW_EVENT_EDITOR_MODULE_PLAN.md](./modules/FLOW_EVENT_EDITOR_MODULE_PLAN.md); detailed protocol, stream/backpressure, integration, source-map ledger and phase roadmap are maintained under [modules/editor/](./modules/editor/).

Repository audit findings that constrain implementation:

- `:flow-event:flow-event-editor` is registered as a Kotlin/JVM library and currently depends on Core + Contracts.
- Existing editor-api contracts already define UTF-8 byte-offset `Long` coordinates, half-open `TextRange`, immutable snapshots, atomic `EditTransaction`, monotonically increasing `DocumentVersion`, committed `EditResult`, save results and session `StateFlow`. Do not redefine these concepts in Flow Event Editor or introduce UTF-16/Int offsets as canonical.
- Contracts already owns stable `DocumentId` and `ProjectId`. Reuse these IDs in the event module. Existing editor-api value classes are bridged at the editor integration boundary; Flow Event Editor must remain Kotlin/JVM and must not depend on the Android editor-api library solely for shared models.
- `:editor-core:editor-runtime` already contains a coarse editor Flow Event facade (`EditorDomainEvent`, `EditorEventBus`, `EditorEventHub`). It is not the ordered incremental protocol. New work must integrate with this facade and migrate the committed-change producer rather than create another global bus/hub.
- Core EventSequence is partition-local delivery order; EventVersion/schemaVersion/journal cursor/document revision remain distinct concepts.

Current Editor gate (2026-12-15, PR #644): the mainline production source map has been reconciled against the exact Git Tree; PR #644 removes 12 superseded files and now retains 129 mapped production files, including the Editor-owned DocumentConsumerId identity. The producer callback and runtime bridge are implemented but compile-unverified; stream registry, durable Journal, snapshot recovery and real consumers remain open. No Editor test-source planning or implementation is authorized until every production responsibility is implemented and the plan/source map are reviewed against the exact tree.


### Editor E1 production increment — historical milestone, merged

The original Editor production branch `feat/flow-event-editor-production` and PR #639 were merged (merge commit `799cee7a22ed31ada5e25d461fdad52b77ea63e5`); PR #640 subsequently merged the production document-change foundation into main (merge commit `b167544a4b1ad455c397de64dcc17a0f67358f3f`). The first 11 protocol files and follow-up implementation slices below are historical development records, not open PR state. Current mainline and PR #644 source counts/status are defined by the 2026-12-15 audit checkpoint above and `modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md`.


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

## Editor 分支与源码状态复核（2026-12-15，已由 PR #644 校正）

此前“main 只有 build.gradle.kts / Editor src/main 为空 / PR #639 尚未合并”的记录已过期。PR #639 已合并，PR #640 将生产基础合入 main。当前 main 审计基线的 Editor Git Tree 为 140 个 Kotlin 文件；PR #644 在指定分支移除了 12 个无生产调用点的过期/重复源码，当前 PR head 保留 128 个与实现台账一一对应的生产文件。完整 main baseline 路径/blob 清单见 `modules/editor/EDITOR_PRODUCTION_GIT_TREE_INVENTORY_2026-12-15.md`，当前状态见 `modules/editor/EDITOR_EVENT_SOURCE_MAP_STATUS.md`。

PR #644 已新增 editor-api 的 immutable committed transaction callback、PieceTree 的有序 post-commit publisher、editor-runtime 的 bounded Flow source/binding，以及 StreamGeneration allocator。当前仍未完成 Runtime stream registry 创建/替换编排、durable Journal/payload retention、snapshot/resync、Sora/DocumentProvider/FileWatcher adapters、renderer visible-range consumer、parser/LSP cancellation 与旧 EventBus 调用点迁移。PR #644 exact-head compile 尚未运行；不能把源码存在或 PR mergeable 当作构建通过。Editor 测试源码规划/开发继续关闭，直到全部生产源码职责实现并复核。
Editor journal replay increment: added bounded replay requests, explicit replay outcomes and an integrity-checked coordinator. Replay applies entries through the same processor continuity gate, is permitted only for recoverable gaps, and completes only at the exact live stream head. Otherwise it requires snapshot recovery or further paging. The live collector must be paused during replay. No Editor tests were added; sources remain unverified.

Editor adapter/lifecycle increment: added protocol capability declarations, contiguous transaction batching, editor-api committed-transaction adapter, lifecycle-owned stream collector, external-file reconciliation orchestration, undo/redo bridge, save lifecycle bridge and independent metadata revision. These adapters do not become authoritative document storage; editor-api remains the transaction owner. No Editor tests were added; sources remain unverified.


Editor stream gap-monitor increment: EditorStreamHandle merges the ordered delta Flow with DocumentStreamState so backpressure, journal failure and cancelled publication cannot leave a consumer silently waiting for a later event. Recovery is serialized with projection application and validates the rebased cursor before continuing; buffered events covered by a snapshot are skipped. Sources remain unverified; no test source was added.


Editor stream-generation replacement increment: DocumentStreamRegistry can replace a logical document stream only with a strictly newer StreamGeneration after the runtime owner retires old collectors and subscription jobs. Producer-lifetime changes are handled by replacing the stream/registration, not by reopening an old generation.


Editor journal cursor mapping increment: replay can now resolve a consumer's last applied DocumentRevision/DocumentSequence to a retained JournalCursor. This removes the need for a separately persisted consumer journal cursor; positions outside retention fall back to snapshot recovery.

Editor external payload increment: payload references now carry a mandatory SHA-256 digest and use a bounded ChangePayloadStore lease/read contract. Journal integrity binds the digest reference; projection appliers verify actual external bytes before applying. External payload retention/quota remains owned by the payload store and durable journal adapter.


Editor stream memory-budget increment: stream buffers now separately bound inline payload bytes and edit/range structural-item counts. TransactionBatcher flushes on both thresholds; protocol capability declarations validate aggregate buffer products. External referenced payloads remain outside the shared Flow buffer and are governed by bounded leases.


Editor Android integration increment: added bounded callback-to-Flow source for authoritative post-commit transaction records, lifecycle-owned transaction stream adapter with fresh adapter/batcher per active interval and lifecycle-gated read-only EditorSession state projection. The Android module exposes the Editor protocol dependency. Sora ContentListener callbacks are explicitly not treated as authoritative commit records; transaction identity/revision/sequence must come from editor-api commit owner. Android integration source map is `modules/editor/EDITOR_ANDROID_INTEGRATION_SOURCE_MAP.md`. Compile verification remains pending; no Editor tests or test planning were added.


## Mainline audit checkpoint — 2026-12-15 (PR #640 merged)

- Confirmed PR #640 is merged into `main` at merge commit `b167544a4b1ad455c397de64dcc17a0f67358f3f`; the Editor foundation and associated Core/Android build repairs are no longer pending branch work.
- Audited current `main` HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`. The Editor module now contains a `src/main/kotlin` source tree; the earlier “module has only build.gradle.kts / no production source” statement is historical and must not be used as current status.
- The production source map and module plan contain stale or conflicting status snapshots. This checkpoint records the merge fact and mandates a per-file tree reconciliation before any source is declared missing or duplicated.
- No Editor test-source planning or implementation is authorized by this checkpoint. Production-source completeness, ownership boundaries, and live integration gaps remain the gate.
- Validation is not inferred from PR merge: exact-head workflow outcomes must be read separately; no passing build/test claim is made here.


> **Editor authoritative commit producer boundary（2026-12-15，PR #644）**：editor-api 新增 `CommittedDocumentTransaction` 与 `EditorDocument.addCommittedTransactionListener`；PieceTreeEditorDocument 在成功 apply 与 undo/redo 后发布不可变提交记录。普通 edits 同时携带 base-revision UTF-8 byte ranges 与 post-commit UTF-8 byte ranges；undo/redo 明确标记 full replacement，要求通过版本化 snapshot 恢复。EditTransaction 支持 transactionId/operationId/sourceEditorInstanceId 元数据。该提交建立了权威 Document producer callback contract，但尚未接入 Flow Event EditorEventAdapter、StreamGeneration owner、bounded callback overflow recovery 或 SnapshotProvider。未新增 Editor 测试源码，尚未进行 exact-head compile 验证。


> **Editor Runtime producer bridge（2026-12-15，PR #644）**：新增 `EditorDocumentCommittedTransactionSource` 与 `EditorDocumentFlowEventBinding`，并让 editor-runtime 依赖 flow-event-editor。桥接器在采样 initialRevision 前先注册文档提交监听，使用有界 Channel，溢出时显式失败；按 UTF-8 byte offset 映射 transaction edit 与 post-commit ranges。超限 edits 和 undo/redo 转为 full-replacement，必须由 snapshot/resync 恢复。当前仍缺 Runtime StreamGeneration registry、DocumentStreamRegistry 初始化/替换、Journal/payload retention、snapshot recovery 和真实消费者接线；不宣称端到端集成完成。


> **Editor StreamGeneration owner primitive（2026-12-15，PR #644）**：editor-runtime 新增 `DocumentStreamGenerationAllocator`，使用全局单调 AtomicLong 分配器避免为每个历史打开文档永久保留计数器；替换时必须传入当前 stream generation，保证新值严格递增。默认仅保证进程内单调；durable Journal 落地后，启动时必须从持久化元数据恢复 high-water mark。该类不代替 stream registry，也不宣称已完成创建/替换编排。


> **Full-replacement consumer safety（2026-12-15，PR #644）**：`DocumentChangeProcessor` 现在在连续 revision/sequence 路径中也强制识别 `isFullReplacement`，记录最小恢复游标并进入 GAP_DETECTED，返回 `PROJECTION_REQUIRES_SNAPSHOT`；不会把空 edits 当作成功 no-op，也不会提前推进 consumer cursor。snapshot provider/install/cursor rebase 仍由 runtime/consumer owner 接线。



## Runtime producer lifecycle orchestration — 2026-12-15 (PR #644)

Added the concrete Editor Runtime owner in `:editor-core:editor-runtime`:

`EditorDocument → EditorDocumentCommittedTransactionSource → DocumentChangeStream → DocumentChangeDispatcher → EditorEventAdapter → DocumentStreamRegistry`.

Production files:
- `EditorDocumentJournalFactory.kt`: dependency-injection boundary for a per-generation Journal; null explicitly means no Journal.
- `EditorDocumentStreamRuntimeConfig.kt`: bounded callback admission and per-stream resource limits.
- `EditorDocumentStreamSession.kt`: session-level producer and Journal teardown.
- `EditorDocumentStreamRuntime.kt`: serialized open/replace/close/closeAll, monotonic generation allocation, initial cursor seeding, stream registry ownership and adapter lifecycle.

The Runtime does not fabricate durable storage. `InMemoryDocumentChangeJournal` remains VOLATILE; crash-consistent Journal storage and external payload retention remain open. Snapshot provider/installer wiring and real renderer/parser/LSP/search/save/file-provider consumers remain open. No Editor test sources or test plans were added. The new files are committed but not compile-verified.



## Editor stream compile-blocker repair — 2026-12-15

The CI-discovered Editor production compile blockers were corrected on PR #644:
- Added the Editor-owned `DocumentConsumerId` identity rather than importing a non-existent Contracts `SubscriptionId`.
- Updated `DocumentChangeStream` and `DocumentConsumerRegistration` to use the canonical Editor consumer identity.
- Reworked `DocumentResyncCoordinator.resynchronize` to materialize the timeout/recovery result before returning it, making the function's return path explicit.

This is a source correction only. Exact-head CI must confirm compilation. Existing Flow Event Core test failures and Editor Renderer compile failures are separate work items; they are not claimed fixed here.



## Runtime teardown hardening — 2026-12-15

Hardened `EditorDocumentStreamRuntime.closeAll`: teardown now proceeds in stable DocumentId order under a non-cancellable cleanup boundary. A failure for one document is reported through the configured failure callback and represented as a false result without preventing cleanup of subsequent documents. Individual close always attempts IMMEDIATE stream closure after a DRAIN failure and removes the session from the runtime registry even if Journal close fails. This is production lifecycle code; no tests were added.


## Exact-head compile compatibility correction — 2026-12-15

The exact PR #644 workflow run **49445241008** (head `97792ceb9fc6e23f63b9d249075704e2a2e77479`) reached Kotlin compilation and failed because an existing `DefaultEditorFacadeTest.FakeDocument` implementation does not implement the newly added `EditorDocument.addCommittedTransactionListener` member. No test source was modified. The Editor API now supplies an explicit default implementation that throws `UnsupportedOperationException` for document owners that have not implemented committed-transaction notifications; production owners that support the Flow Event bridge must override it. This preserves source compatibility without silently returning a no-op subscription or claiming notification support. Re-run exact-head production verification before marking this correction complete. This is a compile-compatibility repair only; it does not open the Editor test-source gate.


## Editor snapshot provider integration — 2026-12-15 (PR #644)

The Android-independent `editor-runtime` now exposes a concrete `DocumentSnapshotProvider` on each `EditorDocumentStreamSession`. It acquires the authoritative `EditorDocument.snapshot()` lease, maps the snapshot version to both `DocumentRevision` and `DocumentSequence` using the same V→(revision V, sequence V) invariant as `EditorDocumentCommittedTransactionSource`, and rejects requests for another document, another stream generation, or a snapshot older than the requested recovery floor. The lease adapts bounded UTF-8 byte-range reads without joining the document into a String; it owns and closes only the immutable snapshot. The provider is retired when its producer session stops, preventing later acquisitions against a replaced generation. Projection-specific atomic installation and cursor rebase remain consumer-owned and are not fabricated here. Durable Journal storage remains deferred pending a real shared Storage transaction owner; PieceTree snapshots are immutable in-memory document roots, not a crash-consistent journal.


## Editor consumer runtime integration — 2026-12-15 (PR #644)

The editor-runtime consumer lifecycle now has a production orchestration layer outside the 129-file Kotlin/JVM Editor protocol inventory:

- `EditorDocumentConsumerRuntime` owns consumer registration, lookup, deterministic close/closeAll and collector teardown.
- `EditorDocumentConsumerSession` exposes the per-consumer processor, stream registration, job state and Journal durability classification without taking ownership of the producer.
- `EditorDocumentConsumerRecovery` attempts bounded Journal replay first, then falls back to a bounded snapshot/resync path. Snapshot installation is gated until the authoritative snapshot cursor equals the committed stream head; a snapshot that has already become stale is rejected and reacquired.
- `EditorDocumentConsumerRuntimeConfig` bounds page size, replay rounds, snapshot retries and recovery timeout.
- The producer session exposes its Journal internally to the same Runtime module; Journal ownership and close remain with `EditorDocumentStreamRuntime`.

The caller must supply a real atomic `DocumentChangeApplier` and projection-specific `DocumentSnapshotInstaller`. This tranche closes the generic runtime orchestration gap but does not fabricate renderer/parser/search projection implementations. Durable Journal storage and payload retention, concrete renderer/LSP/search/save/file-provider consumers, and legacy EventBus call-site migration remain open. The Editor protocol tree count remains 129 because these five integration sources are owned by `:editor-core:editor-runtime`, not `:flow-event:flow-event-editor`.

No Editor test source or test plan was added. Exact-head compile and integration are unverified; no build or recovery-success claim is made.


## Editor consumer registration race closure — 2026-12-15 (PR #644)

The consumer runtime tranche was followed by a stream-level handoff correction. A consumer is now reserved under the document stream lock before the collector's Flow subscription begins. Pending registrations are counted separately from attached collectors. If a document commit arrives before attachment, the stream advances its committed head, marks snapshot recovery as required and refuses to claim the delta was delivered. Attachment may proceed with the reserved stale cursor only under that explicit gap state; the consumer recovery owner must replay or install a current snapshot and rebase before resuming. Pending registrations are released when a collector is cancelled before start, and DRAIN waits for pending plus attached consumers.

This closes a producer/collector startup race in the no-replay SharedFlow design. It updates existing production files and does not add Editor test sources. Exact-head compile and runtime verification remain pending.


> **Exact-head validation status update (2026-12-15):** commit `cbf83e323b9c844d3ba149bbf830490773d317b0` 的关联 workflow runs（49450414441、49450414466、49450414429、49450414558、49450414543）均以 `cancelled` 结束。Cancelled 不等于通过，也不代表源码失败；本分支尚无该 commit 的有效 CI 通过证据。Startup transaction 已接入 IDEApplication composition root，后续需审查 readiness/failure/cancellation/rollback edges。生产源码/地图/计划门槛未关闭前，不新增测试源码或测试规划。

> **Editor production audit follow-up (2026-12-15, PR #644)**: Reviewed the active Editor plan and the current Journal/payload contracts. `JournalStorageAdapter` remains an SPI only; `InMemoryDocumentChangeJournal` is VOLATILE and does not pin external payload resources. `ChangePayloadStore` specifies bounded reads and SHA-256 integrity verification, but concrete retention/pinning is not closed. Concrete projection adapters (Renderer, LSP, Search, Save) and actual Sora/DocumentProvider/FileWatcher producers remain outstanding. This audit does not mark those items complete and does not open the Editor test-source gate. Next production increment must implement real owner-backed persistence/payload retention and consumer adapters, not placeholder implementations. Exact-head build status remains unverified.


> **Editor D-Journal production-source map expansion (2026-12-15)**: The existing Journal SPI and in-memory implementation are explicitly classified as VOLATILE. A dedicated source-first tranche is now tracked for bounded versioned record codec, crash-consistent segment/manifest storage, recovery scanner, durable SPI implementation, payload-retention leases and runtime factory/generation metadata. The durable implementation remains NOT IMPLEMENTED; no durability claim is made. Concrete projection installers and renderer/parser/search/save/file-provider consumers plus legacy EventBus migration also remain open. The Editor E9 production-source closure and E10 test-source gate remain closed.


> **Runtime status correction (2026-12-15, PR #644 head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** The older summary above stating that R8 was not wired into the application composition root is superseded. `IDEApplication.startFlowEventRuntime` now starts Application Domain, Settings bridge and Connectivity bridge in order and registers reverse-order cancellation/close compensations. This is implementation evidence, not acceptance. R9 has since added a bounded per-Hub observer, fixed-cardinality metrics, bounded trace, fixed-bucket latency and drop/failure counters; periodic sampling, Core queue/backpressure observation and Diagnostics export remain open. The latest exact-head Actions set was cancelled/pending; no successful build or test is claimed. Test-source work remains gated until production source maps/plans and consumer responsibilities are complete.


## Editor Journal payload-retention production increment — 2026-12-15

PR #644 current Editor protocol tree is now 130 Kotlin production files (subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`, Git Trees API `truncated=false`). Added `journal/ChangePayloadRetention.kt`, integrated optional immutable payload pins into the bounded in-memory Journal, and added the explicit `PAYLOAD_UNAVAILABLE` append rejection. Pins are acquired before batch admission, rolled back on rejection/cancellation, and released when entries leave retention or the Journal closes. This does not make the journal durable: durable record codec, atomic segment/manifest publication, recovery scanner, concrete storage-owned payload retention and runtime durable factory remain incomplete. Renderer/parser/search/save consumers, projection installers and legacy EventBus call-site migration remain open. Editor test-source planning/implementation remains blocked until E9 production-source closure and review.


### Editor E5 journal dispatch consistency — 2026-12-15

When payload retention rejects a committed transaction, `DocumentChangeDispatcher` now marks the journal out of sync and does not advance the live stream. This closes the dispatch-side half of the new payload-retention rejection path; it does not provide a durable payload backend. Editor source inventory remains 130 Kotlin production files; subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`.


### Editor E5 closed-journal semantics — 2026-12-15

The in-memory Journal's close operation releases payload pins; its replay API now explicitly returns `JournalClosed` after closure, cursor/checkpoint lookup no longer succeeds, and the replay coordinator requests snapshot recovery with `JOURNAL_CLOSED`. This avoids replaying external references after releasing their retention leases. Editor source inventory remains 130 Kotlin production files; subtree SHA `f4726150247afd7b59526a6ca55813ae0924c369`.


> **Contracts production-source tranche (2026-12-15, PR #644):** Event-level KDoc was added to five existing Contracts aggregate files (Terminal, AI Assistant, Network, Editor and Workspace), documenting domain ownership, Runtime scope mapping and content/privacy boundaries. This does not mark those domains Integrated or Accepted; the remaining 13 domain files and all real producer/consumer call sites remain subject to source-level review. No test source or test plan was added.


### Cursor metadata after close — clarification

The journal may still resolve a cursor from its retained in-memory metadata after close; this does not authorize replay. `replayAfter` is the authoritative closed-state gate and returns `JournalReplayResult.JournalClosed`, while checkpoint lookup returns null. This lets the replay coordinator distinguish a closed journal from an expired cursor and fall back to snapshot recovery without exposing unpinned payload entries. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).


## PR #644 — production source increment checkpoint (2026-12-16)

Contracts KDoc review was expanded to the remaining 13 aggregate domain files (Collaboration, Debugger, Git, Interaction, Lifecycle, LSP, Plugin, Preview, Project/Build, Search, Security, Settings and Storage). Together with the previously handled Terminal, AI Assistant, Network, Editor and Workspace files, public payload data-class declarations now have domain-owner and boundary descriptions across the 18 aggregates. This is not a declaration-level semantic/compatibility acceptance: per-field invariants, real producer/consumer call-sites, Scope mapping, cadence/payload limits and schema evolution remain to be audited.

Latest checked PR head before this tranche was `f85f41fabe05611b5442582b4f33ec0a088a6755`; Actions at that head were not green. Flow Event Core reported 3 existing test failures; Android adapter compilation failed due to unresolved `CallbackFlowAdapter` and a missing `documentId` argument; Editor renderer compilation reported multiple API mismatches; Editor Core reported the same 3 test failures; APK validation reported an Actions test failure plus Android adapter compile failure. These are exact logged findings from that head and must be rechecked at the new head. This tranche adds no test sources and does not authorize test planning.


## Android Editor adapter compile remediation — 2026-12-16

The production sources `CommittedTransactionCallbackSource.kt` and `LifecycleCommittedTransactionAdapter.kt` were corrected based on exact workflow diagnostics from head `f85f41f...`: the callback source now uses the real bounded `callbackFlowFromListener` function and Core's capacity default; the lifecycle adapter binds `EditorEventAdapter.documentId` from the dispatcher. These are targeted compile-error fixes, not a claim that the Android module now compiles. Exact-head Actions must be checked after the commit. No test source was modified or planned.


> **Runtime bounded monitoring production increment（2026-12-17，PR #644）**：Runtime 新增 9 个生产 Kotlin 文件，落地可选、per-Hub owned/closeable 的 `RuntimeEventObserver` SPI 与内置 `EventMonitor`。监控只保存操作类型、耗时、成功/失败类别、Topic ID 和 Scope type；不保存事件 payload、Scope instance ID、correlation ID、异常对象或异常正文。Metrics 使用固定 enum cardinality，latency 使用固定桶，有界 trace 使用固定容量，drop counter 饱和递增。已接入 Domain create/close、publish/tryPublish、subscribe、resource lease/operation/request registration 和 Hub close；observer callback exception 不影响业务投递并进入 health snapshot。Hub 完成资源和 bus shutdown 后关闭 observer。该批修改 Runtime 生产源码与计划/地图/README 共 20 个文件；没有新增测试源码或测试计划。R9 仍未 Accepted：周期采样、Core queue/backpressure observer、Diagnostics exporter、采样策略审查和 exact-head compile 仍待完成；不宣称构建或测试通过。

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.


> **Contracts field-boundary production increment（2026-12-17，PR #644）**：完成 18 个领域聚合源码的第一轮字段边界审查。自由字符串标识符复用 Contracts common 的统一校验，强制非空且最大 256 字符；补充可选 networkType 与 previousBranchId 边界、BuildState progress 状态一致性和 SearchResultPageAvailable offset/count 溢出保护；并为 revision/path/output/storage/transport/diagnostics/pressure/progress 字段补充语义 KDoc。此批涉及 18 个领域生产源码文件、common 标识符实现和 3 个计划/源码地图文档，共 22 个文件。C1 仍为 partial：逐字段状态机、真实 producer/consumer、Scope 映射、频率/负载预算、隐私与 schema evolution 未全部关闭。未新增测试源码或测试计划。


> **Runtime inventory and validation reconciliation (2026-12-17, PR #644; audit head `a6b41be89ffbecea30c14e193cbd0db7a8c0acae`):** Runtime production inventory is 53 Kotlin files: 35 base + 18 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). The last complete Actions set is on older head `62fa6e1c5e06bab180f5076087c282ec242cfcd5`: Actions Core passed; Flow Event Core had 3 test failures; Editor Core dependency resolution failed on Maven HTTP 429; Editor Renderer production compilation failed; APK compile and Actions unit tests failed. The Actions unit-test assertion was corrected on this branch, but no workflow runs are associated with the current audit head, so no current-head BUILD/TEST pass is claimed. R8 remains SOURCE / INTEGRATION, not Accepted; R9 is source-implemented but not Accepted. Flow Event test sources remain unchanged.


> **Contracts field-boundary hardening (2026-12-17, PR #644):** Added field-level KDoc across all 18 domain aggregates for stable identifiers, revisions, counts, progress and opaque resource handles. The shared stable-ID validator now rejects blank values, values over 256 characters and ISO control characters; optional notification action IDs use the same validator. Network connectivity snapshots reject disconnected states that advertise Internet capability or validation, and platform network labels are bounded/control-character checked. This remains a partial C1 source audit: defensive collection immutability, full state invariants, Scope mapping, rate/burst budgets, privacy and schema evolution remain open. No test source or test plan was added.

> **R8 startup readiness verification (2026-12-17):** `RuntimeStartupCompensation` now has a default no-op `verify()` hook. `RuntimeStartupTransaction` invokes every completed step's verification after the ordered start sequence and before marking STARTED, then checks caller cancellation. The Application Settings/Connectivity bridge compensation verifies that its long-lived Job is still active and surfaces normal or exceptional termination before startup commit, allowing the existing transaction to roll back in reverse order. Fatal JVM `Error` is rethrown unchanged after rollback rather than wrapped in `RuntimeStartupException`. This closes only the pre-commit early-termination window; post-commit bridge supervision, full fault-injection evidence and exact-head verification remain open. No test source or test plan was added.

> **R9 bounded-memory follow-up (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `RuntimeEventObservation.topicId` is limited to 256 characters and rejects ISO control characters. `FlowEventHub.observe` now isolates both observation construction and observer callback Exceptions, preventing invalid optional metadata from masking a business operation. Trace capacity is hard-bounded to 1..4096 entries (default 256). `RuntimeEventObserver.NONE` is explicitly documented as the stateless shared no-op exception; stateful observers remain per-Hub owned. Periodic sampling, Core queue/backpressure observation, Diagnostics export, post-commit bridge supervision and exact-head validation remain open. No test source or test plan was added.

> **R9 delivery-admission metrics (2026-12-17):** Publish/tryPublish observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. This prevents `NoSubscribers` and `Rejected` return values from being misreported as ordinary accepted deliveries. No tests were added; exact-head validation remains open.

> **R9 delivery-admission metrics (2026-12-17):** `PUBLISH` and `TRY_PUBLISH` observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. `successCount` is explicitly operation completion without an exception, not proof that delivery was accepted. This prevents `NoSubscribers` and `Rejected` return values from being misreported as accepted deliveries.


> **R9 delivery outcome source-map reconciliation (2026-12-17):** Runtime inventory is 53 production Kotlin files: 35 base + 18 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). The monitoring tree/table now includes `RuntimeEventDeliveryOutcome.kt`; publish admission counters are separate from thrown-operation success/failure counts. The current audit reference head before this documentation commit is `a6b41be89ffbecea30c14e193cbd0db7a8c0acae`. No test source was added.

> **R9 delivery-admission telemetry checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** Publish and tryPublish results are now recorded as four fixed-cardinality admission outcomes, independently from thrown-operation failures. Runtime inventory remains 53 production Kotlin files (35 base + 18 branch-only, including 10 Monitoring files). No exact-head Actions run exists; no build/test pass is claimed. No Flow Event test source was added.


> **Current branch checkpoint (2026-12-17, PR #644 audit head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** Runtime source inventory is 53 production Kotlin files (35 base + 18 branch-only). R8 pre-commit verification and R9 bounded-memory/admission telemetry sources are present; neither is Accepted. No workflow run is associated with this exact head, so compile/test status remains unverified. Flow Event test-source work remains gated by production map/plan closure.

> **R8 post-commit bridge supervision (2026-12-17):** The application now retains the Settings and Connectivity bridge Jobs after the startup transaction commits. A supervisor waits for the first unexpected normal/exceptional bridge completion, cancels sibling bridge Jobs, and closes `ApplicationEventRuntime` in a NonCancellable cleanup block. The pre-commit `verify()` barrier still routes early termination through reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete; no test source or test plan was added.

> **R8 post-commit bridge lifetime checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `IDEApplication` now retains the Settings and Connectivity bridge Jobs after startup commit. A supervisor waits for the first unexpected normal/exceptional completion, cancels sibling bridges, and closes `ApplicationEventRuntime` under `NonCancellable`. Pre-commit early termination remains covered by `RuntimeStartupCompensation.verify()` and reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete. No Flow Event test source or test plan was added.

> **PR #644 current audit checkpoint (2026-12-17, branch `docs/flow-event-editor-mainline-audit`, HEAD `abad0fe094e0d17a83449858473f7a6447a538d7`):** Runtime inventory is 53 production Kotlin files (35 base + 18 branch-only); Contracts inventory is 19 production Kotlin files (18 domain aggregates + common identifiers). R8 now has pre-commit verification and post-commit fail-closed bridge supervision. R9 has bounded observer/metrics/trace/latency/drop counters and fixed-cardinality publish admission outcomes; periodic sampling, Core queue/backpressure integration and Diagnostics export remain open. C1 field-level KDoc and stable-ID validation are partial; collection immutability, full state invariants, Scope mapping, rate/burst budgets, privacy and schema evolution remain open. No current-HEAD Actions run exists; no BUILD/TEST pass is claimed. The latest complete workflow set is on old SHA `62fa6e1c5e06bab180f5076087c282ec242cfcd5`. Flow Event Core's three failing test cases were identified as test assumptions/logic defects and remain unmodified under the source-first gate. The unrelated `core/actions` revision assertion was corrected; Editor Core HTTP 429 and Editor Renderer compilation failures remain unresolved. PR is open and unmerged.

> **Runtime monitor and Contracts immutability tranche (2026-12-18, PR #644):** The built-in Runtime EventMonitor now serializes observation admission, coherent snapshot collection and close; metric, trace and latency collection views returned by snapshots are defensive unmodifiable copies. Contracts `ConnectivityChanged.transports` now snapshots its input into an unmodifiable EnumSet, preserving the public source-level value surface (constructor names/defaults, destructuring, copy and structural equality). Runtime R9 and Contracts C1 remain partial: periodic sampling, Core queue/backpressure, Diagnostics export, remaining state invariants, Scope mapping, cadence/burst budgets, privacy/schema evolution and compatibility evidence remain open. No test source or test plan was added; exact-head compile is not yet verified.


> **Runtime immutable snapshot value models (2026-12-18, PR #644):** Added a shared immutable collection snapshot helper and hardened EventMonitorSnapshot, EventTraceSnapshot and EventLatencySnapshot so their constructors and copy methods cannot expose mutable collection aliases. Snapshot models validate histogram shape/counts, trace capacity, metric non-negativity and unique metric dimensions while retaining destructuring/copy/value semantics. Runtime inventory is now 54 production Kotlin files (35 base + 19 PR-only). This is source-level implementation only; exact-head compile, binary API verification, periodic sampling, Core queue/backpressure and Diagnostics export remain open. No test source or test plan was added.

> **Runtime health snapshot lock-scope audit (2026-12-18, PR #644):** `FlowEventHub.healthSnapshot()` now captures the Domain reference list under the Hub mutex and samples Domain counters after releasing it, avoiding child sampling inside the Hub registry critical section. Hub/Registry snapshot collections now use Java-enforced unmodifiable defensive copies. These snapshots remain best-effort diagnostics, not transactional or synchronization primitives. Exact-head compile remains unverified; no test source or test plan was added.

## PR #644 — Runtime identity / observability and Contracts invariant increment (2026-12-17)

- Runtime adds one production source file, `internal/RuntimeIdentifierValidation.kt`; current PR Runtime production inventory is 55 Kotlin files.
- Runtime Hub, resource lease and startup identities share bounded control-character validation without silent normalization. Startup rollback collections are Java-level unmodifiable snapshots.
- Runtime monitoring DTOs enforce saturating counter consistency, publish-only delivery outcome counts, latency histogram totals, aggregate metric/latency agreement and trace/sample bounds.
- Contracts now enforces the documented `ConnectivityChanged.networkType` single-transport rule; the existing Android bridge uses `singleOrNull()`.
- Flow Event and Actions Core validation workflows include the dedicated PR branch in push filters.
- No tests or test plans were added. R8/R9 and Contracts C1 remain partially open; no exact-head build/test success is claimed.

> **Runtime R9 periodic/Core queue/Diagnostics production tranche and Contracts schema baseline — 2026-12-18 (PR #644):** Added PeriodicEventSampler as a caller-scope-owned, sequential, non-overlapping sampler; FlowEventHub.startPeriodicSampling owns one sampler per Hub and cancels/joins it before Domain teardown. Added CoreQueueObserverAdapter over the existing InMemoryEventBus lifecycle/backpressure counters; it exports only bounded aggregate counts and never retains scope labels or event payloads. Added DiagnosticsEventExporter with an allow-listed projection of fixed-cardinality metrics and latency buckets; trace entries/topic IDs and payload-bearing fields are excluded. All 18 Contracts topic roots now declare an explicit schema version (17 at version 1; Network remains at its existing version 2). Runtime production inventory is 57 Kotlin files (35 base + 22 PR-only). These are SOURCE changes; no tests/test plans were added, and exact-head compilation, API compatibility and runtime acceptance remain unverified. Core queue counts are best-effort diagnostics, not admission control or delivery acknowledgements.

 
> **Core diagnostics capability boundary — 2026-12-18 (PR #644):** Added the optional public Core API CoreEventBusDiagnostics/CoreEventBusSnapshot and implemented it in InMemoryEventBus. Runtime CoreQueueObserverAdapter now depends on this capability interface rather than the Core internal implementation package. Scope IDs are input-only, unique and capped by the Core API; the returned snapshot contains aggregate counts only. This avoids coupling Runtime to InMemoryEventBus internals. The counters remain independent best-effort lifecycle diagnostics, not SharedFlow buffer occupancy, exact queue depth or admission control. No tests/test plans were added; exact-head compilation remains pending.


## Contracts schema-version registry — 2026-12-18

The 18 aggregate domain Topic declarations now reference the canonical compile-time constants in `contracts/common/ContractSchemaVersions.kt`. The registry pins Interaction, Editor, Workspace, Project/Build, Terminal, Debugger, Storage, Settings, Plugin, Language Server, Git, Search, Assistant, Security, Preview, Lifecycle and Collaboration at schema version 1; Network remains at version 2. The registry is the single source for the declared current versions, not a serializer, migration engine, wire-compatibility guarantee or proof of producer/consumer integration. Incompatible payload changes require an explicit version increment and a producer/consumer migration review. No test source or test plan was added; the production-first gate remains closed.


## Runtime R9 application diagnostics composition — 2026-12-18

**SOURCE implemented; ACCEPTANCE open; PR #644 branch `docs/flow-event-editor-mainline-audit`.**

The Runtime diagnostics path is now connected to the real application composition root. Hilt wires a consent-aware RuntimeEventObserver into ApplicationEventRuntime, a Diagnostics exporter and bounded in-memory sink, a 60-second default sampling policy, and an ApplicationDiagnosticsController. IDEApplication starts sampling only after Application Domain, Settings bridge and Connectivity bridge have passed the startup transaction readiness/commit barrier.

Operational limits are explicit: consent defaults off; monitor creation is lazy and consent-gated; sampling has a 30-second hard minimum, 60-second default and one-interval initial delay; scope aggregation defaults to 64 and is hard-capped at 256; local retention is limited to 12 snapshots/one hour; no disk/database/log/network export exists. Revocation serializes against an in-flight sink write, then cancels/joins the sampler and clears monitor/sink memory. Exported snapshots omit trace, Topic/Scope IDs, payloads, Throwable data, paths and account identities.

Open work: connect a user-facing Settings control to `setExportConsent`; measure Core projection and sink callback cost on target devices; verify application startup/revocation/close paths; obtain exact-head Gradle/API CI. Core counters remain best-effort lifecycle diagnostics, not queue depth or admission guarantees. R8 and R9 remain not Accepted. No test source or test plan was added. Contracts C1 remains partial: full per-domain invariants, producer/consumer call-site evidence, Scope mapping, rate/burst/payload bounds, privacy and schema evolution are still open.

---

## Flow Event Core implementation checkpoint — 2026-12-19 (PR #658)

**状态：SOURCE 已补齐一轮；C1/C2 exact-head 验收进行中，未标记 Accepted。**

- `InMemoryEventBusScopeIndexStressTest` 已修正为按 Scope 分组取消两个 Topic 的收集器，避免展平后的 `(scope, topic)` 索引与 Scope 奇偶断言不一致。仍验证一半 Scope 完全回收、另一半 Scope 在中途保持两个活跃分区。
- `SubscriptionRegistry` 增加内部 topology-free exact 注册与遍历能力；legacy `ScopeId` API 不再伪造 `EventScopeType.CUSTOM`。typed exact 注册独立持有真实拓扑租约，legacy exact 桶可与同一 ScopeId 的 typed exact 订阅共享；拓扑引用仍按租约释放。
- `InMemoryEventBus` 的 legacy `publish/tryPublish` 走 exact bucket 直达路径；legacy `events` 不再创建伪造 `CUSTOM EventScope`。新增 legacy 与 typed exact 双向互操作回归测试。
- 新增 `CoreEventBusDiagnosticsTest`，覆盖聚合快照计数、Scope ID 重复输入拒绝、超过 `MAX_SCOPE_IDS` 上限拒绝，以及订阅退出后的计数归零。
- 当前源码地图计数：生产源码仍为 47 个 Kotlin 文件；测试源码增加至 38 个 Kotlin 文件（本轮新增 diagnostics 测试文件 1 个，其他为既有测试内扩展）。
- 这批修改尚需 exact-head `:flow-event:flow-event-core:test :flow-event:flow-event-core:check` 结果确认；JMH 原始 JSON/GC 数据尚未采集。CI 结果未完成前，不宣称 C1/C2 Accepted。


---

## Flow Event Core v2 implementation checkpoint — 2026-12-19

按 2026-12-19 新版 Core 完整开发计划开始重构。新版计划取代旧版 Core 源码地图中的 `EventIdentity.kt` 合并身份模型，并新增 `guard/`、`LossySampledEventStream`、`FlowStreamOperators`、`MonotonicClock`、`EventDeduplicator`、`EventTraceContext`、`EventPublisherCapabilities` 等原语。

本轮已落盘：拆分 CorrelationId/CausationId/ScopeId；强化 ScopeId/EventOrigin/Topic/Envelope 标识校验；EventMetadata 增加独立 EventVersion 元数据；EventSubscription 公共句柄加入 invokeOnCompletion；EventDispatcher 支持显式 CoroutineContext 且禁止替换 caller Job；EventTopic 增加 Java class-token 工厂；StateEventStream 增加只读 asFlow；InMemoryEventBus 接入 coroutine-context reentrancy guard、per-partition ORDERED capability 与 aggregate backpressure rejection 计数。

流扩展新增：LossySampledEventStream（DROP_OLDEST/DROP_LATEST + droppedCount/onDropped + close/cancel）、EventStreamFactory lossy 策略校验、MonotonicClock 可注入 deadline 等待、chunkedBySizeOrTime、throttleFirst、throttleLatest、sampleWithClock/sampleLatest、debounceWithClock、EventDeduplicator 和 distinctByEventId。冷流算子不使用 withContext 切换上游上下文；所有缓冲/去重容量均有界。

新增/重整测试：EventTraceContextTest、EventPublisherCapabilitiesTest、ReentrantPublishGuardTest、LossySampledEventStreamTest、FlowStreamOperatorsTest、EventDeduplicatorTest、EventIdAndSequenceTest、EventMetadataAndOriginTest；并扩展 EventSubscription、EventStreamFactory、EventDispatchers、InMemoryEventBus diagnostics 测试。旧 EventIdentity.kt 与旧的 EventIdentityTest/EventMetadataTest 已删除并按新文件地图拆分。

**状态：源码重构进行中；C1 exact-head test/check 尚未通过验收。** 预计当前 Core 生产源码 57 个 Kotlin 文件、测试源码 44 个 Kotlin 文件，需在最终 Git Tree 清点后锁定。后续必须继续逐文件审查剩余既有源码、同步完整地图、静态检查依赖/取消/GlobalScope 边界，并完成 exact-head CI、并发/租约/序列回收和 JMH 原始数据归档。未取得证据前不标记 Accepted。


补充：`StreamEmissionResult.kt` 已移动至 `delivery/`；LossySampledEventStream 的 `onDropped` 回调现在为必填，并覆盖 overflow 与 cancel 的 undelivered accounting；SharedFlow/StateFlow 托管订阅新增 `onSubscriptionReady` 注册屏障；时间窗口 Flow 算子显式使用 rendezvous 输出缓冲。

## Core v2 audit follow-up — 2026-12-19

本轮基于新版 57 生产文件 / 44 测试文件地图继续做了实现审查与修正：

- `SharedEventStream.asFlow()` / `StateEventStream.asFlow()` 改用 kotlinx.coroutines 1.11.0 的 `SharedFlow.asFlow()` 适配器，并通过测试确认返回的 Flow 不能再强转回 SharedFlow/StateFlow。KDoc 明确：隐藏热流运行时类型不改变底层 hot/shared 语义，不将其误称为 cold flow。
- `EventStreamFactory.lossySampled(options, onDropped)` 将丢弃回调改为必填，避免调用方漏接 LossAccounting；`DROP_OLDEST` / `DROP_LATEST` 的丢弃必须通过 `droppedCount` 与回调观察。
- `EventPublisherCapabilities` 的内存后端容量声明与实际接受的非负 Int buffer 范围对齐，并增加边界测试。
- `SubscriptionRegistry.validateScopeTopology()` 增加对已存在 exact 分区的后续 typed scope 视图的拓扑校验；避免同一 topic/scopeId 的第二个 typed collector 使用不同 parent 链时绕过校验。
- `InMemoryEventBus` 为每个 TopicStream 增加分区级 publisher lease 计数；最后一个 collector 退出时，如仍有 publisher 在途，则延迟回收分区注册和 topic schema。最后一个 publisher lease 释放后再统一 eviction，避免旧路由快照仍在执行时提前释放 schema 绑定。
- 新增回归测试：现存 exact 分区的冲突 ancestry 拒绝；Flow 视图隐藏 SharedFlow / StateFlow 运行时类型；能力描述符最大容量边界。

**当前验收状态：** 最新代码已推送至 PR #658；exact-head Flow Event Modules Verification 正在执行。JMH 仅在 workflow_dispatch 运行，本轮尚未采集 1/4/8 线程原始数据。CI 完成前不标记 C1 Accepted。
