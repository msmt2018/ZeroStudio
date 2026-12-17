# Flow Event Android — Android Lifecycle / Compose / Platform Callback 适配计划与源码地图

> 规范来源：父计划第 1–7、10–12、14.2–14.4 节；模块状态：P4 Android 适配进行中；Lifecycle Flow/Core/EventDomain subscription adapter、有界 callbackFlow adapter 与 ConnectivityManager 状态源已实现，正式 Gradle 验证受根 AGP 9.5.0 解析阻塞。
> Gradle project：`:flow-event:flow-event-android`；Package：`com.zerostudio.idea.flow.event.android`。
> 类型：Android Library。依赖 Core + Runtime + AndroidX Lifecycle；Compose Runtime 按需依赖。不得依赖业务 feature，不让 Core/Runtime 反向依赖 Android。

## 1. 模块职责

将 Android 生命周期、Compose collector、主线程 dispatcher、系统/平台 callback、监听器注册与释放桥接到 Core 的 Flow/Subscription API。平台对象仅在 adapter 内部短暂持有，不进入公共事件 payload。

- Lifecycle STOP：停止 UI collection/监听器；START：重新收集并从 StateFlow 获取当前状态。不得承诺 STOP 期间 SharedFlow ephemeral event 自动补发。
- Activity/Fragment 重建：旧注册必须取消，新实例不得重复订阅；ViewModel scope 清理与 UI collector 清理分离。
- Compose 重组不得重复创建永久订阅；一次性 UI effect 不能借事件流替代 Navigation/回调。
- callbackFlow 必须在 awaitClose 注销 listener；注册失败、重复 attach、close 竞态和 callback exception 均有明确结果。
- Main dispatcher 只用于确需 UI 操作；IO/Default 不由通用 adapter 隐式切换。
- multi-window、multi-activity、多个 editor instance 必须隔离 scope。
- SavedState 只保存显式选择的 UI 状态/效果策略，不保存任意事件队列。

## 2. 四级模型在 Android 层的落地

| 级别 | Android 用法 | 限制 |
|---|---|---|
| L1 | Compose callback、StateFlow collectAsStateWithLifecycle、Lifecycle-aware local flow | 局部点击、输入和状态提升不升级为全局 EventHub |
| L2 | Activity/Window/permission/network 等跨组件事实经 Core Topic/Scope | Lifecycle adapter 不定义业务 DTO |
| L3 | Terminal/Editor/Build/LSP 高流量 UI collector 的生命周期控制 | 不把 collector STOP 当作生产任务取消；不丢关键终态 |
| L4 | 不由 Android adapter 提供 durable queue/ACK/replay | 后台可靠工作由业务 owner + 持久化执行器负责 |

## 3. 18 个业务域的平台适配地图

| # / 业务域 | Android adapter 职责 | 明确不负责 |
|---|---|---|
| 01 IDE 交互 | Window focus/resize、系统 back、键盘/输入法、Insets、系统快捷键等平台事实桥接 | 普通 Compose click/hover/selection callback 与导航业务 |
| 02 Editor | Activity/window focus、IME、selection handle/viewport UI collector 生命周期；多 EditorInstance 区分 | DocumentChange、transaction、revision、Journal、Sora 领域语义 |
| 03 File/Workspace | SAF permission grant、URI 授权生命周期、存储挂载变化的 callback adapter | File tree、watcher 领域状态、文件读写和冲突处理 |
| 04 Project/Build | 前后台/进程限制影响 Build UI collector 的生命周期状态 | Gradle sync/build/task 执行、日志解析、取消真实进程 |
| 05 Terminal/ADB/Fastboot | IME、Insets、窗口尺寸、前后台 UI collection；必要的系统服务连接回调 | PTY、shell、ADB/Fastboot 命令和输出协议 |
| 06 Debugger/Profiler | Debug UI 生命周期、设备/进程内存压力 callback | Debug protocol、采样聚合、Profiler 业务 |
| 07 Network | ConnectivityManager callback 注册/注销、Network state snapshot | HTTP/WebSocket、retry、认证、网络请求结果 |
| 08 Storage/Database | storage availability/permission/low-storage 系统状态桥接 | DB transaction、cache、持久化、迁移 |
| 09 Settings/Theme | configuration/locale/font scale/dynamic color/theme 环境变化；accessibility/RTL 相关平台变化 | Preference Repository 和配置权威状态 |
| 10 Plugin/Provider | Android Service/Receiver binding/unbinding；插件宿主生命周期边界 | 插件注册表、能力授权、classloader 生命周期策略 |
| 11 LSP | LSP UI collector 随 Lifecycle 管理；Main-thread UI dispatch | LSP requestId、stale response、协议 transport |
| 12 Git | Connectivity/SAF 权限等平台状态供 Git owner 消费 | Git operation/repository state |
| 13 Search/Index | 搜索/索引 UI collector 与前后台限制协调 | 索引任务执行、分页和结果存储 |
| 14 AI/Agent/Tool | Conversation UI stream collector 生命周期；approval UI effect 交付策略 | Agent 执行、tool approval authority、prompt/token 持久化 |
| 15 Notification/Permission/Auth/Security | Runtime permission request/result、notification permission、系统认证/证书 UI callback（如适用） | 安全策略、凭据、权限决策、通知持久化 |
| 16 Preview/WebView/Design | WebView/window callback adapter、renderer UI 生命周期 | WebView/renderer 实例进入事件 payload；设计模型与布局算法 |
| 17 Application/Lifecycle/Resource | ProcessLifecycle、Activity/Fragment/ViewModel lifecycle、memory/low-storage/process importance callback | Core 自动感知 Android lifecycle；业务资源 owner 的 dispose |
| 18 Collaboration/Remote/Sync | Connectivity/foreground/background 状态桥接、multi-window session UI collector | Remote transport、actor/revision/conflict/CRDT |

## 4. 目标源码地图

```text
flow-event-android/src/main/kotlin/com/zerostudio/idea/flow/event/android/
├── lifecycle/
│   ├── [x] LifecycleEventCollector.kt
│   ├── [x] LifecycleSubscription.kt
│   ├── [x] LifecycleFlowExtensions.kt
│   ├── [x] LifecycleSubscriberExtensions.kt
│   ├── [x] LifecycleScopedEventBusExtensions.kt
│   └── [x] LifecycleEventDomainExtensions.kt
├── compose/       # Reuse collectAsStateWithLifecycle/flowWithLifecycle; keep UI effects local
├── dispatcher/    # Reuse Dispatchers.Main/IO/Default; no wrapper-only dispatch API
├── callback/
│   ├── [x] CallbackFlowAdapter.kt
│   ├── [x] ListenerRegistration.kt
│   ├── [x] CallbackRegistrationGuard.kt
│   └── [x] CallbackBufferOverflowException.kt
├── connectivity/
│   ├── [x] AndroidConnectivityPlatform.kt
│   ├── [x] ConnectivityMonitor.kt
│   ├── [x] ConnectivityPlatform.kt
│   ├── [x] NetworkConnectivityState.kt
│   └── [x] NetworkTransport.kt
└── util/          # Activity/Fragment are LifecycleOwner; use Core EventScope directly
```

测试地图：
```text
src/test/          [x] LifecycleFlowExtensionsTest.kt (stop/restart/destroy)
                   [x] CallbackFlowAdapterTest.kt (unregister/overflow/register failure)
                   [x] CallbackRegistrationGuardTest.kt (close/attach race)
                   [x] ConnectivityMonitorTest.kt (initial snapshot/race/change/cleanup)
                   [x] NetworkConnectivityStateTest.kt (capability, metered and immutability invariants)
                   [x] ConnectivityLifecycleTest.kt (stop/restart registration ownership; pending execution)
                   [x] LifecycleEventDomainExtensionsTest.kt (Core upstream released on stop/restart)
src/androidTest/   Activity/Fragment recreation, Compose recomposition, multi-window,
                   process foreground/background, permission callback, Main confinement
```

候选文件需与已有 AndroidX API 比较，能直接使用官方 collectAsStateWithLifecycle/flowWithLifecycle 时优先复用，不为包装 API 而重复造轮子。
当前明确复用 AndroidX `lifecycleScope`、`viewModelScope`、`repeatOnLifecycle`、`flowWithLifecycle`、`collectAsStateWithLifecycle` 和标准 CoroutineDispatchers；`ProcessLifecycleOwner` 由消费端提供为 LifecycleOwner。普通 UI effect、SavedState 策略和 Window scope 由各自 UI/业务 owner 决策，不新增无消费者的包装源码。

## 5. 与其余模块协作

- Core：使用 stream、scope、subscription、dispatcher 合同；不改 Core 语义。
- Contracts：发布纯 Kotlin 业务事实；平台对象、Uri/Intent/Context 不进入契约。
- Editor：把平台输入/窗口变化转给 Editor adapter；Document revision/Journal 不在 Android 层。
- Runtime：Lifecycle owner 可管理 Runtime scope，但 UI collector owner 与后台 operation owner 分开。
- Testing：fake Lifecycle、重复 START/STOP、recreation、callback close、Main dispatcher 测试。
- Benchmark：设备侧 adapter 额外开销用 AndroidX Benchmark/Macrobenchmark；不以 JVM JMH 替代。
- Diagnostics：输出注册数/生命周期状态/泄漏快照；不记录输入正文或敏感系统信息。

## 6. Gradle 与依赖

Runtime is an `api` dependency because the lifecycle extension accepts the public `EventDomain` type.

Android Library；compileSdk/minSdk 与仓库版本目录统一。Lifecycle Runtime 与 Compose Runtime 依赖按真实 API 暴露情况选择 api/implementation；Compose 可选边界不能迫使非 Compose consumer 引入 Compose。禁止业务 Contracts 依赖 Android module；禁止 Android module 依赖 App/UI feature。Testing fixture 不得进入 APK runtime。

## 7. 测试与验收

- Activity/Fragment recreate 前后 active registration 恰好一个；重复 start/stop/close 幂等。
- ViewModel clear、Process foreground/background、multi-window 独立性。
- Compose recomposition 不重复订阅；STOP cancel collection，START 获取最新 State。
- callback register/unregister 成对；注册异常、callback exception、close race 不泄漏。
- Main dispatcher confinement；禁止 UI callback 在错误线程触发。
- permission denied/revoked、SAF URI grant 失效、network callback 重连、low-storage/memory-pressure。
- 不将 UI lifecycle cancel 传播成后台 Build/AI/Terminal operation cancel，除非业务显式绑定。
- exact-head Android compile/test/device test；设备测试证据与 JVM 单测分开报告。

当前 Lifecycle collector 用 `repeatOnLifecycle` 管理每次 active interval 内的 Flow、Core `ScopedEventBus` 或 Runtime `EventDomain` 订阅；停止时取消上游并等待 Core handle 清理，重新启动时建立新订阅。LifecycleSubscription.isActive 表示当前 collection 是否运行，而不是 lifecycle watcher 是否仍存活。Lifecycle adapter 不承诺补发停止期间的 SharedFlow ephemeral event。CallbackFlowAdapter 使用有界缓冲；缓冲溢出以明确异常终止 Flow，不静默丢弃；registration handle 通过 close/attach guard 恰好清理一次。Callback adapter 生产源码离线编译成功，7 项 adapter/registration tests 通过本地 JUnit 兼容运行器；正式 Android Gradle/JUnit 与新增 Lifecycle tests 因根 Gradle 无法解析 `com.android.application:9.5.0` 尚未执行。Compose、ProcessLifecycle、ViewModel scope 和标准 dispatcher API 明确复用 AndroidX/Kotlin 官方 API，不另写包装源码；其他平台 callback 与 device 验收尚未完成。

Connectivity adapter 通过 `ConnectivityPlatform` 隔离 Android API，`ConnectivityMonitor` 对每个 collector 独立注册并在取消时注销；注册竞态通过回调后重新取快照消解，发出 conflated 的最新状态而不承诺保留每次链路切换。`AndroidConnectivityPlatform` 仅暴露传输类别、Internet capability/validation 与 metered 状态，不保留 `Network` 或 `NetworkCapabilities`，要求 manifest 声明 `ACCESS_NETWORK_STATE` 且设备 API 24+。应用层 `ConnectivityEventBridge` 单独持有唯一的 application-scope monitor collector，先注册 `NetworkTopics.events` consumer，再发布完整状态；consumer 更新只读 StateFlow，monitor source failure 会显式记录并以封顶指数退避重试。`IdeSetupConfigurationFragment` 与 `OdSdkToolInstallFragment` 由 Hilt 注入 bridge，以 Lifecycle collector 共享最新状态，保留蜂窝、计量网络和后台流量受限提示。网络事件 topic 没有 replay，StateFlow 只代表最新状态，conflated 更新不是 audit log。Compose 状态读取继续使用官方 `collectAsStateWithLifecycle`。12 项 Connectivity JVM tests 已使用 Gradle 内置 Kotlin 2.3.21、缓存 Coroutines 1.8.0 和本地 JUnit 兼容运行器通过；Android API 使用临时签名 stub 编译，因此不是 Android SDK/API compatibility 证据。bridge 的 Runtime/StateFlow 集成测试新增但尚未执行；正式 app/Android compile 验证仍受 AGP 9.5.0 解析阻塞。新增的 stop/restart 生命周期组合测试尚未执行，Lifecycle/JUnit artifacts 未缓存且 Gradle 被 AGP 9.5.0 解析阻塞；其他业务域的 NetworkTopics consumers、ProcessLifecycle、其他平台 callback/device 验收仍待后续阶段。


## Editor callback adapter compiler reconciliation — 2026-12-16 (PR #644)

The committed editor callback adapter was reconciled with the implemented Android callback API: `callbackFlowFromListener(capacity, register)` is the available public primitive; there is no `CallbackFlowAdapter` class. The adapter now uses the Core `EventDeliveryOptions.DEFAULT_BUFFER_CAPACITY` constant (64) as its finite default. Lifecycle integration binds the EditorEventAdapter document ID from `DocumentChangeDispatcher.documentId`, avoiding duplicate identity configuration. The compile fixes are SOURCE status only until exact-head Android Gradle verification passes. No test sources were added.


## Application diagnostics lifecycle boundary — 2026-12-18

The opt-in Flow Event diagnostics controller is owned by `:core:app`'s Hilt Application composition root, not by `:flow-event:flow-event-android`. The Android adapter module remains platform callback/Lifecycle infrastructure and does not acquire a Diagnostics dependency or retain Activity/Fragment/Context objects. IDEApplication starts diagnostics only after Runtime startup commit; sampling runs in the Runtime Hub-owned scope and is cancelled/joined during Hub close. No Android Lifecycle wrapper was added for this application-level owner.

The default consent is disabled. A Settings UI owner must call `ApplicationDiagnosticsController.setExportConsent`; no such user-facing control is connected yet. Device validation and exact-head Android Gradle compilation remain open. No Android test source or test plan was added.
