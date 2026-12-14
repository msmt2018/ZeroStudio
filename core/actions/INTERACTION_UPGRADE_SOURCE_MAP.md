# Core Actions 交互设计升级 — 源码文件地图

> 状态：规划基线 / SOURCE_MAP_READY（不代表控件已全部实现或验收）。
> 规范依据：[INTERACTION_DESIGN_SYSTEM.md](./INTERACTION_DESIGN_SYSTEM.md)。
> 范围：`:core:actions:compose` 的现有组件、模板、Host 与交互基础设施；Core JVM 只提供无 UI 的动作契约。
> 本文件先于交互控件升级实施。测试源码地图与测试源码开发暂缓，待本文件和对应实施计划全部完成后另行安排。

## 1. 升级原则与边界

1. 以现有正式组件为升级对象，先审查现有实现与规范差距，再决定修改/拆分/新增；禁止为了凑文件数重复创建同类组件。
2. 以 Material 3 的 ColorScheme、Typography、Shape、Surface、InteractionSource、Indication、WindowInsets 与语义系统为基础；不得在组件内散落硬编码颜色、字体和动效数值。
3. UI 状态由实际 ActionState、ActionTask、Navigation 状态或控件本地状态驱动。Renderer 不持有业务 Handler、Activity/Fragment、TaskOwner。
4. 业务结果触觉只允许在唯一终态观察边界触发；组件不得从点击回调推断成功/失败。Toggle/Slider/Tab/Drag 只在真实状态变化或越过语义阈值时反馈。
5. 输入设备覆盖触屏、鼠标、键盘、D-pad、Switch Access、触控笔及可用的系统辅助技术；布局覆盖窄屏、横屏、平板/大屏、多窗口、RTL、IME 与动态字体。
6. 组件需要适配空数据、超长文本、极端 fontScale、禁用、权限缺失、执行中、取消、失败、部分成功、离线/资源缺失和宿主销毁等情况。
7. 不把现有 androidTest 文件清单当作测试设计完成；测试源码规划按用户要求延后。

## 2. 模块与基础设施地图

| 路径 | 当前定位 | 升级责任 |
|---|---|---|
| `core/actions/compose/build.gradle.kts` | Compose Android library 与 Core API 依赖 | 检查 Compose/Material3 API 使用边界、依赖暴露、测试依赖；不把 UI 依赖反向引入 Core |
| `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/theme/ActionTheme.kt` | ActionTheme 与 MaterialTheme/token 映射 | 统一颜色、排版、形状、尺寸、动效、状态层与局部覆盖 |
| `.../interaction/ActionHapticFeedback.kt` | 语义触觉策略与事件映射 | 完成 Provider/Policy 注入、终态唯一触发、限频、禁用策略、系统能力降级 |
| `.../interaction/ActionMotion.kt` | Motion token 与按压缩放 | 统一 reduced-motion、系统动画缩放、可中断动画、组件级消费者 |
| `.../ActionInvoker.kt` | Action 执行入口适配 | 保持点击/快捷键/菜单执行单一派发路径；不在 renderer 重复执行 |
| `.../host/ComposeActionHost.kt` | Compose Host 接入 | 提供生命周期/作用域/状态/导航/终态结果桥接，不持有 UI 外业务对象 |
| `.../host/ComposeActionHostState.kt` | Host UI 状态 | 管理可观察快照、菜单/面板状态和安全关闭；防止跨 Entry 状态泄漏 |
| `.../keyboard/ActionShortcutHandler.kt` | Compose 键盘快捷键处理 | 焦点作用域、序列提示、冲突/超时/焦点丢失行为 |
| `.../keyboard/ActionShortcutInvoker.kt` | Shortcut 到 ActionInvoker 桥接 | 确保快捷键与点击共享 Dispatcher/Result/Owner 语义 |
| `.../keyboard/AndroidShortcutKeyMapper.kt` | Android KeyEvent 映射 | 输入设备差异、KeyUp/重复按键、修饰键与序列状态 |
| `.../ActionIconContent.kt`、`ActionIconContentRegistry.kt` | 图标内容解析/注册 | 缺失图标回退、contentDescription、动态主题 tint 与扩展图标隔离 |

## 3. 现有基础组件地图

基础组件位于 `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/`。

| 现有文件 | 规范映射 | 升级重点 |
|---|---|---|
| `ActionButton.kt` | Button / IconButton / FAB | Default/Pressed/Focused/Hovered/Disabled/Loading/Success/Error；最小触控目标；防重复提交；异步终态由 Host 反馈 |
| `ActionChip.kt` | Filter/Input/Action Chip | 选中/禁用/加载、图标语义、触控尺寸、键盘与无障碍 |
| `ActionListItem.kt` | ActionListItem | 独立主/次操作命中区、选中/禁用/错误、长按上下文、焦点与语义 |
| `ActionMenuItem.kt`、`ActionSubmenuItem.kt` | Menu Item / Submenu | 层级、勾选/单选、禁用原因、子菜单焦点与返回 |
| `ActionDropdownMenu.kt`、`ActionContextMenu.kt`、`ActionOverflowMenu.kt` | Dropdown / Context / Overflow | 锚点、边界避让、滚动、键盘、鼠标、菜单关闭与执行状态 |
| `ActionToolbar.kt`、`ActionAdaptiveToolbar.kt`、`ActionToolbarLayoutPlanner.kt` | Toolbar / Responsive Overflow | 主次操作优先级、窗口宽度变化、溢出稳定性、焦点顺序 |
| `ActionSelectionToolbar.kt`、`DispatchedActionSelectionToolbar.kt` | Selection Toolbar | 选择上下文有效性、编辑器滚动/缩放、IME 与悬浮位置、重复执行保护 |
| `ActionNavigationBar.kt`、`ActionNavigationRail.kt`、`ActionNavigationDrawer.kt`、`ActionNavigationTabs.kt` | Navigation surfaces | 当前项重复点击不派发、不重复触觉；状态恢复、窄屏/大屏切换、返回行为 |
| `ActionSegmentedControl.kt` | Segmented Control | 单选/多选模型边界、离散反馈、键盘与语义 |
| `ActionBottomSheet.kt`、`ActionBottomSheetActions.kt`、`ActionDialog.kt`、`ActionDialogPicker.kt`、`ActionDestructiveConfirmationDialog.kt` | Sheet / Dialog | 拖动阈值、取消/确认语义、状态保存、系统返回、重复确认拦截 |
| `ActionProgressIndicator.kt`、`ActionProgressItem.kt`、`ActionTaskAggregateSummary.kt` | Progress / Task state | Idle/Pending/Success/Error/Cancelled/Partial；不以 100% 推断成功；进度不触觉 |
| `ActionBadge.kt`、`ActionStatusIndicator.kt`、`ActionStatusItem.kt` | Badge / Status | 语义状态、文字/图标辅助、颜色不可作为唯一状态提示 |
| `ActionTooltip.kt`、`ActionFeedbackGlyph.kt`、`ActionFeedbackColors.kt`、`ActionFeedbackMenuItem.kt` | Tooltip / Feedback | 与 Material 默认反馈不叠加；反馈有持续时间与可访问文本 |
| `ActionCommandPalette.kt`、`ActionQuickActions.kt`、`ActionRecentItems.kt`、`ActionSearchResults.kt` | Command surfaces | 搜索/筛选/空结果/历史/快捷键/加载错误、键盘优先与焦点回归 |
| `ActionContentStatePanel.kt`、`ActionMessageCard.kt`、`ActionNotificationCenter.kt` | Empty/Error/Message/Notification | 错误恢复、可操作通知、过期/合并、TalkBack 阅读顺序 |
| `ActionForm.kt`、`ActionFilterPanel.kt`、`ActionSettingsCategory.kt`、`ActionSettingsDetail.kt` | Form / Filter / Settings | 校验、dirty state、保存中、保存成功/失败、撤销/重试、键盘表单导航 |
| `ActionCommandDetails.kt`、`ActionPanel.kt`、`ActionPropertiesInspector.kt`、`ActionSideInspector.kt`、`ActionSplitPane.kt`、`ActionToolWindow.kt` | Tooling panels | 可折叠、分栏拖动、窗口重排、内容溢出、焦点和状态恢复 |

## 4. 模板层地图

模板位于 `.../templates/`。模板只负责组合正式组件与布局，不复制基础控件的状态/触觉逻辑。

### 4.1 forms
- `forms/StandardForm.kt`：标准表单、校验与提交状态。
- `forms/DestructiveConfirmation.kt`：危险操作确认、不可逆提示和双重提交防护。
- `forms/DialogPickerTemplate.kt`：选择器、搜索、空态、确认/取消。

### 4.2 menu
- `menu/ActionMenuTemplate.kt`、`GroupedMenu.kt`、`NestedMenu.kt`、`MultiActionMenu.kt`：菜单结构、分组、子菜单、多操作。
- `menu/CheckboxMenu.kt`、`RadioMenu.kt`：真实状态切换与唯一 Toggle/Segment 反馈。
- `menu/StandardDropdownMenu.kt`、`IconTextMenu.kt`、`ContextMenu.kt`：通用菜单入口与输入设备适配。
- `menu/FloatingSelectionToolbarTemplate.kt`：编辑器选择工具栏。
- `menu/CommandPaletteTemplate.kt`、`QuickActionsTemplate.kt`：搜索命令与快速操作。
- `menu/NavigationDrawerTemplate.kt`、`NavigationRailTemplate.kt`、`NavigationTabsTemplate.kt`：导航模板。
- `menu/TaskQueueMenuTemplate.kt`：任务队列和取消/重试。

### 4.3 panels
- `panels/ActionPanelTemplate.kt`、`BottomSheetActionsTemplate.kt`：面板容器与操作区。
- `panels/CommandDetailsTemplate.kt`、`FilterPanelTemplate.kt`、`PropertiesInspectorTemplate.kt`、`SearchResultsTemplate.kt`、`SelectionManagerTemplate.kt`：高频工具面板。
- `panels/RecentItemsTemplate.kt`、`SideInspectorTemplate.kt`、`SplitPaneTemplate.kt`、`ToolWindowTemplate.kt`：跨窗口/分栏场景。
- `panels/TaskAggregateSummaryTemplate.kt`、`TaskProgressPanel.kt`：任务状态与并行执行信息。

### 4.4 settings/state
- `settings/SettingsCategoryTemplate.kt`、`SettingsDetailTemplate.kt`：设置导航、保存状态、设置依赖。
- `state/ActionContentStateTemplates.kt`、`ActionMessageTemplate.kt`、`ActionStatusTemplate.kt`、`NotificationCenterTemplate.kt`：空态、错误、消息、通知。

## 5. 交互设计升级的目标责任分层

| 层 | 文件范围 | 负责 | 禁止 |
|---|---|---|---|
| Tokens / Theme | theme、interaction | 主题与统一状态反馈 | 每组件硬编码颜色/动画/触觉 |
| Primitive Components | components 中基础控件 | 单控件语义、交互、无障碍 | 业务执行、跨页面导航决策 |
| Composite Components | components 中面板/工具栏/导航 | 组合布局、焦点/状态协调 | 复制基础控件状态机 |
| Templates | templates/** | 场景编排和布局 | 私有重写 Button/Menu/Toggle |
| Host / Invoker | host、ActionInvoker、keyboard | 生命周期、执行、导航、结果桥接 | 保存过期 Activity/Handler/Owner |
| Core | core/** | 无 UI 的定义、状态、执行与导航契约 | Compose/Android View/HapticFeedback 依赖 |

## 6. 必须逐项覆盖的使用场景

- 常规触屏：单击、双击（仅明确支持时）、长按、拖动、边缘手势。
- 桌面输入：鼠标 hover/right-click、滚轮、键盘 Tab/Enter/Space/Escape/方向键、快捷键序列。
- 无障碍：TalkBack、Switch Access、D-pad、焦点恢复、语义状态、动态字体。
- 异步：Pending、进度、取消、超时、成功、失败、部分成功、重试、重复触发。
- 数据边界：空菜单、全部隐藏、全部禁用、超长标题、无图标、缺少资源、动态 Provider 失败。
- 生命周期：Activity/Compose Entry 重建、页面退出、Project 关闭、Provider 卸载、进程恢复。
- 视口：窄屏、横屏、平板、大屏、分屏、多窗口、RTL、IME 遮挡。
- 输入状态：焦点失去、指针取消、手势取消、系统返回、Predictive Back、窗口焦点切换。
- 系统能力：动态色不可用、系统动画关闭、触觉关闭/不支持、系统字体缩放、高对比设置。

## 7. 推荐实施顺序（只列源码升级，不列测试源码计划）

1. 审计 Theme/Tokens/Haptic/Motion 与 Host 的单一责任边界。
2. 完成基础交互控件：Button、IconButton、Chip、ListItem、MenuItem、Checkbox/Radio/Switch 入口。
3. 完成菜单、工具栏、Overflow、Context Menu、Selection Toolbar。
4. 完成 Navigation Bar/Rail/Drawer/Tabs 与键盘/焦点行为。
5. 完成 Dialog/BottomSheet/Picker/Destructive Confirmation。
6. 完成 Progress/Task/Feedback/Tooltip/Notification/Empty/Error。
7. 完成 Palette/Search/Quick Actions/Forms/Settings/Inspector/ToolWindow。
8. 对所有 Template 做组合一致性清理，确保不重复实现状态逻辑。
9. 完成 Host 的终态结果反馈与生命周期接线。
10. 同步组件目录、README、统一源码地图和路线图。

## 8. 禁止的实现方式

- Demo/Preview-only/硬编码数据的组件代替生产实现。
- 为了视觉效果创建第二套不兼容组件 API。
- 把点击回调当成成功事件，或在组件与 Host 双重触发 haptic。
- 用颜色代替文字/语义状态；固定高度裁切 fontScale。
- 对 pointer move/scroll/progress 每帧触觉或分配重对象。
- 让 Core JVM 引用 Compose/Android UI。
- 无依据地宣称某控件已完整、无障碍合格或性能达标。
