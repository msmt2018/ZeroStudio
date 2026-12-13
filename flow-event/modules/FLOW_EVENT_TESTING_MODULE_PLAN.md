# Flow Event Testing — Fake / 虚拟时钟 / 契约测试 / 并发验证计划与源码地图

> 规范来源：父计划第 3–7、10–12、14.3–14.4 节。
> 状态：Testing 模块设计；只作为 testImplementation/fixture，不进入普通 APK runtime。
> Gradle project：`:flow-event:flow-event-testing`；Package：`com.zerostudio.idea.flow.event.testing`。

## 1. 模块职责

提供生产语义一致的 Fake、Recording publisher/subscriber、虚拟时钟、TestDispatcher、事件序列/终态断言、可控 collector、背压探针、scope fixture、fault injection、property/race/stress fixture。Fake 不能替代真实 Android、Gradle、PTY、LSP、数据库、网络或 AI provider 集成测试。

## 2. 四级模型测试层次

- L1：SharedFlow/StateFlow 局部事件和状态测试。
- L2：Topic/Scope/Subscription、跨模块契约和多域隔离测试。
- L3：有序流、batch、buffer、sequence/revision gap、slow consumer、resync、cancel 测试。
- L4：只有接入真实 durable storage/transport 后才测试 restart、ACK、retry、replay、dedupe；纯内存 Fake 不得伪造进程重启持久性。

## 3. 18 个业务域的 fixture 和必测情况

| # / 业务域 | Fixture | 关键断言/故障注入 |
|---|---|---|
| 01 IDE Interaction | ControlledInteractionSource、NavigationFixture、WindowFixture | local callback 不误发布；route/window scope；重复/乱序 focus、tab close |
| 02 Editor | FakeDocumentSource、RevisionFixture、JournalFixture | multi-edit transaction、undo/redo、gap/resync、stale snapshot、multi-editor isolation |
| 03 File/Workspace | FileChangeFixture、WatcherFixture、WorkspaceFixture | external modify/delete/rename、watcher reconnect、large tree paging、conflict |
| 04 Project/Build | FakeGradleTask、BuildProgressFixture | queued/running/cancel/fail/partial terminal outcome、日志 burst、取消真实 Job |
| 05 Terminal/ADB | OutputProducer、PtyDisconnectFixture、DeviceBridgeFixture | bounded output、slow UI collector、chunk loss marker、command terminal outcome、disconnect cleanup |
| 06 Debugger/Profiler | SampleProducer、DebugSessionFixture | high-frequency batch, sampling, consumer lag, crash/ANR terminal facts |
| 07 Network | FakeRequestTransport、ConnectivityFixture | timeout、disconnect、late/out-of-order response、retry exhausted、credential redaction |
| 08 Storage | TransactionOutcomeFixture、StoragePressureFixture | transaction rollback/failure、full storage、migration failure、snapshot state |
| 09 Settings | ConfigurationSnapshotFixture | atomic config revision、invalid config、theme/locale/RTL/accessibility update |
| 10 Plugin | PluginLifecycleFixture、ClassLoaderLeakFixture | load/unload、capability revoke、subscription/job/callback cleanup |
| 11 LSP | LspRequestFixture、ServerCrashFixture | stale documentVersion、late response、request cancel、server restart |
| 12 Git | RepositoryFixture、MergeConflictFixture | repo isolation、fetch/push failure、merge/rebase conflict、operation ID |
| 13 Search | PagedSearchFixture、IndexFixture | paging, incremental result, cancellation, index invalidation |
| 14 AI | ConversationStreamFixture、ToolApprovalFixture | chunk ordering/batching、approval grant/deny/timeout/revoke、partial agent failure、prompt redaction |
| 15 Notification/Security | PermissionFixture、AuthSessionFixture、AuditFixture | permission revoke、auth expiry、notification action、secret/PII redaction |
| 16 Preview | PreviewRendererFixture、WebViewCallbackFixture | reload/failure/navigation callback、preview instance teardown |
| 17 Lifecycle/Resource | FakeLifecycleOwner、ResourceLeaseFixture | START/STOP/recreate、double close、partial startup rollback、leak cleanup |
| 18 Collaboration | RemoteSessionFixture、ActorRevisionFixture | disconnect/reconnect、presence expiry、revision conflict、resync; no CRDT claims without engine |

## 4. 目标源码地图

```text
flow-event-testing/src/main/kotlin/com/zerostudio/idea/flow/event/testing/
├── bus/          FakeEventPublisher.kt, FakeEventSubscriber.kt, RecordingEventBus.kt
├── stream/       ControlledSharedFlow.kt, ProbeCollector.kt, ControlledChannel.kt
├── clock/        FakeEventClock.kt, TestClock.kt, FakeMonotonicClock.kt, TestDeadlineController.kt
├── dispatcher/   TestEventDispatcher.kt
├── scope/        EventTestScope.kt, DomainFixtures.kt, ScopeFixture.kt
├── assertions/   EventAssertions.kt, EventSequenceVerifier.kt,
│                 EventContractAssertions.kt, EventOrderingAssertions.kt,
│                 EventOutcomeAssertions.kt
├── concurrency/  RaceScenarioRunner.kt, CoroutineLeakAssertions.kt
├── property/     EventSequencePropertyTest.kt, ScopeIsolationPropertyTest.kt
├── compatibility/ EventSchemaCompatibilityTest.kt
├── backpressure/ SlowConsumer.kt, BufferProbe.kt
├── journal/      FakeJournalStore.kt, RevisionFixture.kt
├── privacy/      RedactionAssertions.kt
└── fixture/      TestDocumentEventSource.kt, EventScenario.kt
```

## 5. 确定性与质量规则

- 并发同步使用 CompletableDeferred、Channel barrier、latch、subscriber count、explicit scheduler；禁止固定 sleep 作为正确性屏障。
- Timeout/deadline 测试使用 fake monotonic clock；真实 timeout 只保留少量 integration test。
- 每个随机/属性测试记录 seed；失败输出可重放轨迹。
- Fake 的 overflow、cancel、close、ordering 语义必须与生产 Core/Runtime 一致。
- 事件 recorder 只保存 ID/sequence/scope/type 和安全摘要；默认不保存文档正文、prompt、terminal raw output、token。
- 区分 publish admission、collector receipt、handler completion、durable ACK 四个断言层次。
- Stress/race、unit、device、JMH 分开报告，不能以 Fake 通过替代端到端验收。

## 6. 测试层级与模块协作

Unit：纯模型、ID、schema、状态机、policy。
Contract：producer/consumer 的字段、终态、顺序、redaction。
Concurrency：publish/register/cancel/close race、request race、multi-scope isolation。
Integration：Core+Contracts+Runtime+Editor+Android 真实组合。
Device：Activity/Fragment/Compose/permission/system callback。
Fault injection：partial startup、callback failure、storage failure、server crash、disconnect、clock jumps。
Stress/soak：slow consumer、high frequency、long-lived subscriptions、GC/leak。
Durable/restart：必须使用真实持久化 adapter。

## 7. Gradle 与验收

Kotlin/JVM testing library 优先；只有设备测试工具确需时才引入 Android test fixture source set。生产模块不得 api/implementation Testing；应用 APK dependency graph 必须排除本模块。验收要求 fixture self-tests、virtual time、event ordering/outcome、redaction、concurrency 无 sleep、scope cleanup、consumer contract reusable、exact-head CI。
