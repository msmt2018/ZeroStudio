# Material 3 常用控件组合与 Action 表现边界

> 架构决策（2026-12-14）：ZeroStudio Unified Actions 聚焦常用 Jetpack Compose Material 3 控件组合，不建设通用 Android Widget 自动发现/反射渲染平台。本文取代此前宽泛的 Android Widget Catalog / Processor 规划。

## 1. 目标

提供一组稳定、可组合、可测试的 Material 3 风格菜单与界面组件，让相同的 ActionTreeSnapshot、ActionState 和 ActionInvoker 能在不同 UI 表现中复用。

核心工作是组合常用基础控件并统一交互语义，而不是枚举 Android 世界中的所有 View、Compose 函数或第三方组件。

## 2. 纳入范围

优先使用 Material 3 官方组件及少量必要的 Compose Foundation 布局原语：

| 组件/组合 | 主要用途 | 实现边界 |
|---|---|---|
| Button / IconButton / FilledTonalButton | 普通操作、主次操作、图标操作 | 统一 enabled、loading、checked、进度和语义 |
| ListItem / Card / Surface | 动作行、信息块、分组容器 | 统一标题、辅助文本、图标、徽标和状态 |
| DropdownMenu / DropdownMenuItem | 标准、分组、复选、单选、嵌套菜单 | ActionTree 驱动；稳定节点身份和明确关闭策略 |
| Context Menu / Selection Toolbar | 编辑器、文件树、标签页上下文操作 | Host 提供锚点、目标上下文和可用动作 |
| TopAppBar / NavigationBar / NavigationRail / NavigationDrawer | 工具栏和常用导航动作 | 由 Host 管理导航状态与窗口自适应策略 |
| ModalBottomSheet / AlertDialog / Dialog | 操作面板、确认和选择流程 | Host 管理状态、返回行为和结果 |
| SearchBar / TextField + LazyColumn | Command Palette、搜索和筛选 | 有界结果、确定性排序、键盘和无障碍支持 |
| ProgressIndicator / Badge / Snackbar / Surface | 状态、任务进度、结果反馈 | 只呈现状态；任务与持久化由 Host 管理 |
| Card / ListItem / FilterChip / Checkbox / RadioButton / Switch / Slider | 常用设置、筛选和选择面板 | 受控状态、类型化值、Host 回调 |

允许通过 Row、Column、Box、LazyColumn、FlowRow 等 Compose 布局原语组合上述组件。只有当真实产品页面存在重复需求时，才新增一个稳定模板。

## 3. 注册与扩展方式

采用普通 Kotlin API 和显式注册：

- ActionDefinition、ActionProvider、ActionTree 和 ActionTemplateDefinition 由业务代码明确声明。
- Provider 通过 ActionRuntime / ActionProviderRegistry 的显式注册入口注册；注册范围和生命周期由 Host 管理。
- Compose renderer 通过普通 Kotlin 函数、Composable 参数和明确的 slot 组合，不通过类名反射调用 Composable。
- Material component/template catalog 是手工维护的静态元数据目录，用于文档、检索、测试和状态核对；它不是运行时自动发现引擎。
- 新增组件时显式更新 Catalog、源码地图、测试和文档。注册缺失应由目录完整性测试发现。

不建设以下机制：

1. 运行时 classpath 扫描、包扫描或全局反射发现。
2. 通过自定义注解批量发现 Action、Provider、Widget、Composable 或属性 setter。
3. KSP 注解处理器、自动生成 Provider 注册表或 Gradle 自动合并控件目录。
4. 从 JSON/项目文件读取类名，再通过 Class.forName 或反射实例化 UI。
5. 以通用 WidgetDefinition/WidgetPropertySchema/WidgetLayoutSchema 为目标，扫描并封装全部 Android、AndroidX、Material、第三方 View/Compose 控件。

本决策不禁止 Kotlin/Android/Compose 语言或框架自身正常使用注解；禁止的是为自动扫描和隐式注册而引入自定义注解处理体系。

## 4. 运行时边界

- Core 仅管理 Action 身份、定义、状态、树、Provider、执行和任务。
- Compose Renderer 只消费不可变快照与明确的 Host 回调，不持有业务 Handler 或长期任务 Owner。
- Material 3 组件的受控状态由 Host 持有；Renderer 不擅自持久化选择、设置、导航或任务历史。
- 不同表面复用同一 ActionDefinition/ActionTree，不复制第二套动作注册表。
- 第三方 UI 控件只有在产品确实需要时，才由业务模块直接依赖并通过显式 adapter/slot 接入；不建立通用第三方控件索引。
- 自定义 View/Compose 内容通过类型明确的 slot 或显式 factory 注入，不从不可信文档动态加载。

## 5. 菜单与组件模板优先级

优先完善已有实现，不重复建设平行引擎：

1. 标准/分组/复选/单选/嵌套 Dropdown Menu。
2. Editor、File Tree、Tab Context Menu 与 Selection Toolbar。
3. Top App Bar / Toolbar / Overflow、Navigation Bar / Rail / Drawer。
4. Modal Bottom Sheet、Dialog、Confirmation Dialog、Picker。
5. Command Palette 与 Search Results。
6. Action Panel、Settings、Filter、Properties Inspector、Tool Window、Side Inspector。
7. Snackbar、Banner、Inline Notice、Badge、Progress 与 Task Aggregate Summary。

Radial/Pie Menu、Expandable FAB、任意 Android Widget Designer、全平台控件目录和批量第三方适配不属于当前 Actions 交付范围。若未来出现明确产品需求，必须单独评估，不得作为当前架构默认目标。

## 6. 验收要求

- 每个模板有稳定 ID、明确输入/输出和 Host 状态所有权。
- Action 过滤、enabled/checked/loading、危险操作、dispatch/dismiss 行为有测试。
- 键盘、鼠标、触控、TalkBack、RTL、fontScale、IME、窗口边界和 reduced motion 按组件适用性验证。
- Catalog 条目必须对应真实源码和测试路径；源码存在、测试源码存在和 CI 通过是不同状态。
- 不以自动发现覆盖率或控件数量作为指标；以实际业务复用、交互一致性、可访问性和可维护性验收。

## 7. 与旧版宽泛 Widget 方案的关系

此前提出的 :core:widgets:*、:editor-core:widget-designer、Widget Processor、KSP 元数据生成、Android/第三方控件全量 Catalog、自动扫描和通用属性 Inspector 均降级为不实施/不排期。这些模块路径不是当前目标模块，不得据此创建 Gradle module 或引入依赖。

现有 Actions Compose 组件（例如 Properties Inspector、Settings、Filter Panel）是明确用途的 Material 3 界面模板，不代表要建设可编辑任意 Android 控件的通用 Widget Designer。