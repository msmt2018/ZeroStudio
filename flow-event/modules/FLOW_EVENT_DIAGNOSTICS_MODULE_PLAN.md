# Flow Event Diagnostics — 诊断 / 追踪 / 拓扑 / 背压 / 泄漏检测开发计划与源码地图

> 规范来源：父计划第 1–7、10–14 节，特别是 18 业务域、统一元数据、隐私与横切观测设计。
> 状态：Diagnostics 可选模块设计；不得将候选文件写成已实现。默认不进入业务热路径。
> Gradle project：`:flow-event:flow-event-diagnostics`；Package：`com.zerostudio.idea.flow.event.diagnostics`。
> 依赖：Core/Runtime 稳定 observer SPI；禁止反向依赖业务 feature/Android UI。

## 1. 模块职责与阶段区分

Diagnostics 提供低开销、可关闭、可采样、可脱敏的事件观测：publish admission、collector receipt、handler start/completion、durable ACK（仅当存在 durable adapter）、consumer lag、队列深度、scope/domain topology、subscription lifecycle、cancel latency、异常、drop/reject、慢消费者、resource/classloader leak、trace correlation。

**必须把四个阶段分开计数：**
- publish admission；
- collector receipt；
- business handler processing completion；
- durable acknowledgement。
不得把 admission/receipt 冒充业务成功或持久化成功。

Observer 不得阻塞 publisher/collector，不得反向发布递归诊断事件；诊断缓冲有界，满时优先丢弃诊断记录并计数，不反压业务事件。

## 2. 18 个业务域观测地图

| # / 业务域 | 诊断重点 | 隐私/基数要求 |
|---|---|---|
| 01 IDE Interaction | 高频 UI event misuse、重复订阅、window scope routing、callback churn | 不记录输入内容；高基数 window ID 不作为 metric label |
| 02 Editor | revision gap、delta lag、batch size、journal flush/replay failure、resync count | 不采集正文、selection text、路径敏感片段 |
| 03 File/Workspace | watcher churn/reconnect、external conflict、tree refresh backlog、workspace scope leaks | 路径脱敏/摘要；不导出文件内容 |
| 04 Project/Build | operation duration、progress stalls、terminal outcome missing、task cancel latency | project/path/Gradle args 安全摘要；不记录环境 secret |
| 05 Terminal/ADB | output queue depth、truncation、slow collector、session cleanup、PTY disconnect | 不记录 stdout/stderr/input 原文、shell command secret |
| 06 Debugger/Profiler | sampling rate、consumer lag、frame jank、crash/ANR event flow、trace overhead | 不采集变量值、内存内容或用户数据 |
| 07 Network | request correlation、timeout/retry metrics、transfer throughput | URL query/token/header/cookie 脱敏；不记录 Authorization |
| 08 Storage | transaction outcome、migration failures、cache invalidation、resource pressure | 不采集 SQL bind values、database contents |
| 09 Settings | config revision mismatch、reload/rejection、state update lag | 不记录 preference secret/value；仅安全 key/category |
| 10 Plugin | unload 后 subscriber/Job/listener/classloader retention、capability revoke | plugin identity 可控摘要；不导出插件私有数据 |
| 11 LSP | stale response count、request cancel latency、server restart、diagnostic lag | 不采集源代码、hover 内容或完整 request payload |
| 12 Git | operation lifecycle/terminal result mismatch、conflict count、repo scope isolation | remote URL/token/user identity 脱敏 |
| 13 Search/Index | result backlog、page latency、index invalidation、cancel latency | 不记录查询全文、匹配代码内容 |
| 14 AI/Agent | tool correlation、approval lifecycle、agent partial outcome、token stream lag | prompt/context/tool args/output 默认不记录 |
| 15 Notification/Security | permission outcome、auth expiry、trust state、audit event status、consent | 不记录 credential/PII；audit export allowlist |
| 16 Preview/WebView | renderer reload failures、preview scope leaks、callback backlog | 不记录 WebView DOM/message body/private URL |
| 17 Application/Lifecycle/Resource | owner destroy 后 active subscription、resource lease residue、system pressure/degraded mode | 只记录状态和计数；process/user sensitive data minimization |
| 18 Collaboration/Remote | actor/revision lag、disconnect duration、conflict/resync counts | actor ID 摘要化；不采集协作文档/光标内容 |

## 3. 横切诊断要求

- Trace context：traceId/spanId/correlationId 跨 coroutine boundary 传播；sequence/revision/schemaVersion 不混淆。
- Clock：wall-clock instant 与 monotonic duration 分开；跨进程时钟不直接比较。
- Metrics cardinality：高基数 ID 不做 label；必要时采样或作为 trace attribute。
- Sampling：用户可关闭/降低采样；详细 tracing opt-in。
- Privacy：allowlist/redaction；token/password/private key/Authorization/cookie/AI prompt/document body/terminal raw output 默认禁采。
- Error taxonomy：validation/admission/handler/transport/timeout/cancel/recovery 分开；异常不能持有 payload。
- Resource：弱引用/计数快照 + 可重复 GC 测试；一次 GC 未回收不能单独判定泄漏。
- Backpressure：诊断 buffer 有界，业务流与诊断流隔离；observer 卡死/异常必须被隔离。
- Export：限速、大小上限、脱敏后导出；审计数据 retention/export 由安全 owner 决策。

## 4. 目标源码地图

```text
flow-event-diagnostics/src/main/kotlin/com/zerostudio/idea/flow/event/diagnostics/
├── inspector/    EventStreamInspector.kt, SubscriptionInspector.kt,
│                 EventDomainInspector.kt, EventScopeInspector.kt
├── observer/     EventObserver.kt, DiagnosticRecord.kt
├── tracing/      EventTraceCollector.kt, EventCorrelationTracker.kt,
│                 EventTimeline.kt, EventTraceContextPropagator.kt,
│                 EventSpanRecorder.kt
├── metrics/      EventMetricsCollector.kt, EventLatencyAnalyzer.kt,
│                 EventDropAnalyzer.kt, EventQueueDepthTracker.kt,
│                 EventAdmissionMetrics.kt, EventProcessingMetrics.kt,
│                 EventCardinalityLimiter.kt
├── health/       EventRuntimeHealth.kt, EventBackpressureHealth.kt
├── leak/         SubscriptionLeakDetector.kt, CoroutineLeakDetector.kt,
│                 ResourceLeakTracker.kt
├── redaction/    EventDiagnosticRedactor.kt, DiagnosticDataPolicy.kt
├── export/       EventDiagnosticsExporter.kt, EventDiagnosticsReport.kt,
│                 DiagnosticExportLimiter.kt
└── internal/     DiagnosticsRegistry.kt, NonBlockingObserverDispatcher.kt
```

## 5. 与其他七模块协作

- Core/Runtime：提供最小 observer SPI/immutable snapshots；Diagnostics 只观察，不控制投递。
- Contracts：安全 ID、operation status、revision/error category 语义；不读取业务正文。
- Android：可选记录 Lifecycle registration/recreation；不依赖 Android UI。
- Editor：revision gap/lag/Journal health 指标；禁止采集文档文本。
- Testing：fake observer、redaction assertions、observer blocked/failure tests。
- Benchmark：测 diagnostics disabled/enabled overhead、sampling、export cost。
- Benchmark 与 Diagnostics 不进入普通 APK runtime，除非产品显式 opt-in 且经过性能/隐私审查。

## 6. 验收

observer disabled overhead 有实测；observer callback block/throw 不影响发布；bounded buffer 满时仅诊断记录丢弃并计数；递归保护；metric cardinality bounded；敏感字段 redaction tests；trace completeness/clock semantics；domain/plugin unload leak checks；export rate/size/redaction；destroy 后订阅残留检测。没有原始性能数据不得宣称 zero-overhead。
