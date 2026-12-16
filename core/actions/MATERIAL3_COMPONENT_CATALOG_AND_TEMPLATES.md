# Material 3 Component Catalog, Templates & Showcase

> ZeroStudio · Unified Action System / Compose Presentation
> 状态：目标设计与组件目录规范；实现状态以当前分支源码地图和 Phase 7 CI 记录为准。
> 技术基线：Jetpack Compose + Google Material 3；实际 API 和依赖版本以实施时的 Version Catalog、稳定版 API Reference 与 Release Notes 为准。

## 1. 目标

建立完整、可发现、可组合、可主题化的 Compose Material 3 控件与视图模板体系。开发者应能够：
1. 从官方 Material 3 组件目录选择控件，不必重复造轮子。
2. 将统一 Action、ActionState、ActionTree、Navigation 和 Task Runtime 接入这些控件。
3. 使用预设模板快速组装菜单、菜单窗口、工具窗口、设置视图、选择器、弹窗和 IDE 面板。
4. 通过 Theme、Component Style、Variant、Density、Layout 和 Slot 配置统一外观。
5. 将同一个 Action 投影到 Dropdown、ListItem、Toolbar、Dialog、Sheet、Command Palette 等不同视图。
6. 为业务模块、插件和测试提供组件目录、模板目录、示例画廊与稳定 API。

Google 官方组件目录按 Actions、Communication、Containment、Navigation、Selection、Text inputs 等类别组织。ZeroStudio 以官方组件为基础，补充 IDE 工作台和 Action 场景，不复制或重新实现已有 Material 控件。

## 2. 三层组件模型

    Google Material 3 / Compose Foundation
        │ 官方基础控件、布局、交互、语义
        ▼
    ZeroStudio Action Components
        │ ActionId / ActionState / ActionTree / Dispatcher / Host
        ▼
    Reusable View & Menu Templates
          菜单、工具窗口、设置、属性面板、选择器、命令面板

### 2.1 Material 3 primitives
直接使用 androidx.compose.material3 中适用的控件。ZeroStudio 只提供默认值、主题桥接和少量适配，不应为了统一命名而复制 Button、Card、TextField 等官方控件。

### 2.2 Action-aware components
在官方控件外增加 Action 语义适配，例如 ActionMenuItem、ActionListItem、ActionIconButton、ActionCheckboxRow。组件只负责把 immutable Action Snapshot 映射为 Material 3 控件，并通过 Dispatcher 发起请求。

### 2.3 Templates / compositions
模板是多个基础控件和 Action 节点组成的可复用界面结构。模板不应把业务逻辑写死；通过参数、slot、ActionGroupId、DestinationId、state provider 和 callback 注入内容。

## 3. 官方 Material 3 组件目录

以下按 Google 官方 Compose Material 3 文档的组件分类整理。具体 API 名称、稳定性、参数和依赖版本必须在实现时核对当前官方 API Reference；新版本可能新增、改名、弃用或调整参数。

### 3.1 Actions — 操作控件

| 控件族 | 官方控件/变体示例 | Action System 适配与常见用途 |
|---|---|---|
| Buttons | Button、ElevatedButton、FilledTonalButton、OutlinedButton、TextButton | 主操作、次操作、危险操作、表单提交 |
| Icon buttons | IconButton、FilledIconButton、FilledTonalIconButton、OutlinedIconButton；Toggle 变体 | 工具栏、编辑器操作、紧凑菜单 |
| FAB | SmallFloatingActionButton、FloatingActionButton、LargeFloatingActionButton、ExtendedFloatingActionButton | 页面主操作、创建/运行/添加 |
| Segmented buttons | SingleChoiceSegmentedButtonRow、MultiChoiceSegmentedButtonRow、SegmentedButton | 视图切换、排序模式、筛选模式 |
| Custom action surface | Surface + clickable/combinedClickable | IDE 专用操作卡片或自定义命令入口 |

统一支持 leading/trailing icon、label、loading、enabled、checked/toggle、destructive semantic、badge、shortcut、tooltip、content slot、尺寸和 emphasis。

### 3.2 Communication — 状态与反馈

| 控件族 | 官方控件示例 | 用途 |
|---|---|---|
| Badges | Badge、BadgedBox | 未读、计数、错误数、后台任务数 |
| Progress | LinearProgressIndicator、CircularProgressIndicator | 构建、索引、下载、执行任务 |
| Pull to refresh | PullToRefreshBox / Modifier.pullToRefresh（按版本核对） | 文件树、仓库、列表数据刷新 |
| Snackbar | Snackbar、SnackbarHost、SnackbarHostState | 操作反馈、撤销、错误提示 |
| Tooltips | TooltipBox、PlainTooltip、RichTooltip | 桌面悬停、图标说明、快捷键提示 |
| Custom feedback | Status/Assist chips、Inline message | 状态摘要、离线/权限/警告 |

进度和通知必须订阅 Task Runtime 状态，不得在 Composable 内启动重复任务；Snackbar 等一次性事件通过 Host Gateway 消费。

### 3.3 Containment — 内容承载与弹层

| 控件族 | 官方控件示例 | 用途 |
|---|---|---|
| Cards | Card、ElevatedCard、OutlinedCard | 操作分组、设置卡片、信息块 |
| Lists | ListItem、支持自定义 slot 的 LazyColumn | 菜单列表、设置列表、命令列表 |
| Carousel | Horizontal/Vertical Carousel（版本支持时） | 最近项目、模板、资源预览 |
| Dialog | AlertDialog、BasicAlertDialog | 确认、警告、输入和复杂内容弹窗 |
| Bottom sheets | ModalBottomSheet、BottomSheetScaffold（按版本核对） | 操作详情、参数面板、移动端工具面板 |
| Dividers | HorizontalDivider、VerticalDivider（按版本核对） | 分组和布局分隔 |
| Surface | Surface | 自定义容器、浮层和语义背景 |
| Scaffold | Scaffold | 页面级 topBar、bottomBar、FAB、snackbar 和内容 Insets |
| Custom containers | Pane/Card/Surface compositions | 属性检查器、侧边工具窗、可折叠面板 |

### 3.4 Navigation — 页面与区域导航

| 控件族 | 官方控件/变体示例 | 用途 |
|---|---|---|
| Top app bars | TopAppBar、CenterAlignedTopAppBar、MediumTopAppBar、LargeTopAppBar | 页面标题、导航返回、页面动作 |
| Bottom app bar | BottomAppBar | 移动端主操作栏 |
| Navigation bar | NavigationBar、NavigationBarItem | 紧凑窗口主导航 |
| Navigation drawer | ModalNavigationDrawer、DismissibleNavigationDrawer、PermanentNavigationDrawer 及 DrawerSheet/Item | 移动端临时抽屉与大屏持久抽屉 |
| Navigation rail | NavigationRail、NavigationRailItem | 中等宽度窗口导航 |
| Tabs | Tab、PrimaryTabRow、SecondaryTabRow、ScrollableTabRow（按版本核对） | 编辑器标签、属性页、内容分类 |
| Adaptive navigation | NavigationSuiteScaffold / Adaptive Navigation Suite（独立 artifact，按版本核对） | 根据 WindowSizeClass 自适应导航 |

Action Navigation 与页面 Destination 分离：Navigation 控件消费 Destination metadata；页面实际呈现由 Navigation Host 完成，支持 Activity、Fragment、View 和 Compose Screen。

### 3.5 Selection — 选择与筛选

| 控件族 | 官方控件示例 | 用途 |
|---|---|---|
| Checkbox | Checkbox、TriStateCheckbox | 多选、全选、混合状态 |
| Radio | RadioButton | 单选菜单、设置选项 |
| Switch | Switch | 功能开关、偏好设置 |
| Sliders | Slider、RangeSlider | 缩放、阈值、范围配置 |
| Chips | AssistChip、FilterChip、InputChip、SuggestionChip | 搜索筛选、标签、建议、输入 token |
| Date picker | DatePicker、DatePickerDialog、DateRangePicker | 时间范围、计划任务 |
| Time picker | TimePicker、TimeInput | 时间配置 |
| Menus | DropdownMenu、DropdownMenuItem、ExposedDropdownMenuBox（按版本核对） | 临时选择、命令和锚点菜单 |
| Segmented selection | SegmentedButtonRow variants | 互斥或多选模式 |

选择控件必须区分临时 UI 状态、已提交业务状态和 Action 执行状态；取消 Dialog/Sheet 时应能回滚未提交编辑。

### 3.6 Text inputs — 文本输入

| 控件族 | 官方控件/组合 | 用途 |
|---|---|---|
| Text fields | TextField、OutlinedTextField | 参数、名称、路径、配置 |
| Search | SearchBar、DockedSearchBar（按版本核对） | 命令搜索、文件搜索、筛选 |
| Exposed dropdown | ExposedDropdownMenuBox + TextField | 可搜索选项、路径/语言选择 |
| Basic text input | BasicTextField + Material decoration | 自定义 IDE 输入控件 |
| Supporting/error content | label、placeholder、supportingText、prefix/suffix、leading/trailing slots | 校验和帮助信息 |

文本输入需要统一 IME action、焦点、键盘遮挡、输入法组合键、selection、validation、debounce、取消旧查询和大文本性能。

### 3.7 Theme / Typography / Icon / Layout

| 范畴 | 官方/基础能力 | ZeroStudio 扩展 |
|---|---|---|
| Theme | MaterialTheme、ColorScheme、Typography、Shapes | ActionTheme、Theme presets、surface variants |
| Dynamic color | dynamicLightColorScheme / dynamicDarkColorScheme（设备/版本支持时） | 系统/品牌/自定义主题策略 |
| Typography | Material Typography、Text | Editor/Code/Mono/Compact typography roles |
| Icon | Icon、ImageVector、Painter | IconSpec、插件图标 Provider、异步图标缓存 |
| Layout | Row、Column、Box、FlowRow、LazyColumn、LazyRow、LazyVerticalGrid 等 | Menu layout、adaptive pane、virtualized action list |
| Insets | WindowInsets、Scaffold insets | IME/系统栏/桌面窗口边界统一处理 |
| Interaction | clickable、combinedClickable、focusable、selectable、toggleable、scrollable、draggable | Action input bridge、焦点和手势策略 |

## 4. Action-aware 组件目录

目标 API 按语义组织，不要求所有组件都重新绘制控件。

### 4.1 Action primitives
- ActionButton / ActionFilledButton / ActionTonalButton / ActionOutlinedButton / ActionTextButton
- ActionIconButton / ActionToggleIconButton / ActionFab
- ActionListItem / ActionMenuItem / ActionSubmenuItem
- ActionCheckboxItem / ActionRadioItem / ActionSwitchItem
- ActionSegmentedItem / ActionChip
- ActionProgressItem / ActionStatusItem / ActionBadge
- ActionShortcutLabel / ActionTooltip
- ActionDivider / ActionGroupHeader / ActionEmptyState / ActionErrorState

### 4.2 Action surfaces
- ActionToolbar / ActionBottomBar / ActionOverflow
- ActionDropdownMenu / ActionCascadingMenu / ActionContextMenu
- ActionSelectionToolbar / ActionEditorGutterMenu
- ActionCommandPalette / ActionQuickActions
- ActionNavigationBar / ActionNavigationRail / ActionNavigationDrawer
- ActionTabBar / ActionTabContextMenu
- ActionDialog / ActionConfirmationDialog / ActionInputDialog
- ActionBottomSheet / ActionSideSheet / ActionInspectorPanel
- ActionStatusPanel / ActionNotificationCenter

每种 Surface 通过相同 ActionId 触发同一 Handler。Surface 仅影响 presentation、输入上下文和焦点管理。

## 5. 可复用菜单与视图模板目录

### 5.1 菜单模板

| Template ID（建议） | 结构 | 典型场景 |
|---|---|---|
| menu.dropdown.standard | 标准锚点下拉 | 常规页面菜单 |
| menu.dropdown.grouped | 标题、分组、分隔线 | 工具栏 Overflow |
| menu.dropdown.iconText | 图标 + 标题 + 描述/快捷键 | IDE 命令菜单 |
| menu.dropdown.checkbox | 多选项 + Checkbox | 显示/隐藏列、选项开关 |
| menu.multi.action | 多个独立命令连续执行，菜单可保持打开 | IDE 批量操作工作流 |
| menu.dropdown.radio | 单选组 | 排序方式、视图模式 |
| menu.dropdown.nested | 子菜单/级联菜单 | 文件操作、重构分类 |
| menu.context.editor | 编辑器选区/光标上下文 | 复制、重构、代码动作 |
| menu.context.fileTree | 文件/目录上下文 | 打开、重命名、删除 |
| menu.context.tab | 标签页上下文 | 固定、拆分、关闭 |
| menu.selection.floating | 跟随选区的浮动工具栏 | 文本编辑 |
| menu.toolbar.overflow | 主操作 + 溢出操作 | 页面工具栏 |
| menu.command.palette | 搜索框 + 分组结果 + shortcut | IDE 全局命令 |
| menu.quick.actions | 最近/固定/高频动作 | 快捷操作 |
| menu.navigation.drawer | 分组导航项 + badge | 主导航 |
| menu.navigation.rail | 紧凑导航项 | 平板/桌面 |
| menu.navigation.tabs | Tab + indicator + overflow | 编辑器/属性分类 |

### 5.2 菜单窗口与工具视图模板

| Template ID（建议） | 结构 | 典型场景 |
|---|---|---|
| view.action.panel | 标题栏 + ActionGroup + 内容区 | 通用操作窗口 |
| view.settings.category | 分类导航 + 设置项列表 | 应用/项目设置 |
| view.settings.detail | 标题 + 描述 + 分组设置控件 | 单个设置页 |
| view.inspector.properties | 属性分组 + 输入/选择控件 | UI Designer/文件属性 |
| view.filter.panel | 搜索 + FilterChips + 结果列表 | 文件/符号筛选 |
| view.search.results | 搜索栏 + 分组结果 + 空/错误态 | 全局查找 |
| view.task.progress | 任务列表 + 进度 + 取消/日志入口 | Build/Index/Download |
| view.selection.manager | 多选摘要 + 批量操作 + 列表 | 文件/资源管理 |
| view.command.details | 命令描述 + 参数 + Run/Cancel | 命令配置 |
| view.form.standard | 表单字段 + 校验 + 底部操作栏 | 创建/重命名/导入 |
| view.confirmation.destructive | 风险描述 + 明确主次按钮 | 删除/覆盖/重置 |
| view.empty.error | 插图/图标 + 说明 + Retry/Action | 空状态和异常恢复 |
| view.tool.window | 可停靠标题栏 + 内容 + toolbar | IDE 工具窗口 |
| view.side.inspector | 可折叠侧栏 + 分组内容 | 属性/诊断/预览 |
| view.bottom.sheet.actions | Sheet 标题 + 操作列表/参数 | 移动端操作详情 |
| view.dialog.picker | Dialog + Search + selectable list | 资源/路径/目标选择 |
| view.split.pane | 主列表 + 详情面板 | 大屏设置/项目导航 |
| view.recent.items | 最近访问 + pin/remove actions | 最近项目/文件 |

模板应可嵌套组合，例如设置详情页可以使用 Section + ListItem + Switch + Slider + TextField；不应把所有内容限制为单一菜单行。

## 6. Template / Component API 设计

以下是设计方向示意，不是已经存在的 API：

    @Composable
    fun ActionMenuTemplate(
        tree: ActionTreeSnapshot,
        preset: ActionMenuPreset,
        style: ActionMenuStyle = ActionMenuDefaults.style(preset),
        onAction: (ActionRequest) -> Unit,
        modifier: Modifier = Modifier,
        header: (@Composable () -> Unit)? = null,
        footer: (@Composable () -> Unit)? = null,
    )

    @Composable
    fun ActionSettingsTemplate(
        model: SettingsScreenModel,
        preset: SettingsTemplatePreset,
        modifier: Modifier = Modifier,
        leadingContent: (@Composable () -> Unit)? = null,
        trailingContent: (@Composable () -> Unit)? = null,
    )

约束：
- Core 不出现 @Composable、Modifier、Painter、TextStyle、Color、Dp、View。
- Composable API 只在 Compose presentation module。
- 业务内容通过 slot 或稳定 model 注入，不通过反射实例化任意 Composable。
- Template 参数应尽量不可变；交互状态由 StateFlow/SaveableStateHolder 等 owner 管理。
- 不允许把 Composable lambda 存进长期存活的 Core Registry 或可持久化定义。
- 自定义控件可通过受控 Renderer/Slot Provider 接入；必须声明生命周期和资源释放责任。

## 7. Preset、Style 与 Theme 解析

建议拆分为：
- MaterialComponentPreset：官方控件族默认 emphasis/shape/size 配置。
- ActionComponentStyle：Action 语义组件的视觉参数。
- ActionSurfaceStyle：菜单/工具栏/弹层/面板容器参数。
- ActionTemplatePreset：整套布局模板选择。
- ActionThemeTokens：颜色、字体、图标、间距、尺寸、形状、阴影、动效。
- ComponentOverride：局部 token 覆盖。

样式优先级：
1. Material 3 / ZeroStudio Design System defaults
2. App Theme
3. Component Family preset
4. Surface / Template preset
5. Density & Window Size variant
6. Local component override
7. Runtime state
8. Accessibility override

预设至少覆盖 Material Standard、Expressive（仅当前依赖/API 支持时）、Compact IDE、Comfortable Touch、Dense Desktop、High Contrast、Reduced Motion。预设不能覆盖用户系统字体缩放和无障碍强制设置。

## 8. Showcase / Catalog App 页面

必须建立可运行的组件展示与交互示例（若仓库现有 sample/demo 结构允许则集成；否则先建立独立 Compose preview/test harness），按以下分类展示：
- Actions Gallery：按钮、IconButton、FAB、SegmentedButton 的所有变体与状态。
- Menus Gallery：Dropdown、Overflow、Nested、Context、Checkbox、Radio、Selection Toolbar。
- Navigation Gallery：TopAppBar、BottomBar、NavigationBar、Rail、Drawer、Tabs、自适应布局。
- Selection Gallery：Checkbox、Radio、Switch、Slider、RangeSlider、Chips、Date/Time Picker。
- Inputs Gallery：TextField、OutlinedTextField、SearchBar、Exposed Dropdown、validation。
- Communication Gallery：Badge、Snackbar、Tooltip、Progress。
- Containment Gallery：Card、ListItem、Carousel、Dialog、BottomSheet、Surface、Scaffold。
- Templates Gallery：Settings、Inspector、Command Palette、Task Progress、File/Tab Context、Form、Picker、Tool Window。
- Theme Gallery：Light/Dark/Dynamic/Custom、Typography、Shape、Density、High Contrast、RTL、fontScale。
- Interaction Gallery：Touch、Mouse、Keyboard、Focus、TalkBack、Predictive Back、Reduced Motion。

每个示例必须有预览、可交互状态、参数说明、对应 Material 3 API、Action adapter 用法、主题切换和边界情况。不要只提供静态截图。

### 8.1 Executable Showcase harness

`ActionShowcaseScreen` is the runnable Compose gallery entry point in `compose/catalog/ActionShowcaseScreen.kt`. It provides searchable Material metadata and interactive previews for Actions, Menus, Navigation, Selection, Inputs, Communication, Containment, Theme and Interaction. The Templates section exposes the Action Template Catalog and expandable interactive previews for the corresponding template contracts. Embed the composable in a sample Activity, Compose Preview host or instrumentation harness; it intentionally does not create an application Activity or take ownership of production navigation. UI test source: `compose/src/androidTest/.../catalog/ActionShowcaseScreenTest.kt`. This source registration is not a CI/device acceptance claim.

## 9. 版本与依赖治理

- 使用项目 Version Catalog 管理 Compose BOM、Material3、Material3 Adaptive、Foundation、UI、UI Tooling 和测试依赖。
- 不在多个模块硬编码不同版本。
- 默认优先使用稳定 API；Alpha/Beta 仅在有明确需求、隔离封装和升级策略时引入。
- 官方 Material 3、Material 3 Adaptive、Wear Material 3 是不同目标平台/Artifact；不能把 Wear 控件混入 Android phone/tablet/desktop 默认目录。
- 新 API、实验性 API、弃用 API 均需在目录中标记版本和 opt-in 条件。
- 每次升级 Compose BOM/Material3 时更新组件目录、示例、截图测试和迁移记录。
- Material 2 androidx.compose.material 不作为新实现默认依赖；如需兼容，放在明确的 Legacy Adapter。

## 10. 性能、稳定性与无障碍要求

- 大型 Action 列表使用 LazyColumn/LazyGrid，稳定 key 使用 ActionId/NodeId。
- 大菜单分组、分页和增量搜索；限制动态子菜单数量并支持取消。
- 搜索输入 debounce 可配置，旧查询立即取消；结果限量且稳定排序。
- 不在每次 recomposition 中重新创建 Action Tree、索引或昂贵 Painter。
- Icon/thumbnail 使用受限缓存；按 theme/density/size 做正确 cache key，避免 Bitmap 无限增长。
- StateFlow 只投影当前可见组件所需状态；避免整个 Host 收集高频 Task 流。
- 弹层必须处理窗口边界、IME、Insets、焦点进入/恢复、Back/Escape 和 dismiss reason。
- 支持 fontScale、RTL、键盘导航、鼠标 hover、TalkBack、触控目标、高对比与 reduced motion。
- 所有动画可中断；快速开关、快速切换页面和窗口销毁不能泄漏动画协程。
- 模板的空、加载、错误、无权限、离线、部分成功、只读和内容过长状态必须有默认表现。

## 11. 测试与验收

### API / Unit
- Preset 合并优先级、默认值、局部覆盖。
- Action Snapshot 到各 Material 组件的状态映射。
- 模板节点、排序、隐藏、禁用和动态内容。
- Theme/Locale/WindowSize/Density revision 对缓存的失效。
- Template 参数校验与缺失 slot fallback。

### Compose UI
- 每个组件变体的默认/hover/focus/pressed/selected/disabled/loading/error 状态。
- Dropdown/Menu 锚点定位、窗口边界、滚动、nested submenu、dismiss。
- Dialog/Sheet 的 Back、外部点击、IME、焦点和恢复。
- List/Grid 大数据滚动、稳定 key、插入删除和异步更新。
- Light/Dark/Dynamic/Custom、fontScale、RTL、High Contrast。
- 鼠标/键盘/触控/TalkBack 和 reduced motion。

### Performance
- 100/500/1,000/5,000 Action 的菜单解析、首帧和滚动。
- 1,000/5,000/10,000 命令的搜索输入和结果更新。
- 高频 Task Progress 更新时的重组范围。
- 多窗口、多 Editor Session、多个菜单同时打开。
- 图标缓存命中、内存上限、页面退出后资源释放。
- 记录 p50/p95/p99、首帧、帧时间、jank、recomposition、allocation、heap 和取消延迟。

## 12. 官方参考

- [Material Components in Jetpack Compose](https://developer.android.com/develop/ui/compose/components)
- [Material Design 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3)
- [Compose Material 3 release notes and dependency guidance](https://developer.android.com/jetpack/androidx/releases/compose-material3)
- [Material 3 component overview](https://developer.android.com/design/ui/mobile/guides/components/material-overview)
- [Migrate from Material 2 to Material 3](https://developer.android.com/develop/ui/compose/designsystems/material2-material3)

官方组件清单是外部依赖的动态 API；本目录用于架构规划和选型索引，不能替代对应版本的官方 API Reference。


## 13. Current implementation state

The Compose module now contains the first production metadata catalogs:

- `MaterialComponentVersion` parses strict semantic versions and the Compose BOM calendar version, and records the catalog API, Material 3, Material 3 Adaptive, and Material 3 Adaptive Navigation Suite versions independently.
- `MaterialComponentCatalog` indexes official Material 3 and Compose UI component families by category, API name, artifact, API stability, dependency gate, lifecycle status, and validation status. It stores metadata only; it is not a runtime Action registry.
- `ActionComponentCatalog` records the Action-aware Compose components that actually exist in this module, including their source paths, known instrumentation test paths, supported Action surfaces, presentation kinds, and Material component references.
- `ActionTemplateDefinition` defines immutable typed metadata contracts for template IDs, parameters, slots, dependencies, surfaces, presets, fallbacks, and implementation/test evidence.
- `ActionTemplateCatalog` indexes the complete 34-entry menu/view template set from §5 (16 menu templates and 18 view templates), with deterministic ordering, duplicate rejection, category/surface/status/validation filters and text/dependency search. All 34 standard entries are explicitly `PLANNED`; this is catalog metadata, not template UI implementation.
- `ComponentCatalogTest` and `ActionTemplateCatalogTest` cover version parsing/ordering, BOM calendar validation, component and template catalog invariants, parameter constraints, immutability, dependency discovery, and evidence/status boundaries.

The Version Catalog declares Compose BOM `2026.11.01`, Material 3 `1.5.0`, Material 3 Adaptive `1.3.0`, and the separately versioned Adaptive Navigation Suite artifact (`androidx.compose.material3:material3-adaptive-navigation-suite:1.4.0`). The `material3.adaptive-navigation` catalog entry is now `IMPLEMENTED` when the suite version is supplied to `MaterialComponentVersion`; its validation is `TEST_SOURCE_PRESENT` while exact-head CI remains pending. `ActionAdaptiveNavigationSuite` is the Action-aware renderer over `NavigationSuiteScaffold`, with host-published selection and shared tree projection. See the [official NavigationSuiteScaffold API reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/adaptive/navigationsuite/NavigationSuiteScaffold.composable) and [adaptive navigation setup](https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation).

These files establish metadata discovery only. They do not constitute the Action Template Catalog, template implementations, Showcase/Gallery, or Phase 7 completion. The catalog test sources are present; CI execution remains a separate acceptance requirement.


### 13.1 Action Template Catalog implementation boundary

The current Compose catalog contains 34 metadata entries matching the menu and view template IDs in §5. Each definition declares its category, API version, Action/Material component dependencies, supported Action surfaces where applicable, typed parameter constraints, named slots, supported presets, fallback states, implementation paths, test paths and validation level.

The catalog and contract types are implemented. Of the 34 standard templates, `menu.dropdown.standard`, `menu.dropdown.grouped`, `menu.dropdown.checkbox`, `menu.dropdown.radio`, `menu.dropdown.nested` and `menu.dropdown.iconText` now have dedicated production Composable entry points and are recorded as `IMPLEMENTED` / `TEST_SOURCE_PRESENT`; the other 28 templates remain `PLANNED`. The shared `ActionMenuTemplate` engine and Material3 `ActionDropdownMenu` renderer provide typed presentation contracts, checkbox/radio semantics, optional host-controlled tri-state Select All, grouped and nested tree rendering, dynamic-page callbacks, header/footer slots, surface filtering, and explicit dismissal policy. `IconTextMenu` consumes the Core `Shortcut` / `ShortcutScope` contract through `ActionDefinition.shortcuts`, renders the highest-priority alternative with platform-aware modifier labels, and exposes the shortcut in accessibility semantics. Core `ShortcutRegistry` performs atomic scoped registration, rejects overlapping sequence conflicts, publishes immutable snapshots and resolves against the active scope; platform key-event capture and ActionDispatcher invocation remain Host responsibilities. RadioMenu requires each visible radio action to declare an `ActionGroupId` and enforces exactly one checked action per group; independent groups remain independently selectable. `NestedMenu` implements bounded drill-down levels (maximumDepth 1–8), stable NodeId navigation paths, an explicit Back row, Compose BackHandler and Escape/Back/Backspace handling. It replaces the prior inline-expansion interaction for this dedicated template; host owns dispatch and dynamic pagination. Instrumentation sources cover nested traversal, returning to the previous level and depth boundaries. CI verification remains pending. No entry is marked `CI_VERIFIED` until a corresponding main-HEAD workflow succeeds. The catalog never retains UI lambdas, business handlers, mutable runtime state or lifecycle owners.


### 13.2 Phase 7 component implementation delta（PR #632，2026-12-13）

本轮补齐 §4.1 中可复用 Action 控件的独立 renderer：

- `ActionSubmenuItem`：Material 3 子菜单导航行；祖先禁用传播、打开意图和无障碍描述统一处理。NestedMenu 仍拥有逐层路径、Back/Escape 行为和菜单生命周期。
- `ActionBadge`：LABEL / COUNT / DOT；数字可限制视觉显示长度，但无障碍描述保留真实计数；可映射共享语义反馈色。
- `ActionProgressItem`：基于 resolved ActionState.loading/progress；LINEAR / DOTS / CIRCULAR / RING；任务状态、进度发布和取消由 Host 管理，不从 100% 推断成功。
- `ActionStatusItem`：显式接收 Host 提供的 ActionFeedbackStatus；DOT / BADGE / INLINE；允许只读状态行，不引入第二执行状态机。

以上实现已登记到 ActionComponentCatalog，并有 instrumentation test source。当前只标记 TEST_SOURCE_PRESENT；未取得最新 HEAD CI/设备测试证据前，不得标记 CI_VERIFIED。该批不增加 §5 的标准模板数量，也不代表 Gallery、完整菜单族或 Phase 7 验收完成。


### 13.3 Multi-action command menu template（PR #632，2026-12-13）

新增 `menu.multi.action` 正式模板入口 `MultiActionMenu`。该模板复用 `ActionDropdownMenu`，继承 resolved Action tree 的分组、子菜单、Surface 过滤、动态分页和 ActionMenuItem 状态呈现。默认 `KEEP_OPEN`，支持显式 `DISMISS_AFTER_ACTION`。每次选择只向 Host 回传一个 resolved Action；它不是隐式批处理事务，也不拥有任务并发、部分失败或多动作执行顺序。

新增 instrumentation test source 验证多次独立 dispatch、默认保持菜单打开、非 Dropdown Surface 过滤和可选动作后关闭策略。目录当前为 40 项（21 implemented / 19 planned）；仍未达到 Phase 7 验收，CI_VERIFIED 与设备测试状态必须独立记录。


### 13.4 Command Palette template entry point

The canonical `menu.command.palette` entry is exposed through `CommandPaletteTemplate` and the shared `ActionCommandPalette` renderer. Core provides a precomputed `ActionSearchIndex`, multi-field fuzzy matching, acronym/camel-hump matching, host-injected pinyin initials, aliases/tags/category path search, and ActionHistory frequency + exponential recency ranking. The Compose UI provides live title highlighting, category-path and ShortcutScope filters, ActionBadge shortcut metadata, bounded results, Up/Down navigation, Enter dispatch, Escape dismissal and selected-row scrolling.

The host can provide persistent `ActionHistory` and increment `historyRevision` when its snapshot changes. The default compatibility-template history is in-memory only. Ctrl+Shift+P is registered through `ActionCommandPaletteShortcut.register` and the existing conflict-safe `ShortcutRegistry`; it never overwrites an overlapping binding. The palette returns the original resolved Action node; execution, persistence, context and lifecycle remain Host-owned. Focus restoration, RTL, TalkBack, fontScale, adaptive-window and device-level keyboard/mouse tests remain required before full acceptance. Source/test registration is not CI or device verification.


### 13.5 Navigation Drawer and Rail template entry points

The existing Material 3 `ActionNavigationDrawer` renderer is now exposed through the canonical `NavigationDrawerTemplate` for `menu.navigation.drawer`. It supports MODAL, DISMISSIBLE and PERMANENT drawer modes, optional host-hoisted `DrawerState`, gesture enablement and header/footer slots. The host selects the mode from its adaptive window policy and owns navigation, selected destination restoration and close-after-selection behavior.

The existing `ActionNavigationRail` renderer is exposed through `NavigationRailTemplate` for `menu.navigation.rail`, including icon resolver, always-show-label policy and header/footer slots. Both templates consume only the resolved NAVIGATION Action surface; they do not create a second navigation stack or mutate ActionState. A shared instrumentation suite covers drawer modes/state ownership, slot composition, rail filtering, ancestor-disabled propagation and dispatch. The catalog now contains 43 templates (24 implemented / 19 planned); this is source/test registration only, not CI_VERIFIED or device acceptance.


### 13.6 Action panel template

`view.action.panel` is implemented by `ActionPanel` and the canonical `ActionPanelTemplate` wrapper. The Material 3 container provides a semantic title/subtitle header, optional host header slot, resolved Action toolbar, content body and optional footer. Expansion and close are controlled callbacks; a collapsed panel keeps its header and action toolbar composed but does not compose the body or footer.

The toolbar accepts only the supplied immutable ActionTreeSnapshot and filters to `ActionSurface.TOOLBAR`. It returns the original resolved Action node to the host; it does not execute handlers or mutate state. Snapshot and callback are an all-or-nothing pair. The host owns expansion state, localization, task lifecycle, navigation and snapshot publication. The template supports MaterialTheme defaults with explicit container/content color, shape, tonal elevation and body-padding overrides.

The catalog now contains 44 templates: 25 implemented with source/test paths and 19 planned. This source/test registration does not claim CI_VERIFIED or device acceptance.


### 13.7 Settings category and settings detail templates

The canonical `view.settings.category` entry provides a Material 3 settings category surface through `ActionSettingsCategory` / `SettingsCategoryTemplate`. Host-supplied category IDs and selected ID are authoritative. The renderer supports two-pane category navigation and a single-pane horizontal FilterChip selector, category supporting text/badges/disabled entries, stable-key LazyColumn setting rows, empty-state copy and explicit category-selection callbacks. The host determines adaptive layout from its WindowSizeClass policy; the renderer does not infer breakpoints or persist selection.

The canonical `view.settings.detail` entry provides grouped settings sections through `ActionSettingsDetail` / `SettingsDetailTemplate`. It uses stable-key virtualized sections, semantic section headings, supporting text, status and validation messages, and optional header/footer slots. Each setting may expose a host intent and/or typed Composable control slot; concrete Switch, Checkbox, Slider, TextField or selector widgets and their state are not created as an internal preference store. Persistence, validation logic, enabled policy and state transitions remain host-owned. Public boundaries validate unique category/section/entry IDs, selection validity and nonblank labels.

Instrumentation source `SettingsTemplatesTest` covers category intent dispatch, both layouts, disabled category blocking, grouped detail projection, validation messaging, control slot composition and empty/footer cases. The standard catalog is now 46 entries (27 implemented /19 planned); TEST_SOURCE_PRESENT is not CI_VERIFIED or device acceptance.


### Properties Inspector — `view.inspector.properties`

- Grouped property rows with stable group/property IDs and uniqueness checks across the complete projection.
- Virtualized LazyColumn rendering, semantic headings, host header/footer, empty projection handling, status badges and validation copy.
- Values and all user-facing strings are host-localized. Optional typed editor slots receive an effective enabled boolean; property data and mutation remain outside the renderer.
- Read-only rows cannot expose activation callbacks; editor slot and display value are mutually exclusive to prevent ambiguous dual rendering.
- Instrumentation source covers grouped content, status/validation, empty state and slots. CI/device validation remains pending until workflow evidence is available.


### Action component — Properties Inspector

Catalog ID: `action.properties-inspector` (`ActionPropertiesInspector`). Material3 dependencies are limited to surface, list-item semantics and badge presentation. It provides grouped virtualized property rows with host-localized formatted values, status and validation feedback, and explicit composable editor slots. Host owns property data, schema conversion, mutation and persistence. Component and template instrumentation source paths are cataloged as present; no CI/device validation is asserted here.


### Filter Panel — `view.filter.panel`

- Controlled search query with host-supplied value/change callback; query commit is explicit via Apply callback.
- Facet chips with unique stable IDs, selected/enabled projection and per-facet intent callbacks. Disabled facets do not emit changes.
- Host-localized title, labels and result count; optional advanced-filter/header/footer slots and Reset/Apply actions.
- Filter criteria, debounce, committed-vs-draft policy, persistence and result calculation are outside the renderer. Instrumentation source validates intent boundaries; CI/device verification remains pending.

### Search Results — `view.search.results`

The canonical Search Results template is implemented by `ActionSearchResults` / `SearchResultsTemplate`.

- Uses a controlled Material 3 query field and grouped, stable-keyed, virtualized result rows.
- Validates nonblank labels, unique group IDs, globally unique result IDs, query revision bounds, result limits and consistent loading/error/pagination callback contracts.
- Distinguishes initial-query, empty, searching, error and populated states. retry is optional and appears only with a host callback; active search requires an explicit host cancellation callback..
- Supports LINEAR, CIRCULAR, RING and DOTS progress feedback through the shared progress renderer; determinate/indeterminate semantics remain consistent with the shared progress component.
- Result activation is emitted as a host intent. Disabled results have no click action. Query execution, debounce, stale revision rejection, cancellation, pagination, ranking and result persistence remain host-owned.
- Results are bounded to 1–5,000 visible items (default 500); load-more is an explicit host callback and cannot be invoked repeatedly while loading.

The standard template catalog now contains 47 entries: 31 implemented with production/test source paths and 16 planned. `TEST_SOURCE_PRESENT` is source registration, not CI_VERIFIED or device acceptance.


## 13.5 Selection Manager implementation

The planned `view.selection.manager` template is implemented by `ActionSelectionManager` and `SelectionManagerTemplate`.

- Grouped selection rows are rendered through a stable-keyed, bounded-height LazyColumn. Group and item identities are validated; the renderer accepts immutable item metadata and a host-published selected-ID set.
- Individual selection, select-visible, invert-visible and clear-all are explicit host intents. Select-visible and invert-visible preserve IDs outside the current projection; clear-all clears the complete selected set.
- Disabled/non-selectable rows remain visible but cannot be changed. Optional `maxSelection` prevents adding beyond the limit while allowing existing selected rows to be deselected.
- The `selectionActions` slot receives the selected count so the host can render ActionToolbar/ActionMenu controls and dispatch each batch command through the unified ActionDispatcher. The component does not implement batch transaction, execution, persistence or rollback semantics.
- Instrumentation source covers grouped rows, individual selection, bulk projection operations, disabled items, selection limits and clear-all. Catalog status is TEST_SOURCE_PRESENT, not CI_VERIFIED.
- Canonical template catalog: 47 total, 31 implemented / 16 planned.


## 13.8 Command Details — `view.command.details`

The canonical Command Details template is implemented by `ActionCommandDetails` and `CommandDetailsTemplate`.

- The renderer displays host-localized command title/description and grouped detail sections with stable lazy keys. Section/item identity is validated across the complete projection.
- Sensitive detail values are redacted by default. The host must explicitly enable reveal; the renderer does not decide whether a user is authorized to inspect a secret.
- `ActionCommandExecutionPresentation` is an immutable host-published snapshot with explicit feedback status, optional determinate progress, status/progress labels and run/cancel capabilities. Progress must be finite and within 0..1 and is accepted only while RUNNING. QUEUED/RUNNING cannot be run again; cancellation is available only for QUEUED/RUNNING.
- Run is disabled by default. A run/cancel capability requires the corresponding callback. The control is absent when no callback is supplied and disabled when the host capability is false.
- RUNNING uses the shared `ActionProgressIndicator` (LINEAR / CIRCULAR / RING / DOTS) and semantic feedback palette. A 100% progress value does not imply success; the explicit status field remains authoritative.
- `parametersContent(enabled)` accepts host-owned typed Material3 parameter controls and receives an enabled policy that defaults to disabled while queued/running; `emptyContent`, `loadingContent` and `errorContent` override their matching content states. The renderer does not keep field values or validation state.
- Parameter resolution, validation, dispatch, task lifecycle, cancellation policy, persistence and state publication remain host-owned. Header/details/footer are presentation slots only.
- Instrumentation source covers projection rendering, run/cancel intents, progress/status, secret redaction and invalid state/identity contracts. The catalog status is TEST_SOURCE_PRESENT, not CI_VERIFIED.
- Canonical catalog: 47 templates total, 32 implemented / 15 planned.

### 5.3 Standard Form — view.form.standard

The canonical form uses a Material 3 surface container with a semantic title/description, grouped field sections, required markers, supporting and validation text, host-provided typed input slots, and a stable bottom action row. The renderer supports INLINE, CARD and OUTLINED_CARD container treatments. During host-published submission it reuses the shared progress family (LINEAR, CIRCULAR, RING or DOTS), status copy and optional host cancellation intent.

The form is deliberately controlled: field values, validation rules, focus order, IME actions, keyboard navigation, submission/cancellation jobs, persistence and final success/error state belong to the host. A determinate 100% value is still only progress and must not be interpreted as success. Section and field IDs must be stable and unique across the form; field slots receive the effective enabled state.

### 5.4 Destructive confirmation — view.confirmation.destructive

The dedicated confirmation surface is for irreversible or high-impact operations such as deleting, overwriting or resetting data. It uses a Material 3 AlertDialog, error-colored primary action, explicit risk summary, optional exact-phrase challenge, details/footer slots and host-published error/busy feedback. Cancel receives initial focus; confirmation is disabled unless the host permits it and any configured phrase matches exactly. Busy state blocks both buttons and Back/outside dismissal, avoiding repeated dispatch or an ambiguous dismissal while the operation is active.

This component is a presentation boundary, not a security/authorization boundary. The host must re-resolve the target, re-check authorization and current state immediately before invoking the operation, own idempotency/cancellation policy and publish the terminal result. The dialog never starts a task or assumes success.

## 14. Final canonical surface family — 2026-12-14

The remaining canonical Material3/Compose templates are implemented in the existing `:core:actions:compose` module:

| Template ID | Renderer | Main Material3/Compose primitives |
|---|---|---|
| `view.tool.window` | `ActionToolWindow` | Surface, Row, Column, TextButton, ActionToolbar |
| `view.side.inspector` | `ActionSideInspector` | shared tool-window shell and host slots |
| `view.bottom.sheet.actions` | `ActionBottomSheetActions` | ModalBottomSheet, SheetState, ActionToolbar |
| `view.dialog.picker` | `ActionDialogPicker` | AlertDialog, ListItem, TextField, RadioButton, Checkbox, LazyColumn |
| `view.split.pane` | `ActionSplitPane` | Row/Column, draggable divider, Compose semantics |
| `view.recent.items` | `ActionRecentItems` | LazyColumn, stable keys, Surface, TextField, TextButton |

All six are controlled renderers. Their hosts own durable state, navigation, selection commits, ordering, authorization, operation execution and task lifetimes. The picker validates stable option identity and selection bounds. The split pane reports the controlled ratio through range/state semantics and constrains it to the configured minimum pane fraction. Recent-item timestamps are localized by the host and are not generated by the renderer.

The current canonical Action Template Catalog contains **43 entries: 43 implemented and 0 planned** (including the notification-center template added in §17). Implementation metadata and instrumentation-source presence do not establish CI/device verification. Phase 7 remains open until exact-head compilation and UI test execution plus accessibility/adaptive-device acceptance are recorded.


## 15. Material 3 常用控件组合范围

Actions Compose 只负责常见 Material 3 控件的可复用组合与 Action 交互投影，不建设通用 Android Widget Catalog / Designer。

- 常用基础控件：Button、IconButton、ListItem、Card、Surface、Checkbox、RadioButton、Switch、Slider、FilterChip、TextField、ProgressIndicator、Badge、Snackbar。
- 常用菜单/导航：DropdownMenu（标准/分组/复选/单选/嵌套）、Context Menu、Selection Toolbar、TopAppBar/Toolbar、NavigationBar/Rail/Drawer。
- 常用容器/流程：ModalBottomSheet、Dialog、Confirmation Dialog、Picker、Command Palette、Settings、Filter、Properties Inspector、Task/Status panels。
- 使用普通 Kotlin 定义、显式 Provider/Registry 注册和明确 Composable/slot 组合。Catalog 是静态维护的元数据索引，不执行运行时发现。
- 不引入运行时反射扫描、自定义注解批量发现、KSP Processor、自动生成 Provider Registry 或任意控件的全量目录。
- 不规划 `:core:widgets:*`、Widget Designer、通用 WidgetPropertySchema/WidgetLayoutSchema 和第三方控件批量适配。若具体业务页面确实需要第三方控件，由该业务模块显式依赖并提供受控 adapter/slot。
- Radial/Pie Menu 与 Expandable FAB 不作为当前必做菜单类型。

详细决策见 [Material 3 常用控件组合与 Action 表现边界](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md)。

## 16. Aggregate task feedback surface

The Actions Compose renderer now exposes a reusable `ActionTaskAggregateSummary` component and canonical `view.task.aggregate-summary` template.

- Container treatments: INLINE, COMPACT, BANNER, CARD and OUTLINED_CARD.
- Progress treatments: LINEAR, CIRCULAR, RING and DOTS.
- Status/outcome breakdown: queued, running, completed, partial, failed and cancelled.
- Progress is aggregate work completion, not success rate. Failed/cancelled terminal tasks count as completed work while remaining visible in independent outcome counts.
- Any running task without a progress fraction keeps the aggregate indeterminate; the renderer never invents 0%.
- Feedback palette and localized labels are host-configurable.
- The component consumes immutable `ActionTaskAggregate`; it does not own task subscriptions, execution, cancellation or history persistence.
- `TaskProgressPanel` uses owner-scoped aggregation. Its terminal-card visibility filter does not change the aggregate scope or denominator.
- `ActionTaskQueueMenu` reuses the same summary component to keep task progress and status semantics consistent across surfaces.

Catalog registration and instrumentation sources exist. They are not a CI/device test pass; exact-head workflow, device instrumentation, accessibility, RTL and adaptive-window verification remain outstanding.


## 17. Notification Center — `view.message.center`

The canonical Notification Center is implemented by `ActionNotificationCenter` and `NotificationCenterTemplate`. It extends the existing single-message `ActionMessageCard` without introducing a second message/result model.

- Stable `ActionNotificationEntry.id` values provide Compose identity and dismissal routing; the domain `ActionMessage` remains unchanged.
- The renderer preserves the exact host-provided order. The host decides whether that order represents newest-first, severity-first or another product policy.
- Presentation density: STACKED, COMPACT, BANNER and INLINE. These styles alter only the Material 3 message-row treatment and spacing; they do not alter severity or authoritative result status.
- Unread count is derived from host-published `unread` flags. The renderer never marks notifications read.
- Collapsed presentation is bounded by `maxVisibleItems` (1–100); the entire list is height-bounded by `maxHeight` (finite 1–4096 dp, default 480 dp) and rendered with LazyColumn stable keys. When entries exceed the collapsed limit, an accessible Show More / Show Less control is mandatory and delegates expansion state to the host.
- Each entry can expose a host-provided action slot. Dismissal returns the stable notification ID; it does not remove the entry locally.
- Empty copy, title, dismiss labels and expansion labels are host-localized. Severity colors use the shared `ActionFeedbackColors` palette and can be overridden.
- No automatic timeout, sorting, deduplication, persistence, notification stream subscription or navigation occurs in Compose.

The canonical catalog now contains **43 templates / 43 implemented / 0 planned**. This records production and instrumentation source registration only; it does not claim exact-head CI success or device/accessibility acceptance.


## Renderer compile correction record

The source implementation uses named Canvas `drawArc` arguments to select the Compose DrawScope overload and imports the canonical Core `ActionTaskAggregate` model explicitly. The task-queue and glyph instrumentation sources cover running-state rendering and terminal failure remaining distinct from 100% completed work. Exact-head CI is the validation gate; source registration alone is not verification.


## Exact-head Actions Core Validation follow-up — Kotlin test source syntax

- Run `49156358833` on head `9a454ce85138315110a0a8a512bb6112c1986c6c`: isolated Actions Core JVM verification succeeded; Compose renderer + instrumentation Kotlin compilation failed at `ActionFeedbackMenuItemTest.kt:52` because one test body contained literal `\\n` escape sequences instead of line breaks.
- Rewrote that test as ordinary formatted Kotlin while preserving its semantics assertion for host-published ERROR state (`Failed`) and action title.
- This source correction is committed on the same PR branch. A new exact-head workflow result is required; this record does not claim compilation/test success. Phase 7 remains unaccepted; migration and legacy retirement remain frozen.


## 13.8 Interaction and haptic contract

The canonical interaction contract is [Interaction Design System](./INTERACTION_DESIGN_SYSTEM.md). It defines Material 3 visual states, typography, 48dp touch targets, semantic haptic mappings, motion tokens, accessibility and test gates.

The Compose renderer now provides the shared `ActionHapticPolicy` / `ActionHapticEvent` adapter plus `ActionHapticProvider` / `LocalActionHapticPolicy` for screen-scoped settings in `interaction/ActionHapticFeedback.kt`; frequent selection ticks use a configurable rate limit (40ms by default); terminal ActionResult mapping emits Confirm/Reject only for terminal success/failure, and stays silent for Deferred/Cancelled. It is deliberately not invoked automatically by every renderer callback: action callbacks dispatch work but cannot infer asynchronous success/failure. The host must emit outcome haptics from one authoritative result observation point. Toggle controls must not layer a second haptic over feedback already emitted by Material/Foundation.

Initial touch-target alignment is implemented for ActionButton, ActionIconButton, ActionListItem and ActionChip. ActionButton/IconButton also share a 0.98 pressed-scale interaction animation with 100ms press / 150ms release timing; the effect is visual-only and leaves layout bounds intact. The remaining component families still require state-by-state visual review, interaction wiring and instrumentation. Source presence is not CI_VERIFIED or device acceptance.


## 13.9 Dialog picker and destructive confirmation interaction contract

- `ActionDialogPicker` uses Foundation single-choice selection semantics (`selectableGroup` / `Role.RadioButton`) and multi-choice toggle semantics (`Role.Checkbox`), retaining stable IDs and keyboard activation.
- At the maximum selection count, additional unselected options are disabled but selected options remain enabled for deselection. Re-activating the selected single-choice option is a no-op and does not emit a callback or haptic.
- Haptic mapping is transition-based: single choice uses SegmentTick; multiple choice uses ToggleOn/ToggleOff. The host remains authoritative for selected IDs and commit.
- `ActionDestructiveConfirmationDialog` uses the shared reduced-motion-aware progress renderer while busy. A valid confirmation intent emits Confirm once before forwarding the callback; task execution and terminal outcome remain host-owned.
- This records source behavior only. It is not a test/device acceptance claim and does not change the canonical template count.


## 13.10 Split-pane divider interaction contract

- The divider visual is a thin Material 3 OutlineVariant separator; the interactive region is at least 48dp on the active axis.
- The divider is keyboard focusable and exposes focusable adjustable-control semantics (without an unsupported Slider role), ProgressBarRangeInfo, state description and semantic set-progress action.
- Horizontal arrow keys respect LTR/RTL; vertical arrow keys use Up/Down. Unrelated keys and KeyUp are not consumed.
- Pointer, keyboard and accessibility adjustment share the same clamped host-controlled ratio interval. Localized content/state descriptions are host-supplied.
- This describes production source behavior only; it is not CI, instrumentation or device acceptance evidence.
Pointer deltas are accumulated from the gesture-start ratio, preventing event loss between recompositions while keeping the host as the sole published ratio owner.

### Exact-head compile correction (2026-12-15)

The Actions Core Validation #1280 compile exposed an invalid one-parameter Foundation `selectable` callback in `ActionDialogPicker` and an unsupported Compose `Role.Slider` reference in `ActionSplitPane`. Both are corrected in production source. Split-pane divider remains focusable and adjustable through progress range/state and semantic set-progress actions, without assigning a role not supported by this Compose version. Fresh exact-head CI remains pending; no pass is asserted.

## Adaptive Navigation Suite implementation audit — 2026-12-16

The earlier statement that Adaptive Navigation Suite was unimplemented is superseded. The repository now contains the production adapter `compose/components/ActionAdaptiveNavigationSuite.kt`, its instrumentation source `compose/src/androidTest/.../components/ActionAdaptiveNavigationSuiteTest.kt`, the Version Catalog entry `material3AdaptiveNavigationSuite = "1.4.0"`, and the `:core:actions:compose` implementation dependency. The adapter uses `NavigationSuiteScaffold` / `NavigationSuiteItem`, consumes the shared remembered Action tree projection, preserves host-owned destination selection and dispatch, and delegates compact/expanded presentation to Material's adaptive scaffold.

`MaterialComponentCatalog.standard(version)` marks `material3.adaptive-navigation` as `IMPLEMENTED` and `TEST_SOURCE_PRESENT` when `version.material3AdaptiveNavigationSuite` is supplied. An intentionally incomplete version object still yields `PLANNED`; this is a missing-version metadata state, not evidence that the adapter is absent. The catalog instrumentation test supplies the declared 1.4.0 version and asserts the implemented/test-source state and artifact coordinate.

The first exact-head Actions Core Validation run exposed an unrelated Showcase source compile defect: `ActionShowcaseScreen.kt` used Material3 `Slider` twice without importing it. The missing import is now corrected. The adapter's instrumentation source exists, but it must not be called CI-verified until the refreshed exact-head Compose compile and instrumentation workflow succeeds.
