# Flow Event Runtime — 生产级运行时开发计划

> 文档职责：定义 Runtime 的职责、架构边界、状态机、实现阶段、测试与验收标准。实际文件逐项清单见 [FLOW_EVENT_RUNTIME_SOURCE_MAP.md](./FLOW_EVENT_RUNTIME_SOURCE_MAP.md)。
>
> 仓库：msmt2018/ZeroStudio
> Gradle project：:flow-event:flow-event-runtime
> Package：com.zerostudio.idea.flow.event.runtime
> 核对基线：PR #644 base/main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`（2026-12-15）；本次 PR branch 增量单独标记。
> 当前状态（PR #644 branch；2026-12-18 最终源码核对）：PR base/main 有 35 个 Runtime 生产 Kotlin 文件；当前分支有 63 个 Runtime 生产 Kotlin 文件（35 base + 28 branch-only，Monitoring 20 个）。R8 one-shot startup transaction 与 bridge post-commit supervision 已接入 IDEApplication，但故障注入/关闭失败/parent cancellation 仍未 Accepted。R9 的周期采样、Core 聚合诊断、allow-listed exporter 和 Application Hilt composition source 已实现；consent 默认关闭，monitor 按 consent 懒创建，采样默认 60s（硬下限 30s）、初始延迟一个 interval、Scope 最多 64（硬上限 256），内存保留默认 12 snapshots / 1h，无磁盘或网络持久化。用户设置 UI 尚未调用 setExportConsent；精确构建/API 与 callback-cost/device 证据仍未完成。前一源码 head `f5d0942e21bc335b4f87850411a4bbe498a484ae` 的 Flow Event Modules Verification run `50106730766` 正在执行；本次计划文档更新形成新的 PR head，必须以新 head 的后续 Actions 结果验收。当前不记为 BUILD/TEST 通过。未新增测试源码或测试计划。

## 1. 目标与模块定位

Runtime 是 Flow Event 的生命周期与协调层。它将 Core 的 EventBus/Topic/Envelope/Scope 原语与 Contracts 的业务事件类型组合成受明确 owner 管理的运行时对象。

Runtime 必须负责：

1. 显式创建、注册和关闭 EventHub。
2. 创建 EventDomain，并将 Domain 与 Core scope、Job 树、Transport 生命周期绑定。
3. 管理父子 Scope 的创建、查找、级联关闭和隔离。
4. 管理订阅组、订阅 owner、取消与 cancel-and-join。
5. 在确有跨模块请求协调需求时管理 Pending Request 的关联、deadline、超时、取消和终态。
6. 跟踪由业务 executor 创建的 Operation worker 生命周期，不代替 executor 执行业务。
7. 管理 Resource Lease，并在 owner 关闭时按逆序释放资源。
8. 对 Hub/Domain 的启动失败、关闭失败和资源释放失败提供明确的错误传播边界。
9. 为未来 health/recovery/monitoring 提供可选、可观测且不侵入 Core 热路径的扩展点。
10. 提供 Application 级接入门面，但不接管 Android 生命周期或全局静态单例。

Runtime 不负责：

- 重新实现 EventBus、Flow、Topic、Envelope、Scope 路由或订阅分发。
- 执行 Build、Git、Terminal、ADB、LSP、Network、AI、Plugin 等业务操作。
- 作为 Service Locator、Repository、数据库、事务管理器或通用 Saga engine。
- 默认提供持久化、ACK、Exactly-once、跨进程 Replay、IPC 或进程重启恢复。
- 接管 Activity、Fragment、View、Context、WebView 等 Android 对象。
- 将所有 SharedFlow/StateFlow/Channel/Callback 全局化。
- 将 Scope 当作授权或安全边界。

## 2. 依赖图与 Gradle 约束

### 2.1 模块依赖

```text
flow-event-core
       ↑
flow-event-contracts
       ↑
flow-event-runtime
       ↑
business/application composition root

flow-event-android ── Core + AndroidX Lifecycle
flow-event-editor  ── Core + Editor-owned contracts/adapters
```

准确依赖关系：

- Contracts 依赖 Core，使用 Core 的 Event、EventTopic、EventVersion 等稳定类型。
- Runtime 通过 api 暴露 Core 和 Contracts 的公共 API。
- Runtime 不依赖 Android、Compose、业务 feature、Repository、数据库、Gradle Tooling API、PTY、Git 实现或 AI SDK。
- Android Lifecycle 集成由 flow-event-android 或 app composition root 承担。
- Runtime 不反向依赖 Android module；不得产生循环依赖。

### 2.2 当前 Gradle 配置

当前 Runtime 使用 java-library + Kotlin JVM plugin，采用仓库共享 Java toolchain；api 依赖 Core 与 Contracts，JUnit 作为测试依赖。不得因为 Runtime 需要管理协程就额外复制 Core 的 Flow/Coroutine API。

目标任务：

```bash
./gradlew :flow-event:flow-event-core:check
./gradlew :flow-event:flow-event-contracts:check
./gradlew :flow-event:flow-event-runtime:compileKotlin
./gradlew :flow-event:flow-event-runtime:test
./gradlew :flow-event:flow-event-runtime:check
```

只有在任务存在且执行成功时才能记为通过。Android app integration 另行验证 app compile/test，不以 JVM Runtime module 的通过替代。

## 3. Runtime 装配分级：L1–L4

| Level | 场景 | Runtime 参与程度 | 约束 |
|---|---|---|---|
| L1 | 模块内部状态或单消费者流程 | 不创建全局 Hub；直接使用局部 Flow/StateFlow/Channel | 保留局部所有权 |
| L2 | 跨模块、低/中频业务事实 | Topic + Domain/Scope + managed subscription | 使用 Contracts 稳定类型；必须有 producer/consumer |
| L3 | Editor delta、Terminal output、Build log、LSP stream、Profiler samples | Runtime 只管理生命周期和域路由；数据走专用有界 stream | 不把大块/高频数据塞入通用事件总线 |
| L4 | Durable、ACK、Replay、IPC、跨进程恢复 | 需要显式 storage/transport adapter 和独立协议 | 未实现时返回 unsupported；禁止伪装成 SharedFlow 能力 |

禁止因为已经创建 application root Hub，就将所有本地事件提升到 L2。

## 4. 核心对象与职责

### 4.1 EventHub

EventHub 是一组明确配置的 Core ScopedEventBus 与生命周期适配器的所有权单元。

- 通过 EventHubConfig / FlowEventHubFactory 显式注入 bus、parent scope、shutdownBus 和 releaseScope。
- Hub ID 必须稳定、非空且唯一；不能通过隐式全局静态字段获得 Hub。
- EventHubRegistry 串行化创建、注册和关闭。
- Registry 关闭后拒绝新 Hub；重复/并发 close 共享同一关闭结果。
- 关闭所有 Hub 时按逆序执行，尽量关闭全部对象，并聚合传播失败。
- 不允许从受管理 Hub 的订阅 Job 内部同步关闭同一个 Hub，以免 cancel-and-join 自连接死锁。

### 4.2 EventDomain

Domain 是 Hub 下按业务 owner / scope 隔离的生命周期单元。

- 持有一个明确的 Core EventScope。
- 提供类型化 publish、tryPublish、subscribe 边界。
- 校验 EventMetadata 的 scope 与 Domain scope 一致；Scope 只用于路由隔离，不作为权限判断。
- 管理 Domain 自有订阅组、operation registry、pending request registry、resource lease registry。
- Closing 后拒绝新 publish、subscribe、request 和资源注册。
- Domain close 必须等待其管理的发布、订阅和 operation 结束，释放资源，再释放 Core scope。
- 父 scope 结束时，Domain 必须由独立 cleanup owner 完成有序关闭。
- 不允许 Domain 的受管理订阅协程关闭其所属 Domain。

### 4.3 Scope tree

Scope 是事件路由与资源生命周期边界，不是 ACL。

目标身份层级按真实业务生命周期组合，不要求每个 app 都创建完整树：

```text
Application
 ├── Account
 ├── Workspace
 │    ├── Project
 │    │    ├── File / Document
 │    │    │    └── EditorInstance
 │    │    ├── Build / BuildTask
 │    │    ├── TerminalSession
 │    │    ├── DebugSession
 │    │    └── LanguageServer
 │    └── Preview
 └── Window
      └── UI/navigation subscriptions
```

要求：

- 子 scope 只能由正确 parent 创建。
- 相同 owner ID 的重复创建必须明确选择返回既有 scope 或拒绝，不允许竞态产生两个 owner。
- 父关闭时子 scope 按逆序释放。
- scope lookup 在 close 后清空，不能保留已关闭对象。
- Account、Workspace、Project、Window、Document 等隔离维度不得混用。
- Scope 不提供访问控制；每次敏感业务操作仍由业务服务执行授权。

### 4.4 Subscription ownership

- 每个订阅必须有可解释的 owner：Domain、SubscriptionGroup 或 Android Lifecycle adapter。
- SubscriptionGroup 关闭幂等，关闭后加入的订阅立即取消并拒绝。
- cancel() 与 cancelAndJoin() 的语义必须区分。
- 需要确保 handler 子 Job 完成时使用 join/cancelAndJoin，不仅凭 upstream subscriber count 推断业务处理完成。
- 订阅异常、handler failure、父 scope 关闭和主动取消必须有一致终止语义。
- Runtime 不重复实现 Core SubscriptionRegistry、EventErrorHandler 或 dispatcher。

### 4.5 Operation lifecycle

Operation 是业务 executor 已经创建的执行任务的可观察生命周期，不是任务执行器。

当前实现边界：

- OperationLifecycleRegistry 只登记属于 Domain Job 树的 worker。
- OperationHandle 提供状态快照、进度更新、取消请求、显式 outcome 和 cancel/join。
- 重复活动 OperationId 必须拒绝。
- 进度不可倒退；非法状态转换必须拒绝。
- worker 结束时必须有明确 terminal outcome；缺失 outcome 不能假装成功。
- Domain close 取消并 join 全部在册 worker。
- Partial outcome 必须保留，不能折叠成 Completed。
- Retry 由业务 executor 决定；Runtime 不自动重放不可逆命令。

建议状态机：

```text
Created → Queued → Running → Paused
                         ├── Completed
                         ├── Failed
                         ├── CancelRequested → Cancelled
                         └── Partial
```

### 4.6 Pending Request

PendingRequestRegistry 只处理本地跨模块 request correlation，不负责传输。

- RequestId 在活动集合中唯一。
- deadline 使用可注入 monotonic clock，不用 wall clock 计算超时。
- owner scope 负责 deadline timer 生命周期。
- caller cancellation 必须传播到 transport cancellation callback。
- timeout、response、failure、cancel 之间只能有一个终态获胜。
- late / duplicate response 必须拒绝，不能覆盖终态。
- Domain close 取消所有 pending requests。
- transport cleanup failure 必须保留为可诊断的内部失败。
- 不声明远端请求一定未执行，不提供网络重试和幂等保证。

Query 优先使用直接 suspend API；只有确有 request/response 关联、deadline 和取消协调需求时才使用该 Registry。

### 4.7 Resource Lease

- Lease 必须登记到唯一 owner。
- owner close 时按逆序释放。
- 单项 release、重复 release、并发 release 都必须幂等。
- 重复注册被拒绝时，应释放被拒绝资源，避免资源泄漏。
- 关闭过程中某项失败不得阻止其他资源释放；最终聚合并传播失败。
- Lease 不允许持有超出 owner 生命周期的 UI/platform 对象。

## 5. 生命周期与关闭协议

### 5.1 Hub 状态

New → Starting → Open → Closing → Closed。

Hub 的 OPEN/CLOSING/CLOSED 关闭路径已实现；启动失败回滚由独立的 `RuntimeStartupTransaction` 管理，并已接入 IDEApplication composition root。该事务不改变 Hub 自身状态机，也不替代 Hub close。所有状态转换必须线程安全、幂等并能被并发调用观察到。

### 5.2 Domain 状态

New → Starting → Open → Closing → Closed。

- Starting 期间失败：撤销已创建的 scope、订阅和资源。
- Open：允许创建子域、发布、订阅和登记资源。
- Closing：拒绝新工作；取消并等待在途工作。
- Closed：清空 registry/lookup，不保留活动引用。

### 5.3 有序关闭顺序

推荐并需要测试的顺序：

1. 原子切换至 Closing。
2. 拒绝新的 publish / subscribe / request / operation / lease 注册。
3. 停止外部 producer，解除平台 listener。
4. 取消 pending requests 并通知 transport cancellation。
5. 取消并 join operation workers。
6. 取消并 join subscriptions。
7. 处理在途发布：按 Core 返回的 admission/delivery 语义等待或显式终止。
8. 按逆序释放 resource leases。
9. 释放 Core scope / bus。
10. 清理 lookup、metrics 和 owner references。
11. 聚合并传播所有关闭失败。

不得在 close 过程中吞掉 Core scope release failure。不得由被关闭的子 Job join 自身。

### 5.4 Parent cancellation

父 Job 取消时必须启动独立、受控的 cleanup owner 执行 teardown。不能把 cleanup 工作作为已被取消的子 Job 执行，也不能使用 GlobalScope。cleanup owner 的生命周期必须由 Hub/Runtime 显式拥有并在最终关闭时终止。

## 6. 18 个业务域 Runtime 责任

| # | 领域 | Runtime 责任 | 业务执行所有者 |
|---:|---|---|---|
| 01 | IDE Interaction | Window/route scope、导航协调订阅 | UI callback / Navigation |
| 02 | Editor | Document + EditorInstance scope；跨模块生命周期事实 | Editor revision / Journal |
| 03 | Workspace / File | Workspace/Project/File scope、watcher owner teardown | File Repository / watcher |
| 04 | Project / Build | Project/Build/Task operation scope、progress/result correlation | Gradle / Build executor |
| 05 | Terminal | TerminalSession / PTY / process scope 和 detach/exit teardown | PTY / Shell / ADB |
| 06 | Debugger | DebugSession / Inspection scope、sample consumer lifecycle | Debugger / Profiler |
| 07 | Network | Request correlation、deadline、timeout/cancel/late response | HTTP / WebSocket client |
| 08 | Storage | Persistence operation correlation、transaction outcome 生命周期 | DB / Storage transaction |
| 09 | Settings | Immutable config snapshot/revision、atomic swap owner | Settings Repository |
| 10 | Plugin | Plugin unload 时清理订阅、Job、callback、lease | Plugin loader/provider |
| 11 | LSP | Server/Document/Request scope、cancel/stale response coordination | LSP transport |
| 12 | Git | Repository/operation scope、merge/rebase conflict correlation | Git executor |
| 13 | Search | Search/Index operation scope、分页结果与取消 | Search/index service |
| 14 | AI | Conversation/Agent/ToolCall scope、approval correlation | AI provider/Agent/Tool executor |
| 15 | Security / Notification | Account/session isolation、permission/auth operation correlation | Security/auth service |
| 16 | Preview | Preview instance scope、renderer lifecycle | WebView/renderer owner |
| 17 | Application / Lifecycle | Application root、startup/shutdown、resource lease、degraded mode | Android adapter/resource owner |
| 18 | Collaboration | Remote session/actor/document scope、disconnect/reconnect/resync | Collaboration transport/engine |

18 域是 Runtime 责任映射，不代表每个领域都必须建立专用 facade。只有真实 producer/consumer 证明有独立 owner 和协调需求时才创建领域 facade。

## 7. 横切能力开发规范

### 7.1 Recovery

未实现前不得对外承诺恢复能力。后续先定义 capability interface，再按场景实现：

- State resynchronization：检测 revision gap 后通过 authoritative repository 获取快照。
- Retry：由业务 owner 提供策略；区分 transient/permanent、幂等/不可逆操作。
- Idempotency：定义 key owner、作用域、TTL、重复结果和冲突处理；不宣称跨进程 exactly-once。
- Checkpoint：只有 durable storage adapter 存在时才创建。
- Reconnect：Network/LSP/Collaboration 由各自协议 owner 实现；Runtime 只协调生命周期。
- Recovery failure：保留原始 cause、operation identity 和安全诊断字段。

### 7.2 Health / Monitoring

未来能力必须可选，避免在 Core 热路径创建高成本对象：

- Domain/Hub state and active resource counts。
- Subscription count / owner state。
- Pending request count、timeout、late response count。
- Operation active count、terminal outcomes。
- Lease count、release failure。
- Queue/backpressure 只读摘要（由 Core observer 提供，不重复采样）。
- Shutdown duration 与失败阶段。
- Trace/correlation 只保存稳定 ID 和脱敏元数据，不保存 payload。

当前 HealthSnapshot 提供按需读取的只读资源计数。PR #644 后续生产增量增加可选 RuntimeEventObserver/EventMonitor：固定维度计数、固定桶延迟直方图、有界 payload-free trace 与丢弃计数；不启动后台 collector、timer 或 I/O，不保存 payload、scope instance ID、correlation ID 或异常正文，也不依赖 Diagnostics。

Metrics/observer 已落地首个有界、可关闭、脱敏的同步采样切片；observer callback exception 与 trace eviction 均计入 drop/failure 摘要。后续仍需评估可配置采样策略、Core queue/backpressure 只读 observer 和 Diagnostics exporter；Diagnostics 不应成为 Runtime 必需依赖。Health snapshot 计数是独立采样的 best-effort 观测值，禁止用于 admission control、同步或正确性判断。

### 7.3 Startup rollback

当前 PR 分支新增 `startup/RuntimeStartupTransaction` 生产实现，覆盖可预检的有序步骤、成功步骤补偿登记、逆序 NonCancellable rollback、所有补偿失败聚合、原始 startup cause 保留，以及调用方取消后完成清理再原样传播取消。事务为 one-shot，步骤 ID 在任何副作用前验证唯一。

当前实现边界：
- 每个成功步骤必须返回自己的 `RuntimeStartupCompensation`；失败步骤必须自行清理尚未返回补偿前取得的部分资源。
- 同一事务不支持并发/重复 start；它不是 Hub close coordinator，也不代替 Registry 的有序关闭。
- 已由 IDEApplication.startFlowEventRuntime 接入真实 composition sequence；Hilt 继续负责提供 Runtime 与 application scope，不把 Android/Hilt 依赖引入 Runtime JVM module。
- 尚无该能力的测试源码；按照当前生产源码优先门槛，测试规划暂不展开。

剩余要求：
- [x] 将 coordinator 接入真实 application composition steps：application Domain 由 Runtime close 释放；Settings/Connectivity bridge 各自由启动步骤持有 Job，并通过 cancelAndJoin 触发桥接器内部 subscription/sink/listener 清理。
- 评估是否需要共享的启动/回滚终态观察，而不是重复引入另一个状态机。
- 故障注入覆盖每一步失败、多个补偿失败、调用方取消与重复调用后，才可将 R8 标记为 Accepted。
- 不能把启动失败的 Hub 留在 Registry 的 Open 状态。

### 7.4 Multi-account / multi-window

- 每个 account、workspace、window 的 scope owner 明确。
- 切换账号时停止旧账号 producer 并释放对应订阅和资源。
- 同一 workspace 多 window 时区分 shared document state 与 window-local UI state。
- 不允许仅凭相同 ProjectId 就共享所有 UI/terminal/debugger state。
- scope 不是 ACL，数据访问仍要做授权。

### 7.5 Plugin unload

必须验证 Subscription、Job、callback、resource lease 与 classloader reference 全部释放。通过弱引用/GC 测试证明可回收；不得仅断言 close 方法被调用。

## 8. App composition root 与当前真实集成

当前 app 已有两条首批桥接路径：

**Settings**
- PreferenceManager 保留旧 EventBus 通知，同时向 value-free PreferenceFlowEventSink 发送 key mutation。
- SettingsEventBridge 分配进程内递增 ContractRevision，并通过 application root Domain 发布 SettingsTopics.events。
- IDEApplication 消费 PreferenceChanged / PreferenceRemoved / SettingsSnapshotChanged，重新读取 preference repository 当前值后应用设置。
- 队列溢出通过更高 revision 的 SettingsSnapshotChanged 合并未投递变更。
- revision 是进程内序号，不是持久版本或跨进程顺序。

**Network connectivity**
- ConnectivityEventBridge 先建立 topic subscription，再开始唯一 monitor collector。
- 通过 NetworkTopics.events 发布 connectivity/capability/transport 快照。
- subscriber 更新只读 StateFlow；两个 onboarding 页面按 Lifecycle 收集最新值。
- source snapshot failure 有封顶指数退避。
- Network topic 无 replay；StateFlow 是最新状态投影，不是历史事件记录。

**集成边界**
- Hilt SingletonComponent 提供有限容量 InMemoryEventBus、application scope 和 ApplicationEventRuntime。
- ApplicationEventRuntime 复用唯一 application root Domain；不接管 Hilt parent scope。
- app 的 Settings/Network bridge 是 composition-root 适配，不应搬入 Runtime JVM module。
- 旧 EventBus 暂时并行保留，不能将这两条桥接视为旧系统已迁移。

## 9. 测试矩阵与验收

### 9.1 已有 Runtime 测试

当前 main 存在 8 个 Runtime test source，覆盖 ApplicationEventRuntime、Hub、HubRegistry、ScopeLifecycleManager、OperationLifecycleRegistry、PendingRequestRegistry、ResourceLeaseRegistry、SubscriptionGroup。测试源码存在不代表执行通过。

### 9.2 必须覆盖的行为

**Hub / Registry**
- 并发 create / duplicate ID / create after close。
- 并发 close 共享 completion。
- close 尝试所有 Hub，聚合多个 failure。
- close 从 managed subscription 内调用时 fail-fast。
- parent cancellation 自动 teardown。
- bus shutdown 与 Core scope release failure 传播。

**Domain / Scope**
- typed publish / tryPublish / subscribe。
- Metadata scope mismatch rejection。
- 关闭后拒绝新操作。
- 父关闭级联、逆序子域释放、lookup 清空。
- 并发 create/close 同一 scope。
- close 自连接保护。
- 不同 Account/Workspace/Project/Window/Document 之间无跨域投递。

**Subscription**
- group close 幂等。
- 关闭后添加的 subscription 立即取消。
- cancel 与 cancelAndJoin 的区别。
- handler failure、parent cancellation、重复 cancel。
- 不泄漏 collector/owner Job。

**Operation**
- 合法/非法状态转换。
- progress monotonicity。
- duplicate active OperationId。
- worker ownership。
- explicit outcome / missing outcome。
- cancellation propagation / cancelAndJoin。
- Domain close 取消并 join 所有 worker。
- Partial outcome 不被折叠。

**Request**
- response/timeout/failure/cancel 竞态只有一个终态。
- fake monotonic clock。
- owner deadline 无需 caller polling。
- caller cancellation 传播一次。
- late/duplicate response rejection。
- transport cleanup failure。
- Domain close 清空所有 pending requests。

**Resource**
- reverse-order release。
- double/concurrent release exactly-once action。
- duplicate registration cleanup。
- release failure aggregation。
- owner close 后无 retained reference。

**App integration**
- Settings sink attach/detach。
- queue overflow → revisioned snapshot recovery。
- Preference values 不进入 event payload。
- Connectivity subscriber-ready-before-publish。
- platform listener unregister on cancellation。
- source failure retry bound。
- app lifecycle teardown。
- app compile + app JUnit exact-head verification。

### 9.3 Exact-head 验收

必须记录：
- commit SHA；
- Gradle wrapper / JDK / Kotlin / Coroutines 实际版本；
- exact Gradle command；
- workflow URL、job 和结果；
- 失败发生于 dependency resolution、compile、test 还是 check；
- 测试数量与失败用例；
- 是否是完整的 Runtime + app integration 验证。

离线替代 Kotlin 编译器、缓存依赖和本地兼容 JUnit runner 可以作为辅助证据，但不能替代仓库锁定版本的正式 Gradle/CI。

## 10. 实施阶段

| 阶段 | 任务 | 退出门槛 |
|---|---|---|
| R0 基线确认 | Core / Contracts API、Gradle graph、P0 审计状态核对 | exact-head 基线和依赖边界明确 |
| R1 基础 Runtime 验收 | Hub、Domain、Registry、Scope managers、Job ownership | 当前已有测试在 pinned Gradle 下通过 |
| R2 Subscription ownership | SubscriptionGroup、parent cancellation、close race | cancel/join、重复关闭、异常传播测试通过 |
| R3 Resource / Operation | Lease、Operation lifecycle、partial outcome | 并发释放、状态机和 owner Job 测试通过 |
| R4 Request lifecycle | PendingRequest、deadline、timeout、late response | fake clock + race tests 通过；确认真实调用点是否需要 |
| R5 Application composition | Hilt、ApplicationEventRuntime、Settings/Network bridge | app compile/test 通过，listener/sink teardown 验证 |
| R6 Scope isolation | Account/Workspace/Project/Window/Document/Session 组合 | 多账号多窗口隔离测试通过 |
| R7 Domain facade | 仅为已审计的真实领域创建薄 facade | 无重复执行逻辑；每个 facade 有双端调用点 |
| R8 Startup rollback | [~] one-shot RuntimeStartupTransaction 已接入 IDEApplication composition root；Application Domain、Settings bridge、Connectivity bridge 按序启动，补偿按逆序 cancel/join，失败后关闭 Runtime | 故障注入覆盖每个 startup step、多个 rollback failure、调用方 cancellation、bridge 提前终止/readiness、Runtime close failure；exact-head compile/CI 通过后再评估 Accepted |
| R9 Health / Monitoring | [~] Hub-owned periodic sampler、Core aggregate diagnostics adapter、consent-gated Diagnostics exporter、Hilt Application composition wiring、default-off consent、bounded in-memory retention 已有生产源码；Settings UI consent consumer 与 exact-head/device budget evidence 未完成 | per-Hub ownership/close；no payload/PII/trace export；30s minimum cadence；12 snapshots/1h memory retention；revocation clears monitor/sink and joins sampler；snapshot 不作为同步信号 |
| R10 Recovery | snapshot resync、retry/idempotency adapter、durable capability probing | 真实 authoritative state/storage adapter 接入后才验收 |
| R11 Migration | 逐域旧 EventBus / 专用流桥接和替换 | P0 audit 完成、双端行为对等、无重复投递 |
| R12 Release | API review、docs/source map、CI、兼容性与压力验证 | Definition of Done 全部满足 |

## 11. Definition of Done

- [ ] Runtime 只依赖 Core + Contracts，不依赖 Android/UI/业务执行实现。
- [ ] Hub / Domain / Scope / Subscription 都有显式 owner。
- [ ] 并发创建、关闭、父取消、关闭失败路径已测试。
- [ ] scope 路由隔离与授权边界明确。
- [ ] Operation / Request / Lease 的状态机和终态唯一性已测试。
- [ ] 不存在自连接 cancel-and-join 死锁。
- [ ] Resource、subscription、request、operation 在 close 后无残留引用。
- [ ] App bridge 有明确 producer、consumer、revision、overflow、teardown 证据。
- [ ] 领域 facade 仅由真实双端用例驱动，不创建占位类。
- [ ] Recovery / durable / replay 等能力只在 adapter 真实存在后声明。
- [ ] Runtime 和 app exact-head Gradle/CI 验证通过。
- [ ] 18-domain responsibility matrix、父计划和 source map 已同步。
- [ ] P0 旧 EventBus 审计与迁移状态没有被 Runtime 的新接线误报为完成。

## 12. 当前风险与下一步

1. PR base/main `d40762ae98356eecf7f81cf79d2f54a6780157fb` 有 35 个 Runtime 生产 Kotlin 文件和 8 个模块测试文件；当前 PR 分支有 53 个 Runtime 生产 Kotlin 文件（35 base + 18 branch-only），但没有新增测试源码。文件存在不等于 exact-head 编译或功能验收通过。
2. PR #644 早期 Flow Event run #49445241012 在 root project classpath resolution 阶段遇到 Maven Central HTTP 429（Protobuf / Gradle Plugin Publish plugin marker），没有进入 Core Kotlin compile。当前分支已在 root 和 included build-logic 仓库列表中将 `repo1.maven.org` 备用 endpoint 前置于 `mavenCentral()`；必须以最终 PR head 的 Actions Core、Flow Event、Editor Core 验证结果确认，不把之前的限流失败写成 Runtime 源码编译失败。
3. Settings / Network 是首批真实接入；其他 16 个领域没有据此获得“已集成”状态。
4. Health/Monitoring 已有 payload-free on-demand snapshot、可选 per-Hub closeable observer、fixed-cardinality metrics、bounded trace、fixed-bucket latency 与 drop/failure counters；周期采样、Core queue/backpressure observer、Diagnostics export 和 exact-head 验证仍未完成。R8 已接入真实 application startup，但仍是 SOURCE / INTEGRATION，未达到 Accepted；需审查 readiness、提前终止、补偿失败、调用方取消和 Runtime close failure。Recovery 与 Domain-specific facade 仍待开发。
5. P0 旧 EventBus audit 仍未关闭；Runtime 并行桥接不是旧模块移除许可。
6. Request registry 有基础实现，但没有真实业务调用点；应先验证其必要性和调用模型，再扩展功能。
7. 下一步先取得当前 PR head 的有效 Actions 结果（最近一组 runs 被取消，不能作为编译证据），确认 Core → Contracts → Runtime → App 的编译链；随后按生产优先顺序补齐 R8 的早期终止/readiness/rollback/close 故障边界，并审查 R9 的采样策略、Core queue/backpressure observer 与 Diagnostics export。R10 Recovery 必须等待真实 authoritative state/storage adapter。测试源码仍等待全部生产源码地图与计划门槛关闭后再进入。

## 13. 文档维护

- 本计划维护架构、状态机、实施阶段、测试和验收规范。
- [FLOW_EVENT_RUNTIME_SOURCE_MAP.md](./FLOW_EVENT_RUNTIME_SOURCE_MAP.md) 维护实际源码清单。
- 新增/删除/重命名源码、测试或 app bridge 时，同一 PR 更新 source map。
- 文件从 Planned 变成 Existing 只在文件实际合入 main 后进行。
- 文件 Existing 不等于功能 Accepted；验收状态必须独立记录。


> **Status reconciliation (2026-12-15):** R8 Startup rollback coordinator is wired into `IDEApplication` composition root (application-domain → settings bridge → connectivity bridge). The latest exact-head workflow runs for commit `cbf83e323b9c844d3ba149bbf830490773d317b0` were cancelled (49450414441, 49450414466, 49450414429, 49450414558, 49450414543); compile/test acceptance remains unverified. R8 remains implementation-integrated but not Accepted pending review of early bridge termination/readiness, startup failure, parent cancellation, compensation failure and Runtime close failure paths.

> **PR #644 status reconciliation (2026-12-15, head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** R8 startup transaction is wired into the real `IDEApplication` startup sequence; the former statements that composition-root wiring was missing are superseded. R8 remains not Accepted because fault-injection/early-termination/cancellation/close-failure verification is outstanding. R9 now has bounded observer/metrics/trace/latency/drop and publish-admission outcome production sources; periodic sampling, Core queue/backpressure observation and Diagnostics export remain open. Runs `49507339187`, `49507339370`, `49507339212`, `49507339200`, and `49507339433` were cancelled or pending without completed validation; no exact-head build/test pass is recorded.


## Cross-module production audit checkpoint — 2026-12-16 (PR #644)

Contracts payload documentation has been expanded across all 18 domain aggregates (public data-class declarations). Runtime work remains gated by actual lifecycle/call-site and fault-boundary evidence; this documentation tranche does not change Runtime acceptance. R8 remains integrated but NOT Accepted pending readiness/early-termination, parent-cancellation, rollback-failure aggregation and Runtime close failure verification. R9 observer/metrics/trace/latency/drop source is implemented; periodic sampling, Core queue/backpressure observation and Diagnostics wiring remain unimplemented. Do not start test-source planning until production maps/plans close. Exact-head validation currently has failures recorded in Actions runs 49508577470, 49508577582, 49508577501 and 49508577634; see parent plan and CI logs.


## Runtime bounded monitoring source increment — 2026-12-17 (PR #644)

The Runtime module now contains a production monitoring slice. The public `RuntimeEventObserver` is a per-Hub owned, closeable SPI; the optional built-in `EventMonitor` stores fixed-cardinality operation counters, a fixed-bucket latency histogram, a hard-bounded trace ring and saturating drop counters. Observations contain only operation kind, duration, success/failure category, topic ID and scope type. They never retain payloads, scope instance IDs, correlation IDs, exception objects or exception messages.

Instrumentation currently covers Domain creation, publish/tryPublish, subscribe, resource lease/operation/request registration, Domain close and Hub close. Observer callback exceptions are isolated from event delivery and counted in the Hub health snapshot. The Hub closes its observer after its managed resources and bus are shut down. Observer instances must not be shared across Hubs.

This is a source implementation increment, not R9 acceptance. Periodic sampling, Core-owned queue/backpressure snapshots, Diagnostics export, sampling-policy review and exact-head compilation remain open. No test source or test plan was added.

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.

## 13. App bridge documentation checkpoint — 2026-12-17

Settings and Connectivity bridge KDocs state their authoritative input boundaries and clarify that the Connectivity StateFlow is a latest-state projection, not replay/history. No Runtime behavior or acceptance status changed. R8 remains partial; R9 source implementation is present but remains unverified and not Accepted. No test source or test plan was added.


> **Runtime inventory and validation reconciliation (2026-12-17):** Runtime inventory is 54 production Kotlin files: 35 base + 19 branch-only (3 Health Snapshot + 5 Startup Transaction + 11 bounded Monitoring). The source map enumerates all nine `monitoring/` files. The last complete Actions set is on older head `62fa6e1...`; current audit head `8d3aeca...` has no associated workflow run. No current-head build/test pass is claimed. R8 remains SOURCE / INTEGRATION, not Accepted; R9 is SOURCE implemented but not Accepted. No Runtime test source or test plan was added.

> **R8 startup readiness verification (2026-12-17):** `RuntimeStartupCompensation` now has a default no-op `verify()` hook. `RuntimeStartupTransaction` invokes every completed step's verification after the ordered start sequence and before marking STARTED, then checks caller cancellation. The Application Settings/Connectivity bridge compensation verifies that its long-lived Job is still active and surfaces normal or exceptional termination before startup commit, allowing the existing transaction to roll back in reverse order. Fatal JVM `Error` is rethrown unchanged after rollback rather than wrapped in `RuntimeStartupException`. This closes only the pre-commit early-termination window; post-commit bridge supervision, full fault-injection evidence and exact-head verification remain open. No test source or test plan was added.

## 14. Startup resource verification checkpoint — 2026-12-17

Startup compensations now expose a default no-op verification hook. The transaction verifies all acquired steps before committing STARTED; the Settings/Connectivity bridge compensation verifies that its Job is still active and reports early normal/exceptional termination so the transaction rolls back. Fatal JVM Error is preserved after rollback. Post-commit supervision and fault-injection/CI acceptance remain open.

> **R9 bounded-memory follow-up (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `RuntimeEventObservation.topicId` is limited to 256 characters and rejects ISO control characters. `FlowEventHub.observe` now isolates both observation construction and observer callback Exceptions, preventing invalid optional metadata from masking a business operation. Trace capacity is hard-bounded to 1..4096 entries (default 256). `RuntimeEventObserver.NONE` is explicitly documented as the stateless shared no-op exception; stateful observers remain per-Hub owned. Periodic sampling, Core queue/backpressure observation, Diagnostics export, post-commit bridge supervision and exact-head validation remain open. No test source or test plan was added.

## 15. R9 fixed-memory boundary checkpoint — 2026-12-17

- [x] Trace capacity is bounded to 1..4096 records; default 256.
- [x] Optional topic ID retained in an observation is non-blank, at most 256 characters and control-character-free.
- [x] Observation construction and observer callback are inside the same Exception-isolation boundary, so monitoring cannot mask business results.
- [x] Shared `RuntimeEventObserver.NONE` is documented as stateless and safe to share; stateful observers remain per-Hub owned.
- [ ] Periodic sampling, Core queue/backpressure observation, Diagnostics export and exact-head verification remain open; R9 is not Accepted.

> **R9 delivery-admission metrics (2026-12-17):** Publish/tryPublish observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. This prevents `NoSubscribers` and `Rejected` return values from being misreported as ordinary accepted deliveries. No tests were added; exact-head validation remains open.

> **R9 delivery-admission metrics (2026-12-17):** `PUBLISH` and `TRY_PUBLISH` observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. `successCount` is explicitly operation completion without an exception, not proof that delivery was accepted. This prevents `NoSubscribers` and `Rejected` return values from being misreported as accepted deliveries.

## 16. Publish admission outcome checkpoint — 2026-12-17

Added `RuntimeEventDeliveryOutcome` and separate per-kind counters for accepted, partially accepted, no-subscriber and rejected publish results. `successCount` remains explicitly defined as operation completion without a thrown exception. This closes the monitoring semantic gap where a normal `NoSubscribers` or `Rejected` return had previously counted as success without exposing the admission result. R9 remains unaccepted pending the remaining observer integrations and exact-head validation.


> **R9 delivery outcome source-map reconciliation (2026-12-17):** Runtime inventory is 53 production Kotlin files: 35 base + 18 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). The monitoring tree/table now includes `RuntimeEventDeliveryOutcome.kt`; publish admission counters are separate from thrown-operation success/failure counts. The current audit reference head before this documentation commit is `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`. No test source was added.

> **R9 delivery-admission telemetry checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** Publish and tryPublish results are now recorded as four fixed-cardinality admission outcomes, independently from thrown-operation failures. Runtime inventory remains 53 production Kotlin files (35 base + 18 branch-only, including 10 Monitoring files). No exact-head Actions run exists; no build/test pass is claimed. No Flow Event test source was added.


> **Exact-head status (2026-12-17, audit head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** 53 Runtime production Kotlin files are mapped (35 base + 18 branch-only). R8 pre-commit readiness verification and R9 bounded-memory/admission outcome telemetry are implemented in source; post-commit supervision, periodic sampling, Core queue/backpressure and Diagnostics integration remain open. No Actions run exists for this head; no BUILD/TEST pass is claimed.

> **R8 post-commit bridge supervision (2026-12-17):** The application now retains the Settings and Connectivity bridge Jobs after the startup transaction commits. A supervisor waits for the first unexpected normal/exceptional bridge completion, cancels sibling bridge Jobs, and closes `ApplicationEventRuntime` in a NonCancellable cleanup block. The pre-commit `verify()` barrier still routes early termination through reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete; no test source or test plan was added.

## 17. Post-commit bridge lifetime checkpoint — 2026-12-17

`IDEApplication` now owns a post-commit supervisor for the Settings/Connectivity bridge Jobs. Unexpected normal or exceptional completion cancels sibling bridges and closes the Runtime under `NonCancellable`; pre-commit completion remains handled by the transaction verification barrier and reverse-order rollback. R8 remains SOURCE / INTEGRATION, not Accepted, pending fault-injection and exact-head validation.

> **R8 post-commit bridge lifetime checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `IDEApplication` now retains the Settings and Connectivity bridge Jobs after startup commit. A supervisor waits for the first unexpected normal/exceptional completion, cancels sibling bridges, and closes `ApplicationEventRuntime` under `NonCancellable`. Pre-commit early termination remains covered by `RuntimeStartupCompensation.verify()` and reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete. No Flow Event test source or test plan was added.

## 17. Post-commit bridge lifetime checkpoint — 2026-12-17

`IDEApplication` now owns a post-commit supervisor for the Settings/Connectivity bridge Jobs. Unexpected normal or exceptional completion cancels sibling bridges and closes the Runtime under `NonCancellable`; pre-commit completion remains handled by the transaction verification barrier and reverse-order rollback. R8 remains SOURCE / INTEGRATION, not Accepted, pending fault-injection and exact-head validation.

> **PR #644 current audit checkpoint (2026-12-17, branch `docs/flow-event-editor-mainline-audit`, HEAD `abad0fe094e0d17a83449858473f7a6447a538d7`):** Runtime inventory is 53 production Kotlin files (35 base + 18 branch-only); Contracts inventory is 19 production Kotlin files (18 domain aggregates + common identifiers). R8 now has pre-commit verification and post-commit fail-closed bridge supervision. R9 has bounded observer/metrics/trace/latency/drop counters and fixed-cardinality publish admission outcomes; periodic sampling, Core queue/backpressure integration and Diagnostics export remain open. C1 field-level KDoc and stable-ID validation are partial; collection immutability, full state invariants, Scope mapping, rate/burst budgets, privacy and schema evolution remain open. No current-HEAD Actions run exists; no BUILD/TEST pass is claimed. The latest complete workflow set is on old SHA `62fa6e1c5e06bab180f5076087c282ec242cfcd5`. Flow Event Core's three failing test cases were identified as test assumptions/logic defects and remain unmodified under the source-first gate. The unrelated `core/actions` revision assertion was corrected; Editor Core HTTP 429 and Editor Renderer compilation failures remain unresolved. PR is open and unmerged.

## 18. Current PR audit checkpoint — 2026-12-17

HEAD `abad0fe094e0d17a83449858473f7a6447a538d7`. Runtime production inventory 54 files (35 base + 19 branch-only). R8 pre-commit verification and post-commit bridge supervision are source-present; R9 bounded observer and publish admission metrics are source-present. Diagnostics/periodic sampling/backpressure and exact-head verification remain open. No test source added.

## 18. R9 monitor snapshot consistency tranche — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- Serialize `onObservation`, `snapshot` and `close` at the EventMonitor owner boundary.
- A snapshot is coherent across operation metrics, latency histogram and bounded trace for each admitted observation.
- Close is a lifecycle barrier; late observations are counted as dropped and do not alter retained state.
- Return unmodifiable defensive list snapshots for metric rows, trace entries, histogram bounds and histogram counts.
- Do not add a timer, collector, coroutine or I/O to EventMonitor. Sampling remains a separate opt-in owner and is not implemented here.

Remaining R9 work: periodic sampling, Core queue/backpressure observation, Diagnostics export, custom observer lifecycle/failure review, and exact-head compile evidence. No test source or test plan was added.


## 19. R9 immutable snapshot model hardening — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- Added the shared `ImmutableSnapshot` helper to defensively copy collections into Java-enforced unmodifiable lists.
- Converted the public monitor, trace and latency snapshot value objects to constructor-defensive immutable models. Their source-level destructuring, `copy`, equality, hash-code and string representations are retained explicitly.
- Validate latency histogram shape (strictly increasing non-negative bounds, one overflow bucket, non-negative bucket counts and sample count), trace capacity/retained-entry bounds, non-negative metric values, max-duration consistency and unique metric dimensions.
- Built-in EventMonitor still serializes update/snapshot/close; custom observer implementations remain responsible for their own concurrency safety.

Runtime inventory: 54 production Kotlin files (35 base + 19 branch-only). Exact-head compilation, binary API verification, periodic sampling, Core queue/backpressure observation and Diagnostics export remain open. No test source or test plan was added.

## 20. Health snapshot lock scope and collection ownership — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- Hub membership is copied while holding the Hub mutex; individual Domain health counters are sampled after releasing it.
- Hub and Registry snapshot lists use the shared Java-enforced unmodifiable defensive collection helper.
- Health snapshots remain best-effort diagnostic observations. They are not atomic cross-domain snapshots and must not be used for synchronization, admission control or lifecycle correctness.

Exact-head compilation and concurrency evidence remain pending. No test source or test plan was added.

## 21. Current production status — 2026-12-18

Runtime source inventory is 54 production Kotlin files (35 base + 19 PR-only). R9 has additional SOURCE implementation for monitor lifecycle consistency, immutable snapshot value models, metric/histogram/trace invariant validation and health snapshot lock-scope reduction. Periodic sampling, Core queue/backpressure observation and Diagnostics export remain unimplemented. R8 remains SOURCE / INTEGRATION, not Accepted. No exact-head Actions run exists for the current branch head; BUILD / TEST / API compatibility are not marked passed. The production-first gate remains active; no test source or test plan was added.

## 20. Runtime identity and observability invariant hardening — 2026-12-17

Runtime-owned identifiers (Hub, resource lease, startup step, failed step and rollback step) use one non-normalizing validator: non-blank, at most 256 characters, and no ISO control characters. EventHubId additionally preserves its explicit no-leading/trailing-whitespace rule. Resource/Hub/startup identifiers remain opaque identities and are not rewritten.

Health snapshot lists and startup rollback failure lists must be detached Java-level unmodifiable snapshots, not merely Kotlin read-only views. The existing monitoring snapshot value objects already take defensive copies; this increment extends the same rule to startup surfaces.

Monitoring DTO invariants are enforced at construction: success/failure counters account for total operations; delivery outcomes are bounded and restricted to publish kinds; latency bucket counts account for sampleCount with saturating arithmetic; aggregate metric totals equal the latency histogram sample count; retained trace size cannot exceed total samples. These are structural counter invariants, not evidence that the observer has Core queue/backpressure coverage.

No test source or test plan was added. R8 failure injection/parent-cancellation/close-failure acceptance and R9 Core queue/backpressure/Diagnostics integration remain open.

## 22. R9 periodic sampler, Core queue observation and Diagnostics projection — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- PeriodicEventSampler uses a caller-owned CoroutineScope, rejects non-positive intervals, does not overlap samples, propagates cancellation and isolates ordinary sample failures. FlowEventHub owns one optional sampler and cancels/joins it before Domain/resource shutdown.
- CoreQueueObserverAdapter reads only the existing InMemoryEventBus public diagnostic counters. Scope inputs are immutable, unique and capped at 4,096; the returned snapshot contains aggregate counts only. This is not a direct measurement of internal SharedFlow buffer occupancy.
- DiagnosticsEventExporter exports fixed-cardinality metric and latency data through an injected suspend sink. It intentionally excludes the trace ring because trace observations may carry topic IDs, and excludes all payload and Throwable data.
- Runtime source inventory: **57 production Kotlin files** (35 base + 22 PR-only; 14 monitoring sources).

Remaining R9 acceptance: exact-head compile/API verification; owner wiring for the Core adapter and Diagnostics sink in the application composition root; an explicit operational retention/consent policy for exported diagnostics; and evidence that sampling cadence and callback cost remain within budget. No test source or test plan was added. Core queue snapshots must not be used as correctness or admission signals.

 
### Core diagnostics dependency boundary

The Runtime adapter must depend on CoreEventBusDiagnostics in the Core public API, not on InMemoryEventBus or any Core internal package. The Core backend supplies CoreEventBusSnapshot aggregate counters; Runtime owns bounded ScopeId selection and presentation. A backend may omit the optional capability if it cannot report the counters. These values must not be used as admission, synchronization or delivery guarantees.


## R9 application diagnostics composition and operational policy — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

- `ApplicationEventRuntime.startPeriodicSampling` exposes the Hub-owned sampler without exposing Hub internals. Hub shutdown remains the lifecycle authority and cancels/joins the sampler before Domain teardown.
- The Hilt composition root injects a consent-aware observer into ApplicationEventRuntime and provides the Diagnostics exporter, sink, policy and controller. IDEApplication calls `startIfConsented` only after the startup transaction commits and both long-lived bridges are ready.
- Consent is stored as one default-false SharedPreferences boolean. The consent port serializes export sink writes and revocation; revocation waits for an in-flight export, then the controller stops/joins sampling and clears observer and sink memory.
- The observer creates EventMonitor lazily only while consent is granted. Topic IDs may exist in its bounded in-memory trace while opted in, but trace is never projected into DiagnosticsEventSnapshot. Exported snapshots contain fixed metric dimensions, latency buckets, Hub/Core aggregate counts and sample duration only; no Scope/Topic IDs, trace entries, payloads, Throwable objects/messages, paths or account identities.
- Sampling defaults to 60 seconds, initial delay one interval, minimum 30 seconds, maximum 24 hours and at most 64 sampled scopes (hard maximum 256). Core scope aggregation is input-only; global Core lifecycle counters remain best-effort, not queue depth/admission guarantees.
- The in-memory sink retains at most 12 snapshots for one hour by default. There is no disk/database/log/network persistence. The settings-facing `setExportConsent` API exists, but no user-facing Settings control currently invokes it.
- `samplingDurationNanos` measures Core scope projection work only; it does not include exporter/sink latency. Callback-cost profiling and device evidence remain open.

R9 is not Accepted until the Settings consent control is connected, exact-head Gradle compile/API verification passes, sampling and sink cost are measured on target devices, and lifecycle/revocation behavior is reviewed. No test source or test plan was added.

> **Runtime R1 architecture reconciliation (2026-12-19)**: The consolidated current contract and acceptance gates are in [FLOW_EVENT_RUNTIME_ARCHITECTURE_AND_PLAN.md](./FLOW_EVENT_RUNTIME_ARCHITECTURE_AND_PLAN.md). Branch `feat/flow-event-runtime-r1-hardening` adds shared teardown failure aggregation, dedicated scope/request registry state files, disabled-observer timing/allocation short-circuit, inactive Hub lookup eviction, and a bounded request timeout deadline. Current tree inventory is 67 production Kotlin files and 8 test Kotlin files. Contracts currently lacks the specified `DomainContractCatalog`/allowed-scope descriptor API, so Runtime DomainContractExtensions remains blocked rather than implemented against invented types. Full lifecycle race coverage and exact-head Gradle verification remain pending; no build/test pass is claimed.

