# Unified Action System — 实施路线图与验收标准

> 当前状态：分阶段实施中；仅对源码与验证均有证据的阶段更新状态。当前实施分支：`refactor/actions-production-core`（PR #600）。  
> 基线：旧实现静态审查见 [CORE_ACTIONS_REVIEW.md](./CORE_ACTIONS_REVIEW.md)。

## 1. 实施原则

1. 先明确契约，再迁移调用方；不在旧 ActionItem 上持续堆 Compose 包装。
2. 先 package 隔离，再决定 Gradle 拆分；保持可构建的增量提交。
3. 不建立 Legacy Adapter/兼容包装层；旧 API 的业务行为必须直接迁移到新 Definition/Handler/Provider/Context/Renderer。旧文件在其调用方尚未完成整体切换前只作为未迁移源码存在，不得被包装成新系统的永久入口。
4. 每个阶段必须包含源码、测试、构建、调用方核验和文档更新。
5. 不以接口数量、文件数量或文档完成度代替可运行功能。
6. 所有性能结论必须由 Benchmark/Profiler 数据支持。

## 2. 阶段总览

| 阶段 | 目标 | 主要产物 | 进入下一阶段的条件 |
|---|---|---|---|
| 0. Baseline | 固定源码与构建基线 | 调用图、依赖图、测试基线 | main 可复现构建 |
| 1. Core Contracts | 新 Action 领域模型 | ID、Definition、Context、State、Result | JVM 单测通过 |
| 2. Registry | 注册/索引/Provider | 原子 Registry、Snapshot、Registration | 并发测试通过 |
| 3. Execution | 任务与执行引擎 | Dispatcher、Task Owner、Policy、Events | 取消/异常测试通过 |
| 4. Action Tree | 树与 Resolver | 稳定有序树、缓存、状态快照 | 树行为测试通过 |
| 5. Navigation | Destination/Host | Activity/Fragment/View/Compose Screen Host | 恢复与生命周期测试通过 |
| 6. Presentation Tokens | 完整样式主题模型 | Icon/Text/Layout/Color/Shape/Motion tokens | Token 到 Renderer 映射测试通过 |
| 7. Compose Renderer | Material3 组件族 | Toolbar/Menu/Palette/Rail/Sheet/Dialog | Compose UI 测试通过 |
| 8. Feature Migration | 迁移业务 Provider | Editor/Project/File/Build/Terminal 等 | 主要调用方无旧 API 依赖 |
| 9. Legacy Retirement | 删除旧绑定 | 删除 Legacy 以外的旧 API 和依赖 | 全仓搜索清零或有明确豁免 |
| 10. Hardening | 性能与稳定性 | Benchmark、压力测试、恢复测试 | 达到项目设定阈值 |



### 2.1 当前阶段状态（以源码与验证证据为准）

| 阶段 | 当前状态 | 完成/未完成边界 |
|---|---|---|
| Phase 0 — Baseline | **未验收** | 本 PR 未提供可复现的 main 基线构建、完整旧 API 调用图和基线性能数据。 |
| Phase 1 — Core Contracts | **源码已实现；验收未完成** | Kotlin/JVM 契约与测试源码已提交；必须以当前 HEAD 的 JVM 测试、API 与依赖边界审查结果验收。 |
| Phase 2 — Registry/Provider | **源码已实现；验收未完成** | Registry、Snapshot、Provider 生命周期与并发测试源码已提交；并发/卸载压力与泄漏验证未完成。 |
| Phase 3 — Execution Engine | **源码已实现；验收未完成** | Dispatcher、Task Owner、策略、取消/超时和容量控制已实现；持久化恢复、公平性压力和全量运行验证未完成。 |
| Phase 4 — Action Tree | **源码已实现；验收未完成** | Tree/Resolver/DynamicGroup 与测试源码已提交；当前 CI 测试、边界压力和真实 Feature 集成未完成。 |
| Phase 5 — Navigation | **Core 契约已实现；Host 迁移未完成** | Destination/Registry/ScreenNavigator 等 JVM Core 已存在；Activity/Fragment/View/Compose/Dialog/Sheet Host adapters、实际页面迁移与恢复回归未完成。 |
| Phase 6 — Presentation Tokens | **Token Core 已实现；完整验收未完成** | Renderer-neutral Material 3 tokens/resolver 已存在；主题/样式覆盖与各窗口、RTL、fontScale、高对比验证未完成。 |
| Phase 7 — Compose Renderer | **部分实现；未完成** | 已有 Theme、Toolbar、Dropdown、Selection Toolbar、Rail、Palette、Dialog、BottomSheet 等组件；完整组件目录、模板、Gallery、无障碍/输入矩阵和 CI 验证未完成。 |
| Phase 8 — Feature Migration | **Editor Clipboard 首批进行中** | Provider、Editor Runtime、Compose dispatched toolbar 绑定组件已写入；实际 Editor Compose 页面未接线，旧菜单/注册点/Copy-Cut-Paste 仍在。其他 Feature Provider 尚未迁移。 |
| Phase 9 — Legacy Retirement | **未开始** | 旧 ActionItem/ActionData/ActionsRegistry/Menu 及调用方仍存在；不得标记完成。 |
| Phase 10 — Hardening | **未开始** | 尚无可复现的完整压力、恢复、内存、设备与性能基准报告。 |

## 3. 阶段详细任务

### Phase 0 — Baseline 与调用图

- 确认 main HEAD、Gradle Wrapper、AGP/Kotlin/Compose BOM 版本。
- 全仓搜索旧 Action API 和直接调用 DefaultActionsRegistry 的位置。
- 盘点现有 Navigation Host、Fragment NavGraph、Compose Nav、Drawer、Toolbar。
- 确认 `:core:actions` 被哪些模块依赖，以及 API/implementation 暴露边界。
- 执行现有可用的 assemble/test/lint 任务并记录基线；不能只记录“应该可构建”。
- 输出调用方清单、依赖图、当前菜单行为截图/测试。

**验收**：基线提交 SHA、构建命令、结果、失败项和调用方清单可复现。

### Phase 1 — Core Contracts

新增：

- ActionId / ActionGroupId / ActionProviderId / ActionTaskId
- ActionDefinition / ActionHandler / ActionParameters
- ActionContext / ActionContextSnapshot / ActionRevision
- ActionState / ActionStateKey
- ActionResult / ActionFailure
- ActionCapabilities / ActionSurface

要求：

- 不依赖 Android UI 或 Compose。
- Definition 不可变。
- 状态按 ActionId + ContextId 隔离。
- 参数类型安全，动态扩展通过 schema 边界。
- CancellationException 语义明确。

**验收**：JVM 单测覆盖身份、状态、参数校验、结果类型、Context revision。

### Phase 2 — Registry 与 Provider

- 实现 register/unregister/find/query/snapshot。
- 重复 ID 默认拒绝；显式 replace。
- 注册/注销原子化，快照不可变。
- 支持按 Provider 批量注册/卸载。
- listener 使用快照通知并隔离异常。
- 不暴露内部 MutableMap。
- 注销后阻止新任务，已运行任务遵循 owner policy。

**验收**：并发注册/查询/注销压力测试；ID 冲突和 Provider 重复加载测试；无泄漏检查。

### Phase 3 — Execution Engine

- ActionDispatcher 和 ActionExecutionRequest。
- ExecutionPolicy：Main/CPU/IO/Serial/LimitedParallelism。
- ActionTask、TaskOwner、TaskRegistry。
- 重复执行策略：DROP/JOIN/REPLACE/QUEUE/PARALLEL。
- StateFlow 任务状态和有界/合并进度流。
- ActionResult 统一 Success/Failure/Cancelled/Navigate/Effect。
- 超时、取消、异常隔离、finally 清理和关闭流程。

**验收**：主线程不执行阻塞任务；取消能及时传播；一个任务失败不影响其他任务；owner 关闭后无 UI 对象访问。

### Phase 4 — Action Tree 与 Resolver

- 稳定有序节点模型。
- Group/Submenu/Separator/Header/DynamicGroup。
- Resolver 输出不可变快照。
- 统一 visible/enabled/checked/disabledReason 计算。
- Separator 清理和排序确定性。
- 缓存 key 与失效依赖明确。
- 动态组分页和限量。

**验收**：深层菜单、空组、全隐藏组、禁用组、异步组、排序和重复解析结果确定；同一 Context 不发生状态串扰。

### Phase 5 — Navigation 与页面 Host

- DestinationDefinition/Registry/Arguments。
- NavigationRequest/Result/BackStack。
- HostRegistry。
- Activity/Fragment/View Adapter。
- ComposeScreenFactory/ComposeScreenEntry/ComposeScreenHost。
- Dialog/BottomSheet/SidePanel/Embedded Host。
- SavedState、ViewModelStore、生命周期、结果返回、Predictive Back。
- 评估并复用现有应用导航栈，禁止无评估新增冲突的第二栈。

**验收**：Activity、Fragment、View、Compose Screen 混合导航；同一 Destination 多实例隔离；配置变更和进程恢复；页面移除后任务/订阅释放。

### Phase 6 — Presentation Tokens 与 Theme

- IconSpec / TextSpec。
- LayoutTokens：宽高、内外边距、触控目标、密度、间距。
- TypographyTokens：字体族、大小、字重、字形、字距、行高、溢出。
- ColorTokens：Material3 语义色、状态色、高对比。
- ShapeTokens：圆角、边框、阴影、容器。
- MotionTokens：时长、缓动、弹簧、距离、reduced motion。
- Surface Styles：Toolbar、Menu、Palette、Rail、Sheet、Dialog 等。
- 全局 Theme、组件默认值和局部 Override 的优先级规则。

**验收**：所有 token 均有明确消费者；未消费字段不进入稳定 API；Light/Dark/Dynamic/Custom、高对比、fontScale、RTL、compact/touch/desktop 模式通过测试。

### Phase 7 — Compose Material3 Renderer

按使用频率实施：

1. ActionButton / ActionIconButton / ActionListItem
2. ActionToolbar / Overflow / Dropdown
3. ActionContextMenu / Selection Toolbar
4. ActionNavigationRail / Drawer
5. ActionBottomSheet / Dialog
6. ActionCommandPalette
7. Progress、Badge、Shortcut、Tooltip、Empty/Error State

要求：

- 使用 MaterialTheme 和 ActionTheme token。
- 稳定 key 和局部状态订阅。
- WindowInsets/IME/RTL/fontScale。
- 焦点、键盘、TalkBack 和 Predictive Back。
- 动画可中断并支持 reduced motion。

**验收**：UI 自动化测试覆盖触控、鼠标/键盘、焦点恢复、菜单边界、字体缩放、主题切换和动画中断。

### Phase 8 — Feature Provider 迁移

建议顺序：

1. Editor 基础操作（选择、光标、编辑、查找）
2. Editor Code Actions / LSP Quick Fix
3. File Tree / File Tabs / Project
4. Sidebar / Navigation
5. Terminal
6. Build
7. Debugger
8. Git
9. UI Designer
10. Markdown/Preview/AI
11. Extensions

每个 Provider 迁移时：
- 记录旧入口与新入口。
- 迁移参数和 Context。
- 明确 ExecutionPolicy/Owner/重复执行策略。
- 对应 Action Tree/Shortcut/Palette surface。
- 添加成功、失败、取消、无权限和页面销毁测试。
- 直接迁移旧入口调用链；不得新增 Legacy Adapter、兼容 façade 或旧 API 的新引用。迁移批次应包含调用方、注册点和对应 UI surface，待该批次新实现回归通过后删除旧源码。

**验收**：主要业务操作不再直接引用旧 ActionItem/ActionData/ActionsRegistry；行为回归通过。

### Phase 9 — Legacy Retirement

- 移除旧 Registry 强制转换。
- 移除核心对 Menu/MenuItem/Drawable/View/Fragment 的直接依赖。
- 不保留兼容模块或 Legacy Adapter；所有业务调用直接依赖新 Core/Android/Compose contracts。
- 删除不再需要的 Navigation Fragment/UI 依赖。
- 更新模块依赖、文档、示例和迁移说明。

**验收**：全仓搜索结果全部迁移或有记录的豁免；Release 构建和混淆运行验证通过。

### Phase 10 — Hardening

- 大量 Action/Provider 压测。
- 多 Project/Editor/Window 并发。
- 高频注册/注销和菜单状态变化。
- 长任务取消、页面销毁、Provider 卸载。
- 进程恢复、导航恢复、任务恢复策略。
- 内存泄漏与对象保留检查。
- Compose 重组与帧时间基准。
- 低内存设备、低端 CPU、字体放大和大屏适配。

**验收**：对照基线报告延迟、分配、内存、jank、取消时延和失败率；无数据不得宣称性能提升。

## 4. 性能基准矩阵

初始测试规模（用于压测，不代表真实用户动作数）：

| 维度 | 测试规模 |
|---|---|
| Registry | 100 / 500 / 1,000 / 5,000 Actions |
| Provider | 1 / 10 / 50 / 100 Providers |
| Tree | 1 / 3 / 5 层嵌套；100 / 1,000 节点 |
| Context | 1 / 5 / 20 Editor Sessions |
| Concurrent Tasks | 1 / 8 / 32 / 64 |
| Search | 100 / 1,000 / 5,000 命令 |
| State updates | 单 Action 高频更新、全局低频更新 |
| Navigation | 1 / 10 / 50 Back Stack Entries |

记录：

- p50/p95/p99 latency
- allocation count / allocated bytes
- peak heap / retained heap
- cache hit ratio
- main-thread time
- frame time / jank
- recomposition count
- cancellation latency
- task queue wait
- restore success rate

基准必须固定设备、Android 版本、构建变体、热/冷启动、数据集和运行次数。先采集 baseline，再定义回归阈值。

## 5. 稳定性测试矩阵

| 类别 | 必测案例 |
|---|---|
| Registry | 重复 ID、并发注册、注销、替换、Provider 卸载 |
| Tree | 空组、隐藏子项、禁用子项、嵌套、动态节点、排序 |
| Execution | 成功、异常、取消、超时、重复点击、排队、部分成功 |
| Lifecycle | Activity 重建、Fragment 销毁、Compose Entry pop、Project close |
| Navigation | typed args、结果返回、deep link、restore、Predictive Back |
| UI | 主题切换、字体缩放、RTL、键盘、IME、窗口边界 |
| Accessibility | TalkBack、焦点顺序、触控目标、语义状态 |
| Extension | 错误 Provider、版本不兼容、权限拒绝、卸载中任务 |
| Memory | listener 泄漏、Context 泄漏、ScreenEntry 保留、缓存上限 |
| Offline/Error | 资源缺失、无网络、无权限、文件失效、恢复失败 |

## 6. 发布门槛

一个阶段只有同时满足以下条件才能合并：

- API 与架构边界符合文档。
- 相关单元/集成/UI 测试通过。
- 受影响模块和 app 目标构建通过。
- 全仓调用方搜索已核对。
- 没有新增未经解释的强制类型转换、全局可变状态或 UI 对象强引用。
- 线程、取消、生命周期和资源释放规则有测试。
- 样式字段都有实际 Renderer 消费点。
- 变更文档、源码地图和迁移状态同步更新。
- 性能声明有可复现数据。

## 7. 当前状态记录

当前实施分支：`refactor/actions-production-core`（PR #600）。

### 已写入分支的源码

- **Phase 1 — Core Contracts：** 已建立独立 Kotlin/JVM 模块；实现强类型身份、不可变 Definition/Context/State/Parameters/Result、Handler evaluate/execute 契约、ActionCapabilities，以及带版本号、字段类型、默认值、必填项和未知字段策略的参数 Schema。Dispatcher 在任务准入前完成 Schema 版本与参数校验；未声明 Schema 的 Action 拒绝携带参数。扩展能力仍需按 Feature Provider 集成结果补齐。
- **Phase 2 — Registry/Provider：** 已实现不可变 RegistrySnapshot、原子批量注册、显式替换、Provider 范围注销、generation-safe handles、Provider Registry 和并发测试源码。
- **Phase 3 — Execution：** 已实现注入式 Main/CPU/IO/继承调度、Serial lane、Owner-scoped SupervisorJob、Task StateFlow、进度上报、取消/超时/异常转换、DROP/JOIN/REPLACE/QUEUE/PARALLEL 和事件流。TaskRegistry 已限制活动任务总量和终态历史容量，超出活动容量时以明确 Rejected 结果拒绝准入；队列任务也计入活动容量。Provider 卸载取消和 LimitedParallelism 已实现第一批机制。任务持久化/恢复策略、队列公平性压力验证及完整压力测试仍未完成。
- **Phase 4 — Action Tree：** 已实现稳定节点、深度/节点数限制、有界 worker evaluate、重复 ActionId 单次求值、失败隔离、排序、Group/Submenu 可见/启用聚合、Separator 规范化、显式 opt-in revision cache，以及有界/可续页 DynamicGroup Provider、循环检测和动态错误隔离。仍需执行测试并补充真实 Feature Provider 集成与更全面的边界压力测试。
- **自动化测试：** 已增加 Core/Registry/Provider/State/Tree/Execution 测试源码；尚无已确认通过的 Gradle 测试结果。

### Phase 7 — Compose Material 3 Renderer（进行中）

已在 `:core:actions:compose` 建立独立 Android/Compose renderer module，并接入 `:core:actions` 聚合模块。当前已写入可复用的正式组件源码：

- `ActionTheme`：将 renderer-neutral token 映射到 MaterialTheme ColorScheme、Typography、Shape，并支持局部 token 覆盖与 reduced-motion。
- `ActionButton` / `ActionIconButton` / `ActionListItem`：消费 ActionDefinition、ActionState 与 presentation token，处理隐藏、禁用、选中、加载、进度、辅助文本、徽标和语义标签。
- `ActionToolbar`：消费解析后的 ActionTreeSnapshot，支持组/子菜单扁平呈现、分隔线、祖先禁用传播和横向滚动。
- `ActionDropdownMenu`：支持分组、Header、Separator、内联展开子菜单、禁用状态、动态分页 continuation、指针偏移定位和执行后关闭。
- `ActionCommandPalette`：基于已解析快照做本地多词搜索，纳入 title/subtitle/description/keywords，按优先级排序，按 context/tree/registry/provider revision 失效，并限制返回条数。
- `ActionInvoker`：为 Compose host 提供统一 Dispatcher 入口，要求显式 TaskOwner、Context supplier、参数、执行与并发策略；Renderer 不直接调用 Handler。
- `ActionIconContentRegistry`：基于 typed resolver routes 的线程安全不可变快照注册表，拒绝重复 key、generation-safe unregister、close 清理；Compose revision State 订阅注册变更并重组，未注册图标显示带描述语义的可见 fallback。配套 instrumentation 覆盖路由、fallback、重复注册、handle 幂等和动态注册/注销重组。
- `ActionContextMenu`：复用 Dropdown Menu，支持宿主提供指针坐标换算后的锚点偏移。
- `ActionSelectionToolbar`：以独立 `SELECTION_TOOLBAR` surface 复用 Toolbar renderer。
- `ActionNavigationRail`：消费导航 Surface 快照，使用 Material3 NavigationRail/Item，不另建导航栈。
- `ActionDialog` / `ActionConfirmationDialog`：提供标准 Dialog 容器与 typed ConfirmationRequest 呈现。
- `ActionBottomSheet`：支持宿主 hoist SheetState；默认状态仅限于当前 Composition 生命周期。
- 已增加 Compose instrumentation test，覆盖可点击、禁用和选中语义。

**验收状态：** 源码已写入分支；Compose Android 编译、instrumentation tests、RTL/fontScale/keyboard/accessibility/reduced-motion 以及多窗口验证尚待 CI。此处不标记 Phase 7 完成。Navigation Drawer、完整模板目录、组件 Catalog/Gallery、Shortcut/Tooltip/Progress 独立控件仍待实施。

### Phase 8 — Editor Clipboard Provider（进行中）

已新增并迭代完善 `EditorTextClipboardActionProvider`：统一定义 Copy/Cut/Paste 三个 Action；Core 不依赖 Android/Sora；缺失 Editor Session 时隐藏动作并拒绝执行；执行入口校验请求 ActionId，避免错误 Handler 被跨动作调用；Gateway 是唯一平台操作边界。

配套 JVM 测试覆盖稳定 ID/分组、只读编辑器能力、缺失 Session、ActionId 不匹配、typed dispatch 和取消传播。上一轮 Actions Core Validation #171 已完成但失败：Core Kotlin 编译成功，89 个测试中有 1 个失败，失败为该测试类的 JUnit `InvalidTestClassError`。根因是测试方法推断返回 `ActionResult` 而非 JUnit 4 要求的 `Unit`；已将取消测试改为 `runBlocking<Unit>`，并增加 Session/ActionId 边界测试，等待当前提交触发的 CI 重跑。

**本轮已完成的宿主接入（源码已写入，尚待 CI 编译与设备验证）：**

- 新增 `editor/impl/.../EditorActionRuntime.kt`：每个 IDEEditor 实例创建独立的 `DefaultActionRegistry`、`ActionProviderRegistry`、`ActionDispatcher` 与 `ActionTaskOwner`，并注册 `EditorTextClipboardActionProvider`。Provider 生命周期随 Editor Runtime 关闭，任务在 owner 关闭时取消。
- 新增 Android/Sora `EditorTextClipboardGateway` 实现：只在主线程读取/修改 Sora Editor 和 Android ClipboardManager；Gateway 通过 session ID 校验请求，并以 WeakReference 持有 IDEEditor，不把 View 或 Android Context 放入 ActionContext。
- `createContext()` 提供稳定的 session/context ID、单调递增的 context revision、当前文件 URI 和光标选区快照。每次创建新 Context 都递增 revision，避免复用旧的状态缓存。
- 执行阶段重新读取当前 Editor、选区、editable 状态和系统剪贴板；Copy 使用 Sora `copyText(false)`，防止无选区时默认复制整行；Cut 只允许非空选区且可编辑；Paste 限定 text/plain 或 text/html，并使用 `insertText` 替换选区，不依赖可能缺失的 IME InputConnection。
- `IDEEditor.release()` 关闭 Runtime；旧 `EditorActionsMenu` 仍暂时保留，避免在 Compose surface 尚未接通前丢失现有入口。

**本轮新增的完整调用路径（源码已写入，验证待 CI）：**

- `EditorActionRuntime` 建立稳定的 Clipboard `ActionTreeDefinition`，使用 `ActionTreeResolver` 将 Provider 中 Copy/Cut/Paste 的定义与当前 Editor Context/RegistrySnapshot 解析为不可变 `ActionTreeSnapshot`。每次解析都在主线程同时捕获当前 Editor Context 和 RegistrySnapshot；实际 Handler 状态读取仍由 Gateway 在主线程复核。
- Runtime 暴露 `resolveClipboardActions()`、`clipboardActions: StateFlow<ActionTreeSnapshot?>`、editor-scoped `ActionInvoker` 和注册定义校验的 `invoke()`。Sora `SelectionChangeEvent`/`ContentChangeEvent`、系统 `ClipboardManager.OnPrimaryClipChangedListener` 及 IDEEditor attach/detach 生命周期会触发刷新；新刷新会取消旧解析，避免过期 Snapshot 覆盖较新的选择状态。关闭 Runtime 时移除两类监听、取消刷新任务并清空快照。
- Invoker 固定 Main 执行策略与 DROP 重复执行策略，避免同一 Editor 的重复剪贴板点击并发修改；Runtime `invoke()` 拒绝已注销或定义已变更的旧 Snapshot 节点，Dispatcher 仍会在执行前重新评估实时状态。
- 新增 `core/actions/compose/.../DispatchedActionSelectionToolbar.kt`：直接收集 Runtime 的 StateFlow 快照，将点击交给宿主 `invoke` 边界，不直接调用 Handler，并将 Started/Joined/Dropped/Replaced/Rejected 准入结果返回宿主。

**仍未完成的迁移项：** 应用层编辑器页面尚未将 `DispatchedActionSelectionToolbar` 实际放入 Editor Compose 宿主并传入 `IDEEditor.actionRuntime::invoke`；旧 `EditorActionsMenu`、`EditorActivityActions` 注册入口和旧 Copy/Cut/Paste 调用链尚未整体替换。不得提前删除旧文件，也不得建立 Adapter/Facade。下一批应完成真实 Editor 页面接线与菜单交互/生命周期回归，再直接删除旧菜单和旧动作源码。

### 尚未完成阶段及边界

- **Phase 5 Navigation：** DestinationDefinition/Registry、typed argument schema、Host Registry、ScreenEntry、NavigationSnapshot、ScreenNavigator、SINGLE_TOP/SINGLE_INSTANCE/REPLACE_TOP、popTo、事务回滚和恢复契约已有 Core 源码；Activity/Fragment/View/Compose/Dialog/BottomSheet/External Host adapters 与真实页面迁移仍未完成。
- **Phase 6 Presentation Tokens：** renderer-neutral Material 3 语义颜色、布局/触控尺寸、Typography、Shape、Motion/Reduced Motion，以及 Default → Surface → Component Kind → Action Override 解析已有源码；完整 token 消费验证、主题覆盖矩阵与视觉验收仍未完成。
- **Phase 7 Compose Renderer：** 已实现一批可复用 Material3 Renderer 组件（详见本节 Phase 7 清单）；模块完整组件族、Templates、Catalog/Gallery、更多 UI instrumentation 与 CI 验收仍未完成。
- **Phase 8 Feature Migration：** 目前仅 Editor Clipboard Provider 作为首批迁移；Editor 页面接线、旧入口替换/删除及 Editor 回归尚未完成，其余 Editor 功能与 File/Project/Build/Terminal/Debugger/Git 等 Provider 尚未迁移。
- **Phase 9 Legacy Retirement：** 尚未开始；旧 API 与旧 UI 调用链仍存在。
- **Phase 10 Hardening：** 尚未开始；完整压力、恢复、内存、性能与设备验证尚无报告。

**重要：** 旧 `ActionItem`、`ActionData`、`ActionsRegistry`、`DefaultActionsRegistry`、`ActionMenu` 等源码及其调用方仍存在。当前 PR 尚处于完整重写的实施阶段。用户要求不保留兼容适配；因此迁移应直接替换旧定义和调用链，不增加旧 API bridge/adapter。旧源文件仅在尚未完成对应调用链切换的阶段保留原状，最终需随调用方迁移一并删除。

### 验证门槛

PR #600 的 Actions Core Validation 工作流必须通过：

1. `:core:actions:core:test`
2. `:core:actions:core:check`
3. 依赖 `:core:actions` 的 Android 编译。
4. App Debug/Release 构建和 R8 检查。

截至 2026-12-12，PR #600 当前 HEAD 为 `ec97f465b20079050496a3f35752ea805a7906e0`。当前 HEAD 的 Pull Request workflows 状态如下（查询时点，尚非最终结果）：

| Workflow | Run ID | 当前状态 | Job 状态 | 结论 |
|---|---:|---|---|---|
| Actions Core Validation | `48869044025` | pending | 尚未返回 Job | **未验证** |
| Editor Core API Validation | `48869043956` | in_progress | `editor-api` in_progress | **未验证** |
| Build Android APK | `48869043964` | in_progress | `build`、`tests` in_progress | **未验证** |

当前 Combined Status 未返回已完成的 status checks。上述 workflow 均未取得成功结论，因此不能标记 Core JVM tests/check、Compose 编译、Editor API 验证或 APK 构建通过。此前旧 HEAD 的失败/取消记录仅作为历史诊断，不代表当前 HEAD 结果；必须以本节列出的当前 HEAD Run 最终结论更新状态。

## 8. Material 3 Component Catalog、Templates 与 Showcase 交付

Material 3 组件和模板不是附带样式任务，而是 Compose Renderer 的正式交付范围。详细目录见 [MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md](./MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md)。

### 8.1 Renderer 阶段必须覆盖的组件族

- Actions：Button、IconButton、FAB、SegmentedButton。
- Communication：Badge、Progress、Snackbar、Tooltip。
- Containment：Card、ListItem、Carousel、Dialog、BottomSheet、Divider、Surface、Scaffold。
- Navigation：Top/Bottom AppBar、NavigationBar、Drawer、Rail、Tabs、Adaptive Navigation。
- Selection：Checkbox/TriStateCheckbox、Radio、Switch、Slider/RangeSlider、Chips、Date/Time Picker、Dropdown/ExposedDropdown。
- Text Inputs：TextField、OutlinedTextField、SearchBar、ExposedDropdown。
- Compose Foundation：Lazy lists/grids、Flow layouts、focus、interaction、WindowInsets 等底层构建能力。

### 8.2 模板库与示例画廊

交付可复用的菜单模板（标准、分组、图标文本、Checkbox、Radio、嵌套、上下文、Overflow、Selection Toolbar、Command Palette）和视图模板（Settings、Inspector、Filter/Search、Task Progress、Selection Manager、Form、Picker、Tool Window、Side Inspector、Empty/Error/Loading）。

提供可运行 Showcase，按组件族和模板族展示参数、状态、主题、输入方式与边界行为。不得只做 Preview 图片。

### 8.3 进入完成状态的验收条件

- 组件目录与实际 Material3 依赖版本一致；实验性/弃用 API 有标注。
- 官方控件优先复用，Action adapter 不复制 Material 控件内部实现。
- 每个模板都有 typed model、slots、preset、Theme/Density/Window variant 和 fallback。
- 样板中的动作均经 Dispatcher；模板不持有业务 Handler 或 UI 生命周期对象。
- 组件 Gallery 覆盖 light/dark/dynamic/custom、fontScale、RTL、keyboard/mouse/touch、TalkBack、reduced motion。
- 菜单定位、滚动、nested menu、IME、焦点恢复、Back/Escape、快速开关和窗口销毁均有 UI 测试。
- 大列表和搜索有 Lazy/分页/限量/取消；基准报告记录 p50/p95/p99、帧时间、jank、recomposition 和内存。

## 9. 重构分支实施记录

| 项目 | 当前状态 | 验收状态 |
|---|---|---|
| 独立 Kotlin/JVM :core:actions:core 模块 | 已创建并加入 settings.gradle.kts | 当前 HEAD Actions Core Validation pending；未验收 |
| Core identity/context/definition/state/result contracts | 源码已实现，测试源码已提交 | 当前 HEAD JVM 测试尚无结果；未验收 |
| ActionRegistry/RegistrySnapshot/Provider Registry | 源码已实现，含并发测试源码 | 当前 HEAD JVM 测试尚无结果；并发压力/泄漏未验收 |
| Action Tree / Resolver / DynamicGroup | 源码已实现，含 Resolver/Provider 测试源码 | 当前 HEAD JVM 测试尚无结果；边界压力未验收 |
| Execution Engine / Task Owner | 源码已实现，含取消/超时/并发策略/容量控制 | 当前 HEAD JVM 测试尚无结果；恢复与压力测试仍缺 |
| Navigation Core / Host contracts | Core Destination/Registry/ScreenNavigator 已实现 | JVM 测试尚无结果；Android/Compose Host Adapter 未完成 |
| Presentation Tokens | renderer-neutral tokens/resolver 已实现 | JVM 测试尚无结果；完整 Renderer 消费与视觉验收未完成 |
| Compose Material3 Renderer | 已实现一批组件及部分 instrumentation 源码 | 当前 HEAD Actions Core Validation pending；Compose 编译/UI 测试未验收 |
| Editor Clipboard Provider | Core Provider、Editor Runtime、StateFlow 与 dispatched toolbar 组件已写入 | Editor API 与 APK workflow in_progress；真实页面接线和设备回归未完成 |
| 旧 API / 旧 UI 调用链迁移 | 旧 EditorActionsMenu、EditorActivityActions 与旧 Copy/Cut/Paste 仍存在 | 未完成；不得删除前置依赖或标记完成 |
| Legacy Retirement | 尚未开始 | 未验收 |
| Hardening | 尚未开始 | 无压力/恢复/内存/性能基准报告；未验收 |

本记录区分“源码已实现”和“阶段验收完成”。当前 PR 已具备 Phase 1–4 的主要 Core 源码、Phase 5 Navigation Core contracts、Phase 6 Presentation Tokens、Phase 7 一批 Compose Renderer 组件，以及 Phase 8 Editor Clipboard 首批迁移源码；这些均不等于阶段验收完成。当前 HEAD 的 CI 尚未完成，Editor Compose 页面仍未接线，旧调用链仍存在。所有未满足测试、构建、集成和回归门槛的项目继续保持未完成状态。
