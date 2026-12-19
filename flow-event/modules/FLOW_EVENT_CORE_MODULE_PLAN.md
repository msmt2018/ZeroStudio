# Flow Event Core — 核心模块开发计划与源码地图

> 规范来源：`flow-event/DEVELOPMENT_PLAN.md` 第 1、2、4、5、6、7.1、10、11、12、13、14.3、14.4 节。
> 模块状态：P1 Core 基础实现已进入主线；main 已包含批量 Registry 注册/注销与组合 Flow 托管订阅。批量 API 及组合 Flow API 的正式 exact-head CI 证据仍需按当前 HEAD 核对；JMH 原始性能数据、长时 heap retention 与并发压力验收仍未关闭。当前 main `d40762ae98356eecf7f81cf79d2f54a6780157fb` 的 Git tree 有 46 个 Core 生产 Kotlin 文件和 37 个测试 Kotlin 文件。本文不是“所有能力均已实现”的声明。
> Gradle project：`:flow-event:flow-event-core`；Package：`com.zerostudio.idea.flow.event.core`。
> 依赖：Kotlin/JVM + kotlinx-coroutines-core；禁止 Android、Compose、业务 Contracts、Runtime、数据库、网络和持久化依赖。

## 1. 模块职责和边界

Core 是应用内事件原语与投递语义层，为其他模块提供类型化 Event、Topic、Envelope、Metadata、Identity、Scope、三种流语义、投递结果、背压/溢出策略、订阅生命周期、Dispatcher 和结构化失败边界。

Core 不定义 18 域业务名词，不拥有 Repository，不执行 Build/Terminal/Git/AI 等业务操作，不承担 Android Lifecycle，不把进程内 Flow 包装成持久化队列，也不承诺 IPC、Durable、ACK、Replay、Exactly-once、自动 retry 或业务 handler 已完成。

**必须分清四个不同阶段：**
1. publish admission：事件是否被发布端接纳；
2. collector receipt：订阅者是否收到事件；
3. handler processing：业务处理是否完成；
4. durable acknowledgement：持久化消费者是否确认。
Core 的 Accepted/receipt 不得被解释为第 3 或第 4 阶段。

## 2. 对照父计划的四级使用模型

| 级别 | 语义 | Core 能力 | 禁止误用 |
|---|---|---|---|
| L1 简单事件 | 模块内轻量广播/状态 | 直接使用 SharedEventStream / StateEventStream 或原生 Flow | 不为简单 UI callback 强制建立 Hub/Registry |
| L2 普通业务事件 | 跨模块、按类型/项目/文档过滤 | EventTopic、EventScope、SubscriptionHandle、ScopedEventBus | Scope 过滤不等于权限控制 |
| L3 高频/有序流 | Editor 修改、Terminal 输出、Build 日志、LSP 流 | Channel、有界 buffer、sequence、背压和取消原语 | 不对必须逐条保留的内容静默 conflate/drop |
| L4 可靠事件 | 持久化、确认、重试、去重、回放、跨进程 | 只提供能力声明和可组合基础，不自行伪装提供保证 | SharedFlow replay 不是 Durable/ACK/Replay |

## 3. 18 个业务域逐域支撑矩阵

本表逐项对应父计划第 3 节的 18 个业务域；Core 只提供通用投递能力，不创建领域 DTO。

| 域 | 典型场景与 Core 原语 | 顺序/背压/可靠性边界 |
|---|---|---|
| 01 IDE 基础交互 | Click/Focus/Navigation/Window/Tab 等跨模块事实使用 Topic + Scope；局部交互留 callback | 高频 Hover/Resize/Selection 状态可 StateFlow/conflate；Confirm/Action 事实不可误当状态 |
| 02 Editor | Insert/Delete/Replace/BatchChange/TransactionCommitted 使用有序专用流基础；Cursor/Viewport 用状态流 | Document 内容顺序与 EditorInstance 视图状态分开；Journal/resync 归 Editor |
| 03 File/Directory/FileTree/Workspace | File/Directory/Watcher/Workspace/FileOperation 通知使用 Topic/Scope；FileTree 当前状态用 StateFlow | 大目录刷新走分页/增量；外部修改冲突与重连策略由 Editor/业务 owner |
| 04 Project/Module/Gradle/Build | Project/Module/Sync/Build/Task 事件用 scoped topic；progress 可有界流 | Task terminal outcome 不得被 lossy overflow 丢弃；真实进程取消归业务执行器 |
| 05 Terminal/Shell/ADB/Fastboot | Session/Command 事实用 Topic；stdout/stderr/output chunk 使用 Channel/有界流 | chunk 按批次、容量与慢消费者策略显式；退出终态保留；PTY 和设备连接归业务 owner |
| 06 Debugger/Profiler/Runtime/Inspection | Debugger 状态、Crash/Exception、Inspection 结果使用 Topic/State；sample 可批量流 | 高频采样可采样/聚合；关键 crash/failure 不可静默丢弃 |
| 07 Network/HTTP/WebSocket | Request/Transfer/Connectivity 事件用 Topic/State；requestId/correlation 只提供标识基础 | timeout/retry/auth/network transport 归 Runtime/网络业务；敏感 header 不进入 Core |
| 08 Database/Storage/Cache/Persistence | transaction outcome、storage availability、cache invalidation 事件用 Topic/State | Core 不提供事务、持久化、snapshot 或跨重启恢复 |
| 09 Settings/Configuration/Theme | 当前设置 StateFlow；PreferenceChanged/ThemeChanged 作为事实通知 | State 允许相等值合并；Repository 是权威存储 |
| 10 Plugin/Extension/Service/Provider | Plugin/Extension/Capability 生命周期用 scoped Topic；SubscriptionHandle 提供可释放资源句柄 | classloader 清理与插件卸载由 Runtime/Diagnostics 负责；Core registry 不永久持有插件对象 |
| 11 LSP/Language Server | request/result 的关联 ID、取消传播原语；诊断/semantic token 状态 | documentVersion/stale response gate 归 Editor/LSP owner；Core 不实现 LSP |
| 12 Git/VCS | Repository scope、operation topic、状态快照 | 同一仓库隔离；merge conflict/remote 操作与幂等归 Git owner |
| 13 Search/Index/Symbol/Workspace Scan | Search/Index progress 使用有界流；结果增量可按分页/句柄交付 | 大型索引不作为单事件 payload；取消/分页归 Search owner |
| 14 AI/Conversation/Agent/Tool | conversation scope、token chunk 流、approval/terminal facts | chunk batching 与 UI collector 速度策略明确；Agent/Tool 执行和审批安全归业务层 |
| 15 Notification/Permission/Auth/Security | 通知/权限/认证/安全事实可类型化投递；State 表示当前状态 | 密码/token/private key 不得进入 payload；权限判断不能由 Topic/Scope 代替 |
| 16 Preview/WebView/Design/Layout | Preview instance scope；布局当前状态可 StateFlow | Layout 高频变化允许合并；WebView 和渲染对象不得进入 Core |
| 17 Application/Lifecycle/Resource | 订阅句柄、scope close/cancel、State stream 基础 | Core 不自动识别 Activity/Process lifecycle；Android adapter 负责 |
| 18 Collaboration/Remote/Sync | remote/session/document scope、sequence 基础 | 不承诺 CRDT/OT、网络顺序或跨进程可靠传输；协作算法归 Editor/业务 owner |

## 4. Flow 原语选型及策略合同

| 父计划原语 | 适用位置 | Core 的约束 |
|---|---|---|
| SharedFlow | 多订阅者广播 | 共享缓冲语义，不是每个消费者独立队列；不持久化 |
| StateFlow | 当前状态 | 原子 set/update/CAS；相等值合并；不承诺每个中间状态 |
| Channel | 单消费者竞争工作队列 | FIFO、容量、close drain、cancel discard、undelivered 语义明确 |
| callbackFlow | 外部 callback | 不在 Core 内提供 Android callback；adapter 用 awaitClose 配对注销 |
| combine / merge | 派生/多源组合 | 优先原生 Flow operator；不重复封装、不暗示全局顺序 |
| flatMapLatest | 最新请求 | 取消旧请求并传播取消；适用于可替代的查询/分析，不适用不可逆命令 |
| conflate | 可合并状态 | 不适用于 Editor delta、Terminal 必须保留的输出和命令终态 |
| debounce | 输入/搜索触发 | 不适用于必须逐条保留的操作事实 |
| buffer | 有界队列 | 明确容量、共享范围、overflow 和资源成本 |

溢出/背压策略必须分开建模：
- SUSPEND：生产者等待容量；
- DROP_OLDEST / DROP_LATEST：明确记录损失，仅用于业务允许丢失的数据；
- CONFLATE：仅保留最新状态；
- REJECT：立即拒绝并返回明确原因；
- RESYNC：检测 sequence/version gap 后由 Editor/业务恢复器获取 snapshot；它不是 Flow 的 overflow 常量。

可靠性声明严格区分 Ephemeral、State、Ordered、Durable、Acknowledged、Replayable。当前 Core 的内存流只可声明实际实现的 in-process 语义；Durable/ACK/Replay 必须由真实 storage/protocol owner 提供。

## 5. Scope、身份和元数据

Scope 层级遵循父计划：Application → Workspace → Project → Document → EditorInstance，以及 TerminalSession、Build/Task、DebugSession、Plugin/LanguageServer 等兄弟子域。

- EventId：单个事件实例身份。
- CorrelationId：同一业务操作关联。
- CausationId：上游原因事件。
- ScopeId：隔离范围。
- EventSequence：topic/scope partition 投递序列；不是领域版本。
- EventVersion：领域状态 revision；不是 sequence 或 schemaVersion。
- schemaVersion：契约 schema 版本。
- EventOrigin/source：非敏感来源标识。
- timestamp：wall-clock 事件时间；性能耗时使用 monotonic clock，不混用。

Core 负责类型和校验，不把 Scope 当 ACL；不持有 Activity/View/Context、文档正文、Token、密码、私钥或任意大对象。

## 6. 目标源码地图与现有实现核验

以父计划第 7.1 节为基准，当前 Core 已有下列主要包（文件状态应与实际分支源码和 CI 再核验，不因文档列出就推断完成）：

```text
flow-event-core/src/main/kotlin/com/zerostudio/idea/flow/event/core/
├── api/          Event.kt, EventPublisher.kt, EventSubscriber.kt,
│                 EventStream.kt, EventTopic.kt, EventSubscription.kt,
│                 ScopedEventBus.kt
├── model/        EventEnvelope.kt, EventMetadata.kt, EventId.kt,
│                 EventIdentity.kt, EventSequence.kt, EventVersion.kt,
│                 EventOrigin.kt
├── scope/        EventScope.kt, EventScopeId.kt, EventScopeType.kt,
│                 EventScopeMatcher.kt
├── stream/       SharedEventStream.kt, StateEventStream.kt,
│                 ChannelEventStream.kt, EventStreamConfig.kt,
│                 EventStreamFactory.kt, StreamEmissionResult.kt
├── delivery/     DeliveryMode.kt, DeliveryResult.kt, BufferPolicy.kt,
│                 OverflowPolicy.kt, BackpressurePolicy.kt,
│                 ReliabilityLevel.kt, EventDeliveryOptions.kt
├── dispatch/     EventDispatcher.kt, EventDispatchers.kt,
│                 EventDispatchResult.kt
├── subscription/ SubscriptionHandle.kt, SubscriptionOptions.kt,
│                 ManagedFlowSubscription.kt, SubscriptionRegistry.kt
├── error/        EventErrorHandler.kt, EventDeliveryException.kt,
│                 SubscriberFailure.kt
├── util/         FlowExtensions.kt, EventValidation.kt
└── internal/     InMemoryEventBus.kt  # publisher leases, scope-safe sequence reclamation
```

父计划 14.3 的候选增补（不是现有 API 声明）：
```text
api/        EventRequest.kt, EventPublisherCapabilities.kt
model/      EventTraceContext.kt
delivery/   PartitionOrdering.kt, EventPriority.kt
error/      EventTimeoutException.kt
internal/   ReentrantPublishGuard.kt
```
仅在 API 审查、真实调用场景和测试支持后实施；不能为了源码地图强行新增类。

## 7. 与其他七模块协作

- Contracts：使用 Core 稳定 Event/Topic/ID；业务含义由 Contracts 定义。
- Android：使用 Core stream/subscription；Lifecycle 和 callback 注册释放由 Android 负责。
- Editor：使用 Core 的底层有序流能力；revision、transaction、Journal、resync 由 Editor 负责。
- Runtime：组装 Hub/Domain/Scope，管理所有权和请求生命周期；不复制 Core bus。
- Testing：测试 Core 真实语义，Fake 不得比生产实现更宽松。
- Benchmark：测 admission、receipt、fan-out、背压、取消和分区生命周期；receipt 不等于 handler completion。
- Diagnostics：通过非阻塞 observer/snapshot SPI 观察，不反向发布递归事件。

## 8. 开发阶段与验收

P1.1 API/identity/schema/scope 语义核验；P1.2 Shared/State/Channel 行为与缓冲合同；P1.3 多 publisher、register/unregister、multi-partition、close/cancel race；P1.4 scope/partition/subscription 资源释放；P1.5 error/cancellation、Java interop、API surface 和依赖检查；P1.6 exact-head CI；P1.7 JMH 原始数据与长时 heap retention 独立验收。

测试矩阵必须覆盖 0/1/100/1000 subscribers、重复订阅/发布、并发发布、顺序/缺口/乱序、慢消费者、满缓冲、策略边界、取消/异常、close、父 scope 取消、事件循环、递归发布、插件 classloader 引用释放。禁止用固定 sleep 作为并发屏障。

**状态门禁：** Core exact-head compile/test/check 通过只证明对应任务；JMH 未运行不能宣称性能提升；Android 生命周期、Durable/ACK/IPC、业务事件迁移均不属于 Core 的完成声明。


## 9. 批量订阅注册与生命周期（P1 Core 扩展）

### 9.1 生产场景与边界

插件启用、Runtime Domain 启动和多组件 feature activation 可能在同一生命周期边界一次安装多条 topic/scope subscription。逐条调用 `register` 会为每条注册分别复制并发布完整路由快照；逐条关闭也会重复执行相同的全量快照重建。批量 API 将该写入成本收敛为一次批次校验、一次索引修改和一次快照发布。

该能力只优化 Registry 写路径，不改变读路径：
- `registerAll` 在 writer lock 内先校验整批 topic/scope topology；任一冲突时不修改 registry。
- 所有条目通过校验后才分配 registration identity、更新 bucket/topology reference count，并只发布一次 immutable routing snapshot。
- 返回的 `SubscriptionRegistrationGroup` 是单一幂等 owner lease；`close` 在一个 writer lock 临界区移除所有成员，并只发布一次新快照。
- 正在遍历旧 snapshot 的 dispatch 可以完成旧快照中的回调；close 返回后开始的 dispatch 不再看到已移除条目。
- 单条注册仍使用原 `register` API；不为少量订阅强制构建批次。

### 9.2 新增源码

- `subscription/SubscriptionSpec.kt`：topic、scope、matching mode 与 registry value 的不可变注册规格。
- `subscription/SubscriptionRegistrationGroup.kt`：批次注册的幂等关闭句柄；关闭后释放批次闭包引用。
- `SubscriptionRegistry.registerAll`：整批拓扑预检、单次快照发布；`removeAll` 通过单次快照发布完成批量注销。

### 9.3 验收测试与性能基准

- 同一批次包含 exact 与 descendant scopes 时，dispatch 次序和原始 registry 规则一致。
- 当前 registry 或同一批次内出现 scope identity topology 冲突时，整批失败且无部分注册。
- 1,024 条注册在一个完整快照中可见，关闭组句柄后全部不可见。
- 空批次返回可幂等关闭的 no-op lease。
- `SubscriptionRegistryBenchmark.registerBatchAndUnregister` 与单条 `registerAndUnregister` 对照；规格对象在 JMH trial setup 预构建，不将 fixture allocation 混入测量。
- JMH 原始数据仍须通过手动 workflow 采集；源码和 CI 通过不等同于性能提升。

## 10. 组合 Flow 的托管订阅生命周期

### 10.1 生产场景与语义

当同一个 owner 需要处理多个 cold event Flow 时，调用方可以先用标准 Flow operators 组合输入，再通过 `Flow<EventEnvelope<T>>.subscribeIn` 创建一个托管订阅。组合后的上游只由一个 Subscription Job 收集，并共享一个 `SubscriptionHandle`，避免为每条源 Flow 重复创建订阅句柄和 owner 子 Job。

该 API 不会擅自启动额外 dispatcher、buffer 或 detached Job。顺序、缓冲、背压、取消及流操作符的语义由调用方组合的 Flow 决定；handler/filter 在该托管 collector 中顺序执行。owner 必须携带 Job；Lazy start、失败报告、Supervisor 隔离和取消传播与现有 bus `subscribeIn` 完全一致。

它不替代批量 Registry 写入 API，也不改变底层 bus 每个 topic/scope partition 的独立缓冲和生命周期。对单条 bus topic 订阅，继续使用 `EventSubscriber.subscribeIn` 或 `ScopedEventBus.subscribeIn`。

### 10.2 源码与验收

- `subscription/ManagedFlowSubscription.kt`：提供无 options 与显式 options 两种 cold Flow 托管收集入口；bus-level subscription wrappers 复用同一 lifecycle/failure implementation。
- `ManagedFlowSubscriptionTest.kt`：验证 Lazy 创建不收集、显式 start 只启动一次、filter 与顺序语义、owner cancellation 传递至上游并完成 handle。
- 本 API 降低多输入组合时独立托管 Jobs/handles 的数量，但没有基准数据前不宣称吞吐、分配或延迟提升。
- 对该 API 的生命周期性能比较留待 Core 模块验收后，在独立 Benchmark Gradle 模块中按模块顺序实现。


### Branch-only source map additions (feat/flow-event-production)

Production additions:
- `subscription/SubscriptionSpec.kt`
- `subscription/SubscriptionRegistrationGroup.kt`
- `SubscriptionRegistry.registerAll` / `removeAll` in `subscription/SubscriptionRegistry.kt`

Test addition:
- `SubscriptionRegistryBatchTest.kt`：批量注册整批拓扑预检、无部分 mutation、exact/descendant 顺序、1,024 条注册、幂等 group close，以及 close 与已捕获 immutable snapshot 并发时的稳定遍历。

Benchmark addition:
- `SubscriptionRegistryBenchmark.registerBatchAndUnregister` compares batch snapshot publication/removal with the existing single-entry lifecycle at 1/8/32/128 entries.


## 10. In-flight publisher ownership and scope sequence reclamation

A publisher lease is acquired for each matching partition only while the partition is still the
current live stream in the bus. The lease covers mutex wait, bounded-buffer suspension, admission,
rejection and cancellation cleanup. It is released in a finally block on every path.

- InMemoryEventBus.activePublisherCount(scopeId) reports in-flight publishers for one
  subscription scope. It is a lifecycle diagnostic only; it is not an admission receipt or handler
  acknowledgement.
- releaseScope(scopeId) returns false while an upstream collection, in-flight publisher or live
  partition still owns that scope. This prevents a publisher that captured an older immutable
  Registry snapshot from recreating sequence state after the scope owner reclaimed it.
- A stale immutable Registry snapshot cannot publish through an evicted partition: the bus checks
  the current topic/scope/mode stream identity before acquiring the publisher lease.
- InMemoryEventBusPublisherLeaseTest.kt covers suspending backpressure, contention, cancellation,
  and scope-local accounting. Partition lifecycle fixtures assert publisher leases return to zero.
- These checks establish lifecycle accounting and reclamation correctness; they do not replace
  JMH throughput/latency measurements or long-duration heap-retention profiling.


## 11. Publisher lease regression source-map additions (2026-12-14)

Five independently scoped Core tests have been added:
- `internal/InMemoryEventBusCloseLeaseTest.kt`: bus close unblocks the suspended publisher as `Rejected(CLOSED)`, and scope publisher/upstream/partition accounting drains.
- `internal/InMemoryEventBusScopeReleaseTest.kt`: release is refused while a live collector partition exists and succeeds idempotently after final teardown.
- `internal/InMemoryEventBusSequenceReclamationTest.kt`: retained sequence survives idle partition eviction and resets only after explicit owner release.
- `internal/InMemoryEventBusTryPublishLeaseTest.kt`: successful non-suspending admission releases its lease synchronously while sequence state remains retained until release.
- `internal/InMemoryEventBusTryPublishBackpressureLeaseTest.kt`: bounded-buffer rejection returns `BUFFER_FULL` and does not retain a publisher lease.

These test sources remain unverified until exact-head CI completes. They do not close JMH, long-duration heap-retention, Android device, or legacy EventBus P0 gates.


## 12. Core error-boundary regression source-map additions (2026-12-14)

- `error/SubscriberFailureTest.kt`: verifies metadata/event identity copying, payload-free field shape, original exception retention, cancellation classification, and constructor validation.
- `error/EventDeliveryExceptionTest.kt`: verifies stable topic/event/scope identity in the wrapper and original exception cause chaining.
- `error/EventErrorHandlerTest.kt`: verifies exact failure-record delivery and propagation of reporter exceptions and cancellation.

The three tests are present in the PR branch source tree. Their execution status is determined only by the corrected exact-head CI run; the earlier #769 success predates these changes.


## 13. Caller cancellation versus bus-close race test

- `internal/InMemoryEventBusCallerCancellationCloseRaceTest.kt` verifies that a caller-cancelled publisher remains cancelled when bus close follows the cancellation request, and that the scope publisher lease returns to zero.
- This test has not yet passed exact-head CI.


## 14. Scope-owned lifecycle indexes (2026-12-14, PR #636)

### Production source change

- `internal/InMemoryEventBus.kt` now maintains `activePartitionsByScope` alongside the canonical `streams` map. Partition creation increments the owner count; final collector eviction decrements it; bus close clears the index atomically with the stream map.
- `activePartitionCount(scopeId)` exposes the number of live topic/scope/mode partitions owned by one scope. The existing global property and method remain unchanged.
- `sequenceKeysByScope` indexes every retained `TopicScopeKey` by owner scope. Successful suspending and non-suspending admissions update the canonical sequence map and its reverse index under the same bus lock.
- `retainedSequenceCount(scopeId)` exposes owner-local retained sequence state. `releaseScope` now removes only the selected owner's keys rather than scanning all keys belonging to unrelated scopes.
- The reverse indexes are diagnostics/lifecycle accelerators, not alternate sources of event delivery truth. `streams` and `sequenceCounters` remain canonical; all index mutations occur under the existing bus lock.

### Source map additions

- Modified production: `flow-event-core/src/main/kotlin/com/zerostudio/idea/flow/event/core/internal/InMemoryEventBus.kt`.
- Added tests:
  - `internal/InMemoryEventBusScopeIndexTest.kt` — independent counts for exact/descendant partitions and unrelated scopes.
  - `internal/InMemoryEventBusSequenceIndexTest.kt` — release of one scope does not remove another scope's retained sequence keys.
  - `internal/InMemoryEventBusScopeIndexStressTest.kt` — 48 scopes / 96 partitions with deterministic owner teardown.
  - `internal/InMemoryEventBusSequenceIndexStressTest.kt` — 24 scopes / 96 topic partitions with per-owner sequence reclamation.
  - `internal/InMemoryEventBusIndexCloseTest.kt` — bus shutdown clears both reverse indexes and canonical retained state.

### Acceptance boundary

- The tests assert counts and cleanup against the public bus lifecycle diagnostics; they do not assert throughput or allocation improvements.
- Exact-head Core test/check and complete Flow Event module verification are required before marking this batch CI_VERIFIED.
- JMH must separately compare releaseScope cost across unrelated retained scopes, and heap-retention profiling must verify the reverse index does not retain released ScopeIds or TopicScopeKeys.


## 15. Exact-head benchmark fixture hardening (2026-12-14, PR #636)

- The previous exact-head Flow Event runs on `122dffff16a30c03f8eb54ac75c4a6e349d3817a` completed with four failures in `:flow-event:flow-event-benchmark:test`. The job summary exposed fixture setup/stress and scope-release teardown stack locations but not assertion messages; this plan records the observed failure without claiming an unverified root cause.
- Backpressure fixture gates the first downstream handler, uses non-suspending `tryPublish` calls to discover the actual SharedFlow/channelFlow saturation boundary (`BUFFER_FULL`), and only then starts the publisher whose suspension/close/cancellation is measured. It does not assume a fixed number of in-flight events. Receipt validation includes all admitted event IDs.
- Scope-release benchmark fixture waits for global upstream collection quiescence and owner-local partition/publisher lease quiescence before calling `releaseScope` or reusing a target owner. Teardown drains owners before validating canonical sequence counts and closing the bus.
- Benchmark source map includes `ScopeReleaseBenchmarkSupportTest.kt`, `ScopeReleaseBenchmarkSupportStressTest.kt` (128 background scopes × 16 target keys and repeated invocation reclamation), and `BenchmarkFixtureTestSupport.kt`, which preserves primary failures while suppressing cleanup failures.
- This is fixture correctness coverage, not a Core throughput or memory-retention result. Exact-head CI is pending; JMH raw JSON and long-duration heap profiling remain required.


## Optional Core diagnostics capability — 2026-12-18

Core exposes `CoreEventBusDiagnostics` as an optional public capability. Implementations accept a bounded, unique collection of ScopeIds as input-only aggregation keys and return aggregate active-upstream, active-partition, retained-sequence and active-publisher counters. The current InMemoryEventBus implementation does not return ScopeIds or retain the caller's collection.

These counters are independent best-effort reads. They are not SharedFlow buffer occupancy, per-topic queue depth, delivery receipt, processing acknowledgement, admission control, synchronization or authorization. Runtime may adapt them for diagnostics only. A future Core backend that cannot provide the capability must omit it rather than fabricate values. No Core test source or test plan was added in this documentation increment.


---

## 2026-12-19 Core architecture v2 — supersedes the legacy source map

本节以 2026-12-19 新版《ZeroStudio Flow Event Core — 完整开发计划与源码文件地图》为准，覆盖并逐步替换本文早期的旧源码地图。旧文档中 `EventIdentity.kt`、旧的候选文件路径和 46/37 文件基线均仅保留历史意义。

### 新版边界与实现状态

- Gradle：`:flow-event:flow-event-core`；纯 Kotlin/JVM；唯一生产依赖为 `api(libs.kotlinx.coroutines.core)`；测试依赖 JUnit。
- 禁止 Android/Compose、Contracts、Runtime、Editor、持久化、数据库、网络、日志框架、反射/DI 依赖。
- Admission、Receipt、Processing、Durable ACK 四阶段严格分离；Core 的内存实现不承诺 Durable、ACK、自动重试、跨进程或 exactly-once。
- 三种基础语义 Shared / State / Channel 已有；新增 LossySampledEventStream 显式统计 undelivered/drop，并由 EventStreamFactory 做策略校验。
- 新增 MonotonicClock、chunkedBySizeOrTime、throttleFirst、throttleLatest、sampleWithClock/sampleLatest、debounceWithClock；均为冷流组合，不用 withContext 切换上游发射上下文。
- 新增 EventDeduplicator 与 distinctByEventId 有界滑窗；新增 ReentrantPublishGuard CoroutineContext.Element，并接入 InMemoryEventBus 的 suspend publish 路径。
- 新增 EventTraceContext、EventPublisherCapabilities、独立 CorrelationId/CausationId/ScopeId 文件；删除合并的 EventIdentity.kt。
- EventSubscription 已将 invokeOnCompletion 纳入公共句柄契约；EventDispatcher 支持显式 CoroutineContext，但拒绝替换调用者 Job。
- InMemoryEventBus 暴露 per-partition ORDERED 能力声明与 aggregate backpressure rejection 计数；Durable/ACK/replay 仍明确不支持。

### 新版目标源码地图（本轮已落盘部分）

```text
api/          Event.kt, EventTopic.kt, EventPublisher.kt, EventSubscriber.kt,
              EventStream.kt, EventSubscription.kt, ScopedEventBus.kt,
              EventPublisherCapabilities.kt, CoreEventBusDiagnostics.kt
model/        EventId.kt, EventSequence.kt, EventVersion.kt, CorrelationId.kt,
              CausationId.kt, ScopeId.kt, EventOrigin.kt, EventMetadata.kt,
              EventEnvelope.kt, EventTraceContext.kt
scope/        EventScopeType.kt, EventScopeId.kt, EventScope.kt, EventScopeMatcher.kt
delivery/     DeliveryMode.kt, ReliabilityLevel.kt, BufferPolicy.kt, OverflowPolicy.kt,
              BackpressurePolicy.kt, DeliveryResult.kt, EventDeliveryOptions.kt,
              StreamEmissionResult.kt
dispatch/     EventDispatcher.kt, EventDispatchResult.kt, EventDispatchers.kt
error/        SubscriberFailure.kt, EventDeliveryException.kt, EventErrorHandler.kt,
              EventReentrantPublishException.kt
stream/       EventStreamConfig.kt, SharedEventStream.kt, StateEventStream.kt,
              ChannelEventStream.kt, LossySampledEventStream.kt, EventStreamFactory.kt,
              FlowStreamOperators.kt
subscription/ SubscriptionOptions.kt, ManagedFlowSubscription.kt, SubscriptionHandle.kt,
              SubscriptionSpec.kt, SubscriptionRegistrationGroup.kt, SubscriptionRegistry.kt
guard/        ReentrantPublishGuard.kt
util/         EventValidation.kt, FlowExtensions.kt, MonotonicClock.kt, EventDeduplicator.kt
internal/     InMemoryEventBus.kt
```

### 当前验收状态（不等同于 Accepted）

- 本轮新增和拆分的生产源码预计为 57 个 Kotlin 文件；测试源码预计为 44 个 Kotlin 文件。计数需在最终 Git Tree 审核后锁定。
- 已新增测试覆盖 EventTraceContext、EventPublisherCapabilities、ReentrantPublishGuard、LossySampledEventStream、FlowStreamOperators、EventDeduplicator、ID/Sequence 与 Metadata/Origin。
- 已扩展 Dispatcher context、Subscription completion callback、Java-style EventTopic factory、diagnostics backpressure rejection 测试。
- exact-head `:flow-event:flow-event-core:test :flow-event:flow-event-core:check` 尚未取得完整通过证据；当前分支 CI 正在/等待验证。没有将源码落盘状态标记为 Accepted。
- 仍需完成剩余旧生产文件逐项审查与重构、所有测试文件地图同步、无 Java CancellationException / 无 GlobalScope 静态扫描、依赖图审查、exact-head CI、长时并发/回收验收和 JMH 原始 JSON/GC 归档。


**补充重构（2026-12-19）**：`StreamEmissionResult.kt` 已归位到 `delivery/`，不再放在 `stream/`；`LossySampledEventStream` 强制要求 `onDropped` 回调，并在 overflow/cancel 的每个 undelivered element 上更新饱和计数；`ManagedFlowSubscription` 增加 SharedFlow/StateFlow 专用 `onSubscriptionReady` overload，回调在订阅真正注册后执行。`FlowStreamOperators` 的 channelFlow 输出显式使用 rendezvous buffer，避免隐藏的默认缓冲改变背压。
