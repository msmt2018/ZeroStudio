# Flow Event Testing — Fake/测试工具/契约测试模块开发计划与源码地图

> 状态：设计计划。Gradle project：`:flow-event:flow-event-testing`；仅测试/开发依赖，不进入普通 APK runtime。
> Package：`com.zerostudio.idea.flow.event.testing`。

## 1. 职责

提供确定性测试替身、虚拟时钟、事件记录器、可控 collector、背压/取消探针、Contracts 契约断言、生命周期 fake 和可重复压力场景。Testing 不拥有生产事件逻辑，不通过 fake 证明真实 Android/文件系统/Gradle/PTY/网络服务可用。

## 2. 18 域覆盖矩阵

| 域 | Fake / contract fixture |
|---|---|
| 01 IDE 交互 | 可控交互事件源、顺序断言 |
| 02 Editor | fake revision source、delta recorder、journal fixture |
| 03 File/Workspace | 文件变化 fixture、外部修改/冲突注入 |
| 04 Build | fake task progress、取消/失败终态 |
| 05 Terminal | 有界输出 producer、PTY disconnect 模拟 |
| 06 Debugger | 可控高频 sample producer |
| 07 Network | request timeout、断连、乱序响应 |
| 08 Storage | transaction result fixture、存储不足/迁移失败 |
| 09 Settings | configuration snapshot/revision fixture |
| 10 Plugin | plugin load/unload 和 classloader cleanup fixture |
| 11 LSP | stale version、late response、server crash fixture |
| 12 Git | merge conflict、remote failure fixture |
| 13 Search | 分页、增量结果、取消 fixture |
| 14 AI | token chunk、tool approval、agent partial failure fixture |
| 15 Security | permission denied、redaction assertions |
| 16 Preview | reload/renderer failure fixture |
| 17 Lifecycle | fake lifecycle、重复 start/stop/destroy |
| 18 Collaboration | actor revision、disconnect/reconnect、conflict fixture |

## 3. 源码地图（目标）

```text
flow-event-testing/src/main/kotlin/com/zerostudio/idea/flow/event/testing/
├── bus/          FakeEventBus.kt, RecordingEventBus.kt
├── stream/       ControlledSharedFlow.kt, ProbeCollector.kt
├── clock/        TestClock.kt, FakeMonotonicClock.kt
├── lifecycle/    FakeLifecycleOwner.kt, SubscriptionProbe.kt
├── backpressure/ SlowConsumer.kt, BufferProbe.kt
├── contract/     EventContractAssertions.kt, SchemaAssertions.kt
├── journal/      FakeJournalStore.kt, RevisionFixture.kt
├── privacy/      RedactionAssertions.kt
└── fixture/      DomainFixtures.kt, EventScenario.kt
src/test/          helper self-tests; integration fixtures in consumer modules
```

## 4. 确定性测试规则

- 禁止以固定 sleep 作为并发正确性屏障；使用 CompletableDeferred、Channel barrier、latch、subscriber count 或显式 scheduler。
- 所有 timeout 测试使用可控 monotonic clock；真实 timeout 只做少量 integration test。
- Fake 的语义必须与 Core/Runtime 合同一致；不提供“更宽松”的假实现。
- 记录事件时保存稳定 ID、sequence、scope、timestamp 和 payload 摘要；默认不记录敏感正文。
- 每个测试可重放 seed；随机测试失败需输出 seed 和最小复现轨迹。
- 测试工具不把内部实现细节泄漏成生产 API。

## 5. 测试层级

Unit：纯函数、identity、schema、delta、状态机。
Contract：producer/consumer 对事件字段、终态、顺序、redaction 的共同约定。
Concurrency：publish/register/cancel/close race，重复关闭、并发请求。
Integration：真实模块组合、Lifecycle、Compose、编辑器、Gradle adapter。
Stress/soak：慢消费者、高频流、长时注册/注销、内存回收。
Device：真实 Android 生命周期、系统回调和平台权限。
每层结果分开报告，不以 Fake 通过替代设备验证。

## 6. Gradle 与依赖

Kotlin/JVM 测试库优先；仅当需要 Android Lifecycle fake/Instrumentation helper 时增加 androidTest fixture source set，不能让普通测试工具引入 Android runtime。依赖 Core/Contracts/Runtime/Editor 的测试 API 通过最小 compileOnly/testImplementation 边界组织；避免循环依赖。测试模块不应被生产模块 api/implementation 引用。

## 7. 验收

验证 fake 行为、虚拟时钟单调性、事件断言对顺序/重复/丢失敏感、敏感数据默认脱敏、并发测试无固定 sleep、测试隔离与清理、跨模块 consumer contract test 可复用。CI 必须包含该模块测试但 APK dependency graph 不得包含该模块。