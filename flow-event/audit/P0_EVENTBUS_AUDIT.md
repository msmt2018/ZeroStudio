# P0 — 旧事件系统与现有事件流审计

> 审计基线：`main` HEAD `5f7c27b1cac06b3b918391f276a6c170f7d429f4`（2026-12-12）；生产源码基线 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`，之后 10 个提交仅修改文档。
> 历史审计分支：`feat/flow-event-p0-audit`
> 状态：GitHub 索引层面的初步源码盘点已刷新；全仓本地静态扫描、生成源码/注解处理器核验、构建验证和逐调用点生命周期核验仍待完成，P0 未关闭。
> 本文只记录仓库当前源码证据，不把规划中的 18 个业务域误认为现有代码已经实现。

## 1. 审计范围与方法

已检查：
- 根 `settings.gradle.kts`、`gradle/libs.versions.toml`。
- 旧 EventBus 三模块的 Gradle 配置、事件契约、核心 API、Android 主线程实现。
- GitHub 默认分支代码搜索：`EventBus.getDefault`、`@Subscribe`、`ThreadMode`、`postSticky`、`getStickyEvent`、`removeStickyEvent`、`cancelEventDelivery`、`EventBusBuilder`、`EventReceiver`、`org.greenrobot.eventbus` 等。
- IDE 自有业务模块中的事件生产者、订阅者、文档事件分发器和项目管理器。
- Sora Editor 的独立 EventManager。
- ChatAI 中独立的 AppEventBus，以及现有 SharedFlow/StateFlow/Channel 使用点。
- 构建服务回调式进度事件。

限制：
- GitHub 递归 Tree API 返回 `truncated=true`（44,309 条树记录），不能将该树响应视为完整仓库文件清单。
- GitHub Code Search 结果受索引与结果数量限制；搜索未命中不等价于本地 grep 证明不存在。
- 当前未在本地工作树执行 ripgrep、Gradle 构建或测试。因此本报告是可复核的初步盘点，不宣称 P0 的本地 exhaustive audit 已最终关闭。
- `debugger/AndroidStudio断点调试器源码/` 包含大量上游/第三方源码。其内部 Flow/Event API 不应因关键词命中而整体迁入 ZeroStudio 的应用级事件总线。

## 2. 当前事件基础设施盘点

### 2.1 旧 Greenrobot EventBus

三个 Gradle 模块：
- `:event:eventbus` — Java/Kotlin JVM library，核心发布订阅实现。
- `:event:eventbus-android` — Android library，提供 Android 主线程 Handler 支持。
- `:event:eventbus-events` — Android library，IDE 业务事件契约；向下 API 暴露旧 EventBus。

根 `settings.gradle.kts` 已 include 三个模块。当前主要依赖关系：
- `core:common` 对 `eventbus-android` 和 `eventbus-events` 使用 api 暴露。
- `core:projects`、`core:app`、`editor:impl`、`utilities:preferences` 直接或间接依赖旧事件模块。
- `annotation:processors` 依赖 `event:eventbus`，为 `@Subscribe` 生成 SubscriberInfoIndex。
- `annotation:processors-ksp` 当前 Gradle 文件未显示依赖旧 EventBus；需确认它是否承载另一套无关处理器。

核心语义：
- 单例入口 `EventBus.getDefault()`，在 `IDEApplication.onCreate` 通过 `EventBus.builder()` 安装默认实例。
- Application 安装 `AppEventsIndex`、`EditorEventsIndex`，然后注册 Application 自身。
- `@Subscribe` 支持 `threadMode`、`sticky`、`priority`。
- `ThreadMode` 包含 POSTING、MAIN、MAIN_ORDERED、BACKGROUND、ASYNC。
- 支持事件类型继承、粘性事件存储、无订阅者事件、订阅者异常事件、异步线程池和生成索引。
- `eventbus-events/Event.java` 允许使用 `put(Class, Object)` / `get(Class)` 附加任意对象；这是隐式依赖和生命周期泄漏风险，迁移时必须逐项显式化，不能照搬通用对象 Map。
- EventBus 允许发布任意对象，不要求事件必须继承业务 Event 基类；例如 InstallationResultEvent 就是普通 data class。

### 2.2 旧业务事件契约

已检查到的契约文件：

| 领域 | 现有事件/契约 | 主要问题或迁移注意 |
|---|---|---|
| Editor/Document | DocumentOpen、DocumentClose、DocumentChange、DocumentSave、DocumentSelected | 使用 Path；模型字段可变；Change 含 changedText、可选 newText、version、changeType、changeDelta、changeRange；需确认 newText 是否为完整文档快照及事件频率 |
| Editor Activity Lifecycle | OnCreate、OnStart、OnResume、OnPause、OnStop、OnDestroy | 与 Android Lifecycle 语义重复；应评估改用 Lifecycle API，而非简单逐个重建事件 |
| File | FileCreation、FileDeletion、FileRename | 负载为 File；需要稳定 Resource/File ID 与项目作用域 |
| File Tree | FileClick、FileLongClick、ListProjectFilesRequest、ExpandTreeNodeRequest、FileContextMenuItemClick | 既有通知也有命令式请求；Node/FileObject/SheetOption 不宜直接成为跨模块公共事件负载 |
| Preferences | PreferenceChange(key, Any?)、PreferenceRemove(key) | Any? 不具备稳定 schema；配置当前值更适合 StateFlow |
| Project | ProjectInitialized | 当前事件通过 Event.get(IWorkspace::class.java) 附加 Workspace 对象；应替换为稳定 ID/状态查询 |
| Installation | InstallationResultEvent(Intent) | Intent 直接作为事件负载；需要提取明确结果字段，避免持有 Activity/Context 相关数据 |

另外 `core/app/.../events/FileTree.kt` 中的三个 File Tree 事件仍继承旧 Event 基类；`InstallationResultEvent.kt` 则未继承该基类，但仍可由 EventBus 发布/订阅。

### 2.3 已定位的旧 EventBus 调用点

代码搜索 `EventBus.getDefault` 返回 20 个匹配结果，涉及以下 IDE 源码文件（重复调用已按文件合并）：

**生产者/发布路径**
- `core/app/.../actions/filetree/BaseFileTreeAction.kt` — 文件树刷新请求。
- `core/app/.../handlers/FileTreeActionHandler.kt` — 文件树刷新/展开请求，且向两个不同包下的 ListProjectFilesRequestEvent 发布。
- `core/app/.../actions/filetree/NewFileAction.kt` — 文件创建。
- `core/app/.../actions/filetree/DeleteAction.kt` — 文件删除；先更新 FileManager，再发布。
- `core/app/.../actions/filetree/RenameAction.kt` — 文件重命名；先更新 FileManager，再发布。
- `core/app/.../services/InstallationResultReceiver.kt` — Android BroadcastReceiver 将 InstallationResultEvent(Intent) 发布到全局总线。
- `core/common/.../managers/PreferenceManager.java` — PreferenceChange/Remove。
- `editor/impl/.../EditorEventDispatcher.kt` — Document Open/Change/Save/Close/Selected。
- `core/app/.../handlers/EditorActivityLifecyclerObserver.kt` — 编辑器 Activity 生命周期事件。
- `core/app/.../fragments/sheets/OptionsListFragment.java` — 文件上下文菜单动作。
- `core/app/.../fragments/git/GitProjectsFragment.kt` — Git/FileTree 相关请求和通知。
- `core/projects/.../ProjectManagerImpl.kt` — ProjectInitialized。

**订阅/注册路径**
- `core/common/.../app/BaseIDEActivity.kt` — onStart 注册、onStop 注销；订阅 PreferenceChange。
- `core/app/.../app/IDEApplication.kt` — 安装全局索引并注册 Application；订阅 PreferenceChange。
- `core/app/.../fragments/sidebar/FileTreeFragment.kt` — onCreateView 注册；需继续核对 onDestroyView/生命周期注销。
- `core/app/.../fragments/sidebar/DataFileTreeFragment.kt` — onCreateView 注册、onDestroyView 注销。
- `core/app/.../fragments/git/GitProjectsFragment.kt` — onStart 注册、onStop 注销。
- `core/app/.../ui/CodeEditorView.kt` — attach 注册、detach 注销；订阅 PreferenceChange。
- `editor/impl/.../IDEEditor.kt` — 编辑器实例注册/注销；需继续核对释放路径。
- `event/eventbus-events/.../EventReceiver.kt` — 通用 register/unregister 默认实现。
- `core/projects/.../ProjectManagerImpl.kt` — 实现 EventReceiver；通过编辑器 Activity 生命周期观察者注册/注销。

**注解订阅者搜索命中**
- `BaseIDEActivity.kt`
- `IDEApplication.kt`
- `ProjectManagerImpl.kt`
- `FileTreeActionHandler.kt`
- `DataFileTreeFragment.kt`
- `FileTreeFragment.kt`
- `CodeEditorView.kt`
- `EditorHandlerActivity.kt`
- `GitProjectsFragment.kt`
- `BaseEditorActivity.kt`
- 另有 EventBus 自身的 SubscriberMethodFinder、注解处理器，以及 Sora 编辑器内同名注解/机制命中；必须按 import/package 区分，不能把它们全部当作 Greenrobot subscriber。

### 2.4 线程模式与 Sticky/优先级使用情况

已定位业务订阅方法明确使用：
- MAIN：UI、文件树、偏好设置、编辑器活动处理。
- BACKGROUND：ProjectManager 的文件创建处理。
- ASYNC：ProjectManager 的文档保存处理。

`ThreadMode` 还支持 POSTING、MAIN_ORDERED。当前代码搜索未找到这些模式在 IDE 业务订阅者中的明确用法，但需要本地 grep 和生成索引检查后才能确认。

Greenrobot 核心实现支持 Sticky、priority、event inheritance、异常和无订阅者通知。当前代码搜索只找到 Sticky API 的实现/注解定义，未定位到明确的业务 `postSticky` 调用；不能据此删除 Sticky 能力，P0 本地扫描需要确认：
- `postSticky` / `getStickyEvent` / `removeStickyEvent`
- `@Subscribe(sticky = true)`
- `@Subscribe(priority = ...)`
- `cancelEventDelivery`
- `EventBus.builder()` 自定义开关、索引、默认实例安装。

### 2.5 其他并存的事件系统（重要）

#### A. Sora Editor EventManager

位置：`editor-core/sora-editor/src/main/java/io/github/rosemoe/sora/event/`

这是编辑器内核自己的事件系统，不是 Greenrobot EventBus：
- 每个 Editor 可拥有 root EventManager，插件/子组件可创建 parent-child EventManager。
- 事件按精确事件类型分发，不做父类事件类型匹配。
- 支持拦截目标、receiver 自行取消订阅、SubscriptionReceipt 从任意线程注销。
- 使用锁保护 receiver 列表并有接收者数组缓存。
- 当前 Sora 内部大量编辑器交互依赖它。

结论：保留 Sora 内部事件系统，不做整体替换。通过 `SoraEditorEventAdapter` 选择性桥接跨模块确实需要的事件；不要把每次按键、光标或内部绘制事件全部转发到全局总线。

#### B. ChatAI AppEventBus

位置：`core/chatai/app/.../data/event/AppEventBus.kt`

- 自定义 Koin 单例。
- 使用 `MutableSharedFlow<AppEvent>(extraBufferCapacity = 16)`。
- 当前契约只有 `AppEvent.Speak(text)`。
- `LocalTools` 和内置工具 UI 负责 emit；`RouteFragment` 收集后调用 TTS。
- 这是一个独立的、实际使用中的应用内 SharedFlow 事件总线。可以评估通过 Flow Event 的 scoped topic/adapter 统一，但迁移不应改变 TTS 行为或把 ChatAI 所有内部 Flow 全局化。

#### C. ProjectFlowBus

位置：`core/projects/.../IProjectManager.kt`

- `MutableSharedFlow<Any>(extraBufferCapacity = 64)`。
- 通过 `tryEmit` 发布任意类型。
- 仓库代码搜索只找到声明，没有找到生产者或消费者调用点。
- 初步判断为未使用/遗留抽象；P0 本地扫描确认无引用后，列入清理候选，不应作为新架构基础 API。

#### D. MainViewModel UI Effect Flow

位置：`core/app/.../viewmodel/MainViewModel.kt`

- `MutableSharedFlow<MainEvent>(extraBufferCapacity = 5)`。
- 事件为 OpenProjectSuccess、ShowMessage、RequestConfirmOpen。
- 这是 ViewModel 范围内的 UI 一次性效果流，不是进程级跨模块事件总线。
- 原则上保留 ViewModel/Compose Lifecycle 消费边界；只有确有跨模块订阅需求时才通过适配器桥接。

#### E. 其他 Flow / callback / Listener

- 仓库中大量 `StateFlow`、`SharedFlow`、`Channel`、`callbackFlow` 属于 Repository、ViewModel、网络 SSE、ADB/Debugger 上游库和设备服务内部实现。
- 不应仅凭 API 名称把它们统一迁移到一个全局 EventHub。
- `GradleBuildService.EventListener` + Tooling API `ProgressEvent` 是构建进度回调通道，带有 UI 线程切换；未来可按 Build Domain 适配，但必须保留构建服务生命周期、取消和进度语义。
- ADB、LSP、网络 SSE、音频/TTS、终端 PTY 等已有专用流或回调应先检查所有权与数据量，再决定是桥接、保持局部 API，还是迁移为专属 domain stream。

### 2.6 已逐文件核对的订阅方法与注册/注销边界

| 订阅类 | 方法 | 模式 | 当前注册/注销边界 |
|---|---|---|---|
| BaseIDEActivity | onBasePreferenceChanged | MAIN | Activity onStart 注册、onStop 注销 |
| IDEApplication | onPrefChanged | MAIN | Application onCreate 注册；进程级对象，没有显式注销 |
| ProjectManagerImpl | onFileSaved | ASYNC | 通过 EditorActivityLifecycleObserver / EventReceiver 在 Activity onStart/onStop 注册/注销 |
| ProjectManagerImpl | onFileCreated、onFileDeleted、onFileRenamed | BACKGROUND | 同上 |
| FileTreeActionHandler | onFileClicked、onFileLongClicked、onFileOptionClicked | MAIN | 通过 EditorActivityLifecycleObserver 管理 |
| DataFileTreeFragment | onGetListFilesRequested、onGetExpandTreeNodeRequest | MAIN | onCreateView 注册、onDestroyView 注销 |
| FileTreeFragment | onGetListFilesRequested、onGetExpandTreeNodeRequest | MAIN | onCreateView 注册、onDestroyView 注销 |
| CodeEditorView | onPreferenceChanged | MAIN | onAttachedToWindow 注册、onDetachedFromWindow 注销 |
| EditorHandlerActivity | onFileRenamed、onDocumentChange、onDocumentSaved、onBasePreferenceChanged | MAIN | 继承 BaseIDEActivity 的 Activity onStart/onStop 注册/注销 |
| GitProjectsFragment | onListProjectFilesRequest | MAIN | onStart 注册、onStop 注销 |
| BaseEditorActivity | onInstallationResult | MAIN | 继承 BaseIDEActivity 的 Activity onStart/onStop 注册/注销 |

IDEEditor 的注册/注销不是 Activity 级：
- onAttachedToWindow 调用 registerToEventBusIfNeeded。
- onDetachedFromWindow 调用 unregisterFromEventBusIfNeeded。
- release resources 时再次调用 unregisterFromEventBusIfNeeded。
- register/unregister 包含 try/catch，失败仅 debug log。
- 需要测试 attach/detach、release、重复 attach 和异常路径是否始终保持注册数正确。

当前已核对的 UI 订阅者有明确注销路径；但这只是源码逐文件检查，不替代本地自动扫描，也未验证旋转/重建/异常创建等运行时行为。

## 3. P0 关键风险与架构影响

| ID | 发现 | 风险 | 后续要求 |
|---|---|---|---|
| P0-01 | 全局 EventBus 通过 Application 安装生成索引并注册 | 初始化顺序与索引生成是迁移依赖 | 新 Runtime 启动必须明确时序；旧系统移除前检查生成代码和 annotation processor |
| P0-02 | Event 基类允许 Class→Any 对象附加数据 | 隐式契约、对象生命周期和线程安全风险 | 逐个替换为显式强类型字段或稳定 ID；禁止复制任意对象 Map |
| P0-03 | ProjectInitializedEvent 通过 Event.get 附加 IWorkspace | 发布事件与可变业务对象耦合 | 改成 ProjectId/WorkspaceId，订阅者从 repository 查询状态 |
| P0-04 | FileTree 事件直接携带 Node/FileObject/SheetOption | UI/组件对象泄漏到跨模块边界 | 命令式 UI 动作优先回调/接口；跨域事件只携带 ID 和不可变值 |
| P0-05 | InstallationResultEvent 携带 Intent | Android 对象跨层传播 | 映射为 InstallationId、resultCode、packageName、failureReason 等纯值契约 |
| P0-06 | DocumentChangeEvent 字段可变，且 newText 可能是大文本 | 高频复制、乱序和内存压力 | 需要 transaction + before/after version + TextEdit 增量；不得广播完整文档作为常规变更 |
| P0-07 | EditorEventDispatcher 使用 Channel.UNLIMITED | 慢消费者可导致队列无界增长 | 设定容量预算、背压/拒绝策略、版本缺口恢复；销毁时定义 drain 或显式丢弃策略 |
| P0-08 | EditorEventDispatcher.destroy() 关闭 Channel 后立即 cancel Job | 可能取消尚未消费的队列项 | 明确 graceful shutdown：close→drain→join，或有意取消并报告未处理事件 |
| P0-09 | ProjectFlowBus 使用 SharedFlow<Any> + tryEmit | 无类型、无 scope、失败未处理；当前看似无调用 | 本地扫描确认未使用后移除；不得迁入新 API |
| P0-10 | AppEventBus 与 Greenrobot 并存 | 同一业务跨两套 bus，行为语义分散 | 先对 Speak topic 做小范围适配验证，不直接大规模迁移 ChatAI |
| P0-11 | Sora Editor 有独立 EventManager | 全局化会放大高频内部事件和破坏拦截/订阅语义 | 保留内部 EventManager，使用边界 adapter |
| P0-12 | MAIN/BACKGROUND/ASYNC 线程语义混用 | Flow 默认上下文与旧线程模式不等价 | 迁移表逐 handler 指定 dispatcher、串行性、是否允许并发和 UI 生命周期 |
| P0-13 | EventBus 支持 Sticky/priority/继承/异常事件 | 简单 Flow 替换会丢语义 | 先确认真实使用，再决定提供兼容语义或明确删除 |
| P0-14 | UI 注册/注销分布在 Activity、Fragment、View、Editor | 生命周期边界不统一，存在重复注册/漏注销风险 | 每个订阅者记录注册点、释放点、view 生命周期与重建行为 |
| P0-15 | BuildService 以 Listener 交付 ProgressEvent | 构建事件与服务/Tooling 生命周期绑定 | 保留 Listener adapter 与任务 Job 取消语义；构建输出单独批处理 |

## 4. 已发现事件域与 18 域覆盖差距

旧 Greenrobot 业务契约目前集中在：
1. Editor/Document
2. File
3. File Tree
4. Project
5. Settings/Preferences
6. Editor Activity Lifecycle
7. Installation Result

尚未在旧 `eventbus-events` 契约目录中看到 Build、Terminal、Debugger、Network、Storage、Plugin、LSP、Git、Search、AI、Security、Preview、Collaboration 等统一事件契约。它们可能已经由服务回调、Repository/StateFlow、专用子系统 API 实现；需要按业务所有权逐个盘点，不能据旧事件目录缺失就认定功能不存在。

## 5. Gradle 与版本目录现状

- `settings.gradle.kts` 已注册旧三模块，且 `:editor-core:editor-event` 已注册。
- `editor-core/editor-event/build.gradle.kts` 是 Android Library skeleton，当前未见 source 内容；它不是 Sora 的 `EventManager`。
- Version Catalog 已声明 `kotlin-coroutines = 1.11.0` 与 `kotlin-coroutines-core = 1.11.0`，Lifecycle 版本键也已存在；后续新模块应复用现有 catalog/convention，避免再次硬编码。
- `annotation/processors` 仍依赖旧 EventBus，迁移时要处理注解索引生成与构建插件引用。
- `core:common` 对旧 EventBus 使用 api 暴露，意味着下游源码可能通过传递依赖编译；仅搜索显式依赖无法替代 import/call-site 搜索。

## 6. P0 结论与迁移建议

当前不是单一 Greenrobot EventBus 的替换任务，而是至少存在：
1. Greenrobot 全局广播总线；
2. Sora Editor 局部树状事件系统；
3. ChatAI AppEventBus（SharedFlow）；
4. ProjectFlowBus（SharedFlow<Any>，疑似未使用）；
5. ViewModel 作用域 UI Effect Flow；
6. 构建/ADB/LSP/网络/终端等专用 Listener、Channel、Flow 通道。

因此新架构应是**统一契约与可选 Runtime/Adapter**，而不是把所有回调和 Flow 都收编为一个全局单例：
- 跨业务域、需要发现/过滤/作用域管理的事件走 Flow Event。
- ViewModel 局部 UI Effect、组件回调、Repository 状态继续使用局部 API。
- Sora/ADB/LSP/PTY 等高频或协议专用事件保持专用流，必要时桥接稳定摘要/状态。
- State 与 transient event 分离；高频增量流必须有序、有界、可检测缺口。
- Durable/ACK/Replay 仅在真正需要并实现持久化时对外承诺。

## 7. P0 剩余执行清单（关闭 P0 前必须完成）

- [ ] 在完整本地 checkout 对全仓源码执行 ripgrep：`EventBus`、`@Subscribe`、`EventReceiver`、`register/unregister`、`post/postSticky`、`getStickyEvent/removeStickyEvent`、`cancelEventDelivery`、`ThreadMode`、`Event.get/put`、`AppEventBus`、`ProjectFlowBus`。
- [ ] 将每个命中分类为 Greenrobot、Sora、ChatAI、局部 ViewModel Flow、上游/第三方库、无关符号。
- [ ] 完成每个 Greenrobot publisher/subscriber 的调用点矩阵：事件类型、生产者、消费者、线程模式、优先级/sticky、注册时机、注销时机、作用域、负载、频率、异常行为。
- [ ] 检查 `AppEventsIndex`、`EditorEventsIndex` 生成来源与构建接入，确认 annotation processor 及 KSP 的实际角色。
- [x] 初步核对主要 Greenrobot subscriber 的注册/注销边界，记录在 2.6 节。\n- [ ] 运行时验证异常初始化、View 重建、Activity 旋转、Editor release、Project close 等路径；源码上有注销点不等于已证明无泄漏。
- [ ] 确认 ProjectFlowBus 是否全仓无引用。
- [ ] 检查所有事件对象是否携带 Context、Activity、View、Intent、File、Path、Node、Workspace 或可变集合。
- [ ] 检查 EventBus Sticky、priority、event inheritance、subscriber exception/no-subscriber event 的实际业务依赖。
- [ ] 核对 Gradle 所有直接/传递依赖和 generated source。
- [ ] 在本地执行相关 Gradle compile/test 任务，记录当前基线错误，避免把既有错误归因于迁移。

## 8. 下一步（P0 → P1）

P0 关闭后：
1. 将审计矩阵转成 `flow-event-compat` 的逐订阅者迁移测试清单。
2. 核对根 Gradle convention plugin 和 Version Catalog 的 coroutine/Lifecycle/test 依赖 alias。
3. 实现纯 Kotlin `flow-event-core` 的最小可用 API：强类型 EventTopic、Envelope、Scope、SubscriptionHandle、DeliveryResult、publish/tryPublish/events/state/queue。
4. 先为旧 Greenrobot 与 ChatAI AppEventBus 写 adapter 验证，不迁移全部业务。
5. 用单测锁定 MAIN/ASYNC/顺序/异常/取消/缓冲语义后，再迁移 Settings、Project、FileTree。

P0 不以“搜索命令返回 0 个结果”作为唯一关闭标准，必须完成逐调用点生命周期矩阵与构建验证。


## 4. 2026-12-12 main 复核补充

本节记录 2026-12-12 的 mainline 复核：最新 main HEAD 为 `c37d5a7af99b0a9f47a031bb46d8914cd07b8c2e`；Flow Event GitHub Code Search 与 Gradle 配置证据采集于其父提交 `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`。两者之间的 main 提交只修改 Editor 源码地图文档，未改变本节核对的 Flow Event 源码或 Gradle 配置。GitHub 搜索结果受索引范围和结果数量限制；以下命中只能证明对应代码仍存在，不能证明未命中的调用点不存在。

### 4.1 旧 EventBus 仍在工程依赖图中

- `settings.gradle.kts` 仍 include `:event:eventbus`、`:event:eventbus-android`、`:event:eventbus-events`。
- `core/app/build.gradle.kts` 仍 implementation 这三个模块，并保留 `kapt { arguments { arg("eventBusIndex", ...AppEventsIndex) } }`。
- `core/common/build.gradle.kts` 仍 api 依赖 `eventbus-android` 和 `eventbus-events`。
- `editor/impl/build.gradle.kts` 仍 implementation 依赖 `eventbus-android` 和 `eventbus-events`。
- `settings.gradle.kts` 当前对 `:flow-event:flow-event-core` 有两处相同 include（约第 213、215 行）；这是主线配置重复项，应单独修复，不代表旧 EventBus 已迁移。

### 4.2 仍可检索到的业务调用路径

main 上的 `EventBus.getDefault` 搜索仍命中以下生产代码：`BaseIDEActivity`、`IDEApplication`、`FileTreeFragment`、`DataFileTreeFragment`、`BaseFileTreeAction`、`FileTreeActionHandler`、`NewFileAction`、`DeleteAction`、`RenameAction`、`InstallationResultReceiver`、`PreferenceManager`、`OptionsListFragment`、`GitProjectsFragment`、`CodeEditorView`、`IDEEditor`、`EditorEventDispatcher`、`EditorActivityLifecyclerObserver`、`ProjectManagerImpl`。main 上仍可检索到 IDE 业务类的 `@Subscribe` 方法和 `AppEventsIndex` 引用。

`postSticky` 搜索命中旧 EventBus 实现自身的 API 文档/实现；本轮索引结果未提供足以证明业务层正在调用 sticky API 的证据。不得把“未检索到业务命中”写成“全仓确认没有使用”。

### 4.3 P0 剩余验收项

1. 在完整本地工作树执行不受 GitHub Code Search 限制的扫描：`EventBus.getDefault`、`@Subscribe`、`ThreadMode`、Sticky API、EventReceiver、生成索引、直接构造和反射注册路径。
2. 检查所有模块的 Gradle 传递依赖、KAPT/KSP processor 配置、生成目录中的 `AppEventsIndex` / `EditorEventsIndex`，确认生成代码的来源与消费方。
3. 对每个生产者/订阅者记录发布频率、线程模式、注册与注销时机、异常语义、负载对象所有权；重点验证 Fragment view 生命周期、Editor attach/detach/release、Application 进程级订阅和 ProjectManager 生命周期。
4. 在旧系统仍存在时建立可复现的构建与测试基线；不能以 Flow Event Core 源码合入替代旧系统审计。
5. Sora Editor EventManager、ChatAI AppEventBus、ViewModel UI Effect Flow、Gradle Tooling API、ADB/LSP/PTY 等专用事件/流继续逐项判断，不做按关键词的整体迁移。



## 5. 2026-12-12 latest main re-audit

本节以 main HEAD `5f7c27b1cac06b3b918391f276a6c170f7d429f4` 为文档/配置核对基线；生产源码最后一次独立盘点基准为 `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`，其后 10 个提交均为文档更新，未改变 Flow Event 与 Editor Runtime 生产源码。Flow Event Core 子树包含 43 个生产 Kotlin 文件和 20 个测试 Kotlin 文件。全仓递归 Tree API 返回 truncated，GitHub Code Search 也受索引限制；本节不替代本地 exhaustive scan。

### 5.1 当前 Gradle 模块与依赖

- `settings.gradle.kts` include 旧模块 `:event:eventbus`、`:event:eventbus-android`、`:event:eventbus-events`。
- 同一 settings 文件仍重复 include `:flow-event:flow-event-core`（约第 197、199 行）。
- `:core:app` 仍依赖旧三模块并保留 `AppEventsIndex` KAPT 参数。
- `:core:common` 仍 api 依赖 `eventbus-android` 和 `eventbus-events`。
- `:core:projects` 仍 api 依赖 `eventbus` 和 `eventbus-events`，并配置 `ProjectsApiEventsIndex`。
- `:utilities:preferences` 仍依赖 `eventbus-events`；`:annotation:processors` 仍依赖旧 `eventbus`。
- `:editor-core:editor-runtime` api 依赖 `:flow-event:flow-event-core`；Editor event adapter 位于该模块，不存在单独的 `:editor-core:editor-event` include。
- `editor/impl` 目录及其 Gradle 文件仍可能包含旧引用，但该模块不在当前 settings include 列表中；其源码命中应单独标为未注册/历史来源。

### 5.2 当前旧 API 搜索证据

当前 main 的 GitHub Code Search（审计时刻）：
- `EventBus.getDefault`：23 个结果，包含文档/审计与生产源码。
- `@Subscribe`：16 个结果，包含业务订阅者和框架/处理器源码。
- `AppEventsIndex`：4 个结果。

可确认的生产源码命中包括 `BaseIDEActivity`、`IDEApplication`、`FileTreeFragment`、`DataFileTreeFragment`、`FileTreeActionHandler`、`InstallationResultReceiver`、`PreferenceManager`、`IDEEditor`、`EditorEventDispatcher`、`ProjectManagerImpl` 等。搜索结果可能含重复或非活动模块；不能将其直接等同于活跃 Gradle 调用点总数。

### 5.3 Flow Event 与 Editor adapter 状态

- Core 有 43 个生产文件和 20 个测试文件；Core 级源码尚未取得成功构建/测试证据。
- Editor-domain adapter 有 `EditorDomainEvent.kt`、`EditorEventBus.kt`、`EditorEventHub.kt` 和 `EditorEventHubTest.kt`，均位于 `:editor-core:editor-runtime` 的 source tree。
- Editor adapter 复用 Flow Event Core，不创建第二个 SharedFlow bus；真实 document/session producer 尚未接线。
- `EditorSession.stateFlow` 继续作为 cursor/selection/viewport 的 canonical state stream；离散 DocumentChanged 事件只在 authoritative transaction commit 后发布。

### 5.4 最新构建证据

- 历史 Flow Event Core Verification #308 在 `:flow-event:flow-event-core:compileKotlin` 失败，错误为 unresolved `onAwait`、重复声明 `EventId` 和重复声明 `EventSequence`；测试未运行。
- 合并后的 Flow Event Core main push run #309 被取消。
- 当前 main HEAD 的 Flow Event Core Verification #322（run ID `48940781142`）与 Editor Core/Flow Event Validation #846（run ID `48940781220`）均失败于 `:flow-event:flow-event-core:compileKotlin`，错误为 unresolved `onAwait` 与重复 `EventId` / `EventSequence`；测试未运行。Build Android APK #3352（run ID `48940781165`）当前为 in_progress。
- 因此 Core 和 Editor Runtime 的 BUILD/UNIT_TEST 仍为待验证状态；待当前 run 完成后更新本节。

### 5.5 P0 关闭前仍需完成

1. 在完整 checkout 运行本地 exhaustive search，并区分活动 Gradle 模块、未注册旧目录、第三方/归档源码、文档。
2. 核对 `AppEventsIndex`、`ProjectsApiEventsIndex`、`EditorEventsIndex` 的生成来源、processor 和注册入口。
3. 对活动生产者/订阅者补齐线程、payload ownership、生命周期、重复注册和取消测试。
4. 复核 `editor-core:editor-runtime` adapter 的真实 producer wiring 与 transaction commit 时序；不要将 adapter source 存在误报为端到端迁移。
5. 完成可复现的 Gradle compile/test 基线后，才能制定旧三模块删除窗口。

