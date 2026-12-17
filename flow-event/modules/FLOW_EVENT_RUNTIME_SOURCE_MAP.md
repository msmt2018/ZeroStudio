# Flow Event Runtime — 源码文件地图

> 本文件只记录文件位置、当前存在情况、职责和关联测试。开发规范见 [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./FLOW_EVENT_RUNTIME_MODULE_PLAN.md)。
>
> Repository: msmt2018/ZeroStudio
> Module: :flow-event:flow-event-runtime
> Package: com.zerostudio.idea.flow.event.runtime
> Baseline: PR #644 branch `docs/flow-event-editor-mainline-audit`; base main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`; audited PR head `8859814c8abf0399d07e5ae2878c118e9eecf63e`（2026-12-15）
>
> 状态标记：
> - [x] 文件存在于 PR base/main。
> - [branch] 文件仅存在于当前 PR 分支，尚未进入 main。
> - [test] 测试源码存在，不代表正式执行通过。
> - [~] 文件存在但仍处于兼容/过渡状态。
> - [+] 规划候选文件，当前不存在；不得当作已实现。

## 1. 模块位置与依赖

```text
flow-event/
├── flow-event-core/
├── flow-event-contracts/
├── flow-event-runtime/       # 本文件
├── flow-event-android/
└── modules/
    ├── FLOW_EVENT_RUNTIME_MODULE_PLAN.md
    └── FLOW_EVENT_RUNTIME_SOURCE_MAP.md
```

Runtime 当前 Gradle 配置：
- java-library
- Kotlin JVM plugin
- shared Java toolchain
- api(project(":flow-event:flow-event-core"))
- api(project(":flow-event:flow-event-contracts"))
- JUnit testImplementation

不包含 Android / Compose 依赖。

## 2. Runtime 当前生产源码树

PR base/main 的 Git tree 中有 35 个生产 Kotlin 文件；本 PR 当前增加 8 个 Runtime 生产文件（3 个 Health Snapshot + 5 个 Startup Transaction），分支合计 52 个生产 Kotlin 文件：

```text
flow-event-runtime/
├── build.gradle.kts
└── src/main/kotlin/com/zerostudio/idea/flow/event/runtime/
    ├── ApplicationEventRuntime.kt
    ├── hub/
    │   ├── EventHubConfig.kt
    │   ├── EventHubId.kt
    │   ├── EventHubRegistry.kt
    │   ├── EventHubRegistryHealthSnapshot.kt # [branch]
    │   ├── EventHubRegistryState.kt
    │   ├── FlowEventHub.kt
    │   ├── HubHealthSnapshot.kt          # [branch]
    │   ├── FlowEventHubFactory.kt
    │   └── HubState.kt
    ├── domain/
    │   ├── DomainHealthSnapshot.kt       # [branch]
    │   ├── DomainState.kt
    │   └── EventDomain.kt
    ├── internal/
    │   └── JobOwnership.kt
    ├── operation/
    │   ├── OperationHandle.kt
    │   ├── OperationLifecycleRegistry.kt
    │   ├── OperationOutcome.kt
    │   ├── OperationRegistryState.kt
    │   ├── OperationSnapshot.kt
    │   └── OperationState.kt
    ├── request/
    │   ├── MonotonicClock.kt
    │   ├── PendingRequest.kt
    │   ├── PendingRequestRegistry.kt
    │   ├── RequestResult.kt
    │   ├── RequestSnapshot.kt
    │   └── RequestState.kt
    ├── resource/
    │   ├── ResourceLease.kt
    │   ├── ResourceLeaseRegistry.kt
    │   └── ResourceLeaseState.kt
    ├── scope/
    │   ├── AccountScopeManager.kt
    │   ├── DocumentScopeManager.kt
    │   ├── FileScopeManager.kt
    │   ├── ProjectScopeManager.kt
    │   ├── ScopeLifecycleManager.kt
    │   ├── SessionScopeManager.kt
    │   ├── WindowScopeManager.kt
    │   └── WorkspaceScopeManager.kt
    └── subscription/
        └── SubscriptionGroup.kt
```

## 3. 文件职责表

### 3.1 Root / Hub

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| ApplicationEventRuntime.kt | 应用 root Hub/Domain 接入；并发首次创建复用 application Domain；显式关闭委托；暴露 Hub health snapshot | [x] 不接管 Hilt parent scope |
| hub/EventHubConfig.kt | Hub 的 bus、parent scope、shutdown/release adapters 配置 | [x] |
| hub/EventHubId.kt | Hub 稳定身份值 | [x] |
| hub/FlowEventHub.kt | Hub 生命周期、Domain 创建、close 协调 | [x] |
| hub/FlowEventHubFactory.kt | 显式创建 Hub 的 factory | [x] |
| hub/EventHubRegistry.kt | Hub 注册、重复 ID 防护、并发 close、逆序关闭及失败聚合；暴露 registry health snapshot | [x] + PR modification |
| hub/HubState.kt | Hub 生命周期状态 | [x] |
| hub/EventHubRegistryState.kt | Registry 生命周期状态 | [x] |
| hub/EventHubRegistryHealthSnapshot.kt | 不含事件 payload 的 registry/hub 聚合健康快照 | [branch] 本 PR 新增 |
| hub/HubHealthSnapshot.kt | Hub/domain 聚合健康快照与只读资源计数 | [branch] 本 PR 新增 |

### 3.2 Domain / Scope

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| domain/EventDomain.kt | Domain 的 typed publish/tryPublish/subscribe；scope 校验；operation/request/resource owner；有序 close；只读 health snapshot | [x] + PR modification |
| domain/DomainHealthSnapshot.kt | Domain scope、状态、publish/subscription/operation/request/lease 计数快照 | [branch] 本 PR 新增 |
| domain/DomainState.kt | Domain 生命周期状态 | [x] |
| scope/ScopeLifecycleManager.kt | 子 Scope 创建、lookup、串行关闭、逆序关闭子域、父取消清理 | [x] |
| scope/WorkspaceScopeManager.kt | Workspace 子域类型化管理 | [x] |
| scope/ProjectScopeManager.kt | Project 子域类型化管理 | [x] |
| scope/DocumentScopeManager.kt | Document 子域类型化管理 | [x] |
| scope/FileScopeManager.kt | File 子域类型化管理 | [x] |
| scope/AccountScopeManager.kt | Account 子域类型化管理 | [x] |
| scope/WindowScopeManager.kt | Window 子域类型化管理 | [x] |
| scope/SessionScopeManager.kt | Session 子域类型化管理 | [x] |

### 3.3 Subscription / Resource

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| subscription/SubscriptionGroup.kt | 订阅集合 owner；统一 cancel/cancelAndJoin 与 close | [x] |
| resource/ResourceLease.kt | 单个资源租约及幂等释放状态 | [x] |
| resource/ResourceLeaseRegistry.kt | Lease 登记、重复项处理、逆序释放、失败聚合 | [x] |
| resource/ResourceLeaseState.kt | Lease 生命周期状态 | [x] |
| internal/JobOwnership.kt | 判断/校验受管理 Job 的归属，保护自连接关闭路径 | [x] |

### 3.4 Operation

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| operation/OperationHandle.kt | 单个 worker 的状态快照、进度、取消、终态与 join | [x] |
| operation/OperationLifecycleRegistry.kt | Domain 级 operation 登记、唯一活动 ID、owner 校验和 close 清理 | [x] |
| operation/OperationOutcome.kt | Completed / Failed / Cancelled / Partial 等终态表达 | [x] |
| operation/OperationRegistryState.kt | Registry 生命周期状态 | [x] |
| operation/OperationSnapshot.kt | 不可变状态快照 | [x] |
| operation/OperationState.kt | Operation 状态枚举/状态类型 | [x] |

### 3.5 Request

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| request/MonotonicClock.kt | deadline 计算的可替换 monotonic clock | [x] |
| request/PendingRequest.kt | 单个 pending request 的结果、取消和 deadline 生命周期 | [x] |
| request/PendingRequestRegistry.kt | RequestId correlation、活动 ID 冲突、deadline、超时、取消和 late response 防护 | [x] |
| request/RequestResult.kt | request 结果模型 | [x] |
| request/RequestSnapshot.kt | request 不可变快照 | [x] |
| request/RequestState.kt | request 状态 | [x] |

### 3.6 Startup transaction

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| startup/RuntimeStartupState.kt | one-shot startup transaction 生命周期状态：NEW/STARTING/STARTED/ROLLING_BACK/ROLLED_BACK/ROLLBACK_FAILED/CANCELLED | [branch] |
| startup/RuntimeStartupCompensation.kt | 成功 startup step 返回的异步逆操作契约 | [branch] |
| startup/RuntimeStartupStep.kt | 带稳定 ID 的 startup action；明确失败步骤的部分资源必须自行清理 | [branch] |
| startup/RuntimeStartupException.kt | 保留原始 startup cause 与按逆序执行顺序排列的 rollback failure | [branch] |
| startup/RuntimeStartupTransaction.kt | 预检 step ID、顺序执行、登记补偿、NonCancellable 逆序回滚、聚合失败并保留取消语义 | [branch] 已接入 IDEApplication composition root；SOURCE / INTEGRATION，尚未 Accepted |

## 4. Runtime 测试源码树

当前 main 有 8 个 Runtime test source：

```text
src/test/kotlin/com/zerostudio/idea/flow/event/runtime/
├── ApplicationEventRuntimeTest.kt
├── FlowEventHubTest.kt
├── hub/
│   └── EventHubRegistryTest.kt
├── operation/
│   └── OperationLifecycleRegistryTest.kt
├── request/
│   └── PendingRequestRegistryTest.kt
├── resource/
│   └── ResourceLeaseRegistryTest.kt
├── scope/
│   └── ScopeLifecycleManagerTest.kt
└── subscription/
    └── SubscriptionGroupTest.kt
```

测试职责：
- ApplicationEventRuntimeTest：并发 application Domain 初始化、runtime 隔离和 close。
- FlowEventHubTest：Domain 生命周期、嵌套 scope、close race、父取消、自连接保护、tryPublish。
- EventHubRegistryTest：duplicate/post-close registration、并发 close、managed subscription self-close、failure aggregation。
- ScopeLifecycleManagerTest：typed nested scope、逆序释放、重复关闭、父关闭、self-join 保护。
- OperationLifecycleRegistryTest：worker owner、状态转换、进度单调、取消/join、缺失 outcome。
- PendingRequestRegistryTest：response、timeout、fake clock、owner deadline、caller cancellation、duplicate ID、transport cleanup failure、Domain close。
- ResourceLeaseRegistryTest：逆序、幂等、并发释放、重复登记、释放失败聚合。
- SubscriptionGroupTest：统一取消、幂等 close、close 后注册拒绝。

当前 8 个测试文件中共包含约 40 个测试方法；测试文件存在不等于已在当前 main exact-head 执行。

## 5. App composition-root integration

这些文件不属于 Runtime JVM module，但它们是当前 Runtime 真正接入 app 的边界，必须与 Runtime 源码地图一起追踪。

### 5.1 Production sources

| 文件 | 职责 | 状态 |
|---|---|---|
| core/app/.../flow/event/di/FlowEventRuntimeQualifier.kt | Application scope Hilt qualifier | [x] |
| core/app/.../flow/event/di/FlowEventRuntimeModule.kt | SingletonComponent 提供有界 InMemoryEventBus、application scope、ApplicationEventRuntime 和 ConnectivityMonitor | [x] |
| core/app/.../flow/event/settings/SettingsEventBridge.kt | Preference sink → Settings Topic；revision、bounded queue、overflow snapshot、subscription lifecycle | [x] |
| core/app/.../flow/event/settings/SettingsEventRevisionClock.kt | 进程内递增 ContractRevision 与事件构造 | [x] |
| core/app/.../flow/event/network/ConnectivityEventBridge.kt | ConnectivityMonitor → Network Topic；subscriber-first、StateFlow projection、bounded retry | [x] |
| core/common/.../managers/PreferenceFlowEventSink.java | value-free preference mutation sink interface | [x] |
| core/common/.../managers/PreferenceManager.java | 旧 EventBus 与新 Flow sink 并行通知 | [~] 兼容期 |
| core/app/.../app/IDEApplication.kt | application-scope RuntimeStartupTransaction；按序启动 Application Domain、Settings/Connectivity bridge；失败时逆序 cancel/join 并关闭 Runtime；Settings 消费与 preference re-read | [x] startup transaction 已接线；旧 EventBus 仍并行 |

### 5.2 App test sources

```text
core/app/src/test/java/com/zerostudio/idea/flow/event/
├── settings/
│   ├── SettingsEventRevisionClockTest.kt
│   └── SettingsEventBridgeTest.kt
└── network/
    └── ConnectivityEventBridgeTest.kt
```

- SettingsEventRevisionClockTest：单调 revision。
- SettingsEventBridgeTest：mutation 发布、sink detach、队列溢出 snapshot。
- ConnectivityEventBridgeTest：发布/订阅、StateFlow projection、平台 listener teardown、snapshot retry。
- 这些 app tests 尚未获得本次核对可确认的 exact-head Gradle/JUnit 通过证据。

## 6. 当前不存在的计划候选文件

以下属于计划能力，不是当前 main 文件。只有真实需求、owner 和验收条件明确后才新增。

| Package | 候选文件 | 创建前置条件 |
|---|---|---|
| hub/ | EventHubLifecycle.kt、EventHubShutdownCoordinator.kt | Hub lifecycle 复杂度需要独立抽象 |
| domain/ | EventDomainRegistry.kt、DomainCapabilities.kt | 多 Domain registry/capability 有真实消费者；DomainHealthSnapshot 已在本 PR 落地为只读观测 DTO |
| domain/ | EditorEventDomain.kt、ProjectEventDomain.kt、FileEventDomain.kt、TerminalEventDomain.kt、DebuggerEventDomain.kt、BuildEventDomain.kt | 真实业务 owner 需要薄 facade；不得复制执行逻辑 |
| subscription/ | SubscriptionManager.kt、SubscriptionDisposer.kt、SubscriptionOwnership.kt、SubscriptionPolicyResolver.kt | SubscriptionGroup 无法满足实际多 owner 场景 |
| operation/ | OperationCoordinator.kt | 跨 Domain operation coordination 有明确用例 |
| recovery/ | EventRecoveryManager.kt、StateResynchronizer.kt、ConsumerHealthMonitor.kt、RecoveryCheckpoint.kt、RetryPolicy.kt、IdempotencyCoordinator.kt | 有 authoritative snapshot/storage adapter 与明确恢复语义 |
| monitoring/ | EventDropCounter.kt、EventLatencyTracker.kt、EventMetrics.kt、EventMonitor.kt、EventTrace.kt、RuntimeEventFailureKind.kt、RuntimeEventKind.kt、RuntimeEventObservation.kt、RuntimeEventObserver.kt | [branch] 已实现固定维度计数、固定桶延迟直方图、有界 trace、脱敏 observer SPI；Diagnostics/周期采样仍未接入 |
| failure/ | RuntimeFailure.kt、ClosePhase.kt | 统一 Runtime failure taxonomy 或独立 close-phase 模型有明确需求时再创建；Startup rollback coordinator 已在 startup/ 包实现 |
| internal/ | DomainRegistryImpl.kt、ScopedEventHub.kt、RuntimeShutdown.kt | 内部拆分能减少复杂度且不泄漏公共 API |

## 7. 与其他模块边界

- Core：投递、Topic、Envelope、Scope 路由、subscription primitives。
- Contracts：业务事件类型、Topic、ID、revision、payload semantics。
- Android：Lifecycle/Compose/callback adapter。
- Editor：文档 transaction、revision、journal、高频 delta。
- App：Hilt composition root、具体业务 producer/consumer。
- Testing：deterministic test fixtures。
- Benchmark：JMH / throughput / latency / allocation。
- Diagnostics：通过 observer SPI 观察，不进入业务 payload 和 Runtime 必需依赖。

## 8. 文件维护规则

1. 本地图列出 PR base/main 与当前 PR-only 文件；使用 [branch] 区分尚未进入 main 的新增文件，候选文件另列。
2. 新文件进入 main 后才从 [+] 移至 [x]。
3. [x] 只表示存在，不表示已通过测试或功能完整。
4. 业务接入状态按 producer、consumer、scope、lifecycle、privacy、tests 分别验收。
5. app bridge 文件虽然不属于 Runtime module，也必须同步维护。
6. Runtime plan 与 Contracts plan 的依赖关系变化时同步更新父计划。


> **Validation status (2026-12-15, current PR head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** IDEApplication composition-root wiring is present; it must not be interpreted as acceptance. The latest exact-head Actions set (runs `49507339187`, `49507339370`, `49507339212`, `49507339200`, `49507339433`) did not produce completed validation: the four validation workflows were cancelled and APK remained pending with no jobs. No BUILD / TEST pass is recorded. Startup readiness/failure boundaries and R8 fault-injection evidence remain open.

## 9. Current implementation gate

- Runtime production inventory: 43 Kotlin files on PR #644 (35 base + 8 branch-only); no Runtime test source was added in this tranche.
- R8: startup transaction source exists and is wired to `IDEApplication`; mark SOURCE / INTEGRATION only, not Accepted.
- R9: payload-free on-demand snapshots plus optional bounded observer/metrics/trace/drop/latency implementation exist on this branch; periodic sampling and Diagnostics integration remain unimplemented.
- Exact-head verification: pending. Runs cancelled/pending are not successful build evidence.
- Next production work must update this map and the module/parent plans in the same tranche; test-source planning remains gated.


## 10. PR #644 production audit checkpoint — 2026-12-16

Contracts module declaration-level KDoc coverage now spans all 18 aggregate domain event files; see `FLOW_EVENT_CONTRACTS_SOURCE_MAP.md` for the per-domain inventory. This does not imply runtime integration or Accepted status. Runtime source inventory and R8/R9 statuses remain as above: startup transaction wired to `IDEApplication` but not accepted; R9 on-demand payload-free snapshots only. Exact-head Actions currently report failures (Flow Event Core tests, Android adapter compile, Editor renderer compile, Editor core tests, APK Actions tests/build); validation evidence is not green. Test-source development remains blocked by the production source-map/plan gate.


## 11. Runtime bounded monitoring production increment — 2026-12-17 (PR #644)

Added nine production Kotlin files under `monitoring/`: a closeable per-Hub observer SPI, payload-free observation/failure models, fixed-cardinality metrics, a fixed-bucket latency histogram, bounded trace retention and saturating drop counters. The observer is opt-in, synchronously invoked, exception-isolated from event delivery, and closed by its owning Hub. `EventDomain` records publish/tryPublish/subscribe and owner-registration outcomes; Hub records domain creation/close and Hub shutdown. `HubHealthSnapshot` exposes the monitor snapshot only when the configured observer is the built-in `EventMonitor`, plus observer callback failure count.

The monitor stores no event payload, scope instance ID, correlation ID, exception object/message, URL, or business identifier. Metric cardinality is fixed by `RuntimeEventKind`; trace capacity is a hard constructor bound; latency uses six fixed buckets. This closes the first R9 observer/metrics/trace/drop/latency source slice, not periodic sampling, Core queue/backpressure observation, Diagnostics export, production tuning or R9 acceptance. No test source or test plan was added. Exact-head compilation remains unverified.

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.

## 12. App bridge documentation checkpoint — 2026-12-17

`SettingsEventBridge` documents the value-free PreferenceManager sink boundary and authoritative value re-read behavior. `ConnectivityEventBridge` documents the ConnectivityMonitor source and latest-state-only StateFlow projection. These are documentation clarifications and do not add producer/consumer integrations. R8 readiness/early-termination/failure/cancellation/Runtime-close acceptance remains open. R9 bounded observer/metrics/trace source exists but exact-head verification and Diagnostics integration remain open. No test source or test plan was added.
