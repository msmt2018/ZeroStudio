# Flow Event Runtime — 源码文件地图

> 本文件只记录文件位置、当前存在情况、职责和关联测试。开发规范见 [FLOW_EVENT_RUNTIME_MODULE_PLAN.md](./FLOW_EVENT_RUNTIME_MODULE_PLAN.md)。
>
> Repository: msmt2018/ZeroStudio
> Module: :flow-event:flow-event-runtime
> Package: com.zerostudio.idea.flow.event.runtime
> Baseline: PR #644 base/main HEAD `d40762ae98356eecf7f81cf79d2f54a6780157fb`; current branch status reconciled on 2026-12-18 in the final sections below.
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

PR base/main 的 Git tree 中有 35 个生产 Kotlin 文件；当前 PR 分支已增加 28 个 Runtime 生产文件（3 个 Health Snapshot + 5 个 Startup Transaction + 20 个 Monitoring），分支合计 63 个生产 Kotlin 文件。此数量为 2026-12-18 本轮权威清点，覆盖后续追加的 R9 诊断治理源码：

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
    ├── RuntimeIdentifierValidation.kt # [branch]
    └── JobOwnership.kt
    ├── monitoring/
    │   ├── ImmutableSnapshot.kt                 # [branch]
    │   ├── EventDropCounter.kt                  # [branch]
    │   ├── EventLatencyTracker.kt                # [branch]
    │   ├── EventMetrics.kt                       # [branch]
    │   ├── EventMonitor.kt                       # [branch]
    │   ├── EventTrace.kt                         # [branch]
    │   ├── RuntimeEventFailureKind.kt            # [branch]
    │   ├── RuntimeEventKind.kt                   # [branch]
    │   ├── RuntimeEventObservation.kt             # [branch]
    │   ├── RuntimeEventObserver.kt                # [branch]
    │   └── RuntimeEventDeliveryOutcome.kt          # [branch]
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
| ApplicationEventRuntime.kt | 应用 root Hub/Domain 接入；并发首次创建复用 application Domain；显式关闭委托；暴露 Hub health snapshot 和 Hub-owned periodic sampling | [x] 不接管 Hilt parent scope |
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
| internal/RuntimeIdentifierValidation.kt | 统一校验 Runtime 自有 opaque ID：非空、最大 256 字符、无 ISO 控制字符，不做规范化 | [branch] |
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

### 3.7 Monitoring

| 文件 | 当前职责 | 状态/备注 |
|---|---|---|
| monitoring/EventDropCounter.kt | 饱和递增的丢弃/观察失败计数器 | [branch] |
| monitoring/EventLatencyTracker.kt | 固定桶、常量内存的延迟直方图与快照 | [branch] |
| monitoring/ImmutableSnapshot.kt | shared defensive unmodifiable collection snapshot helper | [branch] |
| monitoring/EventMetrics.kt | 按 RuntimeEventKind 固定维度聚合异常、耗时及 publish admission outcome 计数；snapshot 校验非负计数和耗时边界 | [branch] |
| monitoring/EventMonitor.kt | 可选、closeable、payload-free 的内置 Runtime observer；串行化 observation/snapshot/close | [branch] |
| monitoring/EventTrace.kt | 固定容量 trace；超限淘汰最旧记录并计数 | [branch] |
| monitoring/RuntimeEventFailureKind.kt | 不含 Throwable/message 的失败类别 | [branch] |
| monitoring/RuntimeEventKind.kt | 固定 cardinality 的 Runtime 操作维度 | [branch] |
| monitoring/RuntimeEventObservation.kt | payload-free 单次操作观测值 | [branch] |
| monitoring/RuntimeEventObserver.kt | per-Hub 同步 observer SPI 与 no-op 默认实现 | [branch] |
| monitoring/RuntimeEventDeliveryOutcome.kt | Fixed-cardinality publish admission result | [branch] |
| monitoring/PeriodicEventSampler.kt | Caller-owned Hub scope、串行周期采样、取消与失败隔离 | [branch] |
| monitoring/CoreQueueObserverAdapter.kt | bounded ScopeId 输入，聚合 Core lifecycle/publisher counters | [branch] |
| monitoring/DiagnosticsEventExporter.kt | consent-gated、allow-listed Runtime/Core diagnostics projection | [branch] |
| monitoring/DiagnosticsEventSnapshot.kt | 无 Topic/Scope ID、payload、trace、Throwable 的聚合导出 DTO | [branch] |
| monitoring/DiagnosticsEventSnapshotProvider.kt | 受策略控制的可选 monitor snapshot provider | [branch] |
| monitoring/DiagnosticsExportConsent.kt | 同步 consent read + export/revocation serialization port | [branch] |
| monitoring/DiagnosticsRetentionPolicy.kt | in-memory snapshot 数量和 monotonic age 上限 | [branch] |
| monitoring/DiagnosticsSamplingPolicy.kt | 30s–24h interval、默认 60s、Scope count 上限 | [branch] |
| monitoring/InMemoryDiagnosticsEventSink.kt | 仅进程内、有界、按时间清理的 diagnostics sink | [branch] |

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
| core/app/.../flow/event/di/FlowEventRuntimeModule.kt | SingletonComponent 提供有界 InMemoryEventBus、application scope、ApplicationEventRuntime、ConnectivityMonitor 与 consented Diagnostics graph | [x] R9 composition source wired |
| core/app/.../flow/event/settings/SettingsEventBridge.kt | Preference sink → Settings Topic；revision、bounded queue、overflow snapshot、subscription lifecycle | [x] |
| core/app/.../flow/event/settings/SettingsEventRevisionClock.kt | 进程内递增 ContractRevision 与事件构造 | [x] |
| core/app/.../flow/event/network/ConnectivityEventBridge.kt | ConnectivityMonitor → Network Topic；subscriber-first、StateFlow projection、bounded retry | [x] |
| core/app/.../flow/event/diagnostics/SharedPreferencesDiagnosticsExportConsent.kt | Default-off consent preference；序列化 export 与 revocation | [branch] |
| core/app/.../flow/event/diagnostics/ConsentAwareRuntimeEventObserver.kt | 仅 consent granted 时懒创建 EventMonitor；revoke 清除内存 trace/metrics | [branch] |
| core/app/.../flow/event/diagnostics/ApplicationDiagnosticsController.kt | 启动后 opt-in sampling、Core aggregate projection、revoke stop/join/clear | [branch] |
| core/common/.../managers/PreferenceFlowEventSink.java | value-free preference mutation sink interface | [x] |
| core/common/.../managers/PreferenceManager.java | 旧 EventBus 与新 Flow sink 并行通知 | [~] 兼容期 |
| core/app/.../app/IDEApplication.kt | application-scope RuntimeStartupTransaction；按序启动 Application Domain、Settings/Connectivity bridge；ready 后启动已同意的 Diagnostics sampler | [x] startup transaction 与 opt-in diagnostics start 已接线；旧 EventBus 仍并行 |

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
| monitoring/ | 20 个生产源码：observer/metrics/trace/latency、PeriodicEventSampler、CoreQueueObserverAdapter、consent/retention/policy、DiagnosticsEventSnapshot/Exporter/InMemory sink | [branch] SOURCE implemented；Settings UI consent consumer、device budget 与 exact-head acceptance 仍 open |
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


> **Validation status (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** the last complete Actions set is on older head `62fa6e1c5e06bab180f5076087c282ec242cfcd5`: Actions Core passed; Flow Event Core had 3 failing tests; Editor Core/Flow Event dependency resolution failed on Maven HTTP 429; Editor Renderer production compilation failed; APK compile and Actions unit tests failed. No Actions runs are associated with the current audit head, so no exact-head BUILD / TEST pass is recorded. R8 readiness/failure/rollback/close boundaries remain open; R9 source implementation is present but not Accepted.

## 9. Current implementation gate

- Runtime production inventory: 57 Kotlin files on PR #644 (35 base + 22 branch-only; Monitoring contains 14 production files); no Runtime test source was added.
- R8: startup transaction source exists and is wired to `IDEApplication`; mark SOURCE / INTEGRATION only, not Accepted.
- R9: payload-free snapshots, bounded observer/metrics/trace/drop/latency and publish-admission counters, caller-scope periodic sampling, optional Core aggregate diagnostics adapter and allow-listed Diagnostics exporter are SOURCE-present. Application composition-root ownership/wiring, retention/consent policy, cadence/callback budget and exact-head verification remain open.
- Exact-head verification: pending; no Actions run is associated with the latest verified head `688783684b31130eaf40953878a319fd98acab0e`. Runs cancelled/pending are not successful build evidence.
- Next production work must update this map and the module/parent plans in the same tranche; test-source planning remains gated.


## 10. PR #644 production audit checkpoint — 2026-12-16

Contracts module declaration-level KDoc coverage now spans all 18 aggregate domain event files; see `FLOW_EVENT_CONTRACTS_SOURCE_MAP.md` for the per-domain inventory. This does not imply runtime integration or Accepted status. Runtime source inventory and R8/R9 statuses remain as above: startup transaction wired to `IDEApplication` but not accepted; R9 on-demand payload-free snapshots only. Exact-head Actions currently report failures (Flow Event Core tests, Android adapter compile, Editor renderer compile, Editor core tests, APK Actions tests/build); validation evidence is not green. Test-source development remains blocked by the production source-map/plan gate.


## 11. Runtime bounded monitoring production increment — 2026-12-17 (PR #644)

Added nine production Kotlin files under `monitoring/`: a closeable per-Hub observer SPI, payload-free observation/failure models, fixed-cardinality metrics, a fixed-bucket latency histogram, bounded trace retention and saturating drop counters. The observer is opt-in, synchronously invoked, exception-isolated from event delivery, and closed by its owning Hub. `EventDomain` records publish/tryPublish/subscribe and owner-registration outcomes; Hub records domain creation/close and Hub shutdown. `HubHealthSnapshot` exposes the monitor snapshot only when the configured observer is the built-in `EventMonitor`, plus observer callback failure count.

The monitor stores no event payload, scope instance ID, correlation ID, exception object/message, URL, or business identifier. Metric cardinality is fixed by `RuntimeEventKind`; trace capacity is a hard constructor bound; latency uses six fixed buckets. This closes the first R9 observer/metrics/trace/drop/latency source slice, not periodic sampling, Core queue/backpressure observation, Diagnostics export, production tuning or R9 acceptance. No test source or test plan was added. Exact-head compilation remains unverified.

> **Public contract declaration documentation audit (2026-12-17, PR #644; audit reference head `8859814c8abf0399d07e5ae2878c118e9eecf63e`):** Added KDoc to all 18 domain `*Topics` objects and every public enum declaration, complementing existing public payload KDoc coverage. Added stable-identifier KDoc for the 32 common ID value classes and clarified the Settings/Connectivity app bridge ownership boundaries. This closes declaration-level documentation coverage only; it does not close per-field invariants, scope mapping, cadence/burst limits, payload bounds, privacy, compatibility, producer/consumer call sites, integration, tests, or acceptance. No test source or test plan was added.

## 12. App bridge documentation checkpoint — 2026-12-17

`SettingsEventBridge` documents the value-free PreferenceManager sink boundary and authoritative value re-read behavior. `ConnectivityEventBridge` documents the ConnectivityMonitor source and latest-state-only StateFlow projection. These are documentation clarifications and do not add producer/consumer integrations. R8 readiness/early-termination/failure/cancellation/Runtime-close acceptance remains open. R9 bounded observer/metrics/trace source exists but exact-head verification and Diagnostics integration remain open. No test source or test plan was added.


## 13. Runtime inventory reconciliation — 2026-12-17

The production tree and file table include all ten `monitoring/` files. Correct inventory is 53 production Kotlin files: 35 base + 18 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). Earlier statements of 43 files / 8 branch-only and R9 snapshot-only are historical and superseded. The 8 Runtime test files remain baseline inventory only; no test source or test plan was added.

> **R8 startup readiness verification (2026-12-17):** `RuntimeStartupCompensation` now has a default no-op `verify()` hook. `RuntimeStartupTransaction` invokes every completed step's verification after the ordered start sequence and before marking STARTED, then checks caller cancellation. The Application Settings/Connectivity bridge compensation verifies that its long-lived Job is still active and surfaces normal or exceptional termination before startup commit, allowing the existing transaction to roll back in reverse order. Fatal JVM `Error` is rethrown unchanged after rollback rather than wrapped in `RuntimeStartupException`. This closes only the pre-commit early-termination window; post-commit bridge supervision, full fault-injection evidence and exact-head verification remain open. No test source or test plan was added.

## 14. Startup verification source checkpoint — 2026-12-17

`RuntimeStartupCompensation.verify()` is a pre-commit readiness check. `RuntimeStartupTransaction.start()` verifies all completed steps before STARTED, preserving the failed step ID for rollback reporting. `IDEApplication.startEventBridge` verifies the bridge Job is active and reports early normal/exceptional completion. This does not supervise bridge termination after startup commit; R8 remains not Accepted. No test source or test plan was added.

> **R9 bounded-memory follow-up (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `RuntimeEventObservation.topicId` is limited to 256 characters and rejects ISO control characters. `FlowEventHub.observe` now isolates both observation construction and observer callback Exceptions, preventing invalid optional metadata from masking a business operation. Trace capacity is hard-bounded to 1..4096 entries (default 256). `RuntimeEventObserver.NONE` is explicitly documented as the stateless shared no-op exception; stateful observers remain per-Hub owned. Periodic sampling, Core queue/backpressure observation, Diagnostics export, post-commit bridge supervision and exact-head validation remain open. No test source or test plan was added.

## 15. Monitoring bounded-memory follow-up — 2026-12-17

`RuntimeEventObservation.topicId` is limited to 256 characters and rejects ISO control characters. `FlowEventHub.observe` isolates observation construction and observer callback Exceptions. `EventMonitor`/`EventTrace` enforce a hard trace capacity of 1..4096 entries (default 256). `RuntimeEventObserver.NONE` is explicitly the stateless shared no-op exception; all stateful observer instances remain per-Hub owned. No tests were added; R9 remains unaccepted pending remaining observer integrations and exact-head verification.

> **R9 delivery-admission metrics (2026-12-17):** Publish/tryPublish observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. This prevents `NoSubscribers` and `Rejected` return values from being misreported as ordinary accepted deliveries. No tests were added; exact-head validation remains open.

> **R9 delivery-admission metrics (2026-12-17):** `PUBLISH` and `TRY_PUBLISH` observations now preserve the fixed-cardinality admission outcome (`ACCEPTED`, `PARTIALLY_ACCEPTED`, `NO_SUBSCRIBERS`, `REJECTED`) separately from thrown-operation failure. Per-operation metrics expose saturating counters for each outcome; rejection reasons, subscriber identities and payloads are not retained. `successCount` is explicitly operation completion without an exception, not proof that delivery was accepted. This prevents `NoSubscribers` and `Rejected` return values from being misreported as accepted deliveries.

## 16. Publish admission outcome source checkpoint — 2026-12-17

`RuntimeEventDeliveryOutcome` maps `ScopedDeliveryResult` to four fixed-cardinality values. `EventDomain.publish` and `tryPublish` pass the result kind to `FlowEventHub.observe`; `EventMetrics` exposes saturating per-kind counters. No rejection reason, subscriber identity or payload is retained. Correct Runtime inventory is now 53 production Kotlin files: 35 base + 18 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). No test source or test plan was added.


> **R9 delivery outcome source-map reconciliation (2026-12-17):** Runtime inventory is 54 production Kotlin files: 35 base + 19 branch-only (3 Health Snapshot + 5 Startup Transaction + 10 Monitoring). The monitoring tree/table now includes `RuntimeEventDeliveryOutcome.kt`; publish admission counters are separate from thrown-operation success/failure counts. The current audit reference head before this documentation commit is `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`. No test source was added.

> **R9 delivery-admission telemetry checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** Publish and tryPublish results are now recorded as four fixed-cardinality admission outcomes, independently from thrown-operation failures. Runtime inventory remains 53 production Kotlin files (35 base + 18 branch-only, including 10 Monitoring files). No exact-head Actions run exists; no build/test pass is claimed. No Flow Event test source was added.


> **Current source-map audit head (2026-12-17):** `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`. Inventory is 53 production Kotlin files. R9 delivery admission outcomes are included in the monitoring table and snapshot model; no current-head Actions run is present.

> **R8 post-commit bridge supervision (2026-12-17):** The application now retains the Settings and Connectivity bridge Jobs after the startup transaction commits. A supervisor waits for the first unexpected normal/exceptional bridge completion, cancels sibling bridge Jobs, and closes `ApplicationEventRuntime` in a NonCancellable cleanup block. The pre-commit `verify()` barrier still routes early termination through reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete; no test source or test plan was added.

## 17. Post-commit bridge supervisor source checkpoint — 2026-12-17

`IDEApplication.startFlowEventRuntime` collects the two `StartedEventBridge` handles and starts `superviseEventBridges` only after the startup transaction commits. The supervisor selects the first completed bridge, cancels its siblings and closes `ApplicationEventRuntime` in `NonCancellable`. This covers post-commit lifetime loss; it does not yet prove failure aggregation, parent-cancellation or close-failure behavior. No test source was added.

> **R8 post-commit bridge lifetime checkpoint (2026-12-17, audit reference head `36c055443cf4fb518ef7fcbf34f5e58a8e7432e5`):** `IDEApplication` now retains the Settings and Connectivity bridge Jobs after startup commit. A supervisor waits for the first unexpected normal/exceptional completion, cancels sibling bridges, and closes `ApplicationEventRuntime` under `NonCancellable`. Pre-commit early termination remains covered by `RuntimeStartupCompensation.verify()` and reverse-order transaction rollback. This is fail-closed Runtime teardown, not app-process termination. R8 remains not Accepted until fault-injection, parent-cancellation, rollback aggregation, close-failure and exact-head build evidence are complete. No Flow Event test source or test plan was added.

## 17. Post-commit bridge supervisor source checkpoint — 2026-12-17

`IDEApplication.startFlowEventRuntime` collects the two `StartedEventBridge` handles and starts `superviseEventBridges` only after the startup transaction commits. The supervisor selects the first completed bridge, cancels its siblings and closes `ApplicationEventRuntime` in `NonCancellable`. This covers post-commit lifetime loss; it does not yet prove failure aggregation, parent-cancellation or close-failure behavior. No test source was added.

> **PR #644 current audit checkpoint (2026-12-17, branch `docs/flow-event-editor-mainline-audit`, HEAD `abad0fe094e0d17a83449858473f7a6447a538d7`):** Runtime inventory is 54 production Kotlin files (35 base + 19 branch-only); Contracts inventory is 19 production Kotlin files (18 domain aggregates + common identifiers). R8 now has pre-commit verification and post-commit fail-closed bridge supervision. R9 has bounded observer/metrics/trace/latency/drop counters and fixed-cardinality publish admission outcomes; periodic sampling, Core queue/backpressure integration and Diagnostics export remain open. C1 field-level KDoc and stable-ID validation are partial; collection immutability, full state invariants, Scope mapping, rate/burst budgets, privacy and schema evolution remain open. No current-HEAD Actions run exists; no BUILD/TEST pass is claimed. The latest complete workflow set is on old SHA `62fa6e1c5e06bab180f5076087c282ec242cfcd5`. Flow Event Core's three failing test cases were identified as test assumptions/logic defects and remain unmodified under the source-first gate. The unrelated `core/actions` revision assertion was corrected; Editor Core HTTP 429 and Editor Renderer compilation failures remain unresolved. PR is open and unmerged.

## 18. Current PR audit checkpoint — 2026-12-17

Audit HEAD `abad0fe094e0d17a83449858473f7a6447a538d7`; runtime production tree contains 54 Kotlin files. R8 includes pre-commit compensation verification and post-commit bridge supervision. R9 includes bounded trace, bounded topic IDs, fixed-cardinality delivery outcome counters. The current head has no Actions runs; no BUILD/TEST pass is recorded. No Runtime test source or test plan was added.

## 19. Monitor snapshot consistency and lifecycle barrier — 2026-12-18

The optional built-in `EventMonitor` now serializes observation admission, snapshot collection and close through one monitor-owner lock. A snapshot cannot mix metric/latency/trace state from different sides of one admitted observation. `close()` is a barrier: observations arriving after close increment the dropped-observation counter and do not mutate retained metrics, histogram or trace.

The monitor's three returned collection views are defensive unmodifiable snapshots:
- `EventMetrics.snapshot()` returns an unmodifiable fixed-cardinality metric list.
- `EventTrace.snapshot()` returns an unmodifiable copy of retained observations.
- `EventLatencyTracker.snapshot()` returns unmodifiable copies of bucket bounds and counts.

This is source-level consistency hardening only. It does not add periodic sampling, Core queue/backpressure observation, Diagnostics export, or test evidence. No test source or test plan was added.


## 20. Intrinsically immutable Runtime snapshot value objects — 2026-12-18

Added `monitoring/ImmutableSnapshot.kt` as the shared defensive collection snapshot helper. `EventMonitorSnapshot`, `EventTraceSnapshot` and `EventLatencySnapshot` now own immutable list copies even when constructed directly or recreated through `copy`; their value semantics are retained through explicit destructuring, copy, equality, hash-code and string methods. Trace capacity, histogram bounds/count shape, non-negative counts and unique metric dimensions are validated at snapshot construction.

Runtime production inventory is now **54 Kotlin files**: 35 base + 19 branch-only (3 Health Snapshot + 5 Startup Transaction + 11 Monitoring). These changes remain unverified by exact-head compilation; no test source or test plan was added.


> **Snapshot model validation follow-up (2026-12-18):** Latency snapshots additionally require every bucket count to be no greater than the sample count, and the tracker rejects negative duration samples before bucket selection. These checks complement the immutable list ownership and histogram-shape validation above.

## 21. Health snapshot lock-scope and immutable collection audit — 2026-12-18

- `FlowEventHub.healthSnapshot()` now captures Hub state and the current Domain reference list under the Hub mutex, then releases the mutex before sampling individual Domains. This keeps diagnostic reads from extending the Hub registry critical section; the resulting counts remain best-effort, not transactional.
- `HubHealthSnapshot.domains` and `EventHubRegistryHealthSnapshot.hubs` now use the shared unmodifiable defensive list snapshot helper instead of Kotlin `toList()`, preventing mutation through Java/Kotlin mutable casts.
- `RuntimeEventObservation.observedAtNanos` is documented as process-local monotonic time, not wall-clock time or a cross-process ordering token.

No tests or test plans were added.

## 22. PR #644 production audit checkpoint — 2026-12-18

Current PR branch: `docs/flow-event-editor-mainline-audit`. Runtime production inventory: **54 Kotlin files** (35 base + 19 branch-only). The 11 Monitoring files include the immutable snapshot helper. R9 source now includes coherent monitor lifecycle snapshots, immutable snapshot value models, validated metric/histogram/trace state, defensive Hub/Registry snapshot lists and out-of-lock Domain sampling.

Remaining R9 work: opt-in periodic sampling, Core queue/backpressure observation, Diagnostics export, and exact-head compile/API verification. R8 remains not Accepted pending fault-injection and startup/teardown failure evidence. No Runtime test source or test plan was added.

## 20. Runtime identity and snapshot invariant hardening — 2026-12-17

- Added `internal/RuntimeIdentifierValidation.kt` and applied it to EventHubId, ResourceLeaseRegistry IDs, startup step IDs, failed startup step IDs and rollback step IDs.
- The shared policy rejects blank values, values over 256 characters and ISO control characters. It does not trim or normalize identifiers; EventHubId retains its existing explicit boundary-whitespace rejection.
- Hub and Registry health snapshot lists and Runtime startup rollback failure lists use the existing Java-level unmodifiable snapshot helper.
- Metric snapshots require success + failure counters to equal totalCount (with saturating arithmetic), combined delivery outcomes not to exceed totalCount, and delivery outcomes only on publish kinds.
- Latency bucket counts must sum to sampleCount; monitor metric totals must agree with the latency histogram sample count, and retained trace size cannot exceed it.
- Runtime production inventory increases from 54 to 55. No test source or test plan was added; exact-head CI remains the acceptance gate.

## 23. Runtime R9 periodic sampling, Core queue observation and Diagnostics export — 2026-12-18

**SOURCE implemented; ACCEPTANCE open.**

| Production source | Responsibility | State |
|---|---|---|
| monitoring/PeriodicEventSampler.kt | Caller-scope-owned periodic loop; positive interval, optional initial delay, sequential sampling, cancellation propagation, isolated ordinary failures and failure counter | [branch] SOURCE |
| hub/FlowEventHub.kt | startPeriodicSampling owns one optional sampler; Hub close detaches and cancels/joins it before closing Domains | [x] PR modification |
| monitoring/CoreQueueObserverAdapter.kt | Reads existing Core InMemoryEventBus upstream/partition/sequence/publisher counters; bounded ScopeId input and aggregate-only output | [branch] SOURCE |
| monitoring/DiagnosticsEventExporter.kt | Allow-listed export of fixed-cardinality metrics and latency histogram; omits trace/topic IDs, scope IDs, payloads and Throwable data | [branch] SOURCE |

The Core adapter's counts are sampled independently and are diagnostic only. The adapter does not observe SharedFlow internal buffer occupancy or per-topic queue depth; Core currently exposes lifecycle/publisher counters, not a direct queue-depth API. Do not describe this as exact queue occupancy or use it for admission control. The Diagnostics sink is injected and does not add a Runtime dependency on a Diagnostics module.

Runtime production inventory is now **57 Kotlin files** (35 base + 22 PR-only); the Monitoring package contains 14 production Kotlin files. This supersedes earlier 53/54/55 inventory notes, which are historical checkpoints. Exact-head compilation, API compatibility and runtime acceptance remain pending. No test source or test plan was added.

 
**Core boundary refinement — 2026-12-18:** CoreQueueObserverAdapter now depends on the public CoreEventBusDiagnostics capability from flow-event-core/api. InMemoryEventBus implements that optional interface and returns CoreEventBusSnapshot. Runtime no longer imports the Core internal implementation package. The capability accepts bounded, unique ScopeIds as input-only aggregation keys and returns no identifiers. Counts remain independently sampled diagnostics; they are not queue-depth or admission guarantees.


## Contracts schema-version ownership cross-reference — 2026-12-18

The Runtime source map records the Contracts compatibility boundary: all 18 domain Topic roots source their declared schema version from `flow-event-contracts/common/ContractSchemaVersions.kt`. Runtime adapters must publish the Topic's declared version and must not hard-code a parallel version. The registry centralizes the current compile-time baseline only; it does not assert serialization/wire compatibility or close Contracts C1. Producer/consumer migration review remains mandatory for incompatible payload changes. No test source or test plan was added.


## R9 application diagnostics composition — 2026-12-18

**SOURCE wired; ACCEPTANCE open.**

| Application source | Responsibility | State |
|---|---|---|
| core/app/.../diagnostics/SharedPreferencesDiagnosticsExportConsent.kt | Default-off explicit opt-in; serializes export writes with consent revocation; stores consent only | [branch] |
| core/app/.../diagnostics/ConsentAwareRuntimeEventObserver.kt | Lazily creates EventMonitor only after consent; clears in-memory trace/metrics on revocation | [branch] |
| core/app/.../diagnostics/ApplicationDiagnosticsController.kt | Starts the Hub-owned sampler only after Runtime readiness and persisted consent; bounds sampled scopes; clears sink on revoke | [branch] |
| core/app/.../flow/event/di/FlowEventRuntimeModule.kt | Wires consent port, observer, exporter, retention sink, policy and controller through Hilt SingletonComponent | [x] PR modification |
| core/app/.../app/IDEApplication.kt | Calls startIfConsented only after Application Domain and Settings/Connectivity bridges reach startup commit | [x] PR modification |

Operational policy: consent defaults to false; no observer monitor is instantiated while disabled. Sampling defaults to 60 seconds with a hard minimum of 30 seconds, maximum 24 hours, one-interval initial delay, and 64 sampled scopes (hard maximum 256). Scope IDs are input-only to Core aggregation and are not included in exported snapshots. Retention is process-local only, at most 12 snapshots and one hour by default; no file, database, log or network persistence is implemented. Revocation is serialized against in-flight sink writes, then cancels/joins sampling and clears observer and sink memory.

The app exposes `ApplicationDiagnosticsController.setExportConsent` for a settings owner, but no user-facing Settings UI currently calls it. This UI/consumer connection remains open. Sampling duration currently measures the Core projection portion, not exporter sink latency; a device-side callback-cost budget still requires evidence. Exact-head Gradle/API verification remains pending. No test source or test plan was added.

## 6. Runtime R1 hardening reconciliation — 2026-12-19

The dedicated architecture and acceptance plan is [FLOW_EVENT_RUNTIME_ARCHITECTURE_AND_PLAN.md](./FLOW_EVENT_RUNTIME_ARCHITECTURE_AND_PLAN.md).

The working branch `feat/flow-event-runtime-r1-hardening` currently contains 67 production Kotlin files and 8 test Kotlin files. The production inventory now includes dedicated `internal/FailureAggregation.kt`, `scope/ScopeManagerState.kt`, and `request/RequestRegistryState.kt`; the lifecycle enums were extracted from their former container files. Shared failure aggregation is used by Hub, Registry, Domain, SubscriptionGroup, PendingRequestRegistry, ResourceLeaseRegistry, and ScopeLifecycleManager.

The branch also adds a disabled-observer fast path (no observation start timestamp or observation allocation when the Hub uses `RuntimeEventObserver.NONE`), evicts non-OPEN Hubs during `EventHubRegistry.find`, and bounds request timeout nanoseconds to `1..Long.MAX_VALUE/2` before deadline arithmetic.

**Known contract blocker:** current Contracts sources expose per-domain event topics and `ContractSchemaVersions`, but do not expose `DomainContractCatalog` or a domain descriptor with `allowedScopeTypes`. `DomainContractExtensions.kt` is therefore not present. Do not create a Runtime-local shadow catalog; add and review the Contracts-owned catalog first.

The test tree currently contains 8 files, not the 14-file target. No missing tests are counted as accepted, and no exact-head Runtime `test/check` result is claimed by this source inventory. [EXT] files remain absent until real call sites are available.


R1 follow-up correction: `EventHubRegistry.find` returns null for a non-OPEN Hub but retains it in the registry's ownership collection. Removing a CLOSING Hub would let registry close finish before the Hub teardown and suppress the Hub's close failure. SubscriptionGroup completion-driven auto-eviction remains dependent on the completion-aware Core subscription API from PR #658; it is not yet implemented against the current main API.
