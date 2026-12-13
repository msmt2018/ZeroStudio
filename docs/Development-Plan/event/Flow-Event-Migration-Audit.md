# ZeroStudio EventBus 使用审计与 Flow Event 迁移清单

> 审计目标：`msmt2018/ZeroStudio` 的 `main` 分支，重点覆盖 `event/` 模块及其全项目调用方。
> 审计范围：旧 greenrobot EventBus 的事件定义、发布、订阅、注册/注销、线程模式、注解处理器和 Gradle 依赖。
> 迁移原则：直接迁移到项目自研 `flow-event`；**不创建、不引入、不保留 `flow-event-compat`，不提供旧 EventBus API 兼容桥**。

## 1. 结论摘要

当前事件系统并不只有 `event/` 下的三个模块。旧 EventBus 的活动 Gradle 依赖与调用横跨 `core/app`、`core/common`、`core/projects`、`utilities/preferences` 和 annotation processor；`editor/impl` 旧目录仍有源码/Gradle 文件，但当前未被 settings include。另有自定义事件定义、注解处理器及生成索引。

| 审计项 | 当前发现 |
|---|---|
| 旧 EventBus 模块 | `event/eventbus`、`event/eventbus-events`、`event/eventbus-android` |
| 旧总线实现 | greenrobot EventBus 源码，包名 `org.greenrobot.eventbus` |
| 事件模型 | `Event`、`EventReceiver`、生命周期、文档、文件、文件树、偏好设置、项目事件等 |
| 主要调用模块 | `core/app`、`core/common`、`core/projects`、`editor/impl` |
| 订阅注解 | `@Subscribe`，存在 MAIN、ASYNC、BACKGROUND 线程模式 |
| 生命周期注册 | Activity、Fragment、View、IDEEditor、ProjectManager、Application 等 |
| 注解处理 | `EventBusAnnotationProcessor`，生成 `AppEventsIndex`、`EditorEventsIndex` |
| 兼容层决策 | 不需要；直接全量迁移调用方 |

> 数量说明：下文列出的是本次代码搜索和文件复核确认的调用点、事件类型及订阅方法。事件类的声明数量与实际活跃使用数量不同；标记为“未发现调用”的类型不能视为已在运行时使用。

## 2. event/ 模块职责和源码

### 2.1 `event/eventbus`

- Gradle 类型：Java Library + Kotlin JVM。
- 包：`org.greenrobot.eventbus`。
- 内容：旧总线实现及其内部调度机制，包括 EventBus、EventBusBuilder、Subscribe、ThreadMode、SubscriberMethodFinder、Subscription、PendingPost、PendingPostQueue、Poster、AsyncPoster、BackgroundPoster、异常事件、反射/索引元数据等。
- 用途：全局事件注册、发布、订阅发现、订阅者分发、线程调度、sticky event 和异常处理。
- 迁移处理：由自研 Flow Event 核心完全替换。迁移完成后删除该模块，不保留 greenrobot 包或包装 facade。

### 2.2 `event/eventbus-events`

- Gradle 类型：Android Library。
- 命名空间：`com.zerostudio.idea.eventbus.events`。
- 依赖：当前通过 `api(projects.event.eventbus)` 暴露旧 EventBus。
- 文件职责：
  - `Event.java`：事件基类；用 `put(Class, Object)` / `get(Class)` 动态传递额外数据。
  - `EventReceiver.kt`：通过 `register()` / `unregister()` 包装 EventBus 注册生命周期。
  - `editor/ActivityLifecycleEvents.kt`：编辑器 Activity 的创建、启动、恢复、暂停、停止、销毁事件。
  - `editor/DocumentEvents.kt`：文档打开、关闭、内容变更、保存、选中事件及 ChangeType。
  - `file/FileEvents.kt`：文件创建、删除、重命名事件。
  - `filetree/FileTreeEvents.kt`：文件点击、长按事件。
  - `preferences/PreferenceEvents.kt`：偏好设置变更、移除事件。
  - `project/ProjectEvents.kt`：项目初始化完成事件。
- 迁移处理：保留有业务意义的领域事件，但迁移到新的包结构和强类型数据模型；删除 Event 基类的动态 Class-key payload 和 EventReceiver 注册桥。

### 2.3 `event/eventbus-android`

- Gradle 类型：Android Library。
- 命名空间：`com.zerostudio.idea.eventbus.android`。
- 内容：旧 EventBus 的 Android Handler/Main Looper 支持、Android Logger、主线程支持实现。
- 迁移处理：不需要逐个仿制旧 HandlerPoster。Flow Event 由 Coroutine Dispatcher 和明确的订阅协程作用域负责调度；删除该模块及其依赖。

## 3. 事件类型清单

### 3.1 event/eventbus-events 中的事件

| 事件类型 | 定义文件 | 当前语义 / 用途 | 迁移备注 |
|---|---|---|---|
| OnCreateEvent | `editor/ActivityLifecycleEvents.kt` | EditorActivity 创建后通知 | 对齐 Lifecycle；检查是否仍有消费者 |
| OnStartEvent | 同上 | EditorActivity 启动后通知 | 同上 |
| OnResumeEvent | 同上 | EditorActivity 恢复后通知 | 同上 |
| OnPauseEvent | 同上 | EditorActivity 暂停前通知 | 同上 |
| OnStopEvent | 同上 | EditorActivity 停止前通知 | 同上 |
| OnDestroyEvent | 同上 | EditorActivity 销毁前通知 | 同上 |
| DocumentOpenEvent | `editor/DocumentEvents.kt` | 文档打开，携带路径、文本和版本 | 明确事件载荷及大文本复制成本 |
| DocumentCloseEvent | 同上 | 文档关闭，携带路径和选择范围 | 检查发布时序 |
| DocumentChangeEvent | 同上 | 文档内容变化，携带文本、版本、变更类型、增量和范围 | 高频事件；定义缓冲/合并策略 |
| DocumentSaveEvent | 同上 | 文档保存到磁盘 | ProjectManager 有异步订阅 |
| DocumentSelectedEvent | 同上 | 文档被选中并显示 | 本次搜索未发现明确发布/订阅调用，需确认是否废弃 |
| FileCreationEvent | `file/FileEvents.kt` | 文件创建通知 | ProjectManager 更新资源生成和 Java 源索引 |
| FileDeletionEvent | 同上 | 文件删除通知 | ProjectManager 更新资源生成和 Java 源索引 |
| FileRenameEvent | 同上 | 文件重命名通知 | ProjectManager 更新资源生成和 Java 源索引 |
| FileClickEvent | `filetree/FileTreeEvents.kt` | 文件树点击 | FileTreeActionHandler 消费 |
| FileLongClickEvent | 同上 | 文件树长按 | FileTreeActionHandler 消费 |
| PreferenceChangeEvent | `preferences/PreferenceEvents.kt` | 偏好设置值变化 | 多个 UI/应用组件消费 |
| PreferenceRemoveEvent | 同上 | 偏好设置项移除 | 本次搜索确认发布点，未确认订阅者 |
| ProjectInitializedEvent | `project/ProjectEvents.kt` | 项目初始化/更新完成，动态携带 IWorkspace | 发布点存在；本次搜索未确认订阅者 |

注意：`DocumentEvent` 是文档事件基类，当前源码没有继承旧的 `Event`；`DocumentSelectedEvent` 虽有定义，但本次代码搜索没有找到实际调用点。迁移前应基于完整索引再确认，而不是直接假定它们活跃。

### 3.2 core/app 中额外定义的事件

| 事件类型 | 定义文件 | 用途 / 当前调用关系 |
|---|---|---|
| FileContextMenuItemClickEvent | `core/app/.../events/FileTree.kt` | 文件树上下文菜单项点击；OptionsListFragment 发布，FileTreeActionHandler 订阅 |
| ExpandTreeNodeRequestEvent | 同上 | 请求展开文件树节点；FileTreeActionHandler 发布，FileTreeFragment / DataFileTreeFragment 订阅 |
| ListProjectFilesRequestEvent | 同上 | 请求刷新普通文件树；BaseFileTreeAction / FileTreeActionHandler 发布，FileTreeFragment / DataFileTreeFragment 订阅 |
| FileHighlightEvent | `core/app/.../actions/filetree/FileHighlightEvent.kt` | 请求高亮文件/目录；本次搜索只找到定义，未找到发布或订阅点 |
| InstallationResultEvent | `core/app/.../events/InstallationResultEvent.kt` | 安装结果广播；InstallationResultReceiver 发布，BaseEditorActivity 订阅 |

### 3.3 Git 文件树中的重复事件定义

文件 `core/app/src/main/java/com/zerostudio/idea/fragments/git/tree/FileTree.kt` 另行定义了 Git 专属的：

- `FileContextMenuItemClickEvent`
- `ExpandTreeNodeRequestEvent`
- `ListProjectFilesRequestEvent`

它们与 `core/app/src/main/java/com/zerostudio/idea/events/FileTree.kt` 中同名事件属于不同包、不同 Class 类型，不能互相接收。FileTreeActionHandler 当前同时发布普通文件树和 Git 文件树的 ListProjectFilesRequestEvent；GitProjectsFragment 监听 Git 包下的请求事件。迁移时应合并重复协议或显式定义不同的领域事件，不能仅按类名映射。

## 4. 已确认的发布点（Publisher）

| 发布文件 | 事件 | 发布时机 / 业务目的 |
|---|---|---|
| `core/app/.../handlers/EditorActivityLifecyclerObserver.kt` | OnCreate / OnStart / OnResume / OnPause / OnStop / OnDestroy | 将 Activity 生命周期转成应用事件；同时注册/注销 FileTreeActionHandler、ProjectManagerImpl |
| `core/app/.../services/InstallationResultReceiver.kt` | InstallationResultEvent | Android BroadcastReceiver 收到安装结果后通知 UI |
| `core/common/.../managers/PreferenceManager.java` | PreferenceRemoveEvent / PreferenceChangeEvent | SharedPreferences 值变更/移除后通知观察者 |
| `core/app/.../actions/filetree/BaseFileTreeAction.kt` | ListProjectFilesRequestEvent | 文件树操作后请求刷新列表；当前有重复调用路径 |
| `core/app/.../handlers/FileTreeActionHandler.kt` | ListProjectFilesRequestEvent（普通 / Git 两种类型）、ExpandTreeNodeRequestEvent | 请求文件树刷新或展开节点 |
| `core/app/.../fragments/sheets/OptionsListFragment.java` | FileContextMenuItemClickEvent | 用户点击文件上下文菜单项 |
| `core/app/.../actions/filetree/NewFileAction.kt` | FileCreationEvent | 新建文件后通知文件系统监听者 |
| `core/app/.../actions/filetree/DeleteAction.kt` | FileDeletionEvent | 删除文件后先调用 FileManager，再广播删除事件 |
| `core/app/.../actions/filetree/RenameAction.kt` | FileRenameEvent | 重命名文件后先调用 FileManager，再广播重命名事件 |
| `editor/impl/.../EditorEventDispatcher.kt` | DocumentOpen / Close / Change / Save / Selected 相关 DocumentEvent | 将 IDEEditor 的文档生命周期和内容变化转为全局事件 |
| `core/projects/.../ProjectManagerImpl.kt` | ProjectInitializedEvent | 项目源索引更新后发布 Workspace |
| `core/app/.../fragments/sidebar/FileTreeFragment.kt` | FileClickEvent / FileLongClickEvent | 文件树交互产生点击、长按事件 |
| `core/app/.../fragments/sidebar/DataFileTreeFragment.kt` | FileClickEvent / FileLongClickEvent | 数据文件树交互产生点击、长按事件 |
| `core/app/.../fragments/git/GitProjectsFragment.kt` | Git 文件树点击/长按事件 | Git 项目树交互事件 |

补充：`FileManager.kt` 内有文档/文件变更处理入口（`onDocumentOpen`、`onDocumentContentChange`、`onDocumentClose`、`onFileRenamed`、`onFileDeleted`），需要在迁移时核对它与 EditorEventDispatcher、Action 发布逻辑之间的调用顺序，避免重复处理。

## 5. 已确认的订阅点（Subscriber）

本次搜索确认的 `@Subscribe` 处理方法如下：

| 订阅类 / 文件 | 订阅方法 / 事件 | 当前作用 | 线程模式 |
|---|---|---|---|
| `FileTreeActionHandler.kt` | onFileClicked(FileClickEvent) | 根据点击文件执行打开/选择等文件树动作 | MAIN |
| 同上 | onFileLongClicked(FileLongClickEvent) | 处理文件长按动作 | MAIN |
| 同上 | onFileOptionClicked(FileContextMenuItemClickEvent) | 处理上下文菜单选择 | MAIN |
| `FileTreeFragment.kt` | onGetListFilesRequested(ListProjectFilesRequestEvent) | 刷新普通文件树 | MAIN |
| 同上 | onGetExpandTreeNodeRequest(ExpandTreeNodeRequestEvent) | 展开指定节点 | MAIN |
| `DataFileTreeFragment.kt` | onGetListFilesRequested(ListProjectFilesRequestEvent) | 刷新数据文件树 | MAIN |
| 同上 | onGetExpandTreeNodeRequest(ExpandTreeNodeRequestEvent) | 展开指定节点 | MAIN |
| `GitProjectsFragment.kt` | onListProjectFilesRequest(Git ListProjectFilesRequestEvent) | 刷新 Git 项目文件树 | MAIN |
| `BaseIDEActivity.kt` | onBasePreferenceChanged(PreferenceChangeEvent) | 全局 Activity 偏好设置监听；子类可覆盖 | MAIN |
| `IDEApplication.kt` | onPrefChanged(PreferenceChangeEvent) | 响应调试日志、夜间模式、应用语言偏好变化 | MAIN |
| `EditorHandlerActivity.kt` | onFileRenamed(FileRenameEvent) | 更新编辑器当前文件路径/状态 | MAIN |
| 同上 | onDocumentChange(DocumentChangeEvent) | 同步文档变更 | MAIN |
| 同上 | onDocumentSaved(DocumentSaveEvent) | 处理文档保存后的编辑器逻辑 | MAIN |
| 同上 | onBasePreferenceChanged(PreferenceChangeEvent) | 编辑器 Activity 偏好设置处理（覆盖基类方法） | MAIN |
| `BaseEditorActivity.kt` | onInstallationResult(InstallationResultEvent) | 将安装结果呈现给编辑器 Activity | MAIN |
| `CodeEditorView.kt` | onPreferenceChanged(PreferenceChangeEvent) | 根据偏好变化更新编辑器视图 | MAIN |
| `ProjectManagerImpl.kt` | onFileSaved(DocumentSaveEvent) | XML 资源保存后更新 Android 资源表 | ASYNC |
| 同上 | onFileCreated(FileCreationEvent) | 更新生成资源、Java 源索引 | BACKGROUND |
| 同上 | onFileDeleted(FileDeletionEvent) | 更新生成资源、移除 Java 源索引 | BACKGROUND |
| 同上 | onFileRenamed(FileRenameEvent) | 更新生成资源、迁移 Java 源索引 | BACKGROUND |

共确认 20 个带 `@Subscribe` 的方法声明（其中包含基类方法及子类 override；实际索引/调用时需注意继承关系，避免把 override 重复计为两个独立业务订阅者）。

## 6. 注册、注销与作用域

| 类 / 文件 | 注册时机 | 注销时机 | Flow Event 迁移目标 |
|---|---|---|---|
| `BaseIDEActivity.kt` | onStart，且 subscribeToEvents 为 true | onStop | 用 lifecycleScope.repeatOnLifecycle(STARTED) 收集 |
| `FileTreeFragment.kt` | onCreateView | onDestroyView | viewLifecycleOwner.lifecycleScope + repeatOnLifecycle |
| `DataFileTreeFragment.kt` | onCreateView | onDestroyView | viewLifecycleOwner.lifecycleScope + repeatOnLifecycle |
| `GitProjectsFragment.kt` | onStart | onStop | viewLifecycleOwner / lifecycleScope，按真实 UI 生命周期确定 |
| `CodeEditorView.kt` | onAttachedToWindow | onDetachedFromWindow | View attach/detach 对应的独立 Job，detach 必须 cancel |
| `IDEEditor.kt` | 初始化/附着流程中 registerToEventBusIfNeeded | destroy 流程 unregisterFromEventBusIfNeeded | 检查是否存在自身订阅方法或继承订阅；若无消费者则删除空注册 |
| `IDEApplication.kt` | Application 初始化 | 进程结束 | Application 级 CoroutineScope；只保留真正全局消费者 |
| `EditorActivityLifecyclerObserver.kt` | onStart 注册 handler / ProjectManager | onStop 注销 | 让拥有者作用域管理 collector Job |
| `ProjectManagerImpl.kt` | 通过 EventReceiver 注册 | 当前由 Activity Observer 管理 | 使用受控的项目管理器作用域；销毁/切换项目时取消任务 |

禁止仅把 `register()` 替换成启动一个永不取消的 `launch`。每个订阅必须有明确 owner、Job、取消时机和重复收集策略。

## 7. 动态载荷、线程语义和高风险点

1. **动态 Class-key 数据**：`Event.put/get` 及调用方的 `putData(context)` 将 Context、IWorkspace 等运行时对象放进事件。新事件应优先采用显式、不可变、可测试的字段；不要把 Activity/View/Context 长期缓存在 SharedFlow 事件对象中。
2. **文档高频事件**：DocumentChangeEvent 可能频繁携带 changedText/newText。需要定义是否每次变更都必须送达、是否允许合并、背压策略，以及是否传递增量而不是复制整段文本。
3. **线程模式**：MAIN、ASYNC、BACKGROUND 的旧语义不能机械替换。UI 消费者明确在 Main 收集；文件/资源索引工作放在 IO/Default；避免在发布方和订阅方重复切换 Dispatcher。
4. **广播与状态区分**：一次性通知使用 SharedFlow 事件流；需要新订阅者获得当前值的状态使用 StateFlow 或显式状态存储，不要滥用 replay=1 模拟 sticky event。
5. **无订阅者时的行为**：明确 SharedFlow replay、extraBufferCapacity、BufferOverflow。默认 replay=0；对于不可丢失的命令/结果，使用明确的请求响应或 Channel/挂起 API，而不是静默丢弃的广播事件。
6. **重复事件类型**：普通文件树和 Git 文件树存在同名但不同包的事件类，迁移时统一命名、明确目标消费者。
7. **空注册/孤儿事件**：IDEEditor 注册 EventBus 但本类未检索到 @Subscribe 方法；FileHighlightEvent、DocumentSelectedEvent、PreferenceRemoveEvent、ProjectInitializedEvent 的实际消费者/发布闭环需要再次验证。
8. **事件顺序**：DeleteAction / RenameAction 先调用 FileManager，再发布事件；创建事件的处理顺序也需要核实。迁移后必须保持文件状态与 ProjectManager 索引的一致性。
9. **异常隔离**：一个 collector 抛异常不应取消同一共享事件源的其他订阅；每个订阅 Job 应有合适的异常边界和日志策略。

## 8. 不应误迁移的其他事件系统

`editor-core/sora-editor` 内有自己的编辑器局部事件系统：

- `io.github.rosemoe.sora.event.EventManager`
- `EventReceiver<T>`
- `SubscriptionReceipt<T>`
- `CodeEditor.subscribeEvent(...)`
- SelectionChangeEvent、ScrollEvent、HoverEvent 等

它由 Sora Editor 自己管理订阅树、父子 EventManager、订阅回执及取消订阅，不是 `org.greenrobot.eventbus.EventBus`，也不属于 `event/` 模块依赖。本次全局 EventBus 迁移不应误删或简单替换它。只有在单独立项并验证编辑器内部事件性能后，才考虑是否将它也纳入 Flow。

同样，Android Handler.post、Kotlin Flow 本身、Gradle/Javac 的 FlowListener、ADB 的 DdmlibEventQueue 等名称包含 Event/Flow 的机制，不能仅凭名称纳入旧 EventBus 迁移。

## 9. Flow Event 目标架构（直接替换，不设兼容层）

建议新核心提供以下最小而完整的能力：

- **Typed publish**：`publish(event: E)`，事件类型明确，不再依赖反射注解扫描。
- **Typed stream**：`events<E>()` / `Flow<E>`，订阅端按事件类型安全收集。
- **明确作用域**：Application 级共享 Hub；UI collector 绑定 Lifecycle；项目/编辑器子系统可使用独立 owner scope。
- **线程调度**：通过 CoroutineDispatcher 和调用方 scope 明确控制，不提供旧 ThreadMode 枚举兼容。
- **背压策略**：事件流配置 replay、容量、溢出策略；高频文档变更与不可丢失命令分开建模。
- **事件数据**：优先 immutable data class；把 Context、View、Activity 等 UI 对象留在调用边界，不作为全局事件载荷。
- **可测试性**：提供测试 dispatcher、可替换 Hub、事件顺序/取消/缓冲测试。
- **可观测性**：可选事件日志、订阅生命周期日志、未消费事件诊断，不依赖 greenrobot 的 SubscriberExceptionEvent。

不创建 `flow-event-compat`，不保留 `EventBus.getDefault()`、`@Subscribe`、`EventReceiver.register/unregister`、`ThreadMode` 的兼容入口。所有生产代码直接迁移到新 API。

## 10. 全量迁移文件清单

### 新增 / 重构

- `flow-event/flow-event-core`：自研 Flow Event 核心（Kotlin，已在 main，但编译验收仍待当前 CI）。
- Editor-domain adapter 当前位于 `editor-core/editor-runtime`，不另建重复 bus。
- 重构事件定义：将 `event/eventbus-events` 的有效领域事件迁移至新的事件包。
- 迁移调用方：本文件第 4、5、6 节列出的所有发布者、订阅者和注册者。
- 更新模块依赖：`core/app`、`core/common`、`core/projects`、`editor/impl`、注解处理配置及 Version Catalog / settings 配置。
- 删除旧注解索引接入：`EventBusAnnotationProcessor`、`AppEventsIndex`、`EditorEventsIndex` 相关生成配置和注册代码（先确认不被其他模块复用）。

### 删除（确认所有引用迁移后）

- `event/eventbus`
- `event/eventbus-events`
- `event/eventbus-android`
- greenrobot EventBus 注解处理器及其依赖配置
- `EventBus.builder()`、`installDefaultEventBus`、索引注册、旧包 import 和所有 register/unregister/post 调用

### 搜索验收条件

迁移完成后，在生产源码和 Gradle 配置中执行全仓搜索，以下旧 API 应无残留（第三方归档源码、文档历史记录需单独排除并说明）：

- `org.greenrobot.eventbus`
- `EventBus.getDefault`
- `EventBus.builder`
- `@Subscribe`
- `ThreadMode`
- `EventReceiver.register` / `EventReceiver.unregister`
- `projects.event.eventbus`
- `projects.event.eventbusEvents` / `eventbus-android`
- `eventBusIndex`
- `AppEventsIndex` / `EditorEventsIndex`

同时验证：事件发布/订阅、Lifecycle 重复进入、View detach、Activity 重建、项目切换、文件创建/删除/重命名、XML 保存、偏好变更、安装结果、文档高频变更、异常隔离和取消订阅。

## 11. 审计边界与后续复核

本文件依据当前 `main` 分支的目录树、GitHub 代码搜索结果及关键源码文件复核整理。GitHub 代码搜索对动态调用、反射、字符串构造、生成代码、跨模块间接调用并非完整静态分析器。因此，在实际删除旧模块前仍必须运行全仓检索、Gradle 依赖图和构建测试；尤其核实：
- `putData(context)` 扩展的定义及所有调用。
- `DocumentSelectedEvent`、`FileHighlightEvent`、`PreferenceRemoveEvent`、`ProjectInitializedEvent` 的完整消费闭环。
- `IDEEditor` 注册的继承订阅关系。
- 生成索引类是否还被其他模块或测试引用。
- 文件树重复事件的真实消费者范围。

**最终方向：Flow Event 是唯一应用级事件总线；旧 EventBus 直接淘汰，不存在兼容桥。**


## 12. 2026-12-12 latest main status refresh

Latest audited main HEAD: `5f7c27b1cac06b3b918391f276a6c170f7d429f4`. The latest Editor Core source inventory baseline is `8a6ef752b95da1387a72390a54809f9dbc2ef4b5`; subsequent commits to the current main HEAD changed documentation only.

- The three legacy modules remain included: `:event:eventbus`, `:event:eventbus-android`, `:event:eventbus-events`.
- `:core:app` retains old dependencies and `AppEventsIndex`; `:core:common`, `:core:projects`, `:utilities:preferences` and `:annotation:processors` also retain old EventBus dependencies or processor configuration.
- `:editor-core:editor-runtime` is the active consolidated Editor runtime project. It owns the current editor-domain adapter source under `src/main/kotlin/com/zerostudio/idea/editorcore/event/` and depends on `:flow-event:flow-event-core`. There is no separate `:editor-core:editor-event` Gradle project. `editor/impl` is not included by current settings and must be treated as an unregistered legacy source tree.
- Flow Event Core contains 43 production Kotlin files and 20 test Kotlin files. Historical verification #308 failed at compileKotlin due unresolved `onAwait` and duplicate `EventId` / `EventSequence`; tests did not run. Post-merge run #309 was cancelled.
- The Editor adapter has 3 production files and 1 test file. It delegates to the shared Core bus and does not create a second bus. No document/session producer wiring has been identified.
- Current main HEAD Flow Event Core #322 and Editor Core/Flow Event #846 both failed at `:flow-event:flow-event-core:compileKotlin` with unresolved `onAwait` and duplicate `EventId` / `EventSequence`; tests did not run. APK #3352 is in progress. No successful exact-head validation is recorded.
- `settings.gradle.kts` still contains two includes for `:flow-event:flow-event-core`.
- The migration policy is direct migration without a Greenrobot compatibility bridge. The old modules remain only until active callers and generated-index dependencies are migrated and validated.

