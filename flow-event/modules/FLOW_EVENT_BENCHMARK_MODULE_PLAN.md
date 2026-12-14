# Flow Event Benchmark — 18 业务域性能 / 压力 / 分配与资源基准计划

> 规范来源：父计划第 3–7、10–12、14.3–14.4 节。
> 状态：Benchmark 已有 JVM/JMH 基准主体与 fixture 测试；JMH 原始测量、长时 heap retention 和 Android 设备基准仍待执行。没有原始数据不得宣称性能提升。
> Gradle project：`:flow-event:flow-event-benchmark`；JVM/JMH 独立模块，不进入 APK runtime。

## 1. 测量边界和原则

测量 Core admission/receipt/fan-out、Scope matching、Registry churn、Runtime domain lifecycle、Editor delta/Journal、Android adapter（设备侧）、Diagnostics enabled/disabled overhead。基准必须验证完整 receipt/资源清理，不能把 publish admission 当 handler completion；业务系统/外网/真实 Gradle/PTY 不在纯 Core 微基准中假装测量。

## 2. 18 业务域基准矩阵

| # / 业务域 | 基准场景 | 关键参数/指标 |
|---|---|---|
| 01 IDE Interaction | 高频轻量 topic dispatch、多个 window scope | 1/8/32/128 collectors；P50/P95/P99、allocation/op |
| 02 Editor | delta batch apply、merge、revision gate、Journal append/replay、resync snapshot | edit count、batch size、document size、gap frequency、allocation/GC |
| 03 File/Workspace | scope churn、watcher event burst、workspace tree incremental batch | depth、node batch、scope count、retained heap |
| 04 Project/Build | build progress fan-out、task state transitions、日志 batch throughput | producer count、log chunk、slow collector、terminal receipt |
| 05 Terminal | stdout/stderr chunk throughput、slow UI collector、backpressure recovery | chunk size、buffer capacity、batch rate、drop/reject/latency |
| 06 Debugger/Profiler | sample aggregation、frame sample batching、consumer lag | sample rate、batch size、collector count、allocation |
| 07 Network | request correlation/deadline bookkeeping、callback adapter overhead（不测外网） | in-flight count、timeout/cancel/late response cost |
| 08 Storage | Journal serialization/append only after real storage adapter exists; state update contention | record size、batch size、transaction latency; no invented persistence backend |
| 09 Settings | State update/read contention、configuration snapshot swap | readers/writers、snapshot size、revision update latency |
| 10 Plugin | plugin scope register/unregister、subscription cleanup/classloader retention | plugin count、subscriber count、GC/retained references |
| 11 LSP | multi-document request routing、stale response gate、cancel latency | document count、request fan-out、late response rate |
| 12 Git | repository scope isolation、status/diff event burst | repo count、batch size、scope depth |
| 13 Search | paged result throughput、incremental result and cancellation | page size、result count、consumer lag |
| 14 AI | token chunk batching、conversation fan-out、approval lifecycle bookkeeping | chunk size/rate、conversation count、allocation |
| 15 Notification/Security | permission/auth state fan-out、redaction cost | event size, labels, diagnostics overhead |
| 16 Preview | preview instance churn、layout state conflate、renderer callback adapter device cost | instance count、update rate、teardown latency |
| 17 Lifecycle/Resource | subscription start/stop, domain close, lease release, partition churn | 1/8/32/128 owners; close/cancel latency, retained heap |
| 18 Collaboration | remote delta routing/conflict bookkeeping (no network simulation claims) | actor/document count、revision update rate、batch size |

## 3. 已存在基准与目标源码地图

父计划 7.7 已列出当前已实现的 JVM 基准入口（应按实际分支核验）：

```text
flow-event-benchmark/
├── src/main/java/com/zerostudio/idea/flow/event/benchmark/
│   ├── SubscriptionRegistryBenchmark.java
│   ├── InMemoryEventBusBenchmark.java
│   ├── ConcurrentPublishEventBusBenchmark.java
│   ├── ScopedPartitionEventBusBenchmark.java
│   ├── EventBusLatencyBenchmark.java
│   ├── BackpressureLifecycleBenchmark.java
│   ├── MultiPartitionConcurrentPublishEventBusBenchmark.java
│   ├── PartitionLifecycleEventBusBenchmark.java
│   ├── ManagedSubscriptionLifecycleBenchmark.java
│   └── ScopeReleaseEventBusBenchmark.java
├── src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/
│   ├── InMemoryEventBusBenchmarkSupport.kt
│   ├── ScopedPartitionEventBusBenchmarkSupport.kt
│   ├── BackpressureLifecycleBenchmarkSupport.kt
│   ├── MultiPartitionConcurrentPublishBenchmarkSupport.kt
│   ├── PartitionLifecycleBenchmarkSupport.kt
│   ├── ManagedSubscriptionLifecycleBenchmarkSupport.kt
│   └── ScopeReleaseBenchmarkSupport.kt
├── src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/
│   ├── BackpressureLifecycleBenchmarkSupportTest.kt
│   ├── BackpressureLifecycleBenchmarkSupportStressTest.kt
│   ├── ScopeReleaseBenchmarkSupportTest.kt
│   ├── ScopeReleaseBenchmarkSupportStressTest.kt
│   ├── BenchmarkFixtureTestSupport.kt
│   ├── BenchmarkFixtureTestSupportTest.kt
│   ├── MultiPartitionConcurrentPublishBenchmarkSupportTest.kt
│   ├── PartitionLifecycleBenchmarkSupportTest.kt
│   └── ManagedSubscriptionLifecycleBenchmarkSupportTest.kt
└── build.gradle.kts
```

父计划 14.3 的候选增补：
```text
src/main/java/.../benchmark/
  AllocationRateBenchmark.java
  LongRunningRetentionBenchmark.java
  FanOutIsolationBenchmark.java
  HighFrequencyBatchBenchmark.java
src/androidTest/.../
  EventAndroidBenchmark.kt
```
候选文件只有在能复现测量且依赖边界合理时才创建。

## 4. 测量协议

- JMH forks/warmup/measurement/threads 固定；覆盖 1/4/8 worker（受 runner 资源限制）。
- 参数：1/8/32/128 subscribers/partitions、payload size、buffer capacity、publisher count、scope depth、slow consumer ratio、batch size。
- 输出 throughput、SampleTime、P50/P95/P99、allocation/op、GC count/time、retained heap、queue depth、drop/reject/suspend、cancel/close latency。
- 记录 exact commit SHA、runner OS/CPU、JDK、Gradle、heap、GC、JMH 参数和原始 JSON。
- 用 receipt/sequence barrier 确认所有预期元素；禁止固定 sleep 估计 drain。
- 同一环境比较 baseline/change，报告波动/置信区间；不选择性展示最好一次。
- JMH compile/test 通过不等于 JMH 实测完成；JVM 结果不代表 Android 设备性能。

## 5. Gradle/CI 与验收

JMH plugin/version 从 Version Catalog 管理；普通 push 做 compile + fixture tests；完整性能 matrix 通过 workflow_dispatch/专用 runner 执行并上传 JSON 与环境元数据。AndroidX Benchmark/Macrobenchmark 单独在明确设备、OS、build variant 下运行。验收需要原始数据、环境元数据、正确性 receipt、baseline 对比和结果解释。没有结果标记“待测”。


## 6. Backpressure lifecycle fixture correction (2026-12-14)

- `BackpressureLifecycleBenchmarkSupport.kt` uses `BufferPolicy.Rendezvous` and a gated first handler. Setup calls non-suspending `tryPublish` until the bus reports `BUFFER_FULL`, then starts the suspending publisher. The fixture discovers the actual SharedFlow/channelFlow in-flight capacity rather than assuming a fixed event count; no fixed sleeps or scheduler-time polling are used.
- `BackpressureLifecycleBenchmark.java` documents the zero-extra-buffer scenario and retains invocation-scoped fresh fixtures.
- `BackpressureLifecycleBenchmarkSupportTest.kt` wraps setup inside try/finally so teardown is attempted even when setup fails.
- `BackpressureLifecycleBenchmarkSupportStressTest.kt` repeats cancellation and close teardown 12 times each.
- Core `InMemoryEventBusCallerCancellationCloseRaceTest.kt` verifies caller cancellation is not translated into CLOSED when bus close follows the cancellation request.

The revised fixture and tests await exact-head CI. JMH remains unexecuted; this correction establishes deterministic scenario setup, not a performance result.


## 7. Rendezvous backpressure fixture correction (2026-12-14)

The lifecycle fixture uses `BufferPolicy.Rendezvous` and a gated first handler. It uses `tryPublish` to fill all immediately available in-flight capacity until `BUFFER_FULL`, then verifies the next suspending publisher owns the partition mutex and scope lease. This avoids assuming a particular number of SharedFlow/channelFlow in-flight slots. Stress tests repeat cancellation, close and release cycles 12 times each. The fixture correction awaits exact-head CI and does not constitute a JMH result.


## Scope-local sequence reclamation benchmark (2026-12-14, PR #636)

Production benchmark sources:

- `src/main/java/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseEventBusBenchmark.java`
- `src/main/kotlin/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseBenchmarkSupport.kt`

The JMH SampleTime benchmark measures only `releaseScope(targetScope)`. Trial setup creates 1/8/32/128 unrelated background scopes, each retaining one sequence key. Invocation setup prepares 1/4/16 retained keys for the target scope outside the measured method. Invocation teardown checks that target keys are gone and unrelated owner keys remain unchanged. This measures the reverse-index reclamation path independently from SharedFlow delivery and coroutine setup.

The benchmark source is not a performance result. It must be run through the manual 1/4/8-worker JMH workflow, and the raw JSON plus environment metadata must be retained before evaluating latency distributions or claiming an improvement.


## Scope-release fixture validation and compile correction (2026-12-14, PR #636)

The first exact-head verification of the benchmark source failed during Kotlin compilation because Kotlin value classes cannot be declared with `lateinit`. `ScopeReleaseBenchmarkSupport` now stores the target ScopeId's canonical string and exposes a checked computed ScopeId. The fixture also enforces one prepared/unreleased target per JMH invocation, rejects duplicate release, closes its bus on partial setup failure, and guarantees bus close during teardown even when fixture invariants fail.

Added `src/test/kotlin/com/zerostudio/idea/flow/event/benchmark/ScopeReleaseBenchmarkSupportTest.kt` to verify representative owner/key topologies, invocation-state transitions, duplicate preparation/release rejection, and invalid parameter rejection.

The corrected exact-head workflow is pending. The benchmark source and fixture tests are not evidence of measured performance; raw JMH JSON and environment metadata remain required.


## 2026-12-14 fixture quiescence and scope-reclamation regression coverage

- `BackpressureLifecycleBenchmarkSupport.kt` gates the first downstream handler, repeatedly uses non-suspending `tryPublish` to fill whatever capacity is immediately available across SharedFlow and the `channelFlow` hand-off, and stops only at the explicit `BUFFER_FULL` result. The next suspending publisher is then the measured operation. The fixture does not hard-code the number of admitted setup events; the receipt assertion includes every admitted ID and the blocked event.
- `BackpressureLifecycleBenchmarkSupportStressTest.kt` repeats release, close and caller-cancellation teardown cycles; each fixture must return the scope publisher lease count to zero.
- `ScopeReleaseBenchmarkSupport.kt` now waits for upstream collection, live partition and publisher lease counts to reach zero before considering a scope quiescent. Partition eviction occurs immediately before the upstream counter decrement, so partition count alone is not a sufficient teardown barrier.
- `ScopeReleaseBenchmarkSupportTest.kt` verifies repeated target-scope reclamation; `ScopeReleaseBenchmarkSupportStressTest.kt` covers the maximum supported background topology (128 owners × 16 target keys) and repeated invocation scopes.
- The previous exact-head run failed four benchmark fixture tests. The failure summary did not expose assertion messages; this change addresses the observed setup/teardown boundary without claiming that the diagnosis is proven. All added tests remain pending a new exact-head CI run.

- `BenchmarkFixtureTestSupport.kt` is the shared test-only lifecycle wrapper; it preserves setup/operation exceptions and adds teardown exceptions as suppressed failures instead of masking the primary cause.


## 8. Exact-head compile defect correction and fixture harness tests (2026-12-14)

- Push #848 / PR #849 exact-head verification failed during Kotlin compilation because `SECOND_EVENT_ID` was declared twice in `BackpressureLifecycleBenchmarkSupport.kt`. The duplicate declaration is removed; the fixture KDoc and Java JMH entry documentation now describe the observed saturation probe rather than a fixed in-flight event count.
- `BenchmarkFixtureTestSupportTest.kt` verifies setup-failure cleanup, preservation of the primary operation exception, propagation of teardown-only failure, and avoidance of self-suppression.
- `BackpressureLifecycleBenchmarkSupportTest.kt` adds idempotent teardown coverage after a cancellation transition; the stress test repeats fixture startup/teardown to detect publisher lease leaks.
- Exact-head CI remains the acceptance gate. These are compile/test source corrections, not JMH measurement results.


## 8. Exact-head fixture failure analysis and correction (2026-12-14, PR #636)

Exact-head Flow Event Modules Verification run #864 (49155936009, head bd9857ca7458e050803fb7466733063848340904) completed with 24 tests and 10 failures. The concrete stack traces established two independent fixture defects:

- Backpressure setup gated only the callback for the first event. Once a later event was accepted, its callback could complete and release the rendezvous hand-off before the measured publisher started. A previous BUFFER_FULL result was therefore not a stable saturation guarantee. The fixture now gates every downstream callback, fills capacity only while the consumer remains held, starts the suspending publisher, and verifies both that its result is incomplete and that exactly one scope publisher lease is held. The contention probe still verifies PUBLISH_IN_PROGRESS.
- Scope sequence preparation used Flow.first(). Its immediate upstream cancellation could race the publish path's post-emission sequence counter/index update. The fixture now uses a collecting subscriber, receives the expected event, releases the collector, awaits the publisher result, then cancels and joins the collector before checking quiescence and retained-key counts.

Regression coverage was strengthened in BackpressureLifecycleBenchmarkSupportTest.kt, BackpressureLifecycleBenchmarkSupportStressTest.kt, ScopeReleaseBenchmarkSupportTest.kt, and ScopeReleaseBenchmarkSupportStressTest.kt. The production benchmark support files are fixtures, not application runtime APIs. These changes do not alter Core delivery semantics or constitute JMH performance results. Await exact-head CI before treating the fixtures as verified; the JMH 1/4/8-worker matrix, raw JSON/environment metadata, and long-duration heap-retention measurements remain mandatory.
