# Flow Event Benchmark — 性能/压力基准模块开发计划与源码地图

> 状态：设计与测量规范；无原始 benchmark artifact 前不作性能结论。Gradle project：`:flow-event:flow-event-benchmark`；独立 JVM/JMH，不进入 APK。

## 1. 职责与测量边界

Benchmark 量化 Core 投递、Scope 匹配、Registry churn、Runtime 域隔离、Editor delta/Journal、Android adapter（若可在设备基准）等成本。不得将 benchmark 作为生产 runtime 模块依赖。性能优化必须由 profile 和可复现数据驱动，不以微基准替代端到端体验。

## 2. 18 域测量矩阵

| 域 | 基准场景 |
|---|---|
| 01 IDE 交互 | 高频轻量事件 dispatch latency |
| 02 Editor | delta batch apply、revision gate、journal append/replay |
| 03 File/Workspace | scope churn、目录事件 burst |
| 04 Build | progress fan-out、日志批量事件吞吐 |
| 05 Terminal | 输出 chunk throughput、慢 UI collector |
| 06 Debugger | sample aggregation、consumer lag |
| 07 Network | request correlation/timeout bookkeeping（不测外网） |
| 08 Storage | journal serialization/append 仅在明确存储实现后测 |
| 09 Settings | state update/read contention |
| 10 Plugin | plugin scope register/unregister 与 classloader retention |
| 11 LSP | 多文档 request routing、stale response gate |
| 12 Git | repository scope isolation / status burst |
| 13 Search | paged result throughput / cancellation |
| 14 AI | token chunk batching、多个 conversation fan-out |
| 15 Security | redaction cost 与 diagnostics disabled overhead |
| 16 Preview | preview instance churn |
| 17 Lifecycle | subscription start/stop/teardown churn |
| 18 Collaboration | remote delta routing / conflict bookkeeping（不测网络） |

## 3. 源码地图（目标）

```text
flow-event-benchmark/src/jmh/kotlin/com/zerostudio/idea/flow/event/benchmark/
├── core/          PublishThroughputBenchmark.kt, FanOutBenchmark.kt
├── scope/         ScopeMatchingBenchmark.kt, PartitionChurnBenchmark.kt
├── registry/      RegistryContentionBenchmark.kt
├── lifecycle/     SubscriptionLifecycleBenchmark.kt, DomainChurnBenchmark.kt
├── editor/        DeltaBatchBenchmark.kt, JournalBenchmark.kt
├── stream/        BackpressureBenchmark.kt, SlowConsumerBenchmark.kt
├── diagnostics/   DisabledOverheadBenchmark.kt
└── support/       BenchmarkFixtures.kt, BenchmarkEnvironment.kt
```

## 4. 统一测量协议

- JMH forks/warmup/measurement/threads 固定并写入报告；至少覆盖 1/4/8 worker（按 runner 资源）。
- 参数矩阵：1/8/32/128 subscribers/partitions、payload size、buffer capacity、publisher count、scope depth、slow consumer ratio。
- 输出吞吐、sample time、P50/P95/P99、allocation/op、GC count/time、最大队列深度、丢弃/挂起次数。
- 每组记录 commit SHA、runner OS/CPU、JDK、Gradle、heap、GC、JMH 参数和原始 JSON。
- 不使用固定 sleep 估计 drain；用 receipt/sequence barrier 确认所有预期元素被消费。
- Benchmark fixture 自身不能吞掉事件、跳过 receipt 或把 admission 当作处理完成。
- 同一硬件/参数比较基线与改动；报告置信区间/波动，不选择性展示最好一次。

## 5. 性能风险场景

高 fan-out 慢消费者、多个 publisher 争用、scope 深层祖先匹配、注册注销 churn、取消延迟、空闲 partition 回收、长时间 heap retention、payload 分配、诊断启用/关闭开销、编辑器 burst 和终端输出峰值。压测必须同时确认正确性和资源回收。

## 6. Gradle 与 CI

JMH plugin 与依赖版本由 Version Catalog 管理；Benchmark 任务默认不进入普通 app assemble。普通 push 可运行编译/轻量 smoke；完整 JMH matrix 使用 workflow_dispatch 或专门性能 runner。上传 JSON/环境 metadata artifact；CI 不应因普通 runner 噪声设置不稳定的极限性能阈值。

## 7. 验收

至少有可复现原始数据、正确性 receipt、环境元数据、基线对比和结果解释。没有运行结果时标记“待测”；不得把 benchmark 类已编写说成性能已验证。