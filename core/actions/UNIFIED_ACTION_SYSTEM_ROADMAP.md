# Unified Action System — 实施路线图与验收标准

> 当前状态：分阶段实施中；PR #600、#612、#618、#619 已合并至 `main`。仅对源码与验证均有证据的阶段更新状态。  
> 基线：旧实现静态审查见 [CORE_ACTIONS_REVIEW.md](./CORE_ACTIONS_REVIEW.md)。

## 1. 实施原则

1. 先明确契约，再迁移调用方；不在旧 ActionItem 上持续堆 Compose 包装。
2. 先 package 隔离，再决定 Gradle 拆分；保持可构建的增量提交。
3. 不保留旧 Actions API 的兼容适配层；旧调用方按功能直接迁移到新契约，确认调用图后再删除旧实现，禁止以包装旧 ActionItem/ActionData 的方式制造第二套 API。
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
| Phase 0 — Baseline | **未验收** | 当前 main 尚未提供可复现的完整构建基线、全仓旧 API 调用图和基线性能数据。 |
| Phase 1 — Core Contracts | **Core JVM 验证通过；阶段验收未完成** | Actions Core Validation #383 的 `cleanTest`、`test`、`check` 通过；API 稳定性、依赖边界和完整主线回归仍需持续核验。 |
| Phase 2 — Registry/Provider | **Core JVM 验证通过；压力验收未完成** | Registry、Snapshot、Provider 生命周期测试包含在 #383 Core JVM 成功步骤内；高并发注册/卸载压力、泄漏与长期运行验证仍未完成。 |
| Phase 3 — Execution Engine | **Core JVM 验证通过；硬化验收未完成** | Dispatcher、Task Owner、策略、取消/超时和容量控制测试包含在 #383 Core JVM 成功步骤内；持久化恢复、公平性压力和长时压力验证仍未完成。 |
| Phase 4 — Action Tree | **Core JVM 验证通过；集成验收未完成** | Tree/Resolver/DynamicGroup 测试包含在 #383 Core JVM 成功步骤内；边界压力和真实 Feature 页面集成仍未完成。 |
| Phase 5 — Navigation | **Core 契约已实现；Host 迁移未完成** | Destination/Registry/ScreenNavigator 等 JVM Core 已存在；Activity/Fragment/View/Compose/Dialog/Sheet Host adapters、实际页面迁移与恢复回归未完成。 |
| Phase 6 — Presentation Tokens | **Token Core 已实现；完整验收未完成** | Renderer-neutral Material 3 tokens/resolver 已存在；主题/样式覆盖与各窗口、RTL、fontScale、高对比验证未完成。 |
| Phase 7 — Compose Renderer | **Renderer 实现持续扩展；当前 HEAD 编译验证失败，阶段验收未完成** | 已有 Theme、Toolbar、Dropdown、Selection Toolbar、NavigationBar/Rail/Drawer、Palette、Dialog、BottomSheet、Progress Indicator、Tooltip、Material/Action/Template Catalog 与部分模板源码。Actions Core Validation #531（commit `58d83a2`）Core JVM 步骤通过，但 Compose Android Test Kotlin 编译因 ActionNavigationDrawerTest/ActionTooltipTest 错误导入 `assertExists` 失败；两个错误 import 已在后续 main 提交删除，NavigationBar 与测试源码也已新增，均待新 HEAD CI。该工作流不执行 instrumentation tests。Gallery、剩余模板、平台键事件到 ActionDispatcher 的宿主分派及 RTL/fontScale/accessibility/reduced-motion/多窗口设备验证仍未完成。新 Editor Host 尚未装配实际 Registry resolver、Owner/Context supplier 和失败回调。 |
| Phase 8 — Feature Migration | **Editor Runtime 已接通 Selection + Clipboard Provider 的生产适配层；Compose Host 与其他业务域迁移未完成** | `:editor-core:editor-runtime` 新增 version-bound ContextFactory、Selection Gateway、Android Clipboard Gateway；Runtime 注册 Select All/Clear Selection/Copy/Cut/Paste，detach 清理 context 状态。仍缺实际 Compose Editor Host 的 ActionTree 快照订阅与 ActionInvoker 接线，其他 Editor/Project/File/Build/Terminal/Git Provider 尚未迁移；精确 HEAD 构建和运行验证待 CI。 |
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

- ActionContext 的文档/选择元数据已收敛到编辑器的规范坐标契约：文档长度和选择端点使用 Long UTF-8 byte offsets；选择快照必须绑定相同 documentId 和 version 的文档快照，并在构造边界校验文档身份、版本一致与 byteLength 上界。
- ActionContext 不再内嵌 selectedText，避免把任意大小文本复制进跨动作上下文；需要文本的 Handler 必须经宿主 Gateway 执行有界读取。
- 新增 ActionContextTest 覆盖超过 Int.MAX_VALUE 的偏移、反向/折叠选择、缺失文档、跨文档错配、版本不匹配、越界和属性防御性复制。当前 HEAD 构建/测试待验证。



新增：

- ActionId / ActionGroupId / ActionProviderId / ActionTaskId / ActionContextId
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
- 不建立旧 Actions API 兼容入口；迁移期间旧调用点按清单逐项直接改写，新旧入口不得通过包装层长期并存。

**验收**：主要业务操作不再直接引用旧 ActionItem/ActionData/ActionsRegistry；行为回归通过。

### Phase 9 — Legacy Retirement

- 移除旧 Registry 强制转换。
- 移除核心对 Menu/MenuItem/Drawable/View/Fragment 的直接依赖。
- 不保留 ActionItem/ActionData/ActionsRegistry 等旧 API 的兼容适配层；如确需接入传统 Android UI，只允许独立的 Host/Renderer 边界，不得复活旧 Action 对象模型。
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

当前实施基线：`main`；PR #600、#612 已合并。所有验收均以当前 main HEAD 的实际 CI 结果为准。

### 已合并至 main 的源码

- **Phase 1 — Core Contracts：** 已建立独立 Kotlin/JVM 模块；实现强类型身份、不可变 Definition/Context/State/Parameters/Result、Handler evaluate/execute 契约、ActionCapabilities，以及带版本号、字段类型、默认值、必填项和未知字段策略的参数 Schema。Dispatcher 在任务准入前完成 Schema 版本与参数校验；未声明 Schema 的 Action 拒绝携带参数。扩展能力仍需按 Feature Provider 集成结果补齐。
- **Phase 2 — Registry/Provider：** 已实现不可变 RegistrySnapshot、原子批量注册、显式替换、Provider 范围注销、generation-safe handles、Provider Registry 和并发测试源码。
- **Phase 3 — Execution：** 已实现注入式 Main/CPU/IO/继承调度、Serial lane、Owner-scoped SupervisorJob、Task StateFlow、进度上报、取消/超时/异常转换、DROP/JOIN/REPLACE/QUEUE/PARALLEL 和事件流。TaskRegistry 已限制活动任务总量和终态历史容量，超出活动容量时以明确 Rejected 结果拒绝准入；队列任务也计入活动容量。Provider 卸载取消和 LimitedParallelism 已实现第一批机制。Dispatcher 已将 Serial（按共享 key 跨 Action/Context）与 QUEUE（按 Action/Context/Owner）拆为独立锁，并以固定 Serial → Queue → permit 顺序组合；新增跨 Context 组合回归测试源码，当前 HEAD 验证待执行。任务持久化/恢复策略、队列公平性压力验证及完整压力测试仍未完成。
- **Phase 4 — Action Tree：** 已实现稳定节点、深度/节点数限制、有界 worker evaluate、重复 ActionId 单次求值、失败隔离、排序、Group/Submenu 可见/启用聚合、Separator 规范化、显式 opt-in revision cache，以及有界/可续页 DynamicGroup Provider、循环检测和动态错误隔离。仍需执行测试并补充真实 Feature Provider 集成与更全面的边界压力测试。
- **自动化测试：** 已增加 Core/Registry/Provider/State/Tree/Execution 测试源码；尚无已确认通过的 Gradle 测试结果。

### Phase 7 — Compose Material 3 Renderer（进行中）

已在 `:core:actions:compose` 建立独立 Android/Compose renderer module，并接入 `:core:actions` 聚合模块。当前已写入可复用的正式组件源码：

- `ActionTheme`：将 renderer-neutral token 映射到 MaterialTheme ColorScheme、Typography、Shape，并支持局部 token 覆盖与 reduced-motion。
- `ActionButton` / `ActionIconButton` / `ActionListItem`：消费 ActionDefinition、ActionState 与 presentation token，处理隐藏、禁用、选中、加载、进度、辅助文本、徽标和语义标签。
- `ActionToolbar`：消费解析后的 ActionTreeSnapshot，支持组/子菜单扁平呈现、分隔线、祖先禁用传播和横向滚动。
- `ActionDropdownMenu`：支持分组、Header、Separator、内联展开子菜单、禁用状态、动态分页 continuation、指针偏移定位和执行后关闭。
- `RadioMenu`：新增独立单选模板入口；要求可见 Dropdown Action 使用 `RADIO_MENU_ITEM`、声明非空 `ActionGroupId`，并保证每个独立组恰好一个 checked Action；选择状态仍由 Host 提交，执行后关闭。配套 instrumentation 源码覆盖多组独立选择、语义、dispatch/dismiss 与无效分组拒绝。
- `NestedMenu`：新增 drill-down 级联菜单入口；单层面板逐级导航，维护稳定 NodeId 路径，受 `maximumDepth`（1–8）约束；提供菜单内 Back row、Compose BackHandler 和 Escape/Back/Backspace 键盘返回，Revision 变化重置路径；Action dispatch 和动态分页仍归 Host。配套 instrumentation 覆盖逐级进入/返回、最大深度与参数边界。
- Core Shortcut 契约：新增平台无关的 `Shortcut` / `ShortcutStroke` / `ShortcutKey` / `ShortcutModifier` 和层级 `ShortcutScope`；支持 1–4 段按键序列、不可变 modifier/stroke 集合、优先级、多备选绑定及作用域祖先/后代冲突判定；`ActionDefinition.shortcuts` 统一保存并按优先级排序，且与 `supportsShortcut` 能力约束一致。JVM 测试覆盖作用域、不可变性、序列边界、冲突范围和 Action Definition。`ShortcutRegistry` 已提供原子注册、作用域冲突拒绝、不可变快照、活动作用域解析、generation-safe 幂等注销和 close；`ShortcutConflict` 提供结构化冲突报告。新增 `ShortcutSequenceResolver`，基于不可变快照区分完整匹配、严格前缀、完整键与更长序列并存时的延迟回退，以及异常重复精确匹配；候选按作用域深度、优先级和稳定 ID 排序。平台层已新增 AndroidShortcutKeyMapper 与 Compose ActionShortcutHandler：捕获硬件 KeyDown、按 active ShortcutScope 和不可变注册快照解析序列、实现 prefix timeout 与 Deferred fallback，callback 发出 ActionId；ActionId 到 ActionDispatcher/ActionInvoker 的正式 Editor Host 接线以及焦点/生命周期和 instrumented host 行为验收仍未完成。
- `IconTextMenu`：新增独立正式模板入口，复用 Action Dropdown renderer；图标、标题、辅助文本、状态/徽标仍由既有 Action 模型渲染；快捷键从 `ActionDefinition.shortcuts` 读取，显示最高优先级绑定，支持 Android/Windows/Linux/Apple 修饰键标签，并写入行的无障碍描述；不在 Renderer 内执行快捷键或变更业务状态。配套 instrumentation 覆盖优先级、平台标签和 Action dispatch。
- `ActionCommandPalette`：基于已解析快照做本地多词搜索，纳入 title/subtitle/description/keywords，按优先级排序，按 context/tree/registry/provider revision 失效，并限制返回条数。
- `ActionInvoker`：为 Compose host 提供统一 Dispatcher 入口，要求显式 TaskOwner、Context supplier、参数、执行与并发策略；Renderer 不直接调用 Handler。
- `ActionIconContentRegistry`：基于 typed resolver routes 的线程安全不可变快照注册表，拒绝重复 key、generation-safe unregister、close 清理；Compose revision State 订阅注册变更并重组，未注册图标显示带描述语义的可见 fallback。配套 instrumentation 覆盖路由、fallback、重复注册、handle 幂等和动态注册/注销重组。
- `ActionContextMenu`：复用 Dropdown Menu，支持宿主提供指针坐标换算后的锚点偏移。
- `ActionSelectionToolbar`：以独立 `SELECTION_TOOLBAR` surface 复用 Toolbar renderer。
- `ActionNavigationRail`：消费导航 Surface 快照，使用 Material3 NavigationRail/Item，不另建导航栈。
- `ActionDialog` / `ActionConfirmationDialog`：提供标准 Dialog 容器与 typed ConfirmationRequest 呈现。
- `ActionBottomSheet`：支持宿主 hoist SheetState；默认状态仅限于当前 Composition 生命周期。
- 已增加 Compose instrumentation test，覆盖可点击、禁用和选中语义。

**目录元数据新增：** `MaterialComponentVersion` 提供严格 SemVer、Compose BOM 日历版本与分离的 Material3/Adaptive/Adaptive Navigation Suite 依赖版本；`MaterialComponentCatalog` 记录 Material3/Compose UI 控件族、官方 API 名称、artifact、稳定性、版本门槛和状态；`ActionComponentCatalog` 记录当前实际 Action Compose 组件、源码/测试路径与 Surface 映射。新增 `ActionTemplateDefinition` 与 `ActionTemplateCatalog`：以不可变 typed contract 描述模板 ID、类别、API 版本、组件依赖、Action Surface、slots、参数约束、预设、fallback 和源码/测试验证状态；标准目录登记规范文档 §5 中全部 34 个菜单/视图模板条目，当前均明确标记为 `PLANNED`，不将元数据登记误报为模板实现。新增 instrumentation 测试源码覆盖模板集合、检索、依赖映射、重复 ID、不可变性和参数/验证约束。Adaptive Navigation Suite 是独立 artifact；当前 Version Catalog 未提供该 artifact 的明确版本，因此 Material Catalog 将该条目标记为 planned。

**验收状态：** Actions Core Validation #504 已通过 Core JVM、Compose Renderer 编译和 instrumentation test 源码编译；但未执行 instrumentation tests。Progress Indicator/Tooltip 的新增源码尚待下一次 CI。RTL/fontScale/keyboard/accessibility/reduced-motion 与多窗口设备验证仍未完成。此处不标记 Phase 7 完成。其余模板族、完整 Gallery、平台键事件到 ActionDispatcher 的宿主分派仍待实施。Action Navigation Drawer 已有正式 Material3 Modal/Dismissible/Permanent 组件入口，待 CI 与设备矩阵验证。

### Phase 8 — Feature Provider 迁移状态（main，2026-12-12）

Core 中现有 EditorTextClipboardActionProvider（Copy/Cut/Paste）与 EditorSelectionActionProvider（Select All/Clear Selection）均采用不可变 ActionDefinition、Context revision、能力快照和注入式 Gateway；对应 JVM 测试源码存在。历史 #383 曾通过 Core JVM 测试，但这不是当前 main HEAD 的验证。

- 根目录 editor/（包括 editor/impl）已由 editor-core/README.md 标记为历史废弃材料；其中 EditorActionRuntime 的 Clipboard 注册代码不能作为新架构 Host 接入证据。
- 当前 settings.gradle.kts 注册 11 个 :editor-core:* 活动 Gradle project；:editor-core:editor-core 是新编辑器集成模块。其 build.gradle.kts 已依赖 editor-api/runtime/presentation/tools/language/LSP/document 模块，但本轮未发现它与 Unified Action Runtime/Renderer 的实际接线。
- 当前 main 搜索未发现 EditorRuntime.kt / EditorModuleGraph.kt 的有效生产实现；EditorTextClipboardActionProvider 与 EditorSelectionActionProvider 均未发现由新 Editor Host 注册的证据。
- core/actions/core 与 core/actions/compose 已通过 core/actions/build.gradle.kts 的 api(projects.core.actions.core) / api(projects.core.actions.compose) 接通聚合模块。旧 Navigation Fragment/UI、Sora 与 Android UI 依赖仍暂留，待旧业务调用链直接迁移并回归后再删除。
- 旧 ActionMenuUtils、FileTreeActionHandler、EditorActionsMenu、SelectAllAction 及 ActionItem/ActionData/ActionsRegistry/ActionMenu 等旧定义/调用仍存在。
- 不得新增旧 Actions Adapter、Facade 或兼容桥；迁移必须将实际调用方直接改为新 Provider/Dispatcher/Renderer，并在回归通过后删除对应旧源码。

**阶段判定：** 当前仅完成 Editor Clipboard/Selection Provider 的 Core 定义与局部 JVM 测试源码；尚未完成有效 Host 注册、ActionTree/StateFlow 页面消费、Compose dispatch 或旧调用链迁移。Phase 8 不验收。
### 尚未完成阶段及边界

- **Phase 5 Navigation：** DestinationDefinition/Registry、typed argument schema、Host Registry、ScreenEntry、NavigationSnapshot、ScreenNavigator、SINGLE_TOP/SINGLE_INSTANCE/REPLACE_TOP、popTo、事务回滚和恢复契约已有 Core 源码；Activity/Fragment/View/Compose/Dialog/BottomSheet/External Host adapters 与真实页面迁移仍未完成。
- **Phase 6 Presentation Tokens：** renderer-neutral Material 3 语义颜色、布局/触控尺寸、Typography、Shape、Motion/Reduced Motion，以及 Default → Surface → Component Kind → Action Override 解析已有源码；完整 token 消费验证、主题覆盖矩阵与视觉验收仍未完成。
- **Phase 7 Compose Renderer：** Renderer 基础组件、Material/Action Component Catalog 和模板元数据已实现；菜单模板与 `view.task.progress` 有正式 Composable 入口及 instrumentation 测试源码。Actions Core Validation #504 已通过 Core JVM、Compose Renderer 编译和 instrumentation test 源码编译，但没有执行 instrumentation tests。新增 `ActionProgressIndicator`（确定/不确定进度及无障碍范围语义）和 `ActionTooltip`（Material3 TooltipBox/PlainTooltip、可 hoist TooltipState）及对应测试源码已进入后续 HEAD，尚待 CI 验证。其余模板、Gallery、Navigation Drawer、平台键事件宿主分派及完整无障碍/窗口验证仍未完成。
- **Phase 8 Feature Migration：** `editor/impl` 的 `EditorActionRuntime` 已接入 Clipboard Provider，但目前未发现 Compose 页面订阅其 StateFlow 或业务调用 invoker；Selection Provider 未注册；旧 `EditorActionsMenu` 和旧 Actions 调用链仍存在。File/Project/Build/Terminal/Debugger/Git 等 Provider 尚未迁移。
- **Phase 9 Legacy Retirement：** 尚未开始；旧 API 与旧 UI 调用链仍存在。
- **Phase 10 Hardening：** 尚未开始；完整压力、恢复、内存、性能与设备验证尚无报告。

**重要：** 旧 `ActionItem`、`ActionData`、`ActionsRegistry`、`DefaultActionsRegistry`、`ActionMenu` 等源码及其调用方仍存在。当前 PR 尚处于完整重写的实施阶段。用户要求不保留兼容适配；因此迁移应直接替换旧定义和调用链，不增加旧 API bridge/adapter。旧源文件仅在尚未完成对应调用链切换的阶段保留原状，最终需随调用方迁移一并删除。

### 验证门槛

`main` 上的 Actions Core Validation 工作流必须通过：

1. `:core:actions:core:test`
2. `:core:actions:core:check`
3. 依赖 `:core:actions` 的 Android 编译。
4. App Debug/Release 构建和 R8 检查。

PR #600、#612、#618、#619 已合并。当前可确认的最新 Actions Core Validation 证据为 #383（merge commit `170c0cd5bfb203c3b1b6d94db58b1a1a4c43ebc2`）：`:core:actions:core:cleanTest`、`:core:actions:core:test`、`:core:actions:core:check` 成功；Compose Android 主源码/Android Test Kotlin 编译步骤失败，错误为 `TaskProgressPanelTest.kt` unresolved reference `assertDoesNotExist`。该 Run 不是当前 HEAD 的验证。随后文档核对提交触发的 Actions Core Validation #386/#387 均因同一分支继续产生新提交而取消；因此当前可确认的最后一份完整结果仍为 #383。不得将取消的 Run 视为通过，最新 HEAD 的验证仍待最终完成。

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

## 9. 本轮实施记录（2026-12-12）

实施分支：`main`。本轮在现有 Phase 7 组件与目录基础上完成以下工作：

- 新增 `ActionTemplateDefinition.kt`：定义强类型模板 ID、类别/状态/验证等级、参数类型与数值/长度/枚举约束、slot 基数、依赖、Action Surface、预设、fallback、源码与测试路径契约；所有集合防御性复制，不保存 Composable、Handler、回调、状态持有者或生命周期对象。
- 新增 `ActionTemplateCatalog.kt`：建立不可变、去重、稳定排序的模板索引，支持 ID/category/surface/status/validation/search 查询；`standard()` 对齐模板规范文档 §5，登记 16 个菜单模板与 18 个视图模板，共 34 项。目录状态根据真实源码/测试证据登记，不以元数据替代实现。
- 新增 `ActionDropdownMenu.kt` 的生产能力：按 Action Presentation Kind 呈现 Checkbox/Radio 语义；支持动作后关闭策略、header/footer composition slots；隐藏 Action、空 Group、空 Submenu 和首尾/连续分隔线归一化；保留动态分页与嵌套菜单。
- 新增 `templates/menu/ActionMenuTemplate.kt`：提供共享 dropdown template engine、规范模板 ID 解析、Checkbox/Radio presentation kind 契约校验，以及宿主拥有的 dispatch/state 更新边界。
- 新增 `templates/menu/StandardDropdownMenu.kt`、`GroupedMenu.kt`、`CheckboxMenu.kt`：分别提供标准锚点下拉、分组菜单和多选菜单正式入口。Checkbox Menu 提供可选 TriStateCheckbox Select All，动作派发后保持弹层打开，等待宿主发布新的 ActionTreeSnapshot；不在 UI 内私自修改业务状态。
- 新增 `ActionMenuTemplateTest.kt`：覆盖模板 ID 映射、Checkbox/Radio 语义、TriState Select All、动作 dispatch 与 dismiss 次数、模板呈现类型约束、Surface 过滤、隐藏节点过滤和分隔线归一化。测试源码已提交，尚未取得 CI 执行结果。
- `ActionTemplateCatalog.standard()` 当前 34 项中，9 个菜单模板和 1 个任务进度面板模板共 10 项标记为 `IMPLEMENTED` / `TEST_SOURCE_PRESENT`；其余 24 项保持 `PLANNED`。未把 CI 状态写入静态目录。IconText 已使用 Core Shortcut/ShortcutScope 与 ActionDefinition.shortcuts 字段；ShortcutRegistry/Conflict 已实现，运行时键盘分派仍未完成。
- 新增 `compose/templates/panels/TaskProgressPanel.kt`：直接观察 `ActionTaskRegistry.tasks` 与每个 `ActionTask.state`，按活动状态和更新时间稳定排序，支持 Owner 过滤、终态隐藏、最大显示量约束、确定/不确定进度、取消和终态结果摘要；可注入 action title resolver、详情 slot 和取消策略。面板不创建 TaskOwner、不持有宿主 UI 生命周期，也不在离开 Composition 时自动取消任务。
- 新增 `TaskProgressPanelTest.kt`：使用真实 `DefaultActionRegistry`、`ActionDispatcher` 和 `ActionTaskOwner` 验证空状态、活动任务用户取消、Owner 隔离及终态过滤；测试源码已提交，尚未取得 CI 执行结果。
- `core/actions/build.gradle.kts` 的 JUnit Version Catalog 别名已修复为 `libs.tests.junit`；仍需以当前 HEAD 的 CI 复验。

- 修复 `MaterialComponentVersion.hashCode()` 中 `BigInteger` 与整数相乘的 Compose 编译错误；该错误曾导致 HEAD `5e6c511` 的 Actions Core Validation 在 Compose Android 编译步骤失败，修复后仍需等待新 HEAD 对应 CI 复验。

本轮没有触碰 `editor/impl`，没有建立旧 Actions 兼容 Adapter/Facade。旧 Actions 仍按 Phase 8/9 调用图直接迁移、替换和删除。

## 10. 当前 main 审计与 CI 记录（2026-12-12）

- 核对分支：main
- 核对提交：cf35246e85d074b8977a4313b78b1e3ef36cb41f
- 最近一次已完成的代码基线构建：Build Android APK #3332，Run ID 48936726678，结论 failure（对应审计源码提交 cf35246e85d074b8977a4313b78b1e3ef36cb41f）。当前文档更新提交 773ff9dda2eb7280a92d33bafe8b0615892b59e2 已触发 Build Android APK #3341（pending）与 Actions Core Validation #397（actions-core job in_progress）；两者尚无结论。
- APK build job：150511701811，失败任务为 :editor-core:sora-editor:compileDebugKotlin。日志包含 IntSetUpdateRange.kt 的 unresolved collection / IntSet、RenderCache.kt 的 unresolved collection / MutableIntList，以及多个 Sora UI 源文件 unresolved reference R。APK 上传步骤全部 skipped。
- tests job：150511702072，结论 failure；同样在 :editor-core:sora-editor:compileDebugKotlin 失败，Android instrumentation 步骤 skipped。
- 因失败发生在 Sora Kotlin 编译阶段，本轮不能据此判断 Actions Core 或 Compose Renderer 自身已通过/失败；必须单独执行 :core:actions:core:test、:core:actions:compose:compileDebugKotlin、对应 Android Test Kotlin compile 与目标 app build。
- Actions Core Validation #383 的 Core JVM 成功结果属于旧提交/旧验证基线；不得作为当前 main HEAD 的验证结论。旧 #383 的 Compose Test 编译错误也只保留为历史记录。
- 当前 main HEAD 尚无已完成的 Actions 专项成功工作流；#397 仍在执行，不能提前标记通过。Phase 1–7 的历史源码/测试状态与当前 HEAD 构建验证必须分开标注。

### 当前优先实施顺序

1. 验证本轮 core/actions/build.gradle.kts 聚合依赖接线；通过后盘点并按调用图迁移旧调用方，再清理旧 Navigation/Sora/UI 依赖。
2. 在新 :editor-core:editor-core 中建立真实 Editor Runtime/Module Graph 与 Action Host Gateway，注册 Clipboard/Selection Provider；不复用 editor/impl 历史 Runtime。
3. 将 Editor 页面接入 ActionTree StateFlow、Compose Renderer 与 ActionInvoker，补齐会话隔离、只读、失效会话、取消和生命周期测试。
4. 按调用图逐域迁移旧 Actions 调用方，回归通过后删除旧 ActionItem/ActionData/ActionsRegistry/Menu 与旧菜单实现。
5. 独立运行 Actions Core、Compose Android 编译/测试和 app 构建；不能让 Sora 全仓构建失败掩盖 Actions 子模块的独立验证结果。

## 11. 本轮开发记录：聚合模块正式接线（2026-12-12）

- 已修改生产 Gradle 文件 `core/actions/build.gradle.kts`，新增 `api(projects.core.actions.core)` 与 `api(projects.core.actions.compose)`。这使 Android Library 聚合模块公开暴露 platform-neutral Core Contracts 与 Compose Material3 Renderer，而不要求下游分别声明两个子模块。
- 保留旧 Navigation Fragment/UI、Sora 与 Android UI 依赖是当前迁移阶段的明确选择：现有调用方仍依赖旧 Actions 源码，直接提前删除依赖会造成破坏性编译失败。旧 Actions API 不增加 adapter/facade/bridge；后续按功能直接迁移并删除。
- 变更文件数：1 个生产配置源码文件完整修改；同步更新 Source Map 与 Roadmap。
- 本轮不宣称构建或测试通过。该提交触发的 Actions Core Validation 与 Android Build 工作流结果需要依据对应 HEAD/run 检查；验证失败时继续修复，不推进阶段验收。


### Phase 8 增量记录：Core Runtime composition root（2026-12-12）

- 新增生产文件 `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/runtime/ActionRuntime.kt`，将既有 Core 子系统装配为一个可关闭的 Runtime。宿主注入 Main/CPU/IO/Inherited dispatchers；Runtime 不自行创建全局线程或持有 Android UI 生命周期对象。
- Provider 注册通过 generation-safe lease 管理；lease 关闭和显式 Provider 卸载都会移除对应 ActionState，Provider 卸载同时取消其运行任务。Runtime 公开只读 ActionRegistry `StateFlow<RegistrySnapshot>`，并通过受控方法管理 Provider、DynamicGroup Provider、Shortcut 与 Context invalidation。
- Tree 与动态分页解析使用锁内捕获的不可变 registry snapshots，锁外执行 suspend resolver；关闭后拒绝新操作，已启动解析按捕获快照完成。close 幂等并释放 Provider、DynamicGroup、Shortcut、State、Resolver cache 和 Action Registry。
- 新增 `ActionRuntimeTest.kt`，覆盖 Provider 注册/注销、ActionState 清理、关闭幂等性、关闭后拒绝注册及 ActionTree 解析。当前尚未取得本次 HEAD 的 CI 结果，不标记测试通过。
- **未完成边界：** Actions Core Runtime 并非 Editor Runtime。`editor-core/editor-core` 仍没有已核验的 `EditorRuntime` / `EditorModuleGraph` 接线；Clipboard/Selection Gateway、真实 Editor Context、TaskOwner 生命周期、Compose Renderer/ActionInvoker 页面订阅仍待完成。不得把本次 Core composition root 记为 Phase 8 完成。


### Phase 8 增量记录：Dynamic Group continuation API 编译修复（2026-12-12）

- Actions Core Validation #450（Run ID `48950893238`）已执行隔离 Core JVM 验证并失败；日志明确指出 `ActionRuntime.kt` 引用了不存在的 `ActionDynamicGroupContinuation`。
- 对照 `ActionDynamicGroupProvider.kt` 的正式契约，实际分页 continuation 类型为 `DynamicGroupContinuation`。已修正 Runtime import 与 `resolveNextPage` 参数类型，不新增别名或兼容类型。
- 失败发生于 Kotlin 编译阶段，JVM tests 尚未运行，Compose 编译步骤被跳过；本次修复后的验证必须以新 HEAD 工作流结果为准。

### Phase 8 增量记录：Provider lease generation-safe state cleanup（2026-12-12）

- 修复 Runtime 包装层 Provider lease 的代际清理边界：当旧 lease 在显式卸载后关闭、而同一 ProviderId 已重新注册时，旧 lease 不得清除新一代 Provider 的 ActionState。
- 清理操作在 Runtime lifecycle lock 内检查 ProviderRegistry 当前所有权；仅当 ProviderId 当前确实未注册时才清理该 lease 对应 ActionId 的状态。Runtime close 后不执行延迟清理。
- 新增回归测试：旧 Provider lease → 显式 unregister → 同 ID 重新注册 → 发布新状态 → 关闭旧 lease，验证新 Action 与 ActionState 保留；关闭新 lease 后验证状态清理。
- 本次变更尚未取得当前 HEAD 的 Gradle/CI 验证结果；在 Actions Core Validation 通过前不更新 Phase 8 验收状态。

### Phase 8 增量记录：Runtime mutable-state ownership hardening（2026-12-12）

- 收紧 `ActionRuntime` 的封装边界：ActionRegistry、ActionStateStore、ActionTaskRegistry、ActionTreeResolver 均作为 Runtime 私有实现细节；宿主读取只读的 Action/ActionState/Task snapshots，通过 Runtime 方法发布状态。防止宿主绕过生命周期锁修改内部状态。
- `publishActionState` 强制要求 Action 仍在当前 Registry 注册；Context invalidation 同时清理状态和 Tree Resolver 缓存。快捷键注册及快照访问受 Runtime 生命周期保护。
- Provider registration lease 关闭使用 `try/finally` 确保状态清理不会因底层注销异常而跳过。
- 新增测试覆盖快捷键 lease、Runtime close 后拒绝注册、未注册 Action 状态写入拒绝。源码地图已同步。
- 本次没有把 Editor Host 标记为完成：`editor-core/editor-runtime` 当前只有事件基础设施，`EditorSession` 仍是 API 契约；`editor-core/editor-core` 的 Sora Compose 包装也明确没有 Piece Tree 双向事务桥。直接创建 Clipboard/Selection Gateway 并假定底层 EditorSession 已可执行，会产生虚假的集成完成度，因此 Host 接线须等待真实 document/session command 实现或在该模块先完成所缺的正式实现。



### Phase 7/8 增量记录：Android Shortcut Modifier 编译修复（2026-12-12）

- Actions Core Validation #454（Run ID `48952200464`）中，隔离 `:core:actions:core:test` 与 Core JVM 验证步骤成功；Compose Renderer / Android Test 源码编译失败。
- 失败根因是 Android `KeyEvent` API 不存在 `META_ALT_GRAPH_ON`。Android 不提供独立 AltGraph meta flag，不能直接依赖该常量，也不能把所有 Ctrl+Alt 组合猜测为 AltGraph。
- 已修改 `AndroidShortcutKeyMapper.kt`：仅在 Ctrl 与 Right-Alt 同时存在时映射为单一 `ALT_GRAPH`；普通 Left-Alt + Ctrl 保留为两个独立修饰键；设备仅上报 Ctrl+Alt 时不做猜测。
- 已重写 `AndroidShortcutKeyMapperTest.kt`，覆盖 Ctrl+RightAlt、Ctrl+LeftAlt、无法区分的 Ctrl+Alt、KeyUp/repeat 抑制和 Enter 逻辑键归一化。
- 本轮代码变更涉及 1 个生产 Kotlin 文件和 1 个 Android instrumentation 测试文件；Source Map 已同步。修复后的完整 CI 尚待运行，不能标记 Compose 编译或测试通过。
- 不改变 Shortcut Core 的平台无关语义，不新增兼容层。Android 输入层负责把可观察的硬件 meta state 映射为 Core modifier vocabulary。


### Phase 7 增量记录：Compose Android Test 编译依赖修复（2026-12-12）

- 修复依据：Actions Core Validation #467（Run ID `48954201519`）日志。独立 Actions Core JVM verification 成功；Compose instrumentation source compile 失败。
- 失败包含两类明确问题：多个测试文件无法解析 `androidx.compose.ui.test.assertExists/assertDoesNotExist`；`AndroidShortcutKeyMapperTest` 使用的 KeyEvent 构造器参数把 Int 传入 downTime/eventTime 的 Long 位置。
- 根因与修复：
  1. `:core:actions:compose` 只声明 `ui-test-junit4`，未显式声明 UI test API artifact。参考仓库中已正常使用 Compose UI test 的 Compose 模块依赖结构，新增 Version Catalog alias `androidx-compose-ui-test`，并在 actions Compose 的 androidTest source set 显式依赖 `ui-test`。
  2. Mapper 测试改为六参数 Android KeyEvent 构造器，downTime/eventTime 明确使用 `0L`。
- 本轮变更：1 个 Version Catalog 文件、1 个 Compose Gradle 文件、1 个 Android instrumentation 测试源码文件，以及 Source Map/Roadmap 两份文档。未改动 Core Shortcut 解析语义。
- 修复后的 Actions Core Validation 与 APK workflow 尚未提供完成结果；Compose 编译、instrumentation 执行与 APK 构建继续标记为待验证。


### Phase 7 增量记录：Compose instrumentation 节点缺失断言修正（2026-12-12）

- Actions Core Validation #481（Run ID `48956265757`）确认 Core JVM verification 成功，但 Compose instrumentation Kotlin 编译仍因 `assertDoesNotExist` 无法解析而失败。新增 `ui-test` 依赖并未解决该符号问题。
- 三个测试文件现改用 `onAllNodesWithText(...).fetchSemanticsNodes().isEmpty()` 检查节点不存在：`ActionContextMenuTemplateTest.kt`、`ActionMenuTemplateTest.kt`、`TaskProgressPanelTest.kt`。这属于测试 API 调用修正，不改变生产 Renderer 行为。
- `AndroidShortcutKeyMapperTest.kt` 的 KeyEvent 参数类型修正和 `ui-test` 显式依赖继续保留。
- 当前修正后的 Compose 编译/测试仍未取得成功证据；Phase 7 不验收，不能把测试源码存在写成 instrumentation 已通过。下一次验证必须针对最新 main HEAD。
- 本轮仅修复现存测试源码的编译阻断，没有扩展新菜单模板或宣称 Phase 8 Editor Host 已接通。下一开发顺序仍为：先取得当前 HEAD Actions Core/Compose 验证，再进入 Editor Host 与旧调用方的直接迁移。


### Phase 7 增量记录：Compose UI test assertion API 对齐（2026-12-12）

- Actions Core Validation #487（Run ID `48957491973`）确认 Core JVM verification 成功，但 Compose Android Test Kotlin 编译继续失败，新的准确错误为三个测试文件无法解析 `assertExists`。
- 通过 AndroidX 当前 UI test API reference 核对，使用公开的 `SemanticsNodeInteractionCollection.assertCountEquals(expectedSize)` 替代旧断言；新增测试局部 `assertTextExists(text)` helper，内部通过 `onAllNodesWithText(text).assertCountEquals(1)` 检查唯一节点，缺失节点继续使用集合为空断言。
- 修改文件：`ActionContextMenuTemplateTest.kt`、`ActionMenuTemplateTest.kt`、`TaskProgressPanelTest.kt`。删除 `assertExists` import，保留原有 Role/ToggleableState/Selected、点击、Action dispatch 与 Task Owner 断言。
- 提交：`74ca8c2`。源码复核通过；当前最新 HEAD 的 Actions Core Validation 尚无完成证据。不得把测试源码编译、instrumentation 执行或 Phase 7 验收标记为通过。
- 下一验证门槛：对最新 main HEAD 重新执行 Core JVM 与 Compose renderer/Android Test Kotlin 编译；通过后再继续 instrumentation/device test 与 Phase 8 Editor Host 迁移。



### Phase 7 增量记录：Compose assertion member API 根因校正（2026-12-12）

- #487 日志中 `assertExists` unresolved 的准确根因是测试文件错误导入了成员方法：AndroidX `SemanticsNodeInteraction.assertExists()` 与 `assertDoesNotExist()` 是类的 public member functions，不应写成 `import androidx.compose.ui.test.assertExists` / `assertDoesNotExist`。
- 已删除三个测试文件中的错误 import，恢复直接 `.assertExists()` 调用；移除临时 `assertTextExists` helper 与 `assertCountEquals(1)` 额外约束，保留原有测试语义。不存在节点断言继续通过语义节点集合为空进行检查。
- 修改文件：`ActionContextMenuTemplateTest.kt`、`ActionMenuTemplateTest.kt`、`TaskProgressPanelTest.kt`；提交 `92abe45`、`f7f2241`、`85601b9`。
- AndroidX API 依据：[SemanticsNodeInteraction](https://developer.android.com/reference/kotlin/androidx/compose/ui/test/SemanticsNodeInteraction)。
- 最新 main HEAD 的独立 Actions Core Validation 结果仍待确认。Phase 7 不验收；不得将 Core JVM 单独通过视为 Compose instrumentation 编译通过。



### Phase 8 增量记录：ActionTaskRegistry active-count accounting（2026-12-12）

- `ActionTaskRegistry.activeCount` 与并发容量准入此前每次都遍历 active buckets 求和。现改为在 registry lock 内维护 active task counter，active count 读取和容量计算为 O(1)。
- 普通任务准入、REPLACE 原子替换和 finish 均在同一把锁内更新计数。旧任务被 REPLACE 从 active bucket 移除后，其异步 finish 回调不会再次扣减计数或影响新任务。
- 新增回归测试覆盖两个旧任务被新任务替换、旧任务迟到完成、新任务仍 active、最终计数归零。
- 变更文件：`ActionTaskRegistry.kt`、`ActionTaskRegistryTest.kt`；提交 `ea304fa`、`ef22c6a`。
- 不改变任务去重、队列、取消或公开调用契约。最新 HEAD 的 Actions Core Validation 待验证；Phase 8 Host 接线仍未完成，不能以 Runtime 内部优化代替 Editor Host 集成。


### Phase 3 增量记录：ActionDispatcher Serial/QUEUE 组合语义修复（2026-12-12）

- 审查发现旧实现将 Serial key 与 QUEUE 的 Action/Context/Owner identity 拼接成单一 lane，错误地把两个独立约束变成复合约束；不同 Context 会因此绕过共享 Serial key。
- ActionDispatcher.kt 现在分别维护有界 Serial 与 Queue Mutex stripes。所有组合策略按 Serial → Queue → LimitedParallelism permit 的固定顺序获取锁；只使用其中一种策略时不增加另一层锁。
- 新增 ActionDispatcherTest.serialAndQueuePoliciesRemainIndependentAcrossContexts，验证两个不同 Context 在同一 Serial key 下不会并发执行，即使两者均启用 QUEUE。
- 变更文件：ActionDispatcher.kt、ActionDispatcherTest.kt；提交 1349f27、10737ad。最新 HEAD 的 Actions Core Validation 尚待完成，不能提前标记 Phase 3 验收通过。


### Phase 7 增量记录：Progress Indicator 与 Tooltip 组件（2026-12-12）

- 新增 `:core:actions:compose` 的 `ActionProgressIndicator` 与 `ActionTooltip` 两个正式 Material3 组件。
- Progress Indicator 支持 indeterminate/determinate、严格进度范围校验、可选百分比和辅助文案、无障碍 progress range/state 描述；不承担任务生命周期。
- Tooltip 使用 Material3 TooltipBox/PlainTooltip，支持宿主 hoist TooltipState；默认状态由 Composition 管理。
- 新增两个 instrumentation test 文件，并将组件元数据纳入 ActionComponentCatalog；ComponentCatalogTest 增加登记和测试路径验证。
- 最新已通过的 #504（commit 176e6a6）早于本轮变更；本轮 HEAD 的编译/测试尚待新 CI，不能提前宣称通过。


### Phase 7 增量记录：Material 3 Action Navigation Drawer（2026-12-12）

- 新增正式生产组件 `compose/components/ActionNavigationDrawer.kt`，使用 Material3 `ModalNavigationDrawer`、`DismissibleNavigationDrawer`、`PermanentNavigationDrawer` 及对应 DrawerSheet；布局模式由宿主窗口策略选择，不在 Renderer 内另建导航栈。
- Drawer 仅呈现可见且声明 `ActionSurface.NAVIGATION` 的 Action；读取 `ActionState.checked` 作为选中状态，继承 Group/Submenu 的禁用状态，规范化分隔线，并支持宿主提供的 header/footer、图标解析器、可滚动内容和 hoisted DrawerState。
- 选择动作只回调已解析的 Action 节点；路由变更、Drawer 自动关闭策略、动态分页和 Action 执行仍由宿主负责。PERMANENT 模式不消费 DrawerState/手势设置。
- 新增 `ActionNavigationDrawerTest.kt`，覆盖导航 Surface/visible 过滤、选中语义、动作分派、三种 Drawer 模式和父组禁用传播；登记到 ActionComponentCatalog。
- 同步 Compose README 与 Source Map。当前提交尚未取得 CI 结果；不宣称 Android 编译或 instrumentation 通过，也不更新 Phase 7 验收状态。


### Phase 7 增量记录：Compose test import 修复与 Material 3 NavigationBar（2026-12-12）

- 复核 Actions Core Validation #531（Run ID `48970205448`）日志：Core JVM `cleanTest/test/check` 全部成功；Compose 主源码与 AAR assemble 成功；Android Test Kotlin 编译失败仅因 `ActionNavigationDrawerTest.kt` 与 `ActionTooltipTest.kt` 将 `SemanticsNodeInteraction.assertExists()` 错误地作为顶层函数导入。
- 已从上述两个测试文件移除错误的 `androidx.compose.ui.test.assertExists` import，保留 `.assertExists()` 成员调用及其他语义断言；没有用替代 helper 改变断言语义。
- 新增生产组件 `ActionNavigationBar.kt`：Material3 NavigationBar/NavigationBarItem，基于 immutable ActionTreeSnapshot，只呈现可见 NAVIGATION actions；checked 状态只读，Group/Submenu enabled 状态向下传播；禁用项不分派；支持宿主图标 resolver、徽标与 alwaysShowLabel 配置。导航栈、路由和状态更新仍由 Host 管理。
- 新增 `ActionNavigationBarTest.kt`，覆盖 Surface/visible 过滤、checked 语义、动作回调、禁用祖先阻断和 Submenu 展平；已登记 ActionComponentCatalog，并更新组件目录测试、Compose/Core README 与 Source Map。
- 本批修改触及 10 个文件：2 个既有 instrumentation 测试修复、NavigationBar 生产源码/测试、Action Component Catalog/测试、两份 README、Source Map 和 Roadmap。没有创建新分支或 PR，所有提交继续进入 `main`。
- APK Build #3636（Run ID `48970205479`）另因 `:editor-core:sora-editor:compileDebugKotlin` 失败；日志指向 `IntSetUpdateRange.kt`、`RenderCache.kt` 的 `androidx.collection` 类型不可解析及多个 Sora `R` 符号不可解析。这是独立的 Editor/Sora 构建阻断，不应归因于 Actions；本轮未修改该模块。
- 上述两个错误 import 修复和 NavigationBar 新增均发生在 #531 之后；当前 main HEAD 的新验证结果尚未取得。不得把源码已提交等同于 Compose 编译通过，也不执行/宣称 instrumentation 测试已通过。


## 9. 2026-12-14 审计状态校正（覆盖早期过期描述）

本节基于 main 源码树审计基线 `0ad73999b72cc0daddccd6ad1e3c84c434491bf8`（2026-12-13）。如早期章节与本节对 Editor Runtime 的存在性判断冲突，以本节为准。规划文档新增提交不代表生产源码已实现。

### Phase 5 — Navigation / Host

Core 的 DestinationDefinition/Registry、NavigationRequest、NavigationHost/Registry、ScreenNavigator 已存在。Host adapters 与真实 app 页面迁移仍未完成。下一步先审计当前应用 NavController/NavHostFragment/Activity/Compose 导航栈，再确定复用方案；禁止建立冲突的第二套 Back Stack。详细文件地图见 `PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md`。

### Phase 7 — Compose Material 3 Renderer

现有组件继续作为生产源码升级基础，不推倒重写。现有 ActionTheme、Button/IconButton/ListItem、Toolbar、Dropdown/Context/Selection、NavigationBar/Rail/Drawer、Dialog/BottomSheet、CommandPalette、Progress、Tooltip、Shortcut、Templates 与 Catalog 均须逐项核对。交互规范现已正式落在 `INTERACTION_DESIGN_SYSTEM.md`。需要补齐共享 Haptic/Motion/Focus/Gesture policy 的真实实现与消费者、catalog 中仍为 PLANNED 的组件族、真实 host dispatch，以及设备/无障碍验收。当前 workflow 仅编译 instrumentation 源码，不等同于执行 instrumentation tests。

### Phase 8 — Feature Provider Migration

更准确的当前状态：`:editor-core:editor-runtime` 已存在 `EditorActionRuntime.kt` 与 `EditorActionSessionHandle.kt`，已尝试注册 EditorSelectionActionProvider 并管理 EditorSession TaskOwner/Context StateFlow。这比“完全没有 Editor Runtime”更进一步，但仍不是完整的生产接入。

当前递归 main tree 未发现 EditorActionRuntime 所引用的 `EditorActionContextFactory` 与 `EditorSessionSelectionGateway` 定义；该 Runtime 尚未注册已存在的 EditorTextClipboardActionProvider，也未完成实际 Compose Editor Host 的 ActionTree/StateFlow/ActionInvoker 接线。上述缺口必须先以真实 gateway/context factory 修复，不允许 stub。其后才进入其他业务域迁移。Phase 8 仍未验收。

### Phase 9 — Legacy Retirement

仍未开始。旧 ActionItem/ActionData/ActionsRegistry/ActionMenu 及 app 调用方仍存在。必须按业务域直接迁移并核对全仓调用图，随后删除旧定义、旧调用、旧资源和仅由其引入的依赖；不建立旧 API 兼容桥。

### Phase 10 — Hardening

仍未开始。保留路线图中 Registry/Provider/Tree/Task/Navigation/Compose/Memory/Accessibility 规模矩阵。必须先采集可复现基线再定义阈值；不得以源码数量、编译成功或单次测试代替压力/恢复/性能验收。

### 本轮文档交付

- `INTERACTION_DESIGN_SYSTEM.md`
- `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md`
- `PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md`

本轮只完成设计规范、开发计划与源码地图，不创建新的测试源码，也不宣称 Phase 5/7/8/9/10 完成。


### Phase 7 增量记录：交互策略基础设施首批生产实现（2026-12-14）

- 新增 Compose Haptic 语义类型、设置、策略、平台映射与反馈适配器；高频离散刻度使用单调时钟限频。
- 新增 Android animator duration scale 观察与 Host/System Reduced Motion 合并策略。
- ActionTheme 通过 CompositionLocal 提供 Haptic adapter，并将系统动画策略合并到既有 ActionPresentationTokens.motion 解析；保留原有三参数调用签名，避免破坏已有调用方。
- ActionNavigationBar 仅在启用且尚未选中的导航项被选择时发出 SegmentTick；重复选择不触发。
- 本轮没有新增测试源码，也没有把测试源码规划提前；现有 Actions Core Validation workflow 会执行 Core JVM 检查、Compose assemble 和 Android Test Kotlin 源码编译，但不执行设备 instrumentation。
- 当前代码尚未取得本批最新 HEAD 的 CI 成功证据。Phase 7 继续标记未验收；其余组件的语义触觉消费者、Focus/Gesture policy 和实际设备验证仍待完成。


### Phase 7 incremental status — 2026-12-14 renderer adoption

Production renderer files now consume more of the Interaction Design System contract:

- Button/IconButton: minimum 48dp target dimensions and explicit checked/indeterminate semantics.
- ListItem: minimum 48dp primary row and accessible state descriptions.
- Toolbar: focus grouping for keyboard and D-pad traversal.
- Dropdown Menu: checkbox/radio selection descriptions plus disabled reason semantics.
- NavigationBar: Material3 BadgedBox badge rendering (corrected from unsupported NavigationBarItem.badge API).

The previous Core Validation #1169 failed at renderer compilation due to the unsupported NavigationBarItem badge parameter. The source has been corrected on main; validation for the corrected HEAD is pending. Phase 7 remains in-progress and not accepted. This incremental work does not cover the full focus restore, adaptive overflow, gesture/haptic lifecycle, motion propagation, responsive windows or accessibility matrix.

The general Android APK workflow at the prior HEAD also exposed separate existing compile failures in `editor-core/sora-editor` (`collection` / `IntSet` unresolved and generated `R` references unresolved). These are outside the present core/actions renderer slice and must be triaged as a separate build-blocker work item; they are not claimed fixed here.


### Phase 7 incremental record — menu/navigation/modal adoption (2026-12-14)

- Actions Core Validation #1205 completed with Core JVM verification successful and Compose Renderer compilation failed at `ActionDropdownMenu.kt:166`: a nullable result was assigned to the non-null Compose `stateDescription` semantics property.
- The compiler defect was corrected in commit `ad1a58e39de3c041b001898c29c97cebefe0d5ff`; the corrected HEAD has not yet been validated.
- NavigationRail and NavigationDrawer now emit SegmentTick only for a real transition to a different selected item. Drawer semantics include selected/unavailable descriptions.
- Command Palette supports the IME Search action by dispatching the first interactable result; empty or all-disabled result sets do not dispatch.
- Confirmation Dialog emits Confirm feedback at the confirmation callback boundary.
- No test source was added. Phase 7 remains in progress and unaccepted; Focus restoration, predictive Back, host-owned modal restoration, adaptive layout, and device accessibility evidence remain outstanding.


## Phase 8 implementation update — 2026-12-15

The active `:editor-core:editor-runtime` now has production adapters for the existing editor selection and clipboard providers. This resolves the previously documented missing `EditorActionContextFactory` and `EditorSessionSelectionGateway` declarations and adds the missing `EditorTextClipboardActionProvider` registration.

This is a partial Feature Provider migration, not Phase 8 acceptance. The Compose Editor Host still needs to collect context/action/tree snapshots and dispatch through a host-owned ActionInvoker. Remaining provider domains and exact-head Android/Compose validation are open. No test source was added in this source-first increment.


## 2026-12-15 status alignment

Phase 8 has advanced beyond the earlier missing-gateway blocker: current active Editor Runtime sources include Selection and Clipboard production adapters and both providers are registered. The remaining major integration boundary is the actual Compose Editor Host collecting ActionTree/state snapshots and invoking through a host-owned ActionInvoker; other feature domains remain unmigrated. Phase 5 Host migration, Phase 7 Renderer acceptance, Phase 9 legacy retirement and Phase 10 hardening remain incomplete. This status is source-based and does not claim exact-HEAD CI or runtime validation.
