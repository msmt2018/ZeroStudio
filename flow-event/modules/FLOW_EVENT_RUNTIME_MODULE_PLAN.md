# Flow Event Runtime — Hub/Domain/Scope/订阅运行时开发计划与源码地图

> 状态：设计计划；不得把目标类当作当前生产 API。Gradle project：`:flow-event:flow-event-runtime`；Package：`com.zerostudio.idea.flow.event.runtime`。
> 依赖 Core + Contracts；Android Lifecycle 集成通过 Android adapter 或显式可选边界。禁止 Runtime 反向依赖业务 feature modules。

## 1. 职责

Runtime 是组装与生命周期管理层：提供按应用/窗口/账户/项目/文档/会话隔离的 EventDomain、Hub、Scope 注册、订阅管理、请求-响应协调（仅在必要场景）、operation correlation、shutdown 和资源释放。它不重新实现 Core bus，不执行 Build/AI/Git 业务，也不成为全局 Service Locator。

设计原则：
- Hub 是显式依赖注入对象；按 app/window/account/project/document/session 建立域，禁止隐式全局单例造成跨账号/项目串流。
- Scope 身份与授权分离：Scope 过滤不构成安全访问控制。
- command/request/query/event 分层；Command 由明确 handler 执行，Query 优先直接 suspend API，Event 表示已发生事实。
- request-response 需要超时、取消传播、late response 丢弃、单次完成、关联 ID 和错误类型。
- operation 状态机表达 queued/running/paused/cancel-requested/cancelled/completed/failed/partial；不假装拥有 Saga 持久化。
- plugin/window/project unload 时关闭全部订阅、子 Job、回调、资源租约；shutdown 支持部分初始化失败回滚。

## 2. 18 域映射

| 域 | Runtime 责任 |
|---|---|
| 01 IDE 交互 | window/route scope 与订阅协调 |
| 02 Editor | document/editor instance scope、版本上下文传递 |
| 03 File/Workspace | workspace/project scope 生命周期 |
| 04 Build | build operation scope、progress/result correlation |
| 05 Terminal | terminal/session scope 与退出清理 |
| 06 Debugger | debug session scope、采样消费者隔离 |
| 07 Network | request correlation、deadline、retry owner 协作 |
| 08 Storage | persistence operation 生命周期；事务仍由 DB owner |
| 09 Settings | configuration snapshot/revision 注入 |
| 10 Plugin | plugin domain unload 与订阅清理 |
| 11 LSP | server/document request scope、stale response gate |
| 12 Git | repository/operation scope |
| 13 Search | query/index job scope 与取消 |
| 14 AI | conversation/agent/tool scope、审批 request correlation |
| 15 Security | account/permission context 注入与审计边界 |
| 16 Preview | preview instance scope |
| 17 Lifecycle | app/window/process shutdown、资源压力降级 |
| 18 Collaboration | remote session/actor scope；传输断线恢复由 transport owner |

## 3. 源码地图（目标）

```text
flow-event-runtime/src/main/kotlin/com/zerostudio/idea/flow/event/runtime/
├── hub/          EventHub.kt, HubFactory.kt
├── domain/       EventDomain.kt, DomainId.kt, DomainRegistry.kt
├── scope/        DomainScope.kt, ScopeFactory.kt, ScopeOwnership.kt
├── subscription/ ManagedSubscription.kt, SubscriptionRegistry.kt
├── request/      RequestCoordinator.kt, RequestPolicy.kt, PendingRequest.kt
├── operation/    OperationCoordinator.kt, OperationState.kt
├── context/      EventContext.kt, CorrelationContext.kt
├── lifecycle/    DomainLifecycle.kt, ShutdownCoordinator.kt
├── resource/     ResourceLeaseRegistry.kt
├── failure/      RuntimeFailure.kt, StartupRollback.kt
└── internal/     RegistryCleanup.kt, DeadlineClock.kt
src/test/          domain isolation, lifecycle, request race, unload, shutdown tests
```

## 4. 关键状态机

订阅：Created -> Active -> Closing -> Closed；启动失败/handler failure 分支需定义。取消幂等，close 与 cancelAndJoin 的等待语义一致。
Request：Created -> Sent -> Completed | Failed | TimedOut | Cancelled；只能终结一次；迟到结果不覆盖终态；deadline 使用 monotonic clock，测试使用 fake clock。
Operation：Created -> Queued -> Running -> Paused/CancelRequested -> terminal；PartialOutcome 不能被压成 Completed。实际执行仍属于业务 Executor。
Domain：Open -> Closing -> Closed；关闭时拒绝新注册/请求，按依赖顺序释放子域，初始化中途失败要回滚已注册资源。
隔离：切换 account/project/window 后不得把旧域事件送到新域；权限校验由调用方/授权层负责，不能把 scope 当 ACL。

## 5. 18 域协作路径

统一链路建议：Feature producer -> Contracts fact/command DTO -> Runtime 选择 Domain/Scope/handler -> Core 投递 -> Feature consumer；Android 只适配平台生命周期；Editor 高频增量绕开通用大广播，走 Editor stream。Testing 提供 deterministic fake；Diagnostics 通过 observer 接入，不阻塞发布路径；Benchmark 不进入 APK。

## 6. Gradle 与实现顺序

Kotlin/JVM library。先完成 Hub/Domain/Scope 的显式注入和隔离，再订阅 Registry/teardown，再做 RequestCoordinator（仅当存在真实 request-response producer/consumer），最后 operation lifecycle/shutdown/resource lease。不可先创建万能 EventBus facade。
新增模块判断：如果 request coordinator 与 runtime 共用生命周期/依赖，不拆；若 IPC/持久化 transport 将来需要独立依赖边界，单独 ADR 论证后再新增，不预建空模块。

## 7. 测试与验收

并发创建/销毁域、跨账号/项目隔离、嵌套 scope、订阅重复关闭、handler 异常、request timeout/cancel/late response/race、fake monotonic clock、partial startup rollback、plugin unload classloader GC、domain shutdown、系统压力降级、操作 partial outcome、资源 lease 双重释放、并发 publisher 事件循环/重入检测。
验收必须证明无泄漏、无跨域投递、关闭后无新工作、请求 exactly-one terminal result（仅限协调器内存生命周期），且不宣称跨进程 exactly-once。