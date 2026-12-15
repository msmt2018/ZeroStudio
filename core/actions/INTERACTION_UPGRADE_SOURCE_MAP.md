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


## 9. 2026-12-15 逐控件交互覆盖与实施地图补充

本节把规范条款落实到现有生产文件的逐项责任；“审计/升级”不代表必须新建同名文件。

### 9.1 单控件行为责任矩阵

| 现有生产文件 | 必须落实的状态/输入 | 交互边界与完成条件 |
|---|---|---|
| `components/ActionButton.kt` | enabled、loading、pressed、focus、hover、真实 toggle、成功/失败投影 | 普通命令不得错误暴露 toggle semantics；IconButton 独立满足 48dp；尺寸不因 loading 改变；重复提交被拒绝 |
| `components/ActionChip.kt`、`ActionSegmentedControl.kt` | selected、disabled、single/multi selection、键盘 | 仅真实状态变化触发 Toggle/Segment 反馈；无重复点击反馈；选择模型与 ActionState 一致 |
| `components/ActionListItem.kt`、`ActionMenuItem.kt`、`ActionSubmenuItem.kt` | selected/checked/disabledReason/focus/hover | 主操作与 trailing action hit region 不重叠；父子菜单焦点与关闭行为确定 |
| `components/ActionDropdownMenu.kt`、`ActionContextMenu.kt`、`ActionOverflowMenu.kt` | anchor、window edge、right-click、long-press、Escape/Back | 菜单项键盘可达；关闭/执行不双派发；菜单层级有界；焦点返回触发控件 |
| `components/ActionToolbar.kt`、`ActionAdaptiveToolbar.kt`、`ActionToolbarLayoutPlanner.kt` | compact/expanded、窗口变化、优先级、overflow | primary action 稳定可见；宽度变化不抖动；overflow 顺序确定；键盘/D-pad 顺序与视觉顺序一致 |
| `components/ActionSelectionToolbar.kt`、`DispatchedActionSelectionToolbar.kt` | selection revision、编辑器滚动、IME、鼠标/触控锚点 | 选择失效后不执行；悬浮位置避让系统 inset；同一意图仅派发一次 |
| `components/ActionNavigationBar.kt`、`ActionNavigationRail.kt`、`ActionNavigationDrawer.kt`、`ActionNavigationTabs.kt` | host adaptive mode、selected、Back、focus | 导航状态只归 Host；重复选中 no-op；focus restoration 与窗口形态切换稳定 |
| `components/ActionDialog.kt`、`ActionDialogPicker.kt`、`ActionDestructiveConfirmationDialog.kt` | confirm/cancel/pending、外部 Back、process/host recreation | 确认仅在一次性确认边界执行；取消不冒充失败；危险操作在确认前不执行 |
| `components/ActionBottomSheet.kt`、`ActionBottomSheetActions.kt` | drag threshold、partial/expanded/hidden、predictive Back | Host 持有跨重组状态；拖动关闭与系统 Back 不双重 pop；关闭动画不重复提交 |
| `components/ActionProgressIndicator.kt`、`ActionProgressItem.kt`、`ActionTaskAggregateSummary.kt`、`templates/panels/TaskProgressPanel.kt` | indeterminate、partial、cancelled、failure、aggregate | 100% 不自动推断 Success；未知子任务进度不伪造百分比；过滤不改变 aggregate denominator |
| `components/ActionTooltip.kt`、`ActionFeedbackGlyph.kt`、`ActionFeedbackMenuItem.kt` | hover/focus/accessible description/reduced motion | Tooltip 仅补充语义；反馈颜色与图标共同表达；动画可中断 |
| `components/ActionCommandPalette.kt`、`ActionQuickActions.kt`、`ActionSearchResults.kt`、`ActionRecentItems.kt` | IME Search、空/加载/错误、键盘、结果限量 | 仅 dispatch 当前可交互结果；结果稳定排序；搜索上下文变化使旧结果失效 |
| `components/ActionForm.kt`、`ActionFilterPanel.kt`、`ActionSettingsCategory.kt`、`ActionSettingsDetail.kt` | dirty/validation/saving/saved/error/offline | 保存由 Host/Gateway 完成；重复提交保护；字段错误关联语义；离开页面前处理未保存状态 |
| `components/ActionPropertiesInspector.kt`、`ActionCommandDetails.kt`、`ActionSideInspector.kt`、`ActionSplitPane.kt`、`ActionToolWindow.kt` | resize/collapse/focus/selection/context | 分栏拖动有边界；状态按 Host/Entry 隔离；折叠/展开可恢复 |
| `components/ActionNotificationCenter.kt`、`ActionMessageCard.kt`、`ActionContentStatePanel.kt` | unread、dismiss intent、empty/error/permission/offline/read-only | renderer 不管理持久化/保留期限/导航；dismiss 只发送稳定 ID；恢复操作显式提供 |

### 9.2 共享交互策略文件地图

现有：
- `interaction/ActionHapticFeedback.kt`：语义事件、策略、平台适配与节流。
- `interaction/ActionMotion.kt`：共享 Motion tokens 和受控按压视觉反馈。
- `theme/ActionTheme.kt`：Theme 与 host-scoped policy composition locals。

按真实消费者审计后，允许扩展或新增：
- `interaction/ActionFocusPolicy.kt`：焦点组、进入/返回焦点、焦点恢复优先级；不另造 Focus framework。
- `interaction/ActionGesturePolicy.kt`：长按/拖动/阈值/取消/冲突仲裁；复用 Foundation/Compose 手势识别。
- `interaction/ActionInteractionSemantics.kt`：跨组件复用的 role/selected/checked/progress/error/disabledReason 语义辅助。
- `host/ActionOutcomeObserver.kt`：只在确实没有统一结果观察者时建立唯一 Success/Failure/Partial/Cancelled 语义边界。
- `host/ActionFocusRestoration.kt`：只在当前 Host 无法表达跨 Dialog/Menu/Navigation 的焦点回归时新增。

每个新增文件必须有至少两个真实消费者或一个明确不可拆分的所有权职责；不能为目录完整性建空壳。

### 9.3 逐场景交互失败矩阵

必须对下列真实状态定义可预测行为：空列表/空菜单、全部隐藏、全部禁用、Provider 延迟注册/卸载、Context revision 变化、权限撤销、离线、文件删除、项目关闭、执行中页面离开、重复点击、任务取消、部分成功、结果晚到、焦点丢失、IME 弹出、窗口尺寸变化、RTL、极端 fontScale、系统动画关闭、无触觉硬件、鼠标右键、键盘 Escape 与编辑器文本输入冲突。

### 9.4 实施批次边界

1. Theme/Token/Policy 统一与 Button/Chip/ListItem。
2. Menu/Context/Overflow/Selection Toolbar 与 Toolbar adaptive overflow。
3. Navigation surfaces 与 Host focus/Back 协议。
4. Dialog/Sheet/Picker/Destructive confirmation 生命周期。
5. Command Palette/Search/Quick Actions/Shortcut 输入。
6. Progress/Task/Feedback/Tooltip/Notification/Content state。
7. Forms/Settings/Inspector/ToolWindow/Responsive panels。
8. Catalog、README、总地图和路线图同步。

本节只定义生产源码责任；测试源码地图、测试类路径和测试实现均保持延后。


## 10. 2026-12-15 production adoption — primary/trailing hit regions and focus groups

Production files updated in the first interaction-upgrade slice:
- `components/ActionListItem.kt`: the row's primary action is now an independent Material Surface hit region; the trailing slot is outside that click target and receives a minimum 48dp region. Progress is treated as busy to prevent repeated dispatch. Checkbox/switch/radio semantics are emitted only for matching presentation kinds; disabled reason and pending progress are exposed as state descriptions.
- `components/ActionToolbar.kt`: the horizontal action collection is a Compose focus group, preserving deterministic traversal as toolbar children change.
- `components/ActionAdaptiveToolbar.kt`: the adaptive primary/overflow row is a focus group.
- `components/ActionDropdownMenu.kt`: the popup menu content is grouped for focus traversal.
- `components/ActionContextMenu.kt`: the anchored content/menu host is grouped for focus traversal.

These changes do not complete all interaction requirements. Focus return, predictive Back, right-click/long-press ownership, adaptive overflow priority behavior, TalkBack/device evidence and lifecycle restoration remain open. No test source was changed in this batch.


## 10. 2026-12-15 交互状态一致性增量 — Action busy / progress 语义

本批修正了一个跨控件状态契约缺口：此前 `ActionState.isInteractable` 只排除 `loading`，未排除 `progress != null`，导致部分确定进度 Action 仍可重复派发；部分 Chip/Menu/Progress renderer 也未将确定进度统一呈现为忙碌状态。

- Core `ActionState.isBusy` 统一定义 `loading || progress != null`；`isInteractable` 统一要求非 busy。
- Button、Chip、Menu Item、List Item、Progress Item、Status Item 统一消费 Core busy 状态；忙碌状态暴露进度语义，禁用状态优先暴露 disabledReason。
- Progress Item 在任何 loading/progress 状态下都不再把主行作为重复派发入口；取消仍是独立的 Host callback。
- Chip 同时支持不确定与确定进度指示器；IconButton 不重复叠加父级 contentDescription 与图标子节点描述。
- 这是状态语义修复批次，不代表焦点回归、键鼠/无障碍设备验收或 Phase 7 完成。测试源码仍按用户门禁暂缓。


## 11. Navigation selection/focus interaction closure — 2026-12-15

### Production files

| File | Responsibility |
|---|---|
| `components/ActionNavigationBar.kt` | Bottom navigation skips dispatch when the already-selected destination is activated again; establishes a local focus group. |
| `components/ActionNavigationRail.kt` | Rail rechecks the resolved effective state at callback time and skips re-dispatch for the current destination; establishes a local focus group. |
| `components/ActionNavigationDrawer.kt` | Drawer selection is idempotent for the currently checked destination; the scrollable navigation content is a focus group. |
| `components/ActionNavigationTabs.kt` | Both visible tabs and overflow destinations avoid redundant activation of the current destination; the composite row is a focus group. |

This implements the design-system rule that activating the already-selected navigation item does not emit another selection action. It does not define pop-to-top/reselect behavior; that would require an explicit, separate host navigation policy and must not be inferred by the renderer. Focus grouping provides traversal boundaries only; host-level focus entry/return, predictive Back, and restoration remain outstanding.


## 12. Nested submenu disclosure semantics — 2026-12-15

- `ActionSubmenuItem.kt` now exposes its host-controlled `expanded` state through `stateDescription` (`Expanded` / `Collapsed`) while preserving disabled-reason precedence.
- `ActionDropdownMenu.kt` passes the exact transient expansion state already owned by its keyed submenu set; no duplicate submenu state machine or second owner was introduced.
- This closes the accessibility-state projection gap for nested menu disclosure. Keyboard arrow-key policy, cascading placement, focus transfer into nested content and focus restoration on collapse remain separate menu-host work; this change does not claim those behaviors are complete.


## 13. Adaptive toolbar allocation and surface projection hardening — 2026-12-15

### Production files

| File | Responsibility |
|---|---|
| `compose/.../components/ActionToolbar.kt` | Filters actions by the requested surface while recursively flattening the tree, then inserts group separators only when that group has at least one eligible visible action. This prevents hidden/out-of-surface-only groups from leaving orphan separators. |
| `compose/.../components/ActionToolbarLayoutPlanner.kt` | Performs width, spacing, budget and allocation arithmetic in checked `Long` values; converts to public pixel `Int` fields only after explicit range validation. |
| `compose/.../components/ActionAdaptiveToolbar.kt` | Guarantees a positive pixel width for the overflow trigger after density rounding, consistent with the planner's positive-width contract. |

### Covered production edge cases

- A group whose descendants are all invisible or do not belong to the requested toolbar surface contributes neither actions nor separators.
- Nested groups/submenus preserve action source order and inherited disabled state while separator normalization occurs after surface filtering.
- Extreme valid pixel widths cannot silently wrap during mandatory-width calculation, overflow-budget subtraction, or final allocation; unsupported public result widths fail explicitly.
- A positive sub-pixel overflow-trigger width cannot round to zero and violate the planner precondition.

This is a production algorithm/renderer correction, not a change to host measurement ownership or action priority policy. The host still supplies complete rendered footprints and semantic priorities. No test source was added; the existing test-source gate remains in force.
