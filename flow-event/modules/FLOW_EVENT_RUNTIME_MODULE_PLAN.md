# Flow Event Runtime — Hub / Domain / Scope / Subscription 生命周期开发计划与源码地图

> 规范来源：父计划第 1–7、10–14 节，特别是 18 业务域、作用域树、L1–L4、shutdown/recovery 横切场景。
> 状态：P3 Runtime 基础实现进行中；Gradle module 注册或源码存在不代表模块验收完成。当前已有 Hub/Domain/订阅所有权、Hub registry 与常用子 scope managers；Gradle 验证仍被根构建的 Google Maven/AGP 解析阻塞。
> Gradle project：`:flow-event:flow-event-runtime`；Package：`com.zerostudio.idea.flow.event.runtime`。
> 依赖：Core + Contracts；Android Lifecycle 通过 Android module 的可选边界接入；不依赖具体业务 feature。

## 1. 模块职责

Runtime 负责显式组装 EventHub、EventDomain、Scope tree、订阅 owner、request-response（仅在真实场景需要时）、operation lifecycle、资源租约、health/recovery policy、partial startup rollback 和有序 shutdown。它不是第二套 EventBus，不是 Service Locator，不执行 Build/Git/AI/Terminal 操作，不代替数据库或 Saga engine。

Hub 必须由依赖注入显式创建；按 Application/Workspace/Project/Document/EditorInstance/TerminalSession/BuildTask/DebugSession/Plugin/LanguageServer 等身份隔离。Scope 是路由过滤，不是 ACL。切换账号/项目/窗口时不能跨域串流。

## 2. L1–L4 Runtime 装配策略

- L1：模块内部直接用 SharedFlow/StateFlow，无需创建全局 Hub。
- L2：跨模块事实才组装 Topic + Domain/Scope + Subscription ownership。
- L3：Editor delta、Terminal output、Build log、LSP stream 由专用有界 stream 承载；Runtime 管生命周期与域路由，不重新实现协议。
- L4：durable/ACK/replay/IPC 需要显式 storage/transport adapter 和独立协议；无实现时能力探测必须返回 unsupported，不得静默降级成 SharedFlow。

## 3. 18 业务域 Runtime 责任地图

| # / 业务域 | Domain/Scope/协调责任 | 业务执行仍归 |
|---|---|---|
| 01 IDE Interaction | Window/route scope、导航协调订阅 owner、UI lifecycle group | UI callback/Navigation |
| 02 Editor | Document + EditorInstance 双层 scope；document shared content vs instance-local view state | Editor revision/Journal |
| 03 File/Workspace | Workspace/Project/File scope；关闭顺序、watcher owner、外部修改 operation correlation | File Repository/watcher |
| 04 Project/Build | Project/Build/Task operation scope；progress/result correlation、cancel routing | Gradle/Build executor |
| 05 Terminal | TerminalSession/PTY/process scope；detach/exit/close teardown | PTY/Shell/ADB process |
| 06 Debugger | DebugSession/Inspection scope、sample consumer lifecycle | Debugger/Profiler executor |
| 07 Network | Request correlation、deadline、timeout/cancel/late response；网络 owner retry 协作 | HTTP/WebSocket client |
| 08 Storage | persistence operation lifecycle、transaction result correlation、resource pressure | DB/Storage transaction |
| 09 Settings | immutable config snapshot/revision、atomic swap、invalid config outcome | Settings Repository |
| 10 Plugin | Plugin domain unload、subscription/job/callback/resource cleanup、capability snapshot | Plugin loader/provider |
| 11 LSP | server/document request scope、request cancel、stale response coordination | LSP protocol transport |
| 12 Git | Repository/operation scope、merge/rebase conflict correlation | Git executor |
| 13 Search | Search/Index operation scope、分页结果与取消生命周期 | Search/index service |
| 14 AI | Conversation/Agent/ToolCall scope、approval correlation、partial outcome | AI provider/Agent/Tool executor |
| 15 Notification/Security | account/session isolation、permission/auth operation correlation、audit owner | Security/auth/notification service |
| 16 Preview | Preview instance scope、renderer lifecycle、reload failure | WebView/renderer |
| 17 Application/Lifecycle/Resource | application/window/domain tree、startup/shutdown、resource lease、system pressure degraded mode | Android adapter/resource owner |
| 18 Collaboration/Remote/Sync | remote session/actor/document scope、disconnect/reconnect/resync coordination | collaboration transport/engine |

## 4. 核心状态机

Subscription：Created → Active → Closing → Closed；注册失败、handler failure、父 scope close、重复 cancel 必须定义。取消幂等；cancelAndJoin 等待子工作终止。

Domain：New → Starting → Open → Closing → Closed；部分启动失败需 rollback 已注册资源。Closing 后拒绝新 publish/register/request；close 支持重复调用与并发调用。

Request（仅在需要时）：Created → Sent → Completed | Failed | TimedOut | Cancelled；只能终结一次；late response 不覆盖终态；deadline 用 monotonic clock；取消传播到真实调用。

Operation：Created → Queued → Running → Paused → CancelRequested → Cancelled | Completed | Failed | Partial；业务 executor 拥有执行，Runtime 只协调生命周期与关联。Partial 不得压成 Completed。

Resource lease：Acquired → Active → Releasing → Released/Unavailable；owner dispose 时释放，重复释放幂等。

## 5. 横切能力和边界

- Request/Response：仅跨模块请求确需统一协调时实现；Query 优先直接 suspend API，Command 必须由显式 handler 执行，Event 表示事实。
- Idempotency/dedupe：定义 key scope、TTL、重复结果策略；不宣称跨进程 exactly-once。
- Retry/recovery：策略由业务 owner 定义，Runtime 负责 deadline/attempt/correlation；默认不自动重试不可逆命令。
- Backpressure/fairness：Domain capacity、慢消费者、关键终态与低优先级诊断隔离；不暗中破坏 partition 顺序。
- Multi-window/account/session：scope 隔离与授权分离。
- Plugin unload：清理订阅、Job、callback、resource lease 和 classloader references。
- Offline/restart：只有 durable adapter 存在时才提供 checkpoint/recovery；内存域关闭不等于持久恢复。
- Saga/workflow：可协调 operation steps/partial result；不承担通用 Saga persistence/compensation engine。
- Shutdown：ordered close phases、await vs nonblocking close、partial startup rollback、publish during close 语义明确。
- Config/feature flags：immutable config snapshot + revision，避免隐式可变全局配置。
- Clock/deadline：monotonic duration 与 UTC instant 区分；测试注入 fake clock。
- Security：scope 不作为权限；操作边界再次授权，诊断脱敏。

## 6. 目标源码地图

当前工作分支已实现的文件：

```text
flow-event-runtime/src/main/kotlin/com/zerostudio/idea/flow/event/runtime/
├── [x] ApplicationEventRuntime.kt
├── hub/
│   ├── FlowEventHub.kt
│   ├── HubState.kt
│   ├── EventHubId.kt
│   ├── EventHubConfig.kt
│   ├── FlowEventHubFactory.kt
│   ├── EventHubRegistry.kt
│   └── EventHubRegistryState.kt
├── domain/
│   ├── EventDomain.kt
│   └── DomainState.kt
├── subscription/
│   └── SubscriptionGroup.kt
├── resource/
│   ├── ResourceLease.kt
│   ├── ResourceLeaseRegistry.kt
│   └── ResourceLeaseState.kt
├── scope/
│   ├── ScopeLifecycleManager.kt
│   ├── WorkspaceScopeManager.kt
│   ├── ProjectScopeManager.kt
│   ├── DocumentScopeManager.kt
│   ├── FileScopeManager.kt
│   ├── AccountScopeManager.kt
│   ├── WindowScopeManager.kt
│   └── SessionScopeManager.kt
├── operation/
│   ├── OperationState.kt
│   ├── OperationOutcome.kt
│   ├── OperationSnapshot.kt
│   ├── OperationHandle.kt
│   ├── OperationRegistryState.kt
│   └── OperationLifecycleRegistry.kt
├── request/
│   ├── RequestState.kt
│   ├── RequestResult.kt
│   ├── RequestSnapshot.kt
│   ├── MonotonicClock.kt
│   ├── PendingRequest.kt
│   └── PendingRequestRegistry.kt
└── internal/
    └── JobOwnership.kt

flow-event-runtime/src/test/kotlin/com/zerostudio/idea/flow/event/runtime/
├── [x] ApplicationEventRuntimeTest.kt
├── FlowEventHubTest.kt
├── hub/
│   └── EventHubRegistryTest.kt
├── scope/
│   └── ScopeLifecycleManagerTest.kt
├── operation/
│   └── OperationLifecycleRegistryTest.kt
├── request/
│   └── PendingRequestRegistryTest.kt
├── resource/
│   └── ResourceLeaseRegistryTest.kt
└── subscription/
    └── SubscriptionGroupTest.kt

core/app/src/main/java/com/zerostudio/idea/flow/event/di/
├── [x] FlowEventRuntimeQualifier.kt
└── [x] FlowEventRuntimeModule.kt
core/app/src/main/java/com/zerostudio/idea/flow/event/settings/
├── [x] SettingsEventBridge.kt
└── [x] SettingsEventRevisionClock.kt # 包含 overflow snapshot revision
core/app/src/main/java/com/zerostudio/idea/flow/event/network/
└── [x] ConnectivityEventBridge.kt # 先订阅再发布；将事件投影到最新 StateFlow
core/app/src/test/java/com/zerostudio/idea/flow/event/settings/
├── [x] SettingsEventRevisionClockTest.kt # 尚未获正式 Gradle/JUnit 验证
└── [x] SettingsEventBridgeTest.kt # 发布/订阅、sink 清理与队列溢出恢复；尚未获正式执行
core/app/src/test/java/com/zerostudio/idea/flow/event/network/
└── [x] ConnectivityEventBridgeTest.kt # Runtime 发布/订阅、StateFlow 与 listener teardown；尚未获正式执行
core/common/src/main/java/com/zerostudio/idea/managers/
└── [x] PreferenceFlowEventSink.java
    [~] PreferenceManager.java # 兼容发布旧 EventBus，同时通知 value-free Flow sink
core/app/src/main/java/com/zerostudio/idea/app/
└── [~] IDEApplication.kt # 启动 application-scope bridge 并消费 Settings Flow
core/app/build.gradle.kts
└── [x] flow-event-runtime dependency
```

此批实现提供显式注入 `ScopedEventBus` 与必需关闭适配器、Hub/Domain 状态、层级 scope 创建、类型化域级 `publish`/`tryPublish`/`subscribe`、订阅 owner group、逆序 resource lease registry、父域关闭级联、域 scope 状态释放，以及并发幂等 Hub shutdown。`EventHubConfig`/`FlowEventHubFactory` 将总线和生命周期适配器显式注入；`EventHubRegistry` 串行化 Hub 创建与关闭，拒绝关闭后的创建，并按逆序关闭全部已拥有 Hub、聚合关闭失败。注册表会在切换到 Closing 前校验调用协程不属于任何受管 Hub，避免从回调内关闭导致 Hub 遗留在开放状态。`ScopeLifecycleManager` 和 workspace/project/document/file/account/window/session 管理器固定子 scope 类型，串行化创建和关闭，逆序释放托管子域，并在关闭前防止从自身订阅协程陷入自连接。Core `EventScopeType` 已补充 FILE/ACCOUNT/WINDOW/SESSION 路由类别。`OperationLifecycleRegistry` 只跟踪业务 executor 提供且属于 Domain Job 树的 worker，不负责启动业务逻辑；`OperationHandle` 暴露线程安全的状态快照、单调进度、显式 outcome、取消请求和 cancel/join。缺少显式终态的 worker 完成会明确记录为 INTERNAL 失败；Domain shutdown 会取消并等待全部在册 operation。Scope 仅负责路由；域元数据 scope 不匹配会被拒绝。关闭会拒绝新注册/发布、取消并等待域内在途发布、operation 与订阅、逆序释放资源 lease，再释放 Core scope；父 scope 完成也会从独立 cleanup owner 发起有序关闭。关闭若从自身受管 Job 内调用会立即失败，防止 cancel-and-join 自身死锁。Core scope release 失败不作为成功忽略；每一步失败都会保留并传播原始异常。
`PendingRequestRegistry` 由 Domain 持有并按 RequestId 关联在途请求，限制重复活动 ID，以单调时钟建立 deadline、owner scope 定时器到期、传播 transport cancellation、拒绝迟到/重复 response，并在 Domain shutdown 中取消全部剩余请求；Runtime 不负责发送请求、重试、持久化或声明远端未执行。

`ApplicationEventRuntime` 是应用级接入边界：复用唯一 application root domain，串行化首次创建，并将 Hub/总线 shutdown 显式委托给运行时 owner；它不接管 Hilt 提供的 parent scope，也不代替 workspace/account/window 的子域 owner。Android app 通过 Hilt `SingletonComponent` 提供有界 `InMemoryEventBus`、`Dispatchers.Default` 上的进程 scope 与该 runtime。Settings 域已有第一条真实接线：`PreferenceManager` 在偏好变更后将 key（不含值）通知 `SettingsEventBridge`；bridge 为事件分配进程内递增 revision，经 application root domain 发布 `SettingsTopics.events`；`IDEApplication` 读取当前 preference 值处理日志、主题和 locale。应用消费 `PreferenceChanged`、`PreferenceRemoved`，队列溢出时以 `SettingsSnapshotChanged` 替代尚未发布的变更并重新应用受支持设置，避免有限队列满载后静默失去最终状态。Network 域的 `ConnectivityEventBridge` 在 application scope 中先建立 `NetworkTopics.events` 订阅，再运行唯一 monitor collector 发布完整 capability/transport 快照；订阅处理器更新只读 StateFlow，两个 onboarding 页面按 Lifecycle 收集最新值。Network event topic 无 replay；订阅以 `CoroutineStart.UNDISPATCHED` 启动，确保实现顺序为 consumer ready 后才开始发布；source failure 由封顶指数退避重试，StateFlow 只保留最新状态。旧 EventBus 并行保留以兼容尚未迁移的消费者。用 Gradle 发行版 Kotlin 2.3.21、缓存 Coroutines 1.8.0 对 Core/Contracts/Runtime 与 Settings bridge 的离线兼容编译及发布/订阅/取消清理 harness 已通过；Network contract 也已单独编译并检查状态不变量。这些不是项目锁定 Kotlin 2.4.21 的正式构建；新增 app JUnit 测试与 app 编译尚未执行。队列溢出 snapshot 恢复已加入测试源码，但仍需正式 Gradle/JUnit 验证；进程内 Settings revision 不是持久或跨进程版本。

**未完成/未验收**：业务域 facade、recovery、health/monitoring、startup rollback、18 域真实 producer/consumer 审计和整体验收仍未实现；Settings 与 Network 已有首批应用集成，其余业务域未形成闭环。Android `EventDomain.subscribeWithLifecycle` binding 已实现，Settings application-scope consumer 已连接；Network bridge 已有 Runtime topic subscriber 和 StateFlow UI consumers，但尚无其他 Network business domain 直接订阅。Settings/Connectivity app JUnit 测试与 app 编译尚未验证。Request/response lifecycle 已有最小 Runtime 实现（单次终态、关联 ID、monotonic deadline、超时/取消传播及 late-response 拒绝），但无真实业务调用点接入，仍需 exact-head 验收。根 Gradle 测试仍因无法解析 `com.android.application:9.5.0` 而不可用；此前使用 Gradle 发行版 Kotlin 2.3.21、缓存 Coroutines 1.8.0 离线编译 Core/Contracts/Runtime 全部生产源码，并用本地 JUnit 兼容运行器通过 8 项 Request lifecycle 测试。这不是项目锁定 Kotlin 2.4.21 的正式 Gradle/JUnit 验证，仍需 exact-head CI。

目标源码地图（`[x]` 表示文件已创建，不代表验收通过）：

```text
flow-event-runtime/src/main/kotlin/com/zerostudio/idea/flow/event/runtime/
├── hub/          [x] FlowEventHub.kt, [x] HubState.kt, [x] EventHubId.kt,
│                 [x] EventHubConfig.kt, [x] FlowEventHubFactory.kt,
│                 [x] EventHubRegistry.kt, [x] EventHubRegistryState.kt,
│                 EventHubLifecycle.kt, EventHubShutdownCoordinator.kt
├── domain/       [x] EventDomain.kt, [x] DomainState.kt,
│                 EventDomainRegistry.kt, DomainCapabilities.kt,
│                 DomainHealth.kt, EditorEventDomain.kt, ProjectEventDomain.kt,
│                 FileEventDomain.kt, TerminalEventDomain.kt, DebuggerEventDomain.kt,
│                 BuildEventDomain.kt
├── scope/        [x] ScopeLifecycleManager.kt, [x] WorkspaceScopeManager.kt,
│                 [x] ProjectScopeManager.kt, [x] DocumentScopeManager.kt,
│                 [x] FileScopeManager.kt, [x] AccountScopeManager.kt,
│                 [x] WindowScopeManager.kt, [x] SessionScopeManager.kt
├── subscription/ SubscriptionManager.kt, [x] SubscriptionGroup.kt,
│                 SubscriptionDisposer.kt, SubscriptionOwnership.kt,
│                 SubscriptionPolicyResolver.kt
├── request/      [x] RequestState.kt, [x] RequestResult.kt, [x] RequestSnapshot.kt,
│                 [x] MonotonicClock.kt, [x] PendingRequest.kt,
│                 [x] PendingRequestRegistry.kt
├── operation/    [x] OperationState.kt, [x] OperationOutcome.kt,
│                 [x] OperationSnapshot.kt, [x] OperationHandle.kt,
│                 [x] OperationRegistryState.kt, [x] OperationLifecycleRegistry.kt,
│                 OperationCoordinator.kt
├── resource/     [x] ResourceLease.kt, [x] ResourceLeaseRegistry.kt,
│                 [x] ResourceLeaseState.kt
├── recovery/     EventRecoveryManager.kt, StateResynchronizer.kt,
│                 ConsumerHealthMonitor.kt, RecoveryCheckpoint.kt,
│                 RetryPolicy.kt, IdempotencyCoordinator.kt
├── monitoring/   EventMetrics.kt, EventTrace.kt, EventMonitor.kt,
│                 EventLatencyTracker.kt, EventDropCounter.kt
├── failure/      RuntimeFailure.kt, StartupRollback.kt, ClosePhase.kt
└── internal/     [x] JobOwnership.kt, DomainRegistryImpl.kt,
                  ScopedEventHub.kt, RuntimeShutdown.kt
```

## 7. 七模块协作

Core 提供 primitives；Contracts 提供领域类型；Android 管理平台生命周期；Editor 独立处理增量版本；Testing 提供 deterministic fixtures；Benchmark 测 Runtime churn/isolations；Diagnostics 通过 observer SPI 观察。Runtime 不可反向依赖 app feature 或让 Diagnostics/Testing 进入热路径。

## 8. 验收

跨账号/project/window/document 隔离；父子 scope 关闭顺序；并发 register/publish/cancel/close；重复 shutdown；partial startup rollback；handler 异常；request timeout/cancel/late response/race；fake monotonic clock；operation partial outcome；plugin unload classloader GC；resource lease 双重释放；system pressure degraded mode；关闭后拒绝新工作；无跨域投递；exact-head CI。Durable recovery 仅在真实 storage adapter 集成后验收。
