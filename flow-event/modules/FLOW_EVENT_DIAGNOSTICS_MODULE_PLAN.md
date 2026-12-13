# Flow Event Diagnostics — 诊断/追踪/拓扑/泄漏检测模块开发计划与源码地图

> 状态：设计计划；Diagnostics 为可选依赖，默认不进入普通业务热路径。Gradle project：`:flow-event:flow-event-diagnostics`。
> Package：`com.zerostudio.idea.flow.event.diagnostics`；依赖 Core/Runtime 的稳定 observer SPI，禁止反向依赖业务模块。

## 1. 职责

提供低开销、可关闭、可脱敏的事件诊断：发布/投递 admission、consumer lag、队列深度、scope/domain 拓扑、订阅生命周期、取消耗时、异常、丢弃/拒绝、慢消费者、资源泄漏和 trace correlation。Diagnostics 只观察，不改变投递语义；observer 不得阻塞 publisher/collector，不得反向发布递归诊断事件。

## 2. 18 域观测地图

| 域 | 诊断重点 |
|---|---|
| 01 IDE 交互 | 高频 UI 事件误用、重复订阅 |
| 02 Editor | revision gap、delta lag、journal flush failures（不采集正文） |
| 03 File/Workspace | watcher churn、外部变更冲突计数 |
| 04 Build | operation duration、progress stalls、终态缺失 |
| 05 Terminal | output queue depth、truncation、session cleanup |
| 06 Debugger | sampling rate、consumer lag、trace overhead |
| 07 Network | request correlation、timeout/retry metrics；URL/token 脱敏 |
| 08 Storage | persistence outcome、resource pressure；不采集 SQL secret |
| 09 Settings | config revision mismatch |
| 10 Plugin | unload 后 subscriber/Job/classloader retention |
| 11 LSP | stale response、request cancellation、server restart |
| 12 Git | operation lifecycle/terminal result mismatch；remote URL 脱敏 |
| 13 Search | result backlog、cancel latency |
| 14 AI | tool correlation、approval lifecycle、prompt/token 内容不记录 |
| 15 Security | permission outcome 与审计元数据；严禁 secret |
| 16 Preview | renderer reload failures、preview scope leaks |
| 17 Lifecycle | owner destroy 后活跃订阅、资源租约残留 |
| 18 Collaboration | actor/revision lag、disconnect duration；个人内容最小化 |

## 3. 源码地图（目标）

```text
flow-event-diagnostics/src/main/kotlin/com/zerostudio/idea/flow/event/diagnostics/
├── observer/      EventObserver.kt, DiagnosticRecord.kt
├── trace/         EventTrace.kt, TraceContext.kt, TraceExporter.kt
├── topology/      DomainTopology.kt, SubscriptionTopology.kt
├── metrics/       DeliveryMetrics.kt, BackpressureMetrics.kt
├── leak/          SubscriptionLeakDetector.kt, ResourceLeakSnapshot.kt
├── privacy/       RedactionPolicy.kt, PayloadSanitizer.kt
├── sampling/      SamplingPolicy.kt, BoundedDiagnosticsBuffer.kt
├── export/        DiagnosticsSnapshot.kt, JsonDiagnosticsWriter.kt
└── internal/      NonBlockingObserverDispatcher.kt
src/test/           redaction, recursion, observer isolation, leak detector tests
```

## 4. 隐私、安全和开销约束

- 默认只记录类型名、稳定 ID 的不可逆/可控摘要、scope、sequence、时间、大小、状态码；不记录文本正文、AI prompt、token、密码、私钥、HTTP Authorization、Git credential URL。
- 高基数 ID 不直接作为 metric label；使用 trace/log 维度或采样。
- 时间测量用 monotonic clock；跨进程时间戳不直接比较，除非有时钟同步策略。
- Diagnostics buffer 有界；满时优先丢弃诊断记录并计数，不反压业务事件流。
- Observer 回调必须隔离异常与阻塞；禁止同步 IO；递归诊断事件要有防护。
- 用户可关闭/降低采样；隐私 consent 与业务事件投递解耦。
- 泄漏检测采用弱引用/计数快照和可重复 GC 测试；不能仅凭 GC 未回收一次就认定泄漏。

## 5. 协作接口

Core/Runtime 暴露最小 observer SPI 或不可变诊断快照；Diagnostics 通过显式注册启用。Testing 提供 fake observer 和 redaction assertions；Benchmark 测量关闭/开启 observer 的额外成本。不得由 Diagnostics 依赖 Android UI 或具体业务类。

## 6. Gradle 与测试

Kotlin/JVM library；默认关闭 observer；不引入大型 telemetry SDK。若导出 OpenTelemetry 等外部格式，作为可选 adapter 并由实际产品需求/隐私审查决定，不默认增加第二个 Gradle module。
测试覆盖敏感字段脱敏、递归保护、observer 卡死/异常隔离、缓冲上限、采样、metrics cardinality、domain/plugin unload 泄漏、destroy 后订阅残留和诊断关闭零/低开销。