# Unified Action System — 实施路线图与验收标准

> 当前状态：规划文档。阶段未执行前不得标记为已完成。  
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

截至本计划编写时：
- 已有旧实现静态评审文档。
- 已完成目标架构、样式/交互规范、源码地图和路线图文档。
- 尚未据此新增目标 API 源码。
- 尚未执行本计划中的构建、测试、Benchmark 或设备验证。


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

## 9. 实际开发进度（2026-12-12）

开发分支：`refactor/core-actions-phase1-contracts`。

### Phase 1 — Core Contracts（进行中）

已实现：
- `ActionId`：强类型、大小写敏感、严格语法校验、无异常解析。
- `ActionGroupId`：独立分组身份类型。
- `ActionProviderId`：独立 Provider 身份类型。
- `ActionTaskId`：执行尝试的独立、不透明身份；支持 UUID 生成和持久化 ID 解析。
- `ActionContextId`：上下文作用域身份，用于隔离不同 Editor/Project/Window 的状态。
- `ActionRevision`：非负单调版本号，明确溢出失败语义。
- JUnit 测试：覆盖身份格式、长度、生成、解析、类型隔离、revision 单调递增、负数拒绝和溢出拒绝。

尚未实现：
- ActionDefinition / ActionHandler / ActionParameters / ActionCapabilities / ActionResult。
- ActionContext / ActionContextSnapshot / ActionState。

本轮完成的三个生产源码文件已进入对应 package；新增测试覆盖身份与 revision 边界。Gradle/JUnit 和 Android Library 构建仍须由项目 CI 实际验证，不得将独立源码审查视为模块构建通过。旧 ActionItem、ActionData 等尚未迁移；按项目要求不建立旧 API 兼容适配层，后续直接迁移调用方并删除旧实现。
