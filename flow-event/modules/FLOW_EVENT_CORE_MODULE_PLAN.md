# Flow Event Core — 核心模块开发计划与源码地图

> 状态：规划与现有实现审计文档；不是实现完成声明。Core 是八模块的语义基础。任何 API 状态以源码、测试和精确 SHA 的 CI 为准。
> Gradle project：`:flow-event:flow-event-core`；Package：`com.zerostudio.idea.flow.event.core`
> 依赖：Kotlin/JVM + kotlinx-coroutines-core；禁止 Android、Compose、业务 Contracts、Runtime、数据库和网络依赖。

## 1. 职责与边界

Core 负责进程内事件原语、类型/身份、投递语义和订阅资源的确定性管理。它不负责定义 IDE 业务名词，不拥有业务 Repository，不执行 Build/Terminal 操作，不实现 Android 生命周期，不承诺持久化、IPC、Exactly-once 或业务处理完成 ACK。

API 必须显式区分：
- 广播：所有匹配 collector 都可观察同一事件；容量与慢消费者语义写入契约。
- 状态：只保证最新值；允许 conflation，不用于要求每个中间变更均可见的 Journal。
- 工作队列：多个 worker 竞争消费；单条消息至多交给一个消费者，不伪装广播。
- 派生流：filter/map/transform 等普通 Flow operator 优先，不重复包装。
- 可靠工作：需要持久化、ACK、重试、恢复时由上层明确引入存储/执行器，不由 SharedFlow 推断。

## 2. 对 18 个业务域的支撑边界

| 业务域 | Core 提供的通用能力 | Core 不提供 |
|---|---|---|
| 01 IDE 交互 | 类型安全事件、scope、订阅取消 | 点击/导航业务逻辑 |
| 02 Editor | 有序投递原语、序列/身份基础 | 文档变更模型、Journal |
| 03 File/Workspace | 事件投递和隔离 | 文件系统监听与资源句柄 |
| 04 Project/Build | 有界流、取消语义 | Gradle Task 执行/进度解析 |
| 05 Terminal | 有界广播/队列原语 | PTY、stdout/stderr 管理 |
| 06 Debugger/Profiler | Flow/Channel 基础 | 高频采样聚合策略 |
| 07 Network | request/correlation 标识基础（若 API 已存在） | HTTP、重试、凭据管理 |
| 08 Storage | 事件通知原语 | 事务、持久化 |
| 09 Settings | StateFlow/状态容器原语 | 配置仓库 |
| 10 Plugin | 订阅句柄和资源释放 | 插件加载/类加载器 |
| 11 LSP | 类型安全、取消和序列关联基础 | LSP 协议和 stale response 规则 |
| 12 Git | 作用域隔离和广播 | Git 命令执行 |
| 13 Search/Index | 有界流、增量消费原语 | 索引与分页存储 |
| 14 AI/Agent | 分区流、取消语义 | Agent/Tool/审批执行 |
| 15 Notification/Security | 通用事件承载 | 权限、身份认证和密钥 |
| 16 Preview/WebView | Scope 与订阅生命周期 | WebView 对象与渲染 |
| 17 Lifecycle/Resource | Subscription 生命周期原语 | Android Lifecycle owner |
| 18 Collaboration | 顺序/身份原语 | 网络传输、CRDT/冲突解决 |

## 3. 源码地图（目标组织，不代表文件已存在）

```text
flow-event-core/src/main/kotlin/com/zerostudio/idea/flow/event/core/
├── identity/       EventId.kt, EventSequence.kt, CorrelationId.kt
├── metadata/       EventMetadata.kt, EventEnvelope.kt
├── topic/          EventTopic.kt, TopicSchema.kt
├── scope/          EventScope.kt, ScopeId.kt, ScopeMatcher.kt
├── bus/            EventBus.kt, ScopedEventBus.kt, InMemoryEventBus.kt
├── stream/         SharedEventStream.kt, StateEventStream.kt, ChannelEventStream.kt
├── subscription/   SubscriptionHandle.kt, SubscriptionOptions.kt
├── delivery/       PublishResult.kt, DeliveryPolicy.kt, OverflowPolicy.kt
└── internal/       PartitionRegistry.kt, SubscriberRegistry.kt, Cleanup.kt
src/test/kotlin/.../core/
├── identity/ topic/ scope/ bus/ stream/ subscription/
├── concurrency/   MultiPublisherTest.kt, RegistryRaceTest.kt
├── lifecycle/     CancelAndJoinTest.kt, PartitionCleanupTest.kt
└── semantics/     BroadcastVsQueueTest.kt, AdmissionVsHandlingTest.kt
```

实现时先对照仓库实际文件归并重复身份定义；上图是职责地图，不能为了逐项对应而复制现有类。

## 4. API 与语义验收

1. Topic 的 payload 类型与 schemaVersion 绑定；活动分区内不允许同 ID 类型漂移。
2. Scope 匹配规则明确（exact / self-and-descendants）；祖先拓扑冲突必须在回调前拒绝。
3. Broadcast 的缓冲共享范围、容量、挂起和 tryPublish 结果精确定义。
4. Accepted 只表示进入流缓冲，不表示 handlers 已完成。
5. State stream 的更新原子性、conflation 和初始值语义明确。
6. Channel 的 FIFO、竞争消费、close drain 与 cancel discard 语义明确。
7. cancel、cancelAndJoin、close、publisher cancellation 的资源释放和异常传播可测试。
8. 不吞 CancellationException；不把异常伪装成正常投递结果。
9. 动态 Topic/Scope 注册在最后引用释放后清理，避免插件类加载器泄漏。
10. 不在公共 API 泄漏内部实现类、Android 类型或业务类型。

## 5. 开发顺序

P0：清理 EventId/EventSequence 重复声明、编译错误和 settings 重复 include；以实际仓库源码为准。
P1：身份、Topic、Scope 和 metadata 合同；再完成 broadcast/state/queue 三种原语。
P2：并发注册/注销、多个 publisher、多个匹配 partition、关闭竞态与取消压力测试。
P3：资源回收、长时 heap retention、慢消费者、背压与公平性测试。
P4：公开 API/KDoc、Java/Kotlin 互操作、依赖边界、CI 验收。
只有 Core 的准确 HEAD CI 通过并完成语义审查后，才允许 Contracts/Runtime 把它作为稳定基础。

## 6. Gradle 与依赖

- Kotlin/JVM library；coroutines 以 API 暴露，因为 public signatures 暴露 Flow 类型。
- 不引入 Android plugin、Compose BOM、serialization、数据库或网络库，除非明确的 Core API 需求通过 ADR。
- 版本统一由 Version Catalog 管理；避免模块内硬编码版本。
- 禁止 Core 反向依赖 Contracts/Runtime/Android/Editor。

## 7. 测试与交付

单元测试覆盖 ID 相等性/验证、schema、scope ancestry、并发 dispatch、注册/注销竞争、慢消费者、缓冲满、无订阅者、取消、异常隔离、close/cancel、partition 清理和 classloader 引用释放。
性能报告必须记录 JDK、Gradle、设备/runner、CPU、GC、参数、warmup/measurement、吞吐、P50/P95/P99、分配率；无原始结果不得写“提升 X%”。
建议命令：`./gradlew :flow-event:flow-event-core:test :flow-event:flow-event-core:check`。
完成定义：API 语义审查 + 全测试 + 依赖审查 + exact-head CI green + parent map 同步。