# Flow Event Android — Android/Lifecycle/Compose 模块开发计划与源码地图

> 状态：设计计划；不得将目标文件或示例 API 当作已实现。Gradle project：`:flow-event:flow-event-android`。
> Package：`com.zerostudio.idea.flow.event.android`。类型：Android Library。依赖方向：Android -> Core；可选依赖 Lifecycle、Compose Runtime。不得让 Core 反向依赖 Android。

## 1. 模块职责

把 Android 生命周期、Compose 生命周期收集、平台回调、系统广播/监听器的注册与释放适配为 Core 可理解的订阅/状态流。Android adapter 是边界层：平台对象只在 adapter 内部持有，不进入公共事件 payload；不在此定义 IDE 业务事件（Contracts）、不组装全局 Hub（Runtime）、不保存编辑历史（Editor）。

原则：
- UI 一次性动作仍优先回调/Navigation API；跨模块事实才转为事件。
- 生命周期停止时取消 collection/监听器；重新进入时从 StateFlow 获取当前状态，不承诺补发停止期间的 ephemeral SharedFlow。
- Activity/Fragment/View/Context 不得作为事件数据跨生命周期传递。
- 注册与取消必须成对；异常路径、重复 attach、配置变更、进程重建均要覆盖。
- Compose 收集必须遵守 Lifecycle；不得在 Composable 重组时重复创建永久订阅。

## 2. 18 域映射

| 域 | Android adapter 责任 |
|---|---|
| 01 IDE 交互 | 只桥接真正跨组件的系统输入/窗口焦点；局部点击留给 callback |
| 02 Editor | 将 Android 输入/窗口事件交给 Editor adapter；不承载文档正文 |
| 03 File/Workspace | Storage Access Framework 权限/URI 生命周期适配，不泄漏 ContentResolver |
| 04 Build | 前后台/进程状态通知；不控制 Gradle |
| 05 Terminal | 输入法、窗口尺寸、Insets、键盘可见状态适配 |
| 06 Debugger | 生命周期感知的诊断 UI collector |
| 07 Network | Connectivity callback 注册/注销与状态快照 |
| 08 Storage | 存储可用性/权限回调，不替代持久化 |
| 09 Settings | Configuration/locale/theme/dynamic color 环境变化 |
| 10 Plugin | Android Service/receiver 绑定与解绑；插件卸载清理 |
| 11 LSP | 前后台时订阅策略；不改变协议请求状态 |
| 12 Git | 网络/权限状态桥接，不处理 Git |
| 13 Search | 后台扫描 UI 生命周期订阅 |
| 14 AI | 流式 UI 订阅随 Lifecycle cancel；Agent 执行不随 UI collector 误取消 |
| 15 Security | Permission 请求结果适配；不传递凭据 |
| 16 Preview | WebView/窗口回调 adapter，平台对象不进入 payload |
| 17 Lifecycle | Activity/Process lifecycle、系统压力和资源回调 |
| 18 Collaboration | 网络/前后台状态桥接；离线缓存策略归业务层 |

## 3. 源码地图（目标）

```text
flow-event-android/src/main/kotlin/com/zerostudio/idea/flow/event/android/
├── lifecycle/   LifecycleEventCollector.kt, LifecycleSubscription.kt
├── compose/     CollectAsFlowWithLifecycle.kt, EventEffect.kt
├── callback/    CallbackFlowAdapter.kt, RegistrationHandle.kt
├── process/     ProcessLifecycleAdapter.kt, MemoryPressureAdapter.kt
├── network/     ConnectivityAdapter.kt
├── storage/     StoragePermissionAdapter.kt
├── window/      WindowStateAdapter.kt, InsetsAdapter.kt
└── internal/    MainDispatcherChecks.kt, AndroidResourceCleanup.kt
src/test/        adapter contract tests
src/androidTest/ lifecycle recreation, Compose lifecycle, callback registration tests
```

具体 API 名称需先检查仓库已有 Lifecycle/Compose 依赖与命名约定，避免和 lifecycle-runtime-compose 已有能力重复包装。

## 4. 生命周期与状态机

- CREATED/STARTED/RESUMED/PAUSED/STOPPED/DESTROYED 的订阅策略按用例选择；默认 UI 订阅至少 STARTED。
- STOPPED：取消 collector 或停止外部回调；不得仅暂停而继续无限缓冲 UI 事件。
- STARTED 恢复：重新收集；状态从 StateFlow/Repository 获取。瞬时事件如果要求不丢失，必须有 owner-managed queue/保存状态机制，不能声称 SharedFlow 自动回放。
- Activity recreation：旧 owner 的 handle 全部释放，新 owner 重新注册；不能重复回调。
- Compose：使用 lifecycle-aware collect；副作用 key 必须稳定，dispose 时关闭资源；不得把事件当作可重放 UI state。
- Process death：不承诺订阅恢复；持久任务恢复交由 WorkManager/业务持久化机制。

## 5. 依赖与 Gradle

Android Library plugin；compileSdk/minSdk 与 ZeroStudio 主 app 统一；Lifecycle 与 Compose 依赖从 Version Catalog 引入。若 adapter 只需要 Lifecycle，不应为了少量 API 强制依赖 Compose；可用 source set/可选独立 artifact，只有真实消费证明需要独立发布时才拆 Gradle 模块。Core 作为 api/implementation 的选择按公开签名决定。

## 6. 测试与验收

Robolectric/Instrumentation 选择按现有测试体系；测试覆盖生命周期边界、配置变更、重复 attach、快速 start/stop、callback 异常、取消时释放监听器、权限拒绝、网络回调频率、Compose 重组、STOP/START 丢失语义、Activity destroy 后无回调、Context/Activity 不被长期引用。
不得仅凭单元测试声称真机系统回调验证通过。交付需 exact-head CI、lint、Android compile、instrumentation（若环境可运行）和依赖图检查。