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

> Phase 5/7/8/9/10 的新增执行拆解与文件级责任图索引：[`PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md`](./PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md) 与 [`PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md`](./PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md)。它们细化分批顺序/阶段出口/文件责任；不改变当前阶段验收状态，也不代替本路线图中的证据记录。


| 阶段 | 当前状态 | 完成/未完成边界 |
|---|---|---|
| Phase 0 — Baseline | **未验收** | 当前 main 尚未提供可复现的完整构建基线、全仓旧 API 调用图和基线性能数据。 |
| Phase 1 — Core Contracts | **Core JVM 验证通过；阶段验收未完成** | Actions Core Validation #383 的 `cleanTest`、`test`、`check` 通过；API 稳定性、依赖边界和完整主线回归仍需持续核验。 |
| Phase 2 — Registry/Provider | **Core JVM 验证通过；压力验收未完成** | Registry、Snapshot、Provider 生命周期测试包含在 #383 Core JVM 成功步骤内；高并发注册/卸载压力、泄漏与长期运行验证仍未完成。 |
| Phase 3 — Execution Engine | **Core JVM 验证通过；硬化验收未完成** | Dispatcher、Task Owner、策略、取消/超时和容量控制测试包含在 #383 Core JVM 成功步骤内；持久化恢复、公平性压力和长时压力验证仍未完成。 |
| Phase 4 — Action Tree | **Core JVM 验证通过；集成验收未完成** | Tree/Resolver/DynamicGroup 测试包含在 #383 Core JVM 成功步骤内；边界压力和真实 Feature 页面集成仍未完成。 |
| Phase 5 — Navigation | **Core 契约已实现；Host 迁移未完成** | Destination/Registry/ScreenNavigator 等 JVM Core 已存在；Activity/Fragment/View/Compose/Dialog/Sheet Host adapters、实际页面迁移与恢复回归未完成。 |
| Phase 6 — Presentation Tokens | **Token Core 已实现；完整验收未完成** | Renderer-neutral Material 3 tokens/resolver 已存在；主题/样式覆盖与各窗口、RTL、fontScale、高对比验证未完成。 |
| Phase 7 — Compose Renderer | **Renderer 与导航模板持续扩展；当前 HEAD CI 待验证，阶段验收未完成** | Theme、Toolbar、Dropdown、Selection Toolbar、NavigationBar/Rail/Drawer/Tabs、Palette、Dialog、BottomSheet、Material/Action/Template Catalog 与部分模板源码已存在。历史 #383 的 Compose Android Test Kotlin 编译曾因 TaskProgressPanelTest.kt 的 assertDoesNotExist 无法解析而失败；该结果不是当前 HEAD 的验证。当前 main 的 Build Android APK #3332 在 :editor-core:sora-editor:compileDebugKotlin 失败，测试工作流同样失败，instrumentation 未执行。本轮已在 core/actions/build.gradle.kts 新增 api(projects.core.actions.core) 与 api(projects.core.actions.compose)，但本次接线提交的 CI 尚待结果。Drawer、Gallery、Compose Android shortcut key capture/sequence timeout 已有实现；新增 ActionShortcutInvoker.kt 将 ActionId callback 经宿主提供的 ActionDefinition resolver 接入 ActionInvoker.invoke(..., ActionSource.SHORTCUT)；Android mapper 已忽略 KeyUp/重复 KeyDown，Deferred timeout 在 Registry revision/active scope 改变后阻止 stale dispatch；chord continuation 失配时先提交 pending exact fallback，再将当前 stroke 作为新序列起点解析，避免丢失回退动作或吞掉独立按键。新增 mapper 与真实 Compose focus host instrumentation test source（显式请求焦点）。此为可复用的正式 Host binding API，但新 Editor Host 尚未装配实际 Registry resolver、Owner/Context supplier 和失败回调；instrumentation 尚未由 CI 执行。Tooltip/Progress 独立控件及完整 UI/无障碍验收仍未完成；PR #632 本批新增受控 ActionOverflowMenu 及对应目录/测试，工具栏自适应溢出分配、Quick Actions 面板、Navigation Tabs/Overflow 已实现；本轮新增 Navigation Drawer/Rail canonical templates。其余菜单/视图模板仍未完成。 |
| Phase 8 — Feature Migration | **Editor Runtime 已注册 Clipboard + Selection Provider；Compose Host 与业务调用链迁移仍未完成** | PR #632 在活动 `:editor-core:editor-runtime` 中实现 EditorActionRuntime、EditorActionSessionHandle、共享 EditorActionSessionContextResolver、EditorSessionSelectionGateway 与 EditorSessionClipboardGateway；Runtime 注册 EditorTextClipboardActionProvider 和 EditorSelectionActionProvider。Clipboard 使用 host-owned EditorClipboardPort，AndroidEditorClipboardPort 位于活动 `:editor-core:editor-core`，Copy/Cut/Paste 通过有界 DocumentSnapshot 读取和 EditorSession.ReplaceSelections 命令执行。当前新增 JVM/Android instrumentation 测试源码，尚待 CI。`:editor-core:editor-core` 尚未把 Runtime、Android clipboard port、ActionTree、ComposeActionHost 和 Renderer 装配为实际编辑器 UI；Sora widget 到 EditorSession 的正式绑定未完成。历史 `editor/impl/EditorActionRuntime` 仍为废弃代码，不属于当前实现。旧 EditorActionsMenu、ActionMenuUtils、FileTreeActionHandler、SelectAllAction 和旧 Actions API 调用方仍存在。Phase 8 不验收。 |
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
- **Phase 3 — Execution：** 已实现注入式 Main/CPU/IO/继承调度、Serial lane、Owner-scoped SupervisorJob、Task StateFlow、进度上报、取消/超时/异常转换、DROP/JOIN/REPLACE/QUEUE/PARALLEL 和事件流。TaskRegistry 已限制活动任务总量和终态历史容量，超出活动容量时以明确 Rejected 结果拒绝准入；队列任务也计入活动容量。Provider 卸载取消和 LimitedParallelism 已实现第一批机制。任务持久化/恢复策略、队列公平性压力验证及完整压力测试仍未完成。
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

**验收状态：** Compose Android 编译、instrumentation tests、RTL/fontScale/keyboard/accessibility/reduced-motion 以及多窗口验证尚待当前 main CI。此处不标记 Phase 7 完成。Action Navigation Drawer、其余模板族、完整 Gallery、平台键事件到 ActionDispatcher 的宿主分派、Tooltip/Progress 独立控件仍待实施。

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
- **Phase 7 Compose Renderer：** Renderer 基础组件、Material/Action Component Catalog 和模板元数据已实现；9 个菜单模板与 `view.task.progress` 有正式 Composable 入口及 instrumentation 测试源码。Actions Core Validation #383 的 Core JVM 步骤通过，但 Compose Android Test Kotlin 编译失败（`TaskProgressPanelTest.kt` unresolved reference `assertDoesNotExist`），因此 UI tests 尚未执行，Phase 7 不验收。其余模板、Gallery、Navigation Drawer、平台键事件宿主分派、Tooltip/Progress 独立控件和完整无障碍/窗口验证仍未完成。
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


## 8. 持续开发记录（2026-12-12，未合并分支）

本轮从 main `5bc52749c81eeb50badbc240b18204a5a50c38e9` 建立唯一持续分支 `feat/unified-actions-production`。本记录描述该分支新增工作，不提前改变 main 的验收状态。

### 8.1 Compose Host binding

新增 `ComposeActionHostState` 与 `ComposeActionHost`：
- 使用 ActionRuntime 的只读 Registry Snapshot 驱动树解析；Tree、Context ID/Revision、Registry version 或显式 retry 变化时重新解析。
- 通过 ActionInvoker 将 ActionId 转为 ActionDispatcher 请求；不允许 Composable 直接调用业务 Handler。
- dispatch 前验证当前树快照仍属于最新 Context 和 Registry，且 Action 存在并处于 interactable 状态；Dispatcher 仍执行权威的 handler evaluate。
- 解析失败向宿主回调，Compose 状态只保留错误消息和异常类型。
- Runtime 与 TaskOwner 均由宿主注入；Host 不创建/关闭它们，Composition dispose 不取消已经提交给 Owner 的任务。
- 已增加真实 Runtime/Provider/Dispatcher instrumentation 测试源码，等待 CI 执行。

### 8.2 Compose Android Test 编译阻塞

main 基线 Actions Core Validation #467（Run ID `48954201519`）结果：
- Kotlin/JVM Core 编译与隔离 JVM verification：成功。
- Compose Android Test Kotlin 编译：失败。
- 编译错误：三个 UI 测试文件导入的 `assertExists` / `assertDoesNotExist` 未解析；Android KeyEvent 测试使用 Int 作为 Long 时间戳参数。

持续分支已修复上述测试源码。PR #632 head `973257953b1d7438e772a57e964c2e1e7325cdc0` 的 Actions Core Validation Run #469（Run ID `48955098485`）已完成并成功：Core JVM verification、Compose Renderer assemble、Android Test Kotlin source compilation 全部通过。**该工作流只编译 instrumentation test sources，不执行设备测试；因此 Phase 7 仍未验收。随后 head `57935077a3a7b2c6e332bf231506d9339513dfcd` 的 Run #475（Run ID `48955872623`）在加入 retry-generation、Host disposal guard、Owner 任务跨 dispose 完成测试并删除重复 identity 源码后也成功。

### 8.3 APK 工作流环境失败

main Run #3492 的 Build job 在系统依赖安装阶段因 Microsoft Ubuntu apt 源 HTTP 403 失败，尚未运行 Gradle APK 编译。此结果是 runner 软件源访问问题，不构成 Actions 代码通过或失败的证据。PR #632 head 对应 Build Android APK Run #3494（Run ID `48955098597`）已创建，目前 pending；需要等待该运行给出实际 Gradle/Android 构建结果。

### 8.4 后续实施顺序

1. 验证本分支 Compose test compile 和新 Host instrumentation；修复真实编译/运行问题。
2. 将 Compose Host binding 接入新 `:editor-core:editor-core` composition root；不使用废弃的 `editor/impl` 作为宿主。
3. 按源码地图直接迁移 Editor Selection/Clipboard、Code Actions 与 Editor Context Menu 调用链。
4. 再迁移 File Tree、Sidebar/Navigation、Project、Build、Terminal、Git 等 Provider 与页面调用方。
5. 每批新调用链回归通过后，删除对应旧 ActionItem/ActionData/ActionsRegistry/Menu 代码；不创建兼容 Adapter 或 Facade。
6. 旧 API 全仓搜索清零并完成依赖清理后，才进入 Phase 9/10 的最终验收。


### 8.5 Legacy identity cleanup 与调用图基线

- 已从 aggregate 旧模块删除 6 个未被外部引用的重复 Action identity/context 类型及其唯一旧测试；canonical IDs 只保留在新 Core module，没有添加任何 Adapter/Facade。
- 基线调用图命中 `execAction(` 94 次，其中 85 个 app/actions 文件；目录分布为 FileTree 23、Editor 13、Menu 13、Preview/Other 13、Code 10、File 3、Build 3、Sidebar 3、Cursor 2、Text 2。另有 5 个 `ActionsRegistry.getInstance` 调用点和 10 个 `ActionData(` 命中。
- 旧 aggregate API 仍有 12 个源码文件，尚未删除。旧 action 类和调用方将按功能域直接迁移到 Provider/Handler/Context/Tree/Host，完成行为回归后删除；不保留兼容包装。
- **新 Editor Host 前置阻塞：** `editor-api` 已定义 EditorSession/EditorFacade/EditorEngine 契约，但 `editor-core/editor-core` 仍只有 Sora Compose 过渡桥接文件，全仓未发现生产级 EditorSession 实现。下一阶段先建立新的 Editor Host composition root 和正式 Session 实现，不把旧 EditorHandlerActivity 或 `editor/impl` 改造成兼容适配层。
- PR #632 最新 Actions Core Validation Run #475 成功；Build Android APK Run #3500（Run ID `48955872518`）仍在运行，等待其 Gradle/Android 结果。instrumentation 测试源码已编译，尚无设备执行证据。


### Phase 8 增量记录：Editor Session Selection Gateway（PR #632，2026-12-12）

- 新增 `EditorActionContextFactory`：从同一版本的 `DocumentSnapshot` 与 `EditorState` 构造不可变 ActionContext；使用 64 位 UTF-8 byte offsets，保留 anchor/active 方向，不把 selectedText 或 UI 对象放入 Context；遇到文档版本发布竞态时进行有界重试，失败时明确抛出并发修改异常。
- 新增 `EditorSessionSelectionGateway`：以宿主注入的 session resolver 定位当前 EditorSession；inspect 与 execute 均校验 session、document ID/version/byteLength/lineCount、只读元数据及方向性 selection 快照；过期上下文在执行前拒绝。
- Select All 使用文档精确 UTF-8 byte 范围 `[0, byteLength]` 并收敛为主光标；Clear Selection 将所有光标折叠到各自 active endpoint 并保留 primary identity；inspect 将次级光标的选区纳入可见性判断，避免主光标折叠时遗漏次级选区。只读文档仍允许选择操作，符合 Provider 契约。
- `:editor-core:editor-runtime` 通过 API 依赖 `:core:actions:core`，让 Editor Runtime 实现 Actions Gateway 而不反向污染 Kotlin/JVM Actions Core。
- 新增 JVM 单测源码覆盖只读选择、全选范围、多光标折叠、stale context 拒绝和 Context 版本绑定。
- 状态：生产源码 + 测试源码已提交；当前 PR HEAD 的 Gradle 编译/测试尚待 CI。此批没有注册 Clipboard Provider，也没有声称 Compose Host 或 Phase 8 已完成。


### Phase 8 增量记录：当前 Editor Runtime Selection Composition Root（PR #632，2026-12-12）

- 新增 `EditorActionRuntime`（位于活动的 `:editor-core:editor-runtime`，不是废弃的 `editor/impl`）：拥有一个 `ActionRuntime`，注册当前 Editor Selection Provider，并管理 session ID 到活动 EditorSession 的受控解析。
- 新增 `EditorActionSessionHandle`：每个会话拥有独立 `ActionTaskOwner`、独立 ContextId、单调递增 ActionRevision 和 Context StateFlow（Loading/Ready/Failed）。Context 捕获与 session StateFlow 发布串行消费；如果捕获期间 StateFlow 已推进，则丢弃旧上下文，不允许旧版本覆盖新版本。ActionContext 同时携带固定长度 SHA-256 全 EditorState 指纹（全部光标身份/端点/affinity、配置和编辑状态），Gateway 在执行边界同步比对，封闭 StateFlow collector 调度延迟期间的次级光标/配置变化窗口。
- 会话 detach 时先从 Gateway resolver 移除，再关闭任务 Owner 和 Context collector；Runtime close 时关闭所有会话、Provider registration 和 ActionRuntime。Runtime 不持有 Activity、Fragment、View 或 Compose 对象，也不关闭 EditorSession 本身。
- 扩展 `EditorSessionSelectionGatewayTest`：验证 Selection Provider 注册、真实 session Context 发布、关闭后 Gateway 不再暴露该 session、重复 session ID 拒绝及 Runtime close 时 Owner 清理。
- 当前接线仅包含 Selection Provider。Clipboard Gateway/Provider、Compose Editor Host 装配、Sora 到 EditorSession 绑定、业务调用方迁移和旧 Actions 删除仍是开放任务。
- 状态：本批 2 个生产 Kotlin 文件新增，1 个 JVM 测试文件扩展，2 份开发文档同步；CI 尚未执行，不声明编译或测试通过。


### Phase 8 增量记录：Editor Session Clipboard Gateway（PR #632，2026-12-13）

- 新增 `EditorActionSessionContextResolver`，统一校验 ActionContext 的 session/document identity、version、UTF-8 byte length、line count、read-only 元数据、主光标方向性端点和完整 EditorState SHA-256 fingerprint；返回显式拥有 DocumentSnapshot lease 的 resolved session，Selection/Clipboard Gateway 共用同一验证边界。
- 新增 `EditorClipboardPort`，由活动 Editor Host 注入平台剪贴板访问；`readPlainText(maxBytes)` 要求平台实现按 UTF-8 字节预算提前停止合并；Core Runtime 不依赖 Android Context、ClipboardManager 或 Compose。
- 新增 `EditorSessionClipboardGateway`：Copy/Cut 读取当前 DocumentSnapshot 中所有非空光标选择，按 cursor-set coalescing 后以文档顺序用换行连接；每次 snapshot read 受 UTF-8 byte budget 限制。默认 256 KiB，上限 512 KiB；拒绝不完整窗口、越界/不匹配 range 和非法 UTF-16 surrogate。
- Cut 在提交删除前先写入剪贴板，随后通过 `AdvancedEditorCommand.ReplaceSelections("")` 交给 EditorSession/Document transaction pipeline；Paste 通过 `ReplaceSelections(clipboardText)` 执行。只读状态在 Gateway 执行边界重新检查；CancellationException 原样传播。
- 新增 `AndroidEditorClipboardPort`：仅持有 application Context/ClipboardManager，平台访问切换到 Main dispatcher，只读取明确声明 text/plain 的 ClipData，不将 URI/Intent/HTML-only 内容隐式转换为文本；在拼接多条目之前逐项验证 UTF-8 字节预算。
- `EditorActionRuntime` 现在同时注册 Clipboard 与 Selection Provider，并按逆注册顺序注销。Selection Gateway 已重构为复用共享 Context Resolver。
- 新增 Clipboard Gateway JVM 测试覆盖多光标 Copy/Cut、ReplaceSelections 命令、Paste、只读拒绝、超大选择、stale secondary cursor、非法 UTF-16 和取消传播；Android instrumentation 测试覆盖纯文本读写、多条目和非文本 payload。
- `:editor-core:editor-core` 现在通过 API 依赖暴露 `:editor-core:editor-runtime` host contracts；Actions Core Validation 的路径过滤覆盖 `editor-core/editor-core/**`，并显式编译 Android clipboard adapter 与 instrumentation test sources。Android instrumentation 尚未设备执行。
- 当前仅完成 Runtime Provider/Gateway 与 Android clipboard port 的接线源码；新 Editor Host 尚未装配该 Runtime/Port/ActionTree/ComposeActionHost，Sora 与旧业务调用链尚未直接迁移。Phase 8/9 不验收。CI 尚待当前 HEAD 运行，不声明编译或设备测试通过。


### 1.4.5 Material3 NavigationBar badge API correction (PR #632, 2026-12-13)

- Actions Core Validation #558 在 Compose Renderer/Test Source Compile 报出 `ActionNavigationBar.kt:69` 的 `No parameter with name 'badge' found`，并因该错误产生后续 Composable-context 编译诊断。
- 已将 badge 渲染从不受支持的 `NavigationBarItem(badge = ...)` 参数迁移到 icon slot 内的 Material3 `Badge` overlay；仅对非空 badge 文本显示。Action 的 checked/enabled、筛选、导航 callback 保持不变。
- 新修复提交后需要以当前 PR HEAD 重跑 Actions Core Validation；该 CI 结果尚未取得，Phase 7 仍保持未验收。同期 Editor Core/Flow Event 与 APK build workflow 的失败包含 `InMemoryEventBus.activeUpstreamCount` 未解析错误，属于独立 Flow Event/Mainline build gate，不作为 Actions Compose 源码修复的成功/失败依据；仍需单独处理并重新验证。

### 1.4.6 Editor feature action catalog and surface trees (PR #632, 2026-12-13)

- 新增 `EditorActionIds`，集中定义 Copy/Cut/Paste/Select All/Clear Selection 的稳定 ActionId。两个 Editor Provider 改为引用同一身份常量，避免 Provider、Tree、Shortcut 和 UI 调用方分别维护字符串字面量。
- 新增 `EditorActionTrees`，提供独立且不可变的 Context Menu、Selection Toolbar、Command Palette 树定义。每个树只包含对应 surface 的动作；Context Menu/Palette 按 Selection 与 Clipboard 分组，Selection Toolbar 保持稳定顺序。
- 新增 JVM 测试覆盖三种 surface 的 action membership、树身份隔离、节点 ID 唯一性与顺序。该批源码与测试已提交，等待 CI 编译/执行。
- 该目录是 Core 领域 catalog，不包含 Compose/Android 类型，也不包装旧 ActionItem/Menu。它为后续真实 Editor Host 装配提供稳定输入，但不能替代 Editor Host；当前活动编辑器 UI 仍未把 EditorActionRuntime、AndroidEditorClipboardPort、ActionTree 与 ComposeActionHost 装配为运行中的页面。Phase 8 继续不验收。


### 1.4.7 Editor Document History Provider/Gateway（PR #632，2026-12-13）

- 新增平台无关 `EditorHistoryActionProvider`，提供 Undo/Redo 稳定 ActionId、Context Menu/Command Palette surface 元数据、文档历史能力状态和执行委派；缺失 session、Action ID 不匹配和协程取消均按明确契约处理。
- 新增 `EditorSessionHistoryGateway`，复用共享 `EditorActionSessionContextResolver`，校验 session/document/version/selection/state fingerprint。能力评估读取当前 `EditorDocument.canUndo/canRedo`；执行前再次检查 Context 和能力，并直接调用 `EditorDocument.undo()/redo()`。
- Undo/Redo 只委派文档自身的 History owner；没有增加 Editor Runtime 平行历史栈、兼容适配器或 UI 依赖。HistoryOperationResult.Applied/Unavailable/Failed 映射为明确 ActionResult；CancellationException 原样传播。
- `EditorActionRuntime` 注册 History、Selection、Clipboard 三个 Provider，并按逆注册顺序释放注册句柄。EditorActionTrees 的 Context Menu/Command Palette 增加 History 分组，Selection Toolbar 保持只包含 Copy/Cut/Paste。
- 新增 EditorHistoryActionProvider JVM 测试；扩展 EditorActionTreesTest 和 EditorSessionSelectionGatewayTest，覆盖 surface membership、history capability、delegate、stale context、不可用历史、Runtime Provider 注册。
- 本批新增 2 个生产 Kotlin 文件（EditorHistoryActionProvider、EditorSessionHistoryGateway）和 1 个 Provider JVM 测试文件；修改 2 个生产 Kotlin 文件（EditorActionTrees、EditorActionRuntime）及 2 个测试文件（EditorActionTreesTest、EditorSessionSelectionGatewayTest）。Source Map 与 Roadmap 同步。当前新增测试尚未在最新 HEAD CI 执行。
- 验证阻塞记录：Actions Core Validation #49023172887 的 Core JVM 与 Compose Renderer/Android test-source compile 成功；Editor Runtime Gateway task 被 document-engine Kotlin 编译错误阻塞（PieceTreeUtf8CoordinateIndex 的 `forSnapshot`、`withStableRead`、`lineContent` 未解析）。Editor Core/Flow Event Validation #49023172909 被 flow-event-core 旧测试/API drift 阻塞。APK Build #49023172938 被 sora-editor 的 `collection` / `R` 未解析错误阻塞。以上均不代表 History Provider/Gateway 已通过集成验证。
- 下一步继续补齐 Editor Host 的真实运行时消费和 History/Selection/Clipboard UI 绑定；但 EditorSession 具体实现和 document-engine 编译阻塞未解决前，不虚构 Compose Host 已装配或将 Phase 8 标为完成。


### 1.4.8 Editor Compose Action Surface integration（PR #632，2026-12-13）

- 新增 `EditorActionSurfaceHost`（活动模块 `:editor-core:editor-core`）：以 EditorActionSessionHandle.contextState 为唯一当前 Context 来源，订阅 Loading/Ready/Failed/Detached 状态；Ready 时把当前不可变 ActionContext、Session 的 ActionTaskOwner、ActionTree 和宿主执行策略接入 `ComposeActionHost`。UI callback 不直接调用 Handler，仍经 ActionInvoker/ActionDispatcher。
- 新增 `EditorActionRuntime.ownsSession(handle)`，在 Runtime 生命周期锁内验证 exact handle identity、session attached 和 runtime open；跨 Runtime 误配、已关闭 Runtime 或 detached handle 不可 dispatch。
- 强化 `EditorActionSessionHandle.close()`：新增终态 `EditorActionContextState.Detached`，并用 publication lock 串行化 Context StateFlow 发布与 close。正在进行的 Context capture 在 detach 后不得把 Loading/Ready/Failed 重新发布，解决 close 与 StateFlow collector/capture 的生命周期竞态。
- 新增 `AndroidEditorActionRuntimeFactory`：仅持有 application Context，创建 AndroidEditorClipboardPort 并注入 EditorActionRuntime；ActionExecutionDispatchers、clipboard dispatcher 和 task dispatcher 均由宿主显式提供/控制；Factory 不拥有创建出的 Runtime。
- `:editor-core:editor-core` 新增对 `:core:actions:compose` 的 API 依赖，并显式声明 Android Coroutines dispatcher artifact，避免依赖其他模块的 implementation 传递偶然提供 `Dispatchers.Main.immediate`；新增 Android instrumentation test source 验证 Factory 注册七个 Editor built-in actions 并在 close 时注销。
- 扩展 Editor Runtime JVM 测试：验证 session attach ownership、detach 后 Detached terminal state、Runtime close 后 owner/handle 清理和 ownership 拒绝。
- 本批新增 2 个生产 Kotlin 文件（EditorActionSurfaceHost、AndroidEditorActionRuntimeFactory）、新增 1 个 Android instrumentation 测试文件、修改 2 个生产 Kotlin 文件（EditorActionSessionHandle、EditorActionRuntime）、修改 1 个 JVM 测试文件和 1 个 Gradle 配置文件；Source Map/Roadmap 同步。
- **集成限制：** 这批补齐的是可消费真实 EditorSession 的 Action Surface 与 Android Runtime 装配入口，不是完整 Editor 页面或 EditorEngine 实现。当前 `:editor-core:editor-core` 仍没有已核验的生产 EditorEngine/EditorSession 实现，Sora 过渡桥接不能代替正式双向事务 Session。必须先由活动 Editor Engine/Session owner 创建 Runtime、attach Session 并挂载 Action Surface；不可将旧 `editor/impl` Runtime 复用为兼容层。旧 Actions 业务调用方迁移与源文件删除仍未完成，Phase 8/9 不验收。


## 1.9 Action Overflow Menu surface（PR #632，2026-12-13）

**本批完成：**
- 新增 `ActionOverflowMenu`：expanded 由宿主控制，默认提供无障碍标注的 More actions 触发器，并支持自定义触发器 slot。
- 菜单本体复用 `ActionDropdownMenu`，固定使用 `ActionSurface.OVERFLOW_MENU`；支持目标 Surface 约束、动态分页回调、快捷键标签、header/footer、执行后关闭或保持打开。
- 新增 Compose instrumentation test source，覆盖展开/关闭状态、一次性 dispatch、Surface 过滤和多动作菜单保持打开。
- 更新 Action Component Catalog 与 Compose README、源码地图。

**未完成边界：**
- 当前只实现可复用的 Overflow Menu surface，不宣称已完成 Toolbar 自适应溢出算法。主操作/溢出操作拆分必须基于实际测量宽度、优先级、最小触控尺寸和窗口变化，并覆盖重排/RTL/字体缩放测试。
- Quick Actions、Navigation Tabs/Tab Overflow、Cascading Menu、ActionMenuItem/Checkbox/Radio/Switch/Segmented/Chip 等 Action-aware 控件族，以及其余模板仍需逐项落地。
- 新增 instrumentation 目前是测试源码；尚未在设备执行。CI 仍需重新验证。

**后续 Phase 7 顺序：**
1. Toolbar overflow allocation model + responsive toolbar integration。
2. Action Quick Actions / recent-pinned-frequent action panel。
3. Action-aware menu item variants（checkbox/radio/switch/destructive/shortcut/submenu）。
4. Navigation tabs、tab overflow 与 tab context menu。
5. 完整 Empty/Error/Loading/Permission states、tooltip/progress/badge integration。
6. 剩余正式视图模板与无障碍/键盘/RTL/fontScale/device UI 回归；本批进一步拆分并复用标准/Checkbox/Radio Menu Item renderer，DropdownMenu 不再维护重复的行级语义实现。

在上述 Action 源码族、模板和测试全部完成前，不开始大规模 Feature Migration；Phase 8/9 保持未验收。


## 1.10 Reusable Action Menu Item renderers（PR #632，2026-12-13）

**本批完成：**
- 新增标准 `ActionMenuItem`、`ActionCheckboxMenuItem`、`ActionRadioMenuItem` 三个可独立复用的 Material3 菜单项 renderer。
- 菜单行统一处理父分组禁用、禁用原因语义、破坏性动作文字色、标题/副标题、图标、徽标、加载态、快捷键标签。
- Checkbox 使用真实三态语义（Off/On/Indeterminate）；Radio 使用 RadioButton role 与 selected 语义。选中值只来自 Core ActionState，不在 UI 中维护第二份状态。
- 重构 `ActionDropdownMenu`，由 presentationKind 选择对应菜单项组件，移除原本内嵌的重复行级 UI 与语义逻辑。
- 增加 instrumentation source，覆盖 Checkbox/Radio 语义、禁用原因和标准菜单项单次 dispatch；同步组件目录、README 和源码地图。

**边界：**
- Radio 跨项互斥由 RadioMenu 模板校验，不由行组件自行修改状态。
- 菜单项不持有 Handler/Dispatcher/生命周期对象，也不直接执行动作。
- 当前测试只有源码，尚未在设备执行；本批尚无 CI 通过证据。
- Switch/Segmented/Chip 等 Action-aware 输入控件、Cascading Menu、Quick Actions、Navigation Tabs 和剩余视图模板仍未完成。

本批进一步完善 Phase 7 的菜单控件基础层；不进入 Phase 8 Feature Migration，也不代表 Phase 7 验收。


## 12. 持续开发记录：Action Switch / Segmented / Chip controls（2026-12-13）

本批继续在唯一持续分支 `feat/unified-actions-production` / PR #632 完成 Compose Action controls，不推进旧 Actions caller migration。

### 已完成源码

- Core `ActionPresentationKind` 增加 `SWITCH_MENU_ITEM`、`SEGMENTED_ITEM`、`CHIP` 三种明确语义。
- `ActionSwitchMenuItem` 使用 Material 3 Switch，checked 状态来自 resolved ActionState，父级禁用、loading、disabledReason 和无障碍 toggleable semantics 统一处理；接入 `ActionDropdownMenu`。
- `ActionSegmentedControl` 使用 Material 3 SingleChoiceSegmentedButtonRow，校验至少两个可见选项、同一非空 ActionGroupId、唯一 ActionId/NodeId、无 indeterminate 且恰好一个 checked visible option；状态由宿主更新。
- `ActionChip` 使用 Material 3 FilterChip，支持选中、禁用、loading、badge、icon 与 Action surface tokens；明确拒绝 indeterminate state。
- `ActionToolbar` 将 CHIP 节点委派给 ActionChip，不把 segmented group 拆成独立 toolbar buttons。
- 更新 ActionComponentCatalog、Compose README，并新增/扩展 Switch、Segmented、Chip 和 Component Catalog instrumentation test sources。

### 设计约束

- 所有控件只消费不可变 resolved Action node；不得在 Composable 内修改 ActionState 或保存业务 Handler。
- Action dispatch 仍由宿主统一回调至 ActionInvoker/Dispatcher；菜单关闭策略仍由 dropdown host 决定。
- Segmented 控件必须以一个 ActionGroup 为整体渲染；多选、零选中和跨组混排均拒绝。
- Chip 使用二态 FilterChip；需要三态时必须采用独立 checkbox control，不得伪装成 FilterChip。
- 此批只完成三个 Action control 家族，不能标记 Phase 7 完成；Toolbar adaptive overflow、Quick Actions surface、Navigation Tabs/Tab Overflow、剩余 menu templates 与 Gallery 仍是后续工作。

### 验证状态

源码已提交到原 PR #632。当前提交尚未取得 Actions Core Validation 的完整结果；新 instrumentation tests 需先通过 Android Test Kotlin source compilation，再由设备测试验证行为。不得将源码存在或测试源码编译等同于设备运行通过。


### Phase 7 continuation: Nested Menu template routing and Compose compile fixes (PR #632, 2026-12-13)

- `ActionMenuTemplateKind.NESTED` routes to the dedicated bounded drill-down `NestedMenu` renderer. Standard/grouped/checkbox/radio/icon-text templates continue to use the generic dropdown renderer; nested menus no longer depend on inline submenu expansion.
- Expose `maximumDepth` on `ActionMenuTemplate` (range 1–8, default 5), validate it before composition and pass it to NestedMenu. Relevant tree/context/registry revisions reset navigation path state.
- NestedMenu leaf rows now use shared `ActionMenuItem`, preserving checked-state semantics, destructive presentation, shortcut labels, icon/badge/loading and disabled-reason behavior consistently.
- Fix Kotlin cross-module smart-cast diagnostics in ActionChip, ActionMenuItem and ActionSegmentedControl by caching nullable API properties into local immutable values. Add the missing Material3 DropdownMenuItem import to ActionDropdownMenu.
- Extend ActionMenuTemplate instrumentation source to cover the canonical NESTED template route and configured depth; direct NestedMenu boundary tests remain.
- Validation: prior Actions Core Validation #618 isolated Core JVM task passed but Compose renderer compile failed on the listed errors. Fixes are committed on this same PR #632; a new HEAD workflow is required before marking compile verified. No instrumentation device execution is claimed.


### Phase 7 continuation — Adaptive Toolbar overflow allocation（PR #632，2026-12-13）

- 新增纯 Kotlin `ActionToolbarLayoutPlanner`： mandatory primary actions 不会被移除；可溢出 actions 按宿主优先级降序分配，同优先级保留 ActionTree 原始顺序；在分配前预留 overflow trigger 和 inter-item spacing；拒绝重复 NodeId、非法宽度和 Int 宽度累加溢出。
- 新增 `ActionAdaptiveToolbar`：使用实际父约束宽度和宿主提供的完整 action width footprint，拆分主工具栏与 overflow；仅同时声明 TOOLBAR + OVERFLOW_MENU 的 action 可移动；仅声明 OVERFLOW_MENU 的 action 固定进入 overflow。
- 过滤后的 presentation snapshot 保留原 tree/context/contextRevision/registryVersion/treeRevision/dynamicGroupRegistryVersion；不创建新的 Action runtime/dispatch 路径。Overflow expanded state、动态组加载、action state 和执行仍由宿主持有。
- 扩展 `ActionToolbar` 的 itemSpacing 参数，确保规划时的间距与实际渲染一致；更新 Component Catalog、Compose README、Source Map。
- 新增 planner JVM 逻辑的 instrumentation test source 与 adaptive toolbar Compose integration test source，覆盖优先级、稳定排序、mandatory action、零宽度、重复 NodeId 和 overflow dispatch。
- 测试尚未在当前 HEAD 编译或设备执行；需要继续覆盖 resize、RTL、fontScale、不同 density 和 mandatory actions 超出可用宽度的滚动场景。该批不代表 Phase 7 验收，Phase 8/9 仍不开始。


### Phase 7 continuation — Action feedback renderers and state templates（PR #632，2026-12-13）

- 新增 ActionFeedbackStatus / ActionFeedbackColors；状态与颜色分离，默认提供绿色成功、琥珀警告、Material error、primary 信息/运行、neutral 排队/取消/空闲；允许宿主逐语义覆盖。
- 新增 ActionStatusIndicator DOT/BADGE/INLINE；ActionMessageCard INLINE/COMPACT/BANNER/CARD；消息 severity 只映射展示色，dismiss/action slot 回调仍由宿主持有。
- 扩展 ActionProgressIndicator 为 LINEAR/CIRCULAR/RING/DOTS。null 进度是不确定状态，0..1 有限值是确定状态；Circular/Ring 可在中心显示百分比；DOTS 支持简约等待/进度表达并尊重 reducedMotion；可配置 indicator/track 色、尺寸、线宽和 dot count。
- ActionTheme 新增全局菜单进度样式与可选反馈色板；ActionMenuItem 对 ActionState.loading/progress/progressText 提供统一反馈。LINEAR 在标题/副标题下方呈现，其余样式在 trailing slot 呈现。
- TaskProgressPanel 统一复用 ActionStatusIndicator/ActionProgressIndicator，开放样式与颜色参数。
- 新增 ActionMessageTemplate / ActionStatusTemplate；模板只投影状态，不拥有任务启动、取消、重试、持久化或 Action dispatch。
- 模板目录登记 menu.toolbar.overflow、view.message.notice、view.state.status；总计 36 个模板，13 implemented / 23 planned。Catalog tests 只验证源码/测试证据，不宣称 CI_VERIFIED。
- 新增/扩展 instrumentation sources 覆盖 determinate/indeterminate、Circular/Ring/Dots、状态语义、消息与状态模板回调、菜单 loading/progress；实际 CI 与设备执行待验证。
- 官方依据：Android Developers Jetpack Compose Progress 文档定义 determinate/indeterminate 与 linear/circular 两个基础维度；官方 LoadingIndicator 页面中的 morphing LoadingIndicator 标注 Experimental，因此不把该 API 直接作为稳定核心依赖。后续可在独立可选 expressive renderer 中评估。
- Phase 7 仍未验收；Quick Actions、Navigation Tabs/Tab Overflow、Empty/Error/Permission/Offline 状态模板、Gallery、其余菜单模板与全面无障碍/RTL/fontScale/resize 验证仍待完成。Phase 8/9 不推进。




### Phase 7 continuation — Quick Actions panel and menu template（PR #632，2026-12-13）

- 完成 `ActionQuickActions` 生产组件和 `QuickActionsTemplate` 模板入口；覆盖 pinned / recent / frequent / suggested 四类宿主排名。
- 分组顺序和组内顺序由宿主提供，组件不持久化访问历史、不维护使用频率、不修改 ActionState。跨分组重复动作只显示一次，优先级为 Pinned → Recent → Frequent → Suggested。
- 只解析当前 ActionTreeSnapshot 中可见且显式声明 QUICK_ACTIONS surface 的节点；忽略过期 NodeId、隐藏动作和不属于该 surface 的动作；禁用祖先组会禁用所有子动作。
- 提供可本地化分组标签、空状态 slot、header/footer slots 和每组最大显示量约束；复用 ActionListItem，保持 checked/loading/progress/badge 与无障碍语义一致。
- 同步 ActionComponentCatalog、ActionTemplateCatalog、instrumentation tests、README 与 Source Map。模板总数仍为 36；实现数更新为 14 implemented / 22 planned。
- 本批源码和测试已提交，当前 HEAD 的新 CI 尚待执行。目录只标记 TEST_SOURCE_PRESENT，不提前标记 CI_VERIFIED；Phase 7 仍未验收，Phase 8/9 不开始调用方迁移。


### Phase 7 continuation — Navigation Tabs and destination overflow（PR #632，2026-12-13）

- 新增 `ActionNavigationTabs`，基于 Material 3 `PrimaryTabRow` / `PrimaryScrollableTabRow` 提供固定与可滚动标签布局；只消费 resolved `NAVIGATION` ActionTree snapshot。
- 选中项必须且只能有一个，状态来自唯一 checked ActionState，不在 Compose 内保存第二份 selected destination。导航点击只回调原始 ResolvedActionTreeNode.Action；DestinationRegistry、ScreenNavigator、back stack 和恢复仍由宿主负责。
- 新增受控 Tab Overflow：宿主可设置 1–50 的 `maximumVisibleTabs`；超出项进入 DropdownMenu，当前 selected destination 即使位于截断区也会被保留在 TabRow。溢出项维持原树顺序、badge、enabled 和父级禁用传播。
- 新增 `NavigationTabsTemplate`，将既有 `menu.navigation.tabs` 从 PLANNED 提升为 IMPLEMENTED / TEST_SOURCE_PRESENT；36 个模板当前为 15 implemented / 21 planned。
- 新增 Compose instrumentation source 覆盖 fixed/scrollable、Surface/visible 过滤、selected semantics、overflow dispatch、selected tab 保留和 disabled ancestor；更新 Component/Template Catalog、README、Source Map。
- 当前 PR HEAD 的 Actions Core JVM 与 Compose Android test-source 编译尚未完成验证；测试源码存在不等同于 CI 通过或设备执行。后续继续补充 RTL、fontScale、窗口宽度、键盘焦点/方向键、TalkBack 和快速 snapshot 更新测试。
- 下一批按计划继续 Empty/Error/Loading/Permission/Offline/ReadOnly 状态模板、Cascading/Context/Multi-action 菜单族与 Tab Context Menu；Phase 8/9 继续冻结，不迁移旧调用方。


### Phase 7 continuation — Content-state template family（PR #632，2026-12-13）

- 新增统一 `ActionContentStatePanel`，覆盖 EMPTY、LOADING、ERROR、PERMISSION_REQUIRED、OFFLINE、READ_ONLY 六类状态，支持 INLINE/CARD/OUTLINED_CARD 三种容器样式。
- 新增六个正式模板入口：`ActionEmptyStateTemplate`、`ActionLoadingStateTemplate`、`ActionErrorStateTemplate`、`ActionPermissionStateTemplate`、`ActionOfflineStateTemplate`、`ActionReadOnlyStateTemplate`。
- Loading 模板复用共享进度组件，支持不确定进度、百分比、LINEAR/CIRCULAR/RING/DOTS、语义色板和取消意图。错误/离线重试、权限申请、只读访问申请均只回调宿主，不自行执行副作用。
- 主/次操作按钮要求 label/callback 成对提供；进度只允许用于 LOADING 且约束为有限 0..1。状态标签可由宿主本地化，状态颜色允许覆盖。
- 将 `view.empty.error` 提升为 IMPLEMENTED；新增 `view.state.permission`、`view.state.offline`、`view.state.read-only`。模板总数 39，当前 19 implemented / 20 planned。
- 新增 instrumentation source 覆盖六种状态与回调，更新 Component/Template Catalog、README、Source Map 和 Roadmap。当前提交的 CI 尚未完成验证，TEST_SOURCE_PRESENT 不代表 CI_VERIFIED。
- 下一批继续 Cascading/Nested Menu、Context Menu 和 Multi-action Menu 生产实现，随后补齐 Tooltip/Badge/Gallery 与可访问性测试；旧调用方迁移继续冻结。


### Phase 7 continuation — Content-state instrumentation compile correction (PR #632，2026-12-13)

- Actions Core Validation Run #49058222330 的 Core JVM 验证步骤通过；Compose Renderer 与 Android instrumentation Kotlin 编译步骤失败。
- 唯一已定位的 Kotlin 编译错误为 `ActionContentStateTemplatesTest.kt` 在直接调用 `ActionContentStatePanel` 时遗漏对应组件 import。该错误位于 instrumentation test source，不是 `ActionContentStatePanel.kt` 生产组件源码。
- 已在同一分支提交 import 修复（commit `442c4651375a0b41753f5d6429492597003feb57`）。必须等待该新 HEAD 的 Actions Core Validation 重跑；在此之前仅记录为“修复已提交、CI 待复验”，不标记 Compose 编译通过。
- 本次未改变 39 个模板的目录统计（19 implemented / 20 planned），未推进 Phase 8/9，也未迁移旧调用方。


### Phase 7 continuation — Floating selection toolbar template（PR #632，2026-12-13）

- 完成既有 `ActionSelectionToolbar` 的正式模板入口 `FloatingSelectionToolbarTemplate`，对齐目录中原有 `menu.selection.floating` 计划项，不新增重复模板 ID。
- 模板使用 Material 3 elevated Surface 作为浮动容器，支持宿主控制 visible、Alignment、DpOffset、底层内容和图标解析；仅呈现 `SELECTION_TOOLBAR` surface 的 resolved Action。
- 选区坐标、碰撞避让、焦点、可见时机和选区更新仍由 Editor Host 管理；模板不监听指针、不推断选区几何、不修改 ActionState，点击只回传原始 resolved node。
- 新增 instrumentation source 覆盖显示/隐藏、selection surface 过滤和 dispatch；更新 Template Catalog 与 catalog test。目录总数 39，20 implemented / 19 planned。
- 当前仅有测试源码，需由最新 HEAD Actions Core Validation 编译验证；设备 UI、RTL、窗口边缘碰撞和 TalkBack 验证未完成。Phase 7 未验收，Phase 8/9 仍冻结。


### Phase 7 continuation — Reusable Action badge / progress / status / submenu rows（PR #632，2026-12-13）

- 新增 `ActionSubmenuItem`，统一 Material 3 子菜单行的打开意图、祖先禁用传播和无障碍语义；`ActionDropdownMenu` 已改为复用该 renderer，避免两套子菜单行行为分叉。
- 新增 `ActionBadge`：LABEL / COUNT / DOT；COUNT 支持最大显示值（例如 99+），无障碍描述仍保留原始计数；可选共享语义状态色。
- 新增 `ActionProgressItem`：仅接受 loading 或确定进度状态；支持 LINEAR / DOTS / CIRCULAR / RING。进度快照和取消仍由宿主控制，禁止从 100% 推断任务成功。
- 新增 `ActionStatusItem`：由 Host 显式提供 ActionFeedbackStatus，支持 DOT / BADGE / INLINE 和只读/可点击状态；不构建第二套执行状态机。
- 新增 instrumentation tests，覆盖徽标截断/无障碍描述、DOT 描述、进度行 dispatch、状态展示和子菜单祖先禁用/打开意图；组件目录与 README、Source Map 同步。
- 本批新增 4 个生产组件文件与 1 个 instrumentation test 文件，修改 ActionDropdownMenu、ComponentCatalog、ComponentCatalogTest 及文档。模板目录仍为 39 项（20 implemented / 19 planned），本批不虚增模板数量。
- 当前状态为 TEST_SOURCE_PRESENT；必须等待最新 HEAD Actions Core Validation 的 Core JVM、Compose Renderer 和 instrumentation source compilation 结果。设备运行、TalkBack、RTL、fontScale 和窄窗口测试仍未完成。
- Phase 7 继续推进；Phase 8 Feature Migration 与 Phase 9 Legacy Retirement 继续冻结，直到完整 Actions 源码族、模板和验证矩阵完成。


### Phase 7 continuation — Multi-action command menu（PR #632，2026-12-13）

- 按用户明确提出的多动作菜单工作流扩展模板规范，新增 canonical `menu.multi.action` / `MultiActionMenu`。
- 默认 `KEEP_OPEN`，允许连续触发多个独立命令；可显式切换 `DISMISS_AFTER_ACTION`。每次点击仅向宿主回传一个原始 ResolvedActionTreeNode.Action，不把多个 Handler 隐式包装为批处理事务。
- 复用 ActionDropdownMenu 的 ActionSurface 过滤、Group/Submenu、动态分页、header/footer、快捷键、ActionState 与行级 Renderer，不创建重复菜单引擎。
- 新增 instrumentation source，覆盖两次独立 dispatch、保持打开、Surface 排除和动作后关闭；扩展模板目录断言并更新 §5.1 规范、README 和 Source Map。
- 模板目录累计 40 项：21 implemented / 19 planned。组件目录另外登记 ActionSubmenuItem、ActionBadge、ActionProgressItem、ActionStatusItem；它们不是额外模板项。
- 同批补强 ActionProgressItem 的宿主取消入口：仅 loading 时呈现独立 Cancel Button，避免 loading 父级 clickable 语义吞掉取消按钮；NestedMenu 与普通 DropdownMenu 统一复用 ActionSubmenuItem。
- 最新代码/测试仍需 Actions Core Validation 完整执行。不得把模板目录 IMPLEMENTED 或测试源码存在解释为 CI_VERIFIED/设备验收。Phase 8/9 继续冻结。


### Phase 7 continuation — Command Palette template and Material3 compile correction（PR #632，2026-12-13）

- 修复 Actions Core Validation 暴露的 Material3 API 编译错误：`ActionBadge` 不再引用不存在的 `BadgeDefaults.contentColor`，默认文字色改用与 Badge 默认容器匹配的 `MaterialTheme.colorScheme.onErrorContainer`；显式状态色仍由共享语义色板提供。
- 将既有 `ActionCommandPalette` 正式封装为 `CommandPaletteTemplate`，纳入 canonical `menu.command.palette` 模板入口。
- 搜索标签、清除标签、空结果文案由 Host 注入；增加 Header/Footer slots；结果数限制为 1–5,000，默认 200；搜索仍只针对当前不可变 resolved snapshot 中明确支持 COMMAND_PALETTE 的动作。
- 扩展既有 instrumentation source，通过模板入口验证搜索和本地化搜索标签；Catalog 登记正式 source/test paths。
- 模板目录累计 41 项：22 implemented / 19 planned。该状态只代表生产入口和测试源码已登记，不代表 CI_VERIFIED 或设备测试通过。
- 当前 Actions Core Validation 的新 HEAD run 尚未完成；在取得该提交对应的 Core JVM、Compose Renderer 和 Android Test Kotlin 编译结果前，不得宣称本批通过。
- 当前 Palette renderer 已完成分组标题、键盘方向导航/Enter/Escape、快捷键展示和选中项滚动；RTL/TalkBack/fontScale/窗口尺寸、焦点恢复及设备 UI 验证仍未完成，不将 Command Palette 视为 Phase 7 全面验收。
- Phase 8/9 继续冻结，不迁移旧 Actions 调用方，不添加兼容 Adapter/Facade。


### Phase 7 continuation — Navigation Drawer and Rail templates（PR #632，2026-12-13）

- 既有 Material3 `ActionNavigationDrawer` 和 `ActionNavigationRail` renderer 已存在，但对应的 canonical template entry points 缺失；本轮不重复实现底层容器，直接补齐 `NavigationDrawerTemplate` 与 `NavigationRailTemplate`。
- Drawer template 暴露 MODAL / DISMISSIBLE / PERMANENT 模式、可选 hoisted DrawerState、gesture policy、header/footer 与内容 slot。响应式模式由 Host 根据 WindowSizeClass 决定；组件不自行猜测窗口断点。
- Rail template 暴露图标 resolver、alwaysShowLabel、header/footer；选中状态来自 ActionState.checked，祖先 Group/Submenu 禁用状态由既有 renderer 向下传播。
- 新增 `NavigationSurfaceTemplatesTest` 覆盖 Permanent/Modal Drawer、Host DrawerState、slots、resolved selection、Rail surface/visible 过滤、禁用祖先和 Action dispatch。
- Template Catalog 将两个既有计划项提升为 IMPLEMENTED / TEST_SOURCE_PRESENT；当前总数 43，24 implemented / 19 planned。Component Catalog 为 NavigationRail 增加对应测试路径。
- 当前最新 HEAD 的 Actions Core Validation 尚未完成；不得将 TEST_SOURCE_PRESENT 标记为 CI_VERIFIED。RTL、TalkBack、fontScale、窗口宽度、键盘导航和实际设备动画/手势仍待验收。Phase 8/9 继续冻结。


### Phase 7 continuation — Action panel template（PR #632，2026-12-13）

- 按 §5.2 的 `view.action.panel` 计划项新增生产 `ActionPanel` renderer 和 `ActionPanelTemplate` canonical 入口。
- 面板采用 Material 3 Surface；提供语义标题/副标题、可选 header slot、resolved Action toolbar、body/footer slots，以及 host-controlled expand/collapse/close。折叠状态保留 header 与 toolbar，但不组合 body/footer。
- Action toolbar 只接受不可变 resolved snapshot，并过滤 `ActionSurface.TOOLBAR`；dispatch 返回原始 resolved Action node，不在组件内执行 Handler 或修改 ActionState。snapshot 与 onAction 必须成对提供。
- 支持 MaterialTheme 默认颜色/shape/elevation，以及局部 container/content color、shape、tonal elevation、body padding 覆盖。展开状态、文案本地化、导航和任务生命周期由 Host 管理。
- 新增 instrumentation source 覆盖完整面板结构、Action dispatch、关闭回调、折叠内容移除和非 TOOLBAR action 过滤；同步 Component/Template Catalog、README、Material3 规范和 Source Map。
- 模板目录累计 44 项：25 implemented / 19 planned。IMPLEMENTED / TEST_SOURCE_PRESENT 仅代表生产源码与测试源码登记；当前 HEAD CI 待验证，不标记 CI_VERIFIED。
- Phase 7 继续推进；其余 view/settings/inspector/filter/search/selection/form/tool-window/picker/split/recent 模板尚未完成。Phase 8/9 继续冻结，不迁移旧调用方。


### Phase 7 continuation — Settings Category / Detail templates（PR #632，2026-12-13）

- 将标准模板计划项 `view.settings.category` 与 `view.settings.detail` 落地为生产 Material 3 renderer + canonical template wrappers。
- Category renderer 支持 host-owned selected category，TWO_PANE 类别导航列表、SINGLE_PANE FilterChip selector、supporting text/badge/disabled state、keyed LazyColumn 设置列表、状态/validation 文案和 host control slots。窗口断点与类别持久化不由 renderer 决定。
- Detail renderer 支持 stable-key virtualized sections、semantic headings、supporting/status/validation copy、empty state、header/footer；设置值和具体 Switch/Checkbox/Slider/TextField/selectors 均通过宿主提供 control slot，renderer 不建立 preferences store，不执行持久化或 mutation。
- 公共参数边界检查空白 ID/label、重复 category/section/entry IDs、selected ID 不存在或指向 disabled category；交互只向 Host 发出显式类别或行 intent。
- 新增 SettingsTemplatesTest instrumentation source，覆盖双栏/单栏类别切换、禁用类别阻断、分组detail/control slot、validation 与 empty/footer。Component/Template Catalog、catalog tests、README、Material3 spec、Source Map 同步。
- 模板目录累计 46 项：27 implemented /19 planned。当前只登记 production source/test paths；CI/设备测试仍须独立验证，不标记 CI_VERIFIED。
- Phase 7 继续推进。Form、Destructive Confirmation、Tool Window、Side Inspector、Bottom Sheet Actions、Dialog Picker、Split Pane、Recent Items 等计划项仍未全部完成；Phase 8/9 继续冻结。


### Phase 7 follow-up — Properties Inspector

- Implemented canonical `view.inspector.properties` on the existing PR #632 branch: grouped, stable-keyed virtualized Material 3 property projection with host-owned formatted values, validation/status feedback, optional editor slots and header/footer/empty states.
- Property mutation, persistence, schema conversion and localization remain host responsibilities. Read-only rows reject activation; editor slots are passed an explicit effective-enabled policy.
- Added instrumentation source and catalog/source-map/spec synchronization. Template catalog promotion is `TEST_SOURCE_PRESENT`, not CI/device verified.
- Phase 7 remains open; no Feature migration or Legacy Retirement was started.


### Component catalog synchronization — Properties Inspector

- Promoted the reusable renderer as `action.properties-inspector` in the canonical Action Component Catalog, with exact production/test paths and supported Material3 dependency IDs.
- Added catalog contract assertions. Catalog status remains `TEST_SOURCE_PRESENT`; CI and device execution results are pending.


### Phase 7 follow-up — Filter Panel

- Implemented canonical `view.filter.panel` and reusable `action.filter-panel` with a controlled query field, stable-ID facet chips, optional advanced filters, result-count text and explicit Apply/Reset intents.
- Host owns criteria, draft/commit semantics, debounce, persistence and result computation; disabled facets do not emit callbacks.
- Added instrumentation source and catalog/source-map/spec/README synchronization. Catalog status is `TEST_SOURCE_PRESENT`; CI and device execution remain pending.

### Phase 7 continuation — Search Results template (PR #632 follow-up, 2026-12-13)

- Implemented `ActionSearchResults` and canonical `SearchResultsTemplate` for the existing `view.search.results` roadmap entry.
- Added immutable result/group projection types with nonblank-field validation, unique group IDs and globally unique result IDs. Results use stable lazy keys and a bounded visible-item limit (1–5,000; default 500).
- Added explicit initial, empty, searching, error and populated states. Active search requires a host cancellation callback; error text may be shown without retry; the retry affordance appears only when a host callback is supplied; pagination requires a host callback and loading-more disables duplicate requests.
- Query text and revision are host-controlled. The renderer does not execute queries, debounce, reject stale responses, own cancellation jobs, rank results or persist history. A revision change resets the lazy result viewport.
- Reused shared LINEAR / CIRCULAR / RING / DOTS progress presentation. Disabled results expose no click action; enabled selection is returned to the host as an intent.
- Added instrumentation source for grouped rendering, enabled/disabled result behavior, query clearing, cancellation, error/retry and pagination state. Updated Action Component/Template Catalogs, catalog assertions, Compose README, Material3 specification and Source Map.
- Template catalog accounting is now 47 total: 30 implemented / 17 planned. This promotion is TEST_SOURCE_PRESENT only; CI compilation and device execution are pending.
- No legacy consumer migration, compatibility adapter/facade or Legacy Retirement was performed. Phase 8/9 remain frozen until all planned Actions source families and verification matrices are complete.

**Current validation boundary:** the latest branch head must complete Actions Core Validation (Core JVM, Compose Android library and instrumentation Kotlin compilation) before this batch is considered compile-verified. Device instrumentation, TalkBack, RTL, fontScale, adaptive-window and physical keyboard/mouse checks remain separate acceptance requirements.


### Phase 7 continuation — Selection Manager template (PR #632 continuation, 2026-12-13)

- Implemented the planned canonical `view.selection.manager` entry as `ActionSelectionManager` plus `SelectionManagerTemplate`.
- The renderer accepts immutable grouped item projections and a host-published selected-ID set. It provides individual selection, select-visible, invert-visible and clear-all intents; a configurable maximum selection count; selected-count text; header/footer; and an optional `selectionActions` slot for host-rendered batch Actions.
- Bulk select/invert are projection-scoped and preserve selected IDs outside the currently displayed projection. Clear-all intentionally clears the entire selected-ID set. Disabled and non-selectable items remain visible but cannot emit selection changes. Group/item IDs are validated and lazy keys are stable.
- Added instrumentation source for grouped rendering, item selection, select-visible and invert-visible with hidden-ID preservation, disabled/non-selectable items, max-selection behavior and clear-all. Component and template catalogs plus their tests now register the exact source/test paths.
- Catalog accounting is now 47 templates: 31 implemented / 16 planned. The catalog state is TEST_SOURCE_PRESENT only; exact-head Actions Core Validation and device execution remain required.
- The host owns selection state, batch command execution, partial-failure semantics, confirmation and task lifetime. The renderer never runs a handler or constructs a batch transaction.
- No legacy consumer migration, compatibility adapter/facade or Legacy Retirement was performed. Phase 8/9 remain frozen.


### Phase 7 continuation — Command Details template (PR #632, 2026-12-13)

- Implemented the existing canonical `view.command.details` roadmap entry through `ActionCommandDetails` and `CommandDetailsTemplate`.
- Added immutable command detail item/section projections with defensive list ownership, section-local and cross-section identity validation, stable lazy keys and bounded virtualized detail rendering.
- Sensitive values are redacted by default. Revealing them requires an explicit host-controlled parameter; the renderer does not infer authorization or reveal state.
- Added `ActionCommandExecutionPresentation`: explicit host-published status, optional finite 0..1 progress, localized progress/status copy and run/cancel capabilities. Determinate progress is accepted only for RUNNING; QUEUED/RUNNING cannot advertise run capability; cancellation can be advertised only for QUEUED/RUNNING.
- Run is disabled by default. Run/Cancel controls require corresponding callbacks and are enabled only when the host capability is true. RUNNING reuses the shared LINEAR/CIRCULAR/RING/DOTS indicator and semantic feedback colors. Completion is determined only by explicit status, never by 100%.
- Parameter resolution, validation, Action dispatch, task ownership, cancellation policy, state publication and persistence remain host-owned. The dedicated parametersContent(enabled) slot accepts host-owned typed controls and receives an enabled policy that defaults to disabled while queued/running; emptyContent/loadingContent/errorContent provide state-specific overrides. Header/details/footer slots are presentation-only.
- Added instrumentation source for grouped rendering, slots, run/cancel intent boundaries, progress, status, redaction, invalid state combinations and duplicate identities. Registered the component/template in canonical catalogs and synchronized catalog tests, README, Material3 specification and source map.
- Catalog now contains 47 templates: 32 implemented / 15 planned. Status remains TEST_SOURCE_PRESENT until exact-head CI completes; no device/accessibility/visual pass is claimed.
- No legacy caller migration, compatibility adapter/facade or legacy source deletion. Phase 8/9 remain frozen.

### Phase 7 continuation — Standard Form template (PR #632, 2026-12-13)

- Implemented the existing canonical view.form.standard plan item with production ActionForm and StandardForm.
- Added immutable section/field projections with defensive section-field list ownership, section-local and form-global stable-ID validation, stable lazy keys, required/supporting/validation presentation and host-provided typed Material 3 input slots.
- Submit is emitted only through the host callback and is gated by host-published validity, global enabled state and active submission state. Secondary action and active-submission cancellation are distinct intents; cancellation is exposed only while submitting and only when the host supplies a callback.
- Active submission reuses the shared LINEAR/CIRCULAR/RING/DOTS progress renderer and semantic RUNNING color. Determinate progress is finite 0..1 and valid only while submitting; 100% never infers success.
- Added instrumentation source for grouped fields, validation, submit/cancel, disabled/invalid policy, active RING progress and empty/error presentation. Promoted the existing catalog entry and registered the reusable component; synchronized README, Material3 specification and source map.
- Catalog remains 47 templates total and advances to 33 implemented / 14 planned. Status is TEST_SOURCE_PRESENT only; exact-head CI and device/accessibility/visual verification are still required.
- Host retains field values, validation computation, IME/focus policy, submission jobs, cancellation implementation, persistence and result publication. No legacy caller migration, compatibility adapter/facade or source deletion; Phase 8/9 remain frozen.

### Phase 7 continuation — Destructive Confirmation (PR #632, 2026-12-13)

- Implemented the existing `view.confirmation.destructive` roadmap entry with a dedicated Material 3 component and canonical template wrapper.
- Cancel receives initial focus to establish a safe default. The optional exact-phrase challenge compares the host-controlled input exactly and disables confirmation until it matches. Confirm also requires host enablement and a non-busy state.
- Busy state disables both action buttons and suppresses Back/outside dismissal; progress/busy copy, failure copy, risk summary, details and footer are host-published. The renderer does not execute or own destructive work.
- Added instrumentation source for safe focus, confirm/dismiss intent isolation, phrase mismatch/match, busy lockout, error/details/footer and hidden state. Promoted the existing template ID and registered the dedicated component.
- Catalog remains 47 templates total and advances to 34 implemented / 13 planned. TEST_SOURCE_PRESENT only; exact-head CI and device/accessibility/visual verification remain outstanding.
- Host must revalidate target and authorization at dispatch time, own idempotency and operation lifecycle, and publish terminal state. No legacy caller migration, compatibility adapter or old source deletion; Phase 8/9 remain frozen.

## 12. Phase 7 source-inventory completion — PR #632 continuation (2026-12-14)

Completed the six remaining entries already defined in the canonical Action Template Catalog:

- `view.tool.window`: dockable tool-window surface with host-controlled expansion/pinning/close and optional resolved Action toolbar.
- `view.side.inspector`: side-inspector shell using the same pane contract without duplicating workspace state.
- `view.bottom.sheet.actions`: Action-aware Material3 modal sheet reusing the existing bottom-sheet host.
- `view.dialog.picker`: controlled searchable single/multiple picker with disabled-item and maximum-selection enforcement.
- `view.split.pane`: horizontal/vertical two-pane layout with bounded controlled divider ratio and accessibility range/state semantics.
- `view.recent.items`: stable-keyed recent/pinned item projection with open/pin/remove/clear intents and host-supplied time labels.

Added six renderer files, six canonical template entry points, one instrumentation suite, six component-catalog entries and six template-catalog source/test registrations. Updated catalog assertions from the previous partial inventory to **40 templates total, 40 implemented, 0 planned**. The source map and Material3 specification now identify the exact ownership boundaries and paths.

This is **source-inventory completion only**, not Phase 7 acceptance. The exact current branch head must pass Actions Core Validation (Core JVM tests, Compose Android compilation and instrumentation-source compilation). Device instrumentation, TalkBack, RTL, fontScale, keyboard/mouse, window-size/adaptive layout, animation interruption and performance evidence remain separate acceptance gates. Do not promote catalog validation to CI_VERIFIED without exact-head workflow evidence.

No legacy caller migration, compatibility adapter, old ActionItem/ActionData wrapper, old source deletion or Phase 8/9 work was performed. Continue all Actions implementation and hardening on the existing `feat/unified-actions-production` branch and PR #632.


## Continued production increment — accessible feedback glyph (2026-12-14)

- Added `ActionFeedbackGlyph` as a Canvas-based, font-independent feedback symbol for the existing nine semantic feedback states. It supports SYMBOL/FILLED/OUTLINED treatments, palette-driven status color and an explicit color override, plus accessible content/state descriptions.
- Added Compose instrumentation source covering accessible status semantics, custom color/palette acceptance and status-state coverage. Registered the component in `ActionComponentCatalog` and synchronized the source map.
- The glyph is presentation-only. It does not derive terminal success from progress=100%, mutate ActionState, create tasks or replace ActionResult/ActionTask status. Existing status indicator, message-card and progress APIs remain canonical for their respective use cases.
- Current commit: `03dc9dbc37266cfda5df5b560fa7a458e5d84d62`. Exact-head Actions Core Validation has not yet been checked for this increment; no compilation, test, device or accessibility pass is claimed. Phase 7 acceptance and Phase 8/9 remain open. All continuation remains on `feat/unified-actions-production` / PR #632.


## Continued production increment — feedback menus and state surfaces (2026-12-14)

- Reworked `ActionMessageCard` to expose severity semantics, consistent severity-aware container/border treatments and the existing INLINE/COMPACT/BANNER/CARD variants. Dismissal and follow-up actions remain explicit host intents.
- Expanded `ActionStatusTemplate` with five surface treatments, all nine feedback statuses, LINEAR/CIRCULAR/RING/DOTS progress presentations, determinate and indeterminate progress, optional percentage/label, details content, details intent and cancellation intent.
- Added `ActionFeedbackMenuItem` to render STANDARD, STATUS and PROGRESS action rows. STATUS requires an explicit host-published status. PROGRESS requires loading or determinate progress in the immutable ActionState. No lifecycle is inferred from the visual percentage.
- Expanded the feedback-template instrumentation source and added dedicated menu-row tests. Updated ActionComponentCatalog and the source map.
- Latest source-map update commit: `5c2aabb196a3f8d4689578d8eaa89bf912910475`. Exact-head CI and instrumentation have not been verified. This is not a Phase 7 acceptance claim.
- Keep status independent from progress: progress=1.0 is not terminal success. The execution owner must publish SUCCESS/ERROR/CANCELLED explicitly. Message auto-dismiss, retry, cancel, navigation and persistence remain host-owned.
- Continue on `feat/unified-actions-production` / PR #632. No old Action API adapters, caller migration or legacy source deletion has been started; Phase 8/9 remain deferred until the complete Actions renderer/template inventory is implemented and validated.

- Added `ActionComponentCatalogTest` to verify unique catalog registration and exact production/test paths for the feedback glyph and feedback-aware menu row. Source inventory and catalog tests are updated; the latest exact-head CI result is still pending.

## Follow-up batch — Task queue menu and aggregate progress (PR #632)

- Fixed the confirmed Actions Compose compile error in `ActionFeedbackGlyph.kt`: Canvas circle outlines now pass the `Stroke` through the named `style` parameter rather than the positional radius parameter.
- Added a pure Kotlin `ActionTaskAggregate` projection with count consistency, unique task identity, weighted work-completion progress, terminal-work accounting, rounded percentage and indeterminate propagation when any running task has not published progress. Failed/partial/cancelled outcomes remain independent from the aggregate completion fraction.
- Added the Material3 `ActionTaskQueueMenu` and canonical `TaskQueueMenuTemplate`. The menu supports aggregate progress in LINEAR/CIRCULAR/RING/DOTS styles, per-task status/progress, bounded task rows, explicit open/cancel/clear intents, host-provided labels and feedback palette overrides.
- Added JVM aggregate tests, Compose instrumentation source for determinate/indeterminate progress and host intent boundaries, and Component/Template Catalog assertions. The canonical template catalog at that batch contained **41 templates / 41 implemented / 0 planned**; source/test registration is not CI_VERIFIED.
- Updated the Compose README and source map. No feature migration, compatibility facade or legacy source retirement was performed.

### Validation status

- The previous exact-head Actions Core Validation run on `e7f21ef6b1514a65e04e24309e0a1b9a10f929b7` passed isolated Core JVM verification but failed Compose compilation in `ActionFeedbackGlyph.kt`; the above fix is committed afterward.
- The same run's Editor Renderer job failed on unrelated existing editor-presentation unresolved references and dependency/model integration errors. Editor Runtime verification was blocked by Maven Central HTTP 429. These failures are not Actions source passes.
- This batch has not yet been validated by a completed workflow against its final HEAD. No Compose compilation, instrumentation device execution, accessibility or visual QA pass is claimed.


## 13. Material 3 常用控件组合范围（修订）

此前的 Android Widget Catalog / Widget Designer / Processor 扩展轨道已取消，不再作为 Unified Actions 的并行实施阶段。旧版 W0–W7 工作包、Widget Core/Renderer/Property Inspector 全量建设计划及自动生成目录方案均已废止。

当前只维护常见 Material 3 控件组合和用途明确的 Actions 模板：

1. Dropdown：标准、分组、复选、单选、嵌套菜单。
2. Context Menu 与 Selection Toolbar。
3. Toolbar/Overflow、NavigationBar、NavigationRail、NavigationDrawer。
4. ModalBottomSheet、Dialog、Confirmation Dialog、Picker。
5. Command Palette 与 Search Results。
6. Settings、Filter、Properties Inspector、Tool Window、Side Inspector。
7. Snackbar、Banner、Inline Notice、Badge、Progress、Task Aggregate Summary。

**注册规则：** 普通 Kotlin API 显式声明 Action/Provider/Template；Registry 仅接受显式注册；Catalog 为静态维护的文档与测试索引。禁止运行时反射/classpath 扫描、自定义注解批量发现、KSP Processor、自动生成 Provider Registry，以及从项目数据动态加载任意类。

**不纳入当前范围：** `:core:widgets:*`、`:editor-core:widget-designer`、全量 Android/AndroidX/Material/第三方控件目录、通用 WidgetPropertySchema/WidgetLayoutSchema 编辑平台、Radial/Pie Menu、Expandable FAB 和批量第三方适配。具体业务确有需要时，由业务模块显式依赖并接入，不建立全局发现机制。

详细边界见 [Material 3 常用控件组合与 Action 表现边界](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md)。本修订不改变 Actions Core、Registry、Execution、Tree 与现有 Compose Renderer 的既有契约。

## Follow-up batch — Reusable aggregate task feedback surface (PR #632)

- Added `ActionTaskAggregateSummary` as the shared aggregate presentation primitive. It supports five container treatments (INLINE/COMPACT/BANNER/CARD/OUTLINED_CARD), all four progress renderers (LINEAR/CIRCULAR/RING/DOTS), caller-provided feedback colors and labels, status breakdowns, and accessible aggregate semantics.
- Added the canonical `TaskAggregateSummaryTemplate` / `view.task.aggregate-summary` catalog entry. The template consumes immutable `ActionTaskAggregate` data and does not own task subscriptions or execution lifecycle.
- Integrated the summary into `TaskProgressPanel` and refactored `ActionTaskQueueMenu` to reuse the same component, removing divergent aggregate-header rendering.
- The TaskProgressPanel aggregate is scoped by owner ID, but is intentionally independent of the `includeTerminal` card-visibility filter. A hidden terminal task still contributes to total work and outcome counts.
- Added component/template instrumentation sources and extended TaskProgressPanel, TaskQueueMenu and both catalog tests. The canonical template catalog count is now 42 based on the live source registration and test assertion.
- No task owner lifecycle, cancel/clear intent, legacy Action API migration or legacy source deletion was introduced.

### Validation status

The latest source batch has not yet completed exact-head CI. Do not mark Compose renderer acceptance based on source presence or instrumentation compilation alone. Device instrumentation, RTL, large font scale, TalkBack, reduced-motion and adaptive-window checks remain required.


## 架构范围修订 — Material 3 常用控件组合（2026-12-14）

根据产品范围收敛，取消此前宽泛 Android Widget Catalog / Widget Designer 方向，Actions 以常用 Material 3 控件组合和明确用途的模板为交付范围。

- **禁止自动发现路线**：不实现运行时反射/classpath/包扫描，不实现自定义注解批量扫描，不引入 KSP Processor、自动生成 Provider Registry 或 Gradle 自动合并控件元数据。
- **显式注册**：Action、Provider、ActionTree、Composable renderer 和模板均由普通 Kotlin API 明确声明；Registry 只接受显式注册。Catalog 是静态元数据索引，用测试校验注册项与源码/测试路径。
- **组件范围**：优先完成 Dropdown（标准/分组/复选/单选/嵌套）、Context Menu、Selection Toolbar、Toolbar/Overflow、NavigationBar/Rail/Drawer、BottomSheet、Dialog/Picker、Command Palette、Settings/Filter/Properties、Snackbar/Banner/Inline Notice、Badge/Progress/Task Feedback。
- **取消规划**：`:core:widgets:*`、`:editor-core:widget-designer`、全量 Android/AndroidX/Material/第三方控件 Catalog、WidgetPropertySchema/WidgetLayoutSchema 通用编辑器、KSP/Processor、Radial/Pie Menu、Expandable FAB 均不属于当前实施计划；不得据此创建模块或引入依赖。
- **扩展边界**：确有业务需求的第三方 View/Compose 控件由对应业务模块直接依赖，通过类型明确的参数、slot 或显式 adapter 接入；不做全局扫描和任意类实例化。
- **验收方向**：以实际页面复用、Action 状态语义、稳定交互、无障碍、键盘/鼠标/触控、RTL/fontScale 和窗口适配为准，不以控件覆盖数量或自动发现率为指标。

该修订不改变现有 Actions Core/Registry/Execution/Tree 契约，也不影响已实现的 Material 3 组件；只取消超出当前产品目标的通用 Widget 自动发现与编辑平台规划。


## Phase 7 continuation — Notification Center and message collection (PR #632, 2026-12-14)

### Production implementation

- Add `ActionNotificationEntry`, a UI projection with a stable host ID, immutable `ActionMessage`, optional title and host-published unread flag. The Core `ActionMessage` model is unchanged.
- Add `ActionNotificationCenter` with STACKED/CARD, COMPACT, BANNER and INLINE message treatments; host order is preserved, unread count is derived only from the supplied snapshot, and a max-height LazyColumn (finite 1–4096 dp, default 480 dp) with stable notification IDs virtualizes expanded history.
- Add bounded collapsed presentation (`maxVisibleItems` 1–100), mandatory host-controlled Show More / Show Less behavior when overflow exists, ID-based dismiss intents and a per-entry Composable action slot.
- Add canonical `NotificationCenterTemplate` / `view.message.center` and explicit component/template Catalog registration.
- Add component/template instrumentation sources for ordering, unread semantics, expansion, dismissal, action slots, custom feedback palette and empty state.
- Correct the existing template catalog test accounting: the prior 42 registered entries were all IMPLEMENTED, but one assertion still expected 41. The new canonical count is 43 total / 43 implemented / 0 planned.

### Ownership and safety boundaries

- Notification ordering, deduplication, read/unread mutation, persistence, retention, timeout, navigation and Action execution remain host-owned.
- Dismissal emits the stable entry ID and does not mutate or remove the notification inside the renderer.
- The host must publish unique IDs and provide an expansion callback whenever the collection exceeds the visible limit.
- Severity presentation reuses the shared feedback palette. A notification's severity is not a substitute for authoritative task or Action execution state.

### Validation status

The implementation and instrumentation source files are registered on the existing `feat/unified-actions-production` branch / PR #632. Exact-head Actions Core Validation has not yet been observed for this batch; Compose compilation and instrumentation-source compilation are not claimed. Device execution, RTL, fontScale, TalkBack and adaptive-window validation remain outstanding. Phase 7 remains open; Phase 8 Feature Migration and Phase 9 Legacy Retirement remain frozen.


## Actions Core Validation follow-up — Compose compile corrections

- The exact-head run for `b72dfb21f460952657ada3a66f0728d3d74de21a` passed isolated Core JVM verification but failed Compose Kotlin compilation on two actionable source issues: Canvas `drawArc` overload argument mismatch in `ActionFeedbackGlyph.kt` and unresolved `ActionTaskAggregate` in `ActionTaskQueueMenu.kt` due to a missing import.
- This increment fixes both issues and strengthens the existing instrumentation source assertions for status semantics and failure-vs-work-completion distinction.
- Re-trigger and inspect Actions Core Validation against the updated exact branch head. Do not claim the fix passes until that run completes. Phase 7 remains open; migration and legacy retirement remain deferred.


## Exact-head Actions Core Validation follow-up — Kotlin test source syntax

- Run `49156358833` on head `9a454ce85138315110a0a8a512bb6112c1986c6c`: isolated Actions Core JVM verification succeeded; Compose renderer + instrumentation Kotlin compilation failed at `ActionFeedbackMenuItemTest.kt:52` because one test body contained literal `\\n` escape sequences instead of line breaks.
- Rewrote that test as ordinary formatted Kotlin while preserving its semantics assertion for host-published ERROR state (`Failed`) and action title.
- This source correction is committed on the same PR branch. A new exact-head workflow result is required; this record does not claim compilation/test success. Phase 7 remains unaccepted; migration and legacy retirement remain frozen.


## Follow-up — Interaction design system and semantic haptics (PR #632)

### Design contract
- Added `INTERACTION_DESIGN_SYSTEM.md` as the normative UX/UI contract for Material 3 state layers, typography, touch targets, semantic haptics, motion, accessibility, gestures, and acceptance criteria.
- Added Compose-only `ActionHapticPolicy` / `ActionHapticEvent` / `ActionHapticFeedback` and `ActionHapticProvider` / `LocalActionHapticPolicy` for screen-scoped settings; frequent slider ticks are throttled by a configurable 40ms default interval; terminal Success/Failure/PartialSuccess results map to Confirm/Reject while Cancelled/Deferred/navigation/input requests remain silent. Core JVM remains free of Android and Compose dependencies.
- Default policy keeps ordinary keyboard activation feedback opt-in and enables semantic selection, toggle, gesture and outcome categories. Host must dispatch Confirm/Reject from one authoritative ActionResult observer; renderer click callbacks must not guess asynchronous outcomes.
- Added instrumentation source for policy-disabled silence and platform haptic mapping.
- Enforced a 48dp minimum touch target for ActionButton, ActionIconButton, ActionListItem and ActionChip. Added shared ActionMotionTokens and a restrained 0.98 pressed scale on ActionButton/IconButton using the same InteractionSource as Material ripple; layout/hit-test bounds remain unchanged.

### Scope and validation
- This is the first implementation slice, not completion of all component haptics, visual states, motion, or Phase 7.
- Native Material/Foundation toggle feedback must be checked before adding custom feedback to avoid duplicate vibration.
- Exact-head Actions Core Validation and Android instrumentation compilation/execution are required. No CI pass or device verification is claimed until those results exist.
- Phase 7 remains open; Phase 8 feature migration and Phase 9 legacy retirement remain unchanged and frozen until their existing gates are met.


## 8. 当前工作批次新增的设计地图与计划（2026-12-14）

本节补充 Phase 5/7/8/9/10 的实施文档索引，不改变任何阶段验收状态：

- [交互升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)：对现有 Compose 控件、模板、Theme、Haptic/Motion、Host 与输入处理源码建立升级责任地图。
- [Phase 5/7/8/9/10 全面开发计划](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)：明确 Host 迁移、Renderer 完善、业务 Provider 迁移、Legacy 退休与 Hardening 的实施范围、场景、顺序和门槛。
- [Phase 5/7/8/9/10 源码地图](./PHASE_5_7_10_SOURCE_MAP.md)：区分现有源码、计划新增源码、待确认迁移源码和计划删除源码。

本批次仅完成设计地图与开发计划文档，不代表 Phase 5/7/8/9/10 已实现或验收。测试源码地图与测试源码开发按当前工作约束延后，待开发计划和源码地图全部完成后另行规划。Phase 8/9 的实际迁移与退休工作不得因文档建立而提前标记完成。


## 2026-12-15 — Phase 5/7/8/9/10 地图与当前分支 CI 根因同步

本记录针对持续开发分支 `feat/unified-actions-production` / PR #632。阶段状态不因本记录而提升。

### 交互与阶段文档入口

- [交互升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)
- [Phase 5/7/8/9/10 全面开发计划](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)
- [Phase 5/7/8/9/10 源码文件地图](./PHASE_5_7_10_SOURCE_MAP.md)

### 精确 HEAD CI 记录（head `15ea54891c8b7aa03f430189d5f7e81113bdf56b`）

- Actions Core Validation #49187926838：Core JVM verification 与 Compose renderer + instrumentation source Kotlin compilation 成功；Editor Runtime Actions gateway 的 `:editor-core:editor-runtime:compileDebugKotlin` 失败。错误集中在 `EditorActionContextFactory.kt` 的 `ConcurrentModificationException` 未解析，以及 `EditorEventBus.kt` / `EditorEventHub.kt` 对 Event API 的泛型和成员调用不匹配。不得把前两个成功步骤描述为整条工作流成功。
- Editor Renderer Validation #49187926830：`:editor-core:editor-presentation:compileDebugKotlin` 失败，包含 TextOverflow 未解析、TextLayoutEngine 重复参数、EditorDrawFrame.errorStripe API 不匹配、Compose Foundation/Canvas/FontMetrics 依赖或 API 缺口。这是 Editor Renderer 源码/依赖失败，不应通过排除模块伪装为通过。
- Editor Core and Flow Event Validation #49187926842：`:editor-core:editor-api:debugUnitTestRuntimeClasspath` 无法解析 Gson 动态版本区间 `[2.9.1,3.0)`；需确认仓库/镜像可用性和依赖约束，区分网络/metadata 问题与版本冲突。
- Build Android APK #49187926934：APK Compile 在 `:editor-core:sora-editor:compileDebugKotlin` 失败，`androidx.collection` / `IntSet` / `MutableIntList` 未解析且 Sora resource `R` 未生成或包引用不一致。测试工作流同样在 Sora 编译失败，Instrumentation step skipped。PuppyGit native build 成功；不能将失败归因于 NDK/CMake。

### Actions 专项允许的构建修复边界

1. 优先修复 Actions Core Validation 中 Editor Runtime 编译错误，因为该任务是当前 Actions workflow 的明确依赖。
2. 修复必须使用当前 Event/EventHub API；先读取 `event` 模块实际 public API 和 editor-runtime 当前实现，不得凭猜测添加 extension/shim 或复制第二个 EventBus。
3. 不通过跳过 `:editor-core:editor-runtime`、删除验证任务、忽略错误或缩小到 Core/Compose 来宣称成功。
4. Editor Renderer、Sora 和 Gson 依赖问题分别归属其模块；只有在本批范围内且能按真实 owner 修复时处理，不要把无关错误混进 Actions 功能实现。
5. 该工作流的 `compileDebugAndroidTestKotlin` 只编译测试源码，不执行设备 instrumentation。设备验收仍需独立证据。

本记录只记录失败根因，不表示已修复。


## 2026-12-15 — Actions Core Validation Editor Runtime source correction

For PR #632 head `15ea54891c8b7aa03f430189d5f7e81113bdf56b`, Actions Core Validation #49187926838 showed:
- `:core:actions:core` JVM verification succeeded.
- `:core:actions:compose` production assembly and instrumentation test-source Kotlin compilation succeeded.
- `:editor-core:editor-runtime:compileDebugKotlin` failed due to the Java exception import and stale Flow Event subscription API usage in Editor Runtime.

The source correction now aligns Editor Runtime with Flow Event Core's actual generic `SubscriptionOptions<T>` and `EventSubscriber.subscribeIn` contract. The follow-up workflow must verify the new exact head. Do not mark Phase 8 or the Actions workflow complete until it succeeds. The separate Editor Renderer, Flow Event dependency-resolution, Sora/APK failures remain separate module issues and are not hidden by this correction.


## 2026-12-15 — Phase 7 first interaction-upgrade production slice

The first production slice applies the interaction map to five existing renderer files:
- `ActionListItem` separates primary and trailing hit regions, enforces a 48dp trailing target, treats progress as busy, and maps checkbox/radio/switch semantics only to matching presentation kinds.
- `ActionToolbar` and `ActionAdaptiveToolbar` group focus traversal across the primary toolbar/overflow surface.
- `ActionDropdownMenu` and `ActionContextMenu` establish explicit focus groups for menu traversal.

This is a partial renderer upgrade, not Phase 7 acceptance. Test sources were not added or modified. Exact-head Actions Core Validation is required after the current source batch.


## 2026-12-15 — Phase 7 Core busy/progress interaction contract correction (PR #632)

- Added `ActionState.isBusy` (`loading || progress != null`) and made `isInteractable` reject both indeterminate loading and determinate progress. This closes a duplicate-dispatch gap where some renderers treated progress-bearing actions as still enabled.
- Updated Button, Chip, Menu Item, List Item, Progress Item and Status Item renderers to consume the shared state; Chip now renders determinate progress as determinate rather than omitting the indicator. Progress Item's primary row is not a second dispatch/cancel surface; cancellation remains a separate host callback.
- Improved busy/disabled accessibility state descriptions and removed duplicate icon-child content description under IconButton's parent semantics.
- This is a focused Phase 7 production correction, not phase acceptance. No test source was added under the current sequencing gate. Exact-head workflow evidence is required before claiming compilation or verification.


## 2026-12-15 — Phase 7 navigation reselect and focus-group correction (PR #632)

- Navigation Bar, Rail, Drawer and Tabs now suppress a second host dispatch when the currently checked destination is activated again, matching `INTERACTION_DESIGN_SYSTEM.md`'s navigation reselect rule.
- Added focus-group boundaries to the navigation surfaces (including scrollable Drawer content and the composite Tabs row); this improves local traversal grouping but does not claim host-level focus entry/return or predictive Back integration.
- No implicit pop-to-top behavior was added. Any reselect navigation behavior must be an explicit Host policy, not guessed by the renderer.
- Phase 5 and Phase 7 remain incomplete; exact-head workflow evidence and real host/device input verification are still required.


## 2026-12-15 — Phase 7 nested submenu accessibility state (PR #632)

- `ActionSubmenuItem` now publishes Expanded/Collapsed state descriptions from the exact submenu expansion state held by `ActionDropdownMenu`; explicit disabled reasons retain precedence.
- No second submenu state owner was introduced. This is not a cascading-menu or keyboard/focus completion claim; popup placement, directional navigation, focus transfer/return and Escape/Back lifecycle remain open.


## 2026-12-15 — Phase 7 adaptive toolbar allocation and projection hardening

- Corrected toolbar tree projection so surface filtering happens during recursive flattening, before group separators are emitted. Groups containing only invisible or out-of-surface actions no longer leave orphan separators.
- Hardened `ActionToolbarLayoutPlanner` with checked Long arithmetic for item widths, spacing, overflow budget and total allocation; public Int-pixel fields now reject out-of-range results instead of silently wrapping.
- Ensured a positive Dp overflow-trigger width remains at least one pixel after density rounding.
- Preserved the existing policy: mandatory primary actions remain present and become horizontally scrollable when they cannot fit; optional actions are prioritized and moved to overflow without changing equal-priority source order.
- Host-supplied complete item footprints and priority policy remain authoritative. No test source was changed; exact-head Actions Core Validation remains required. Phase 7 is still not accepted.


## 2026-12-15 — Phase 7 nested menu directional keyboard and focus handoff

- Added logical forward/reverse arrow handling to submenu disclosure rows, mapped through Compose LayoutDirection for LTR/RTL.
- The existing keyed submenu expansion set remains the sole expansion state owner. Stable submenu branch composition now moves focus to the first eligible child row after opening and restores focus to the disclosure row after collapsing.
- Focus target discovery respects visible/interactable action state and inherited disabled groups; nested submenu disclosures are selected as focus targets without targeting collapsed descendants.
- Escape/Back and predictive Back remain Host-owned. This does not complete the full menu focus/dismissal acceptance matrix, and no test/device pass is claimed.

 
### Focus-target identity correction

The focus handoff now reuses the incoming parent branch's FocusRequester when the first child target is itself a nested submenu disclosure. That same requester is attached to the nested disclosure row, so the parent branch can focus it and the nested branch can restore to it on collapse. The branch still creates its own requester unconditionally for local hook-order stability.

## 2026-12-15 — Nested submenu focus target coverage correction

A focused source audit found that `ActionDropdownMenu` assigned the child `FocusRequester` only to ordinary `ActionMenuItem` rows. When the first interactable submenu child used `CHECKBOX_MENU_ITEM`, `RADIO_MENU_ITEM`, or `SWITCH_MENU_ITEM`, the focus target was computed but its requester was not attached, so opening the submenu could fail to move focus to that row. The production renderer now passes the same `focusModifier` into all three specialized menu-item renderers. The existing toggle semantics, state ownership, dispatch callback and selection state are unchanged. This closes a concrete renderer-local focus handoff gap; it does not complete menu keyboard traversal, Escape/Back dismissal arbitration, host focus return or Phase 7 acceptance. No test source was added under the source-map-first gate; exact-head CI evidence is still required.


## 2026-12-15 — Compose Context Menu focusGroup CI correction

The exact PR HEAD `9b48116f87fd1e08da0717d3933f16333b62845f` Actions Core Validation run `49436637085` passed isolated Core JVM verification but failed Compose renderer compilation because `ActionContextMenu.kt` imported `focusGroup` from `androidx.compose.ui.focus`. The API belongs to `androidx.compose.foundation`; the production source import is corrected accordingly. This is a compile-only API-package correction; the Context Menu still delegates pointer-coordinate conversion and trigger ownership to its host, and this change does not claim right-click/long-press integration or full keyboard dismissal behavior.

The same exact-head CI wave also exposed independent non-Actions failures: Editor Renderer has a `FoldingState` constructor mismatch; Editor Core/Flow Event validation fails in its own compilation path; APK build fails on unresolved `DocumentCursor` in the document engine. Those are recorded as separate migration/build blockers and are not masked by this Actions fix. No test source was added or modified. A new exact-head validation run is required before claiming the import correction compiles.



## 2026-12-15 — Compose focusGroup import audit correction

A branch-local audit after the Context Menu import fix found two additional incorrect/duplicate imports of `focusGroup`:

- `compose/components/ActionDropdownMenu.kt` imported `androidx.compose.ui.focus.focusGroup` without the Foundation import.
- `compose/components/ActionToolbar.kt` imported both `androidx.compose.foundation.focusGroup` and the invalid `androidx.compose.ui.focus.focusGroup` symbol.

Both invalid UI-focus imports have been removed. The `Modifier.focusGroup()` calls remain and resolve through `androidx.compose.foundation.focusGroup`. `ActionContextMenu.kt` already uses the Foundation package. This correction changes imports only; it does not alter menu focus traversal, focus restoration, pointer-trigger ownership, or host Back handling. The exact current PR head's Actions Core Validation was still running at audit time, so the fix requires a new exact-head workflow result before compile success can be claimed. No test source was added under the source-map-first gate.


## 2026-12-15 — Phase 7 foundational control follow-up

`ActionButton.kt` now derives accessibility role/state from the immutable definition's `presentationKind`, not from incidental checked state. Checkbox, radio and switch controls expose their correct semantics; normal commands remain buttons. Both button variants share busy/disabled description behavior, and IconButton retains a hard 48dp target. This closes one concrete interaction-design defect but leaves Phase 7 open: the remaining component audit, host focus/lifecycle integration, adaptive behavior and exact-head acceptance gates are still outstanding. No test source was changed in this increment.


## 2026-12-15 — Navigation renderer selection feedback correction

The Material 3 NavigationBar, NavigationRail and NavigationDrawer now use the existing shared haptic provider for the discrete destination-selection event. Feedback occurs only for enabled activation of an unselected destination; selecting the already-current destination remains a no-op with no haptic. This is not navigation state ownership: hosts still own destination changes and publish the next immutable Action snapshot. ActionListItem also now exposes checked state through the selected semantics property for non-toggle row presentations.

This increment closes one interaction-contract gap but does not accept Phase 7. Keyboard/D-pad, focus restoration, responsive surface selection, RTL, dynamic type and device-level behavior remain outstanding. Test-source work remains gated.


## 2026-12-15 — Exact-HEAD Compose renderer compile regression correction

The exact PR HEAD `64a29fe70470ff7b1b9ce0250a6d35d4d92ae4fc` Actions Core Validation run `49442192081` failed in `:core:actions:compose:compileDebugKotlin`. The compiler identified a repeated import-package regression: `Modifier.focusGroup()` belongs to `androidx.compose.foundation.focusGroup`, not `androidx.compose.ui.focus.focusGroup`. The current-HEAD source audit found the wrong import in Adaptive Toolbar, Navigation Bar, Navigation Drawer, Navigation Rail and Navigation Tabs, plus a missing Foundation import in Dropdown Menu. This supersedes the earlier branch-local import-cleanup note, which did not describe the exact current source state.

The same compile log found a separate `ActionTheme.kt` overload defect: the implementation overload referenced `progressStyle` and `feedbackColors` without declaring them, and created an Action haptic adapter without providing it through `LocalActionHapticFeedback`. The correction preserves the original three-parameter/trailing-lambda call surface, forwards progress/feedback overrides through the configurable overload, publishes the resolved reduced-motion value, and provides the single remembered haptic adapter to descendants.

These changes repair concrete Compose source compilation and policy propagation defects. They do not claim Phase 7 acceptance or resolve independent Flow Event, Editor Renderer or APK build failures. No test source was changed under the source-map-first gate; exact-HEAD CI must re-run before compilation can be marked verified.


## 2026-12-15 — Reduced-motion propagation into pressed-state feedback

The exact source audit found that `ActionTheme` exposed a host/system reduced-motion policy but `Modifier.actionPressedScale` still animated the pressed scale unconditionally. The interaction modifier now reads the resolved theme policy: reduced motion keeps the scale at its resting value and resolves the transition duration to zero; normal motion retains the existing 0.98 pressed scale and 100/150 ms press/release timing. This affects the shared modifier used by Action button surfaces without changing click handling, Material indication, hit-test geometry or Action state ownership.

This closes one shared custom-motion consumer gap. It does not claim that every Material3 internal animation can be overridden by the host policy; those surfaces remain part of the component-by-component audit. No test source was added under the source-map-first gate.


## 2026-12-15 — Reduced-motion behavior for indeterminate progress

Production path: `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionProgressIndicator.kt`.

The previous reduced-motion branch only stopped the custom DOTS animation; indeterminate Material3 Linear/Circular indicators continued their platform animation. The DOTS fallback also rendered every dot fully filled, visually resembling completion despite the parent state remaining indeterminate. The renderer now uses a non-animated track-only representation for indeterminate LINEAR, CIRCULAR and RING styles when reduced motion is active, and equal neutral opacity for indeterminate DOTS. Determinate progress remains unchanged and continues to report the actual 0..1 range; indeterminate state is not converted into a fabricated percentage or success state. Normal-motion mode retains native Material3 indicators and the existing DOTS animation. No haptics are emitted for progress updates.


### DOTS reduced-motion correction

A follow-up readback caught that the first DOTS fallback edit had not been applied even though the track-only LINEAR/CIRCULAR/RING branches were present. The DOTS indeterminate reduced-motion branch now renders every dot at equal neutral opacity (0.5) rather than filling every dot, which could imply completion. Determinate DOTS retain filled/unfilled progress representation. This correction is included in the source and source-map audit; exact HEAD Actions Core validation remains the acceptance gate.


## 2026-12-15 — Phase 7 dialog interaction refinement

The searchable controlled Dialog Picker now represents single-choice rows as radio selections and multiple-choice rows as checkbox toggles, rather than generic clickable rows. It retains stable option IDs, supports keyboard selection, keeps selected options removable at the maximum-selection boundary, and suppresses repeated single-selection callbacks. Semantic haptics occur only on actual state transitions. The destructive confirmation dialog now uses the shared reduced-motion-aware progress renderer and emits Confirm for a valid user confirmation intent; operation completion remains a separate host-owned result event.

This production increment does not close Phase 7. Host-owned picker state, dialog lifecycle, asynchronous task state and terminal result feedback remain explicit boundaries. No test source was added or modified.


## 2026-12-15 — Phase 7 segmented selection and command palette

Segmented selection feedback now follows the published checked ActionId transition rather than the click callback, so failed/rejected dispatches do not produce a false selection haptic. Repeated activation of the selected segment is a no-op. Command palette input is bounded to 512 characters, and IME Search dispatches the keyboard-selected interactable result rather than the first result. The renderer remains snapshot-driven and does not optimistically mutate selection. This increment does not complete Phase 7; test source remains frozen.


### Phase 7 follow-up — Split-pane divider accessibility

The Material3 split-pane divider has been upgraded from pointer-only drag semantics to a focusable adjustable control. It exposes adjustable progress semantics and set-progress for assistive technology, supports axis-specific arrow-key adjustment with RTL-aware horizontal direction, and provides a 48dp interactive target around the thin visual divider. Pointer/keyboard/accessibility changes use the same host-controlled ratio bounds; localized descriptions can be supplied by the host. This is a production renderer refinement, not Phase 7 acceptance; no test source was added.
The drag path accumulates pointer deltas from a gesture-start ratio, so multiple events before recomposition are preserved without introducing a second published ratio owner.

## Exact-head CI correction — 2026-12-15

Actions Core Validation #1280 on HEAD `202e69af0d1a129671eccac3910a619758f6813f` exposed two production renderer compile errors: Foundation `selectable` expects a zero-argument activation callback (fixed in `ActionDialogPicker.kt`, now passes the inverse of the host-published selected state), and the Compose semantics Role enum in this dependency does not provide `Role.Slider` (removed from `ActionSplitPane.kt`; its focusable node retains `ProgressBarRangeInfo`, state description and `setProgress` adjustment semantics). These corrections are committed on the same PR branch; a fresh exact-head Actions Core validation is required. Flow Event/Editor Core and Renderer failures from that run remain separate unrelated compile/test blockers and are not changed in this Actions batch. No CI pass is claimed.


## 2026-12-15 — PR #632 当前状态校准（精确 HEAD）

当前精确 HEAD：`c704a7874b300f24a29d6025a108ff369f97bd3`。

| 阶段 | 当前状态 | 已有证据 | 未完成的关键门槛 |
|---|---|---|---|
| Phase 5 Navigation / Host | **Core contract 已有；真实 Navigation Host 迁移未完成** | Destination/Registry/Request/NavigationHost/ScreenNavigator 已存在；ComposeActionHost 仅处理 Action snapshot/dispatch | 真实 Activity/Fragment/View/Compose Screen Host、Entry owner、SavedState、Back/Predictive Back、result delivery、恢复及真实页面迁移 |
| Phase 7 Compose Material 3 Renderer | **持续开发；未验收** | 当前精确 HEAD 的 Actions Core 日志已完成 Compose production compile；交互升级持续覆盖按钮、菜单、导航 surface、Picker、SplitPane、Toolbar、进度等 | 整体 workflow 被 Editor Runtime compile 阻断；instrumentation 源码编译/执行、设备无障碍/键鼠/RTL/fontScale/窗口/reduced-motion 证据仍未形成完整验收 |
| Phase 8 Feature Provider Migration | **Editor 垂直切片已具备多层源码；真实页面集成未闭环** | Editor Selection/Clipboard/History Providers、Runtime、Gateways、Android Clipboard Port、ComposeActionHost、EditorActionSurfaceHost 已存在 | 修复 Editor Runtime 自身 Event API/CoroutineDispatcher 编译阻塞；由真实 EditorSession owner 挂载 Runtime/Tree/Invoker；再迁移其他 feature domains |
| Phase 9 Legacy Retirement | **尚未开始** | 旧 API/调用链已列入迁移地图 | 逐域 caller 直接迁移、引用归零、资源/manifest/dependency 审计后删除；禁止兼容 façade |
| Phase 10 Hardening | **尚未验收** | 已有生产层 hardening 责任地图与工作负载模型 | 压力、并发、恢复、取消延迟、内存 retaining path、性能基线与真实设备报告 |

### 当前精确 HEAD workflow 记录

- Actions Core Validation #1308（run `49503910179`）：失败于 Editor Runtime Kotlin 编译；Compose production compile 步骤已完成。
- Editor Core and Flow Event Validation #2010（run `49503910201`）：失败于 Flow Event editor API drift。
- Editor Renderer Validation #402（run `49503910243`）：失败；该工作流独立于 Actions Renderer 的单步编译结果。
- Build Android APK #4444（run `49503910218`）：Build 与 Tests jobs 均失败，未形成 APK 成功证据。

所有状态只对该精确 HEAD 成立。不得将已完成的单个 Gradle task、测试源码存在或旧 HEAD 的成功 run 视为阶段验收。测试源码规划/开发继续冻结，直到交互地图、阶段计划、阶段地图、总地图和路线图的路径与状态完全一致。


## Current implementation batch — selection-state haptic alignment (2026-12-16)

- Production sources added/updated: Compose selection transition haptic helper plus five renderer integrations (Chip, MenuItem, Button, ListItem and NavigationTabs).
- Behavior: silent initial snapshot; feedback only after a host-published selected-state change; ToggleOn/ToggleOff for toggle semantics and SegmentTick for navigation selection. This does not emit haptics directly from click callbacks, dispatch initiation, progress updates or pointer frames.
- Phase 7 remains unaccepted until CI and full component acceptance gates complete. This batch does not close Phase 5, 8, 9 or 10.
- Latest observed CI failures for PR head `dfbbe23453c50ec115730866f531ba7544cb0f2c`: Actions Core Validation failed in Editor Runtime compile due Flow Event API/type drift (EventEnvelope and CoroutineDispatcher references); Editor Core/Flow Event Validation failed on Flow Event Editor source API drift/redeclarations; Editor Renderer Validation failed in editor-presentation compile; Build Android APK failed resolving Gson dynamic version range `[2.9.1,3.0)` from repository metadata. These are tracked as cross-repo build blockers; no green status is claimed for this batch.


## Phase 5/7/8/9/10 场景补全索引
- [全场景覆盖与完成计划](./PHASE_5_7_8_9_10_SCENARIO_COVERAGE_AND_COMPLETION_PLAN.md)
- [场景驱动源码责任补充地图](./PHASE_5_7_8_9_10_SCENARIO_DRIVEN_SOURCE_RESPONSIBILITY_MAP.md)

此补充扩展跨域场景与文件职责核查要求，不改变当前阶段验收状态。测试源码地图/源码开发继续后置于生产计划与源码地图 Gate。

## 2026-12-16 — Current HEAD source inventory refinement
新增 [Phase 5/7/8/9/10 Current HEAD Source Inventory and Responsibility Map](./PHASE_5_7_8_9_10_CURRENT_HEAD_SOURCE_INVENTORY_AND_RESPONSIBILITY_MAP.md)，以branch HEAD Tree核实Core JVM、Compose Renderer、Editor definition providers和Legacy API的真实文件路径与责任。该文件用于后续生产开发计划精确落到源码owner；条件新增仍需实际调用方和API缺口。此记录不更改阶段验收状态，测试源码规划/修改仍遵守生产地图Gate后置条件。

## 2026-12-16 — Production source plan expansion (test-source Gate remains closed)

The following Phase-specific production responsibility plans were added as focused companion maps. They do not imply source implementation or phase acceptance. Conditional files require Tree/API-gap audit plus real caller and consumer. Testing source map/planning/development remains deferred until all production plans/maps pass the Gate.

### Phase 5 — Navigation/Host
- [Destination and argument schema](./PHASE_5_NAVIGATION_ARGUMENTS_AND_DESTINATION_PLAN.md)
- [Host registry and platform adapters](./PHASE_5_HOST_REGISTRY_AND_PLATFORM_ADAPTER_PLAN.md)
- [Back/IME/overlay arbitration](./PHASE_5_BACK_IME_OVERLAY_ARBITRATION_PLAN.md)
- [Result token and SavedState restoration](./PHASE_5_RESULT_DELIVERY_AND_RESTORE_PLAN.md)
- [Compose entry owner and real route migration](./PHASE_5_COMPOSE_ENTRY_OWNER_AND_REAL_ROUTE_MIGRATION_PLAN.md)

### Phase 7 — Compose Material 3 Renderer
- [Atomic control state and semantics](./PHASE_7_ATOMIC_RENDERER_STATE_AND_SEMANTICS_PLAN.md)
- [Toolbar/menu/layout/focus](./PHASE_7_TOOLBAR_MENU_LAYOUT_FOCUS_PLAN.md)
- [Adaptive navigation surfaces](./PHASE_7_NAV_SURFACES_AND_ADAPTIVE_LAYOUT_PLAN.md)
- [Dialog/sheet/picker/focus/IME](./PHASE_7_DIALOG_SHEET_PICKER_FOCUS_IME_PLAN.md)
- [Command palette/search/recent/shortcut](./PHASE_7_COMMAND_PALETTE_SHORTCUT_SEARCH_PLAN.md)
- [Task/progress/outcome feedback](./PHASE_7_TASK_PROGRESS_OUTCOME_FEEDBACK_PLAN.md)
- [Business templates and catalog parity](./PHASE_7_BUSINESS_TEMPLATES_AND_CATALOG_PARITY_PLAN.md)
- [Accessibility/input/window compatibility](./PHASE_7_ACCESSIBILITY_INPUT_WINDOW_COMPATIBILITY_PLAN.md)

### Phase 8 — Provider migration by resource owner
- [Editor real-owner integration](./PHASE_8_EDITOR_REAL_OWNER_INTEGRATION_AND_MIGRATION_PLAN.md)
- [LSP/FileTree/FileTabs/Project](./PHASE_8_LSP_FILETREE_PROJECT_PROVIDER_PLAN.md)
- [Terminal/Build/Debugger](./PHASE_8_TERMINAL_BUILD_DEBUGGER_PROVIDER_PLAN.md)
- [Git/Designer/AI/Extensions](./PHASE_8_GIT_DESIGNER_AI_EXTENSION_PROVIDER_PLAN.md)

### Phase 9/10 — Retirement and hardening
- [Caller-first legacy retirement](./PHASE_9_CALLER_FIRST_LEGACY_RETIREMENT_PLAN.md)
- [Registry/tree/execution hardening](./PHASE_10_REGISTRY_TREE_EXECUTION_HARDENING_PLAN.md)
- [Navigation/renderer/memory/security hardening](./PHASE_10_NAV_RENDERER_MEMORY_SECURITY_HARDENING_PLAN.md)

### Cross-phase production Gate
- [Production source Gate and batch order](./PHASE_5_7_8_9_10_PRODUCTION_GATE_AND_BATCH_ORDER.md)
- [Scenario matrix by owner](./PHASE_5_7_8_9_10_SCENARIO_MATRIX_BY_OWNER.md)
