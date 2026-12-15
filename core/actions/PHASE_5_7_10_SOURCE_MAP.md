# Unified Actions — Phase 5 / 7 / 8 / 9 / 10 源码文件地图

> 本地图区分 **现有源码**、**计划新增源码**、**待确认迁移源码**、**计划删除源码**。计划路径不是现存文件，不得据此声称功能已实现。  
> 对应实施计划：[PHASE_5_7_10_DEVELOPMENT_PLAN.md](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)。  
> 测试源码地图与测试源码路径本轮不规划；待所有开发计划和源码地图完成后另行开展。

## 1. 分层与模块依赖地图

目标依赖方向：

`feature providers → actions:core`
`actions:compose → actions:core`
`actions:host-android → actions:core`
`app/feature host → actions:compose + actions:host-android + feature providers`

禁止：
- Core → Android/Compose/View/Activity/Fragment。
- Compose Renderer → Feature Handler/TaskOwner/Activity。
- Provider → Compose State/View。
- Legacy API → 新 API 长期包装桥。

Android Host 如经项目模块结构确认可以放在现有 Android Host 所属模块，不强制新建 Gradle 模块；只有依赖边界确实无法维持时才新增模块。文件路径以当前 package 组织为目标，不代表本轮必须拆 Gradle。

## 2. Phase 5 — Navigation / Host

### 2.1 当前 Core 契约（已存在）

根目录：`core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/navigation/`

| 文件 | 责任 | 状态 |
|---|---|---|
| `DestinationDefinition.kt` | Destination identity、类型化参数与恢复策略 | 现有 |
| `DestinationRegistry.kt` | Destination 注册/查询/注销 | 现有 |
| `NavigationRequest.kt` | 导航请求、参数和启动模式 | 现有 |
| `NavigationHost.kt` | Host/Entry/Snapshot/Host Registry 契约 | 现有 |
| `ScreenNavigator.kt` | BackStack、导航事务与恢复模型 | 现有 |

### 2.2 计划新增：Host 契约补全（仅在现有契约确有缺口时）

根目录：`.../actions/core/navigation/`

| 计划文件 | 责任 |
|---|---|
| `NavigationResultContract.kt` | 单次结果通道、结果类型、消费/失效语义 |
| `NavigationBackEvent.kt` | Back/ Predictive Back 进度与提交/取消语义（若现有 API 不足） |
| `NavigationRestoreSnapshot.kt` | Host/Entry/BackStack 的可序列化恢复快照（若现有 Snapshot 不足） |
| `NavigationHostCapabilities.kt` | Host 支持的 Destination/Presentation/Back/Result 能力（若现有契约不含） |
| `NavigationEntryOwner.kt` | Entry 级 Owner 边界，不暴露平台对象 |
| `NavigationHostFailure.kt` | Host 缺失、目标失效、参数错误、恢复失败等可判别错误 |

不得重复创建已存在的 Destination/Request/Host/Snapshot 类型；先对现有文件做 API gap audit。

### 2.3 计划新增：Android Host Adapter

建议放置在当前实际 Android Host 模块；若使用独立模块，候选 package 为 `com.zerostudio.idea.actions.host.android`。

| 计划文件 | 责任 |
|---|---|
| `AndroidActionHostRegistry.kt` | Android Host 注册、选择、优先级、能力匹配和注销 |
| `ActivityNavigationHostAdapter.kt` | Activity/Intent/任务栈适配 |
| `FragmentNavigationHostAdapter.kt` | Fragment transaction 与 viewLifecycleOwner 生命周期适配 |
| `ViewNavigationHostAdapter.kt` | 传统 View 容器与 Compose 嵌入边界 |
| `AndroidNavigationResultBridge.kt` | Activity/Fragment Result API 到 Core 结果契约 |
| `AndroidSavedStateBridge.kt` | SavedStateRegistry 与 Core restore snapshot |
| `AndroidBackDispatcherBridge.kt` | OnBackPressed/Predictive Back 统一桥接 |
| `AndroidHostLifecycleBinding.kt` | Host/Entry 生命周期订阅、取消与清理 |
| `AndroidNavigationErrorMapper.kt` | Android 异常/拒绝/资源失效转换 |

### 2.4 计划新增：Compose Host

建议 package：`com.zerostudio.idea.actions.compose.navigation` 或现有 `compose/host` 扩展。

| 计划文件 | 责任 |
|---|---|
| `ComposeScreenFactory.kt` | Destination 到 Composable screen factory |
| `ComposeScreenEntry.kt` | 稳定 Entry identity 与呈现元数据 |
| `ComposeScreenHost.kt` | Entry 渲染、切换、销毁与恢复 |
| `ComposeEntryOwners.kt` | LifecycleOwner/SavedStateRegistryOwner/ViewModelStoreOwner 桥接 |
| `ComposeNavigationResultEffect.kt` | 结果一次性消费，不在重组期间重复派发 |
| `ComposePredictiveBackHandler.kt` | Predictive Back 进度、取消、提交 |
| `ComposeOverlayHost.kt` | Dialog/Sheet/SidePanel/Embedded Host 编排（按实际现有能力复用） |

### 2.5 现有调用方迁移入口（待逐文件确认）

| 当前路径 | 当前职责/风险 | 迁移目标 |
|---|---|---|
| `core/app/src/main/java/com/zerostudio/idea/fragments/sidebar/EditorSidebarFragment.kt` | 旧 Fragment 页面 Host | 新 Navigation Host/Compose Entry 或受控 Hybrid Host |
| `core/app/src/main/java/com/zerostudio/idea/utils/EditorSidebarActions.kt` | Sidebar Action 注册 | Navigation Provider + DestinationRegistry |
| `core/app/src/main/java/com/zerostudio/idea/handlers/EditorActivityLifecyclerObserver.kt` | Activity 生命周期注册动作 | Application/Project/Editor/Window scope Provider lifecycle |
| 当前应用 Navigation/NavHost/Fragment transaction 入口 | 现有主导航栈，必须先全仓定位 | Adapter 复用，不新增竞争栈 |
| Settings/Project/Editor/Terminal 页面入口 | 页面级导航 | DestinationDefinition + Host adapter |

## 3. Phase 7 — Compose Material 3 Renderer / Interaction

根目录：`core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/`

### 3.1 已存在的基础文件（升级而非重建）

| 现有路径 | 职责 |
|---|---|
| `theme/ActionTheme.kt` | ActionTheme/MaterialTheme token 映射 |
| `interaction/ActionHapticFeedback.kt` | 语义触觉策略与事件 |
| `interaction/ActionMotion.kt` | Motion tokens 与按压反馈 |
| `components/ActionButton.kt` | Button/IconButton |
| `components/ActionChip.kt` | Chip |
| `components/ActionListItem.kt` | List item |
| `components/ActionMenuItem.kt`、`ActionSubmenuItem.kt` | 菜单项/子菜单项 |
| `components/ActionToolbar.kt`、`ActionAdaptiveToolbar.kt`、`ActionToolbarLayoutPlanner.kt` | 工具栏与溢出规划 |
| `components/ActionDropdownMenu.kt`、`ActionContextMenu.kt`、`ActionOverflowMenu.kt` | 菜单 |
| `components/ActionSelectionToolbar.kt`、`DispatchedActionSelectionToolbar.kt` | 选择工具栏 |
| `components/ActionNavigationBar.kt`、`ActionNavigationRail.kt`、`ActionNavigationDrawer.kt`、`ActionNavigationTabs.kt` | 导航控件 |
| `components/ActionSegmentedControl.kt` | Segmented Control |
| `components/ActionDialog.kt`、`ActionDialogPicker.kt`、`ActionDestructiveConfirmationDialog.kt` | Dialog/Picker/危险操作确认 |
| `components/ActionBottomSheet.kt`、`ActionBottomSheetActions.kt` | Sheet |
| `components/ActionProgressIndicator.kt`、`ActionProgressItem.kt`、`ActionTaskAggregateSummary.kt` | 任务/进度 |
| `components/ActionBadge.kt`、`ActionStatusIndicator.kt`、`ActionStatusItem.kt` | 状态/Badge |
| `components/ActionTooltip.kt`、`ActionFeedbackGlyph.kt`、`ActionFeedbackColors.kt`、`ActionFeedbackMenuItem.kt` | Tooltip/Feedback |
| `components/ActionCommandPalette.kt`、`ActionQuickActions.kt`、`ActionRecentItems.kt`、`ActionSearchResults.kt` | 命令入口/搜索 |
| `components/ActionContentStatePanel.kt`、`ActionMessageCard.kt`、`ActionNotificationCenter.kt` | 内容状态/通知 |
| `components/ActionForm.kt`、`ActionFilterPanel.kt`、`ActionSettingsCategory.kt`、`ActionSettingsDetail.kt` | 表单/过滤/设置 |
| `components/ActionCommandDetails.kt`、`ActionPanel.kt`、`ActionPropertiesInspector.kt`、`ActionSideInspector.kt`、`ActionSplitPane.kt`、`ActionToolWindow.kt` | 工具面板/检查器 |

### 3.2 已存在的模板文件

- `templates/forms/{StandardForm,DestructiveConfirmation,DialogPickerTemplate}.kt`
- `templates/menu/{ActionMenuTemplate,CheckboxMenu,CommandPaletteTemplate,ContextMenu,FloatingSelectionToolbarTemplate,GroupedMenu,IconTextMenu,MultiActionMenu,NavigationDrawerTemplate,NavigationRailTemplate,NavigationTabsTemplate,NestedMenu,QuickActionsTemplate,RadioMenu,StandardDropdownMenu,TaskQueueMenuTemplate}.kt`
- `templates/panels/{ActionPanelTemplate,BottomSheetActionsTemplate,CommandDetailsTemplate,FilterPanelTemplate,PropertiesInspectorTemplate,RecentItemsTemplate,SearchResultsTemplate,SelectionManagerTemplate,SideInspectorTemplate,SplitPaneTemplate,TaskAggregateSummaryTemplate,TaskProgressPanel,ToolWindowTemplate}.kt`
- `templates/settings/{SettingsCategoryTemplate,SettingsDetailTemplate}.kt`
- `templates/state/{ActionContentStateTemplates,ActionMessageTemplate,ActionStatusTemplate,NotificationCenterTemplate}.kt`

### 3.3 计划新增或扩展的正式生产源码

以下文件只在审计确认没有可复用实现时新增；能在现有组件中实现的，优先扩展现有文件。

| 计划文件/扩展点 | 责任 |
|---|---|
| `interaction/ActionInteractionDefaults.kt` | 统一 InteractionSource/Indication/StateLayer 默认策略 |
| `interaction/ActionAccessibilitySemantics.kt` | 共用语义状态、错误/禁用原因、操作标签 |
| `interaction/ActionReducedMotion.kt` | 系统动画缩放与 reduced-motion 桥接 |
| `interaction/ActionOutcomeFeedback.kt` | Host 唯一终态结果→Confirm/Reject/UI feedback 接口 |
| `components/ActionToggleControls.kt` | 若现有组件未覆盖，封装 Checkbox/Switch/Radio 统一契约 |
| `components/ActionSlider.kt` | 若无现有实现，连续/离散 Slider 与限频语义 |
| `components/ActionEmptyState.kt` | 统一空态与恢复操作 |
| `components/ActionErrorState.kt` | 统一错误/重试/详情状态 |
| `components/ActionLoadingState.kt` | 局部加载与防重复提交呈现 |
| `components/ActionResultState.kt` | Success/Failure/Partial/Cancelled 呈现 |
| `host/ActionOutcomeObserver.kt` | 统一观察终态结果，确保一次性触觉/通知 |
| `host/ActionHostLifecycleEffect.kt` | Host 生命周期与订阅安全绑定（若当前 Host 未覆盖） |

### 3.4 组件 API 与责任约束

- 所有新增组件接收不可变 UI model/StateFlow 投影，不直接读取 Registry 内部 MutableMap。
- callbacks 只表达用户意图；异步结果从 Task/Result state 回流。
- 每个组件必须有明确 contentDescription/semantics 和焦点策略。
- 自定义点击区域不覆盖嵌套按钮；主次操作区域互不重叠。
- 组件动画使用共享 token；reduced motion 可立即切换到静态状态。
- Haptic provider 可注入/关闭；无硬件能力时静默降级。
- 模板不拥有 ActionDispatcher，不直接调用业务 Handler。

## 4. Phase 8 — Feature Provider Migration

### 4.1 当前已有 Editor Provider 源码

| 现有路径 | 职责 |
|---|---|
| `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProvider.kt` | Copy/Cut/Paste 定义与 Gateway 调用 |
| `.../feature/editor/EditorSelectionActionProvider.kt` | 选择相关动作 |
| `.../feature/editor/EditorHistoryActionProvider.kt` | Undo/Redo/History（以实际定义为准） |
| `.../feature/editor/EditorActionTrees.kt` | Editor ActionTree 组织 |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt` | Editor Runtime composition root |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSessionHandle.kt` | Session 生命周期句柄 |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSessionContextResolver.kt` | 共享 Context resolver |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorSessionSelectionGateway.kt` | Selection gateway |
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorSessionClipboardGateway.kt` | Clipboard gateway |
| `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/clipboard/AndroidEditorClipboardPort.kt` | Android clipboard port |
| `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSurfaceHost.kt` | 当前 Android Editor Action surface host；待接入 Runtime/Tree/Compose Renderer 的完整生命周期与上下文供应 |

### 4.2 计划新增的 Provider 目录结构

建议统一以 feature 域组织，禁止把所有业务实现堆入单一文件：

`core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/`

- `editor/`：EditorActionProvider、EditorActionTrees、Selection/Cursor/Edit/Clipboard/Find/Replace/History/ReadOnly Provider。
- `lsp/`：CodeActionProvider、QuickFixProvider、RefactorProvider、FormatProvider、SymbolNavigationProvider。
- `filetree/`：FileTreeActionProvider、FileOperationGateway、FileTreeActionTrees。
- `project/`：ProjectActionProvider、ProjectLifecycleProvider、ProjectActionTrees。
- `tabs/`：FileTabActionProvider、TabLifecycleGateway。
- `sidebar/`：SidebarNavigationProvider、SidebarDestinationDefinitions。
- `terminal/`：TerminalActionProvider、TerminalSessionGateway、TerminalActionTrees。
- `build/`：BuildActionProvider、BuildTaskGateway、BuildActionTrees。
- `debugger/`：DebuggerActionProvider、DebugSessionGateway、DebuggerActionTrees。
- `git/`：GitActionProvider、GitRepositoryGateway、GitActionTrees。
- `designer/`：DesignerActionProvider、DesignDocumentGateway、DesignerActionTrees。
- `markdown/`：MarkdownActionProvider、PreviewGateway、MarkdownActionTrees。
- `ai/`：AiActionProvider、AiRequestGateway、AiActionTrees。
- `extensions/`：ExtensionActionProvider、ExtensionLifecycleGateway、ExtensionActionTrees。

### 4.3 Android/Feature Gateway 目录

平台相关接口实现放到实际拥有资源的模块，而不是 Core：
- Editor：EditorSession、Sora widget、ClipboardManager、DocumentSnapshot 的桥接。
- File/Project：SAF/DocumentFile/文件系统权限、Project model、外部文件变更监听。
- Terminal：PTY/process/session、环境和工作目录。
- Build：Gradle task、构建日志、任务取消。
- Debugger：调试会话、断点、变量和进程生命周期。
- Git：认证凭据、安全存储、仓库状态和网络。
- Designer：设计文档、布局模型、预览进程。
- Markdown/AI：渲染、网络、配额、请求取消与内容版本。
- Extensions：加载器、权限、版本和隔离边界。

每个 Gateway 需有稳定的 request/result model、权限/资源检查和生命周期关闭机制；不得把 Android Context 或 UI 对象传入 Core。

## 5. Phase 9 — Legacy Retirement

### 5.1 计划删除的旧源码（先迁移、后删除）

旧模块根目录：`core/actions/src/main/java/com/zerostudio/idea/actions/`。

| 旧文件/文件族 | 退休条件 | 目标替代 |
|---|---|---|
| `ActionItem.kt` | 所有旧 ActionItem 调用已直接迁移 | ActionDefinition + ActionHandler |
| `ActionData.java` | 所有上下文访问改为 typed ActionContext/Gateway | ActionContext/ActionParameters |
| `ActionMenu.kt` | 所有菜单树改为 ActionTree | ActionTreeDefinition/Resolver |
| `ActionStyle.kt` | 所有样式消费改为 Presentation Tokens | ActionPresentationTokens |
| `ActionsRegistry.kt`、`internal/DefaultActionsRegistry.kt` | 所有注册/查找/监听/执行改用新 Runtime | ActionRuntime/ActionRegistry/ProviderRegistry |
| `FillMenuParams.kt`、`OnActionClickListener.kt` | Menu 填充和点击链全部迁移 | ActionQuery/Renderer/ActionInvoker |
| `SidebarActionItem.kt` | Sidebar 导航迁移到 Destination/Provider | Navigation Provider |
| `EditorActionItem.kt` | Editor Provider 全部落地 | Editor Feature Provider |
| `actionUtils.kt` | 所有调用者改用分层工具 | Core utilities + Host/Renderer adapters |
| `locations/CodeActionsMenu.kt` 等旧菜单族 | LSP/Editor Provider 与 ActionTree 覆盖全部行为 | Feature Provider + ActionTree |
| `core/app/.../utils/ActionMenuUtils.kt` | 所有调用者迁移 | ActionQuery + Compose menu surface |
| `core/app/.../handlers/FileTreeActionHandler.kt` | FileTree Provider 与 Host 接线完成 | FileTreeActionProvider |
| `core/app/.../actions/**` 旧 Action 子类/菜单注册 | 对应业务 Provider 全覆盖 | feature/** Providers |

具体旧文件必须在删除前从目标分支重新读取并做全仓引用确认；本表不是立即删除指令。

### 5.2 计划清理的构建/资源文件

- `core/actions/build.gradle.kts`：移除旧 Nav Fragment/UI、Sora、Material 等仅服务旧实现的依赖；保留由新 Host/Renderer 实际使用的依赖。
- `core/actions/src/main/AndroidManifest.xml`（若存在旧声明）：逐项确认消费者后清理。
- `core/actions/src/main/res/**`：移除旧菜单/图标/布局资源前确认没有跨模块引用。
- `consumer-rules.pro`、`proguard-rules.pro`：按新公开 API 和反射/序列化消费者更新。
- Version Catalog：只清理无消费者的 alias；禁止仅凭名称猜测依赖可删除。
- README/ARCHITECTURE/ROADMAP/SOURCE_MAP：更新旧 API 移除与新接入方式。

## 6. Phase 10 — Hardening 源码责任地图

Phase 10 的正式实现文件应归属对应生产层，不建立一个巨型 Hardening 模块。

| 生产层 | 重点源码责任 |
|---|---|
| Core Registry/Provider | Registry/Provider 容量策略、原子快照、generation 失效、异常隔离、关闭 |
| Core Tree | Resolver 有界并发、动态分页、revision cache、过期结果丢弃、深度/节点限额 |
| Core Execution/Task | queue admission、公平性策略、取消/超时、活动任务容量、终态历史上限 |
| Core Context | 快照版本一致性、Long byte offset、Gateway 有界读取、会话隔离 |
| Core Navigation | Entry identity、BackStack restore、结果一次性投递、Host 失效 |
| Compose Renderer | 重组隔离、稳定 key、懒加载、动画中断、reduced motion、窗口适配 |
| Android Host | lifecycle 释放、SavedState、Window/IME/Back、平台版本差异 |
| Feature Gateways | 权限、资源变化、外部进程/网络失败、幂等与取消 |

若实际压力证据暴露明确瓶颈，再新增专用策略文件；不提前创建空的优化抽象或没有消费者的配置项。

## 7. 当前已有文档同步点

- `core/actions/INTERACTION_DESIGN_SYSTEM.md`：UX/UI 规范基准。
- `core/actions/INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md`：交互升级源码地图。
- `core/actions/PHASE_5_7_10_DEVELOPMENT_PLAN.md`：Phase 5/7/8/9/10 开发计划。
- `core/actions/PHASE_5_7_10_SOURCE_MAP.md`：对应阶段源码地图。
- `core/actions/UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md`：稳定架构契约。
- `core/actions/UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md`：全量现有/目标源码索引，需在计划完成后同步新增地图链接。
- `core/actions/UNIFIED_ACTION_SYSTEM_ROADMAP.md`：阶段状态与门槛，需在计划完成后同步引用和状态。


## 8. 2026-12-15 文件级地图补全与责任校正

本节为 Phase 5/7/8/9/10 增加可执行的文件级 owner 地图。所有路径分为 EXISTING、EXTEND、CONDITIONAL NEW、MIGRATE、RETIRE；规划路径必须在创建前通过目标分支 Git Tree/Gradle/API 核验。

### 8.1 Phase 5 — Host 文件级责任

**Core 已存在（复用，不重建）**
- `core/navigation/DestinationDefinition.kt`
- `core/navigation/DestinationRegistry.kt`
- `core/navigation/NavigationRequest.kt`
- `core/navigation/NavigationHost.kt`
- `core/navigation/ScreenNavigator.kt`

**Android Host — 归属当前实际应用 Host 模块；候选文件，不预先新建 Gradle module**
- `host/android/AndroidActionHostRegistry.kt`：Host capability、scope、优先级和 generation-safe registration。
- `host/android/ActivityNavigationHostAdapter.kt`：Intent、task、deep link、Activity result 与启动模式映射。
- `host/android/FragmentNavigationHostAdapter.kt`：FragmentManager/NavController/NavGraph 对接、viewLifecycleOwner 清理。
- `host/android/ViewNavigationHostAdapter.kt`：ViewGroup/ComposeView/FragmentContainer 嵌入。
- `host/android/AndroidSavedStateBridge.kt`：SavedStateRegistry 与可序列化恢复快照。
- `host/android/AndroidBackDispatcherBridge.kt`：OnBackPressed、Predictive Back、IME/Escape precedence。
- `host/android/AndroidNavigationResultBridge.kt`：Activity/Fragment result 一次性投递。
- `host/android/AndroidHostLifecycleBinding.kt`：Host/Entry/Owner close 顺序、subscription/task cleanup。
- `host/android/AndroidNavigationErrorMapper.kt`：权限拒绝、目标缺失、参数/restore 错误映射。

**Compose Host — 优先扩展现有 Compose Host binding**
- `compose/host/ComposeActionHost.kt`、`ComposeActionHostState.kt`：已有 Action Host binding，扩展而非平行创建。
- `compose/navigation/ComposeScreenFactory.kt`：Destination→Composable factory。
- `compose/navigation/ComposeScreenEntry.kt`：Entry identity、arguments、presentation。
- `compose/navigation/ComposeScreenHost.kt`：渲染、转场、Entry disposal。
- `compose/navigation/ComposeEntryOwners.kt`：Lifecycle/SavedState/ViewModelStore owners。
- `compose/navigation/ComposeNavigationResultEffect.kt`：一次性结果消费。
- `compose/navigation/ComposePredictiveBackHandler.kt`：progress/cancel/commit。
- `compose/navigation/ComposeOverlayHost.kt`：Dialog/Sheet/SidePanel/Embedded overlay。

以上 Compose navigation 文件只有在现有 Host/应用导航能力不足时新增；不得重复管理应用主 Back Stack。

### 8.2 Phase 7 — Renderer 与交互策略文件级责任

**现有生产文件（EXTEND）**
- `theme/ActionTheme.kt`
- `interaction/ActionHapticFeedback.kt`
- `interaction/ActionMotion.kt`
- `components/ActionButton.kt`、`ActionChip.kt`、`ActionListItem.kt`
- `components/ActionMenuItem.kt`、`ActionSubmenuItem.kt`、`ActionDropdownMenu.kt`、`ActionContextMenu.kt`、`ActionOverflowMenu.kt`
- `components/ActionToolbar.kt`、`ActionAdaptiveToolbar.kt`、`ActionToolbarLayoutPlanner.kt`
- `components/ActionSelectionToolbar.kt`、`DispatchedActionSelectionToolbar.kt`
- `components/ActionNavigationBar.kt`、`ActionNavigationRail.kt`、`ActionNavigationDrawer.kt`、`ActionNavigationTabs.kt`
- `components/ActionDialog.kt`、`ActionDialogPicker.kt`、`ActionDestructiveConfirmationDialog.kt`、`ActionBottomSheet.kt`
- `components/ActionProgressIndicator.kt`、`ActionProgressItem.kt`、`ActionTaskAggregateSummary.kt`、`ActionTooltip.kt`
- `components/ActionCommandPalette.kt`、`ActionQuickActions.kt`、`ActionSearchResults.kt`、`ActionRecentItems.kt`
- `components/ActionForm.kt`、`ActionFilterPanel.kt`、`ActionSettingsCategory.kt`、`ActionSettingsDetail.kt`
- `components/ActionPropertiesInspector.kt`、`ActionCommandDetails.kt`、`ActionSideInspector.kt`、`ActionSplitPane.kt`、`ActionToolWindow.kt`
- `components/ActionContentStatePanel.kt`、`ActionMessageCard.kt`、`ActionNotificationCenter.kt`
- `catalog/ActionComponentCatalog.kt`、`ActionTemplateCatalog.kt`、`MaterialComponentCatalog.kt`

**按消费者需求条件新增**
- `interaction/ActionFocusPolicy.kt`：Focus traversal/restore policy。
- `interaction/ActionGesturePolicy.kt`：gesture threshold/cancel/competing input policy。
- `interaction/ActionInteractionSemantics.kt`：共享语义状态 helper。
- `host/ActionOutcomeObserver.kt`：单一结果反馈观察边界。
- `host/ActionFocusRestoration.kt`：跨 menu/dialog/surface focus restore。
- `keyboard/ActionShortcutHandler.kt`、`ActionShortcutInvoker.kt`、`AndroidShortcutKeyMapper.kt`：检查焦点 scope、重复按键、Escape/IME 和 host invoker 生命周期；优先扩展现有文件。

不得为每个控件建立独立 Color/Haptic/Motion/Accessibility framework。

### 8.3 Phase 8 — Provider / Gateway 模块地图

**架构强制边界：Core feature package 只允许放平台无关的 ActionDefinition/Provider contract、ActionTree 和 typed gateway interface。真实 Android/Editor/Project/Terminal/Build/Debugger/Git 实现必须放在拥有该资源的 feature/runtime 模块，不能把所有业务实现塞进 `:core:actions:core`。**

| 域 | Core 定义/Tree（现有 feature package 内扩展） | 真实 Gateway owner（按当前模块审计后接线） | 必须处理的特殊情况 |
|---|---|---|---|
| Editor | `feature/editor/EditorSelectionActionProvider.kt`、`EditorTextClipboardActionProvider.kt`、`EditorHistoryActionProvider.kt`、`EditorActionTrees.kt` | `:editor-core:editor-runtime`；现有 `EditorActionRuntime.kt`、`EditorActionContextFactory.kt`、`EditorSessionSelectionGateway.kt`、`EditorSessionClipboardGateway.kt` | revision fencing、4MiB clipboard cap、read-only、stale selection、IME、session detach |
| LSP | `feature/lsp/*ActionProvider.kt`（definitions only） | 活跃 language/LSP runtime module | document version/diagnostic stale、server restart、capability unavailable |
| File/Tree | `feature/filetree/*ActionProvider.kt`、`FileTreeActionTrees.kt` | 当前 File/Project operation owner module | SAF permission、URI rename、external delete、partial file operation |
| Tabs | `feature/tabs/FileTabActionProvider.kt`、`FileTabActionTrees.kt` | Editor UI/session owner | dirty confirmation、reorder、pinned tabs、session close |
| Project/Sidebar | `feature/project/*ActionProvider.kt`、`feature/sidebar/*Provider.kt` | 当前 Project/Navigation host module | multi-project、project close、sync conflict、destination missing |
| Terminal | `feature/terminal/TerminalActionProvider.kt`、`TerminalActionTrees.kt` | active terminal session module | PTY/process exit、split/resize、working directory、dangerous command approval |
| Build | `feature/build/BuildActionProvider.kt`、`BuildActionTrees.kt` | active build/Gradle integration module | sync/build concurrency、daemon failure、partial task failure、cancel |
| Debugger | `feature/debugger/DebuggerActionProvider.kt`、`DebuggerActionTrees.kt` | active debugger/session module | process exit、breakpoint stale、paused/running transitions |
| Git | `feature/git/GitActionProvider.kt`、`GitActionTrees.kt` | PuppyGit-backed `:core:git` / app Git integration owner | auth expiry、offline、conflict、partial push/pull |
| Designer | `feature/designer/DesignerActionProvider.kt` | active designer module | design document revision、preview process failure |
| Markdown/Preview | `feature/markdown/MarkdownActionProvider.kt` | active Markdown/preview module | parse/render failure、external assets |
| AI | `feature/ai/AiActionProvider.kt` | existing `:core:chatai` Provider/session integration | privacy/context budget、quota、cancel、untrusted source |
| Extensions | `feature/extensions/ExtensionActionProvider.kt` | extension manager/runtime module | provider generation、permission、version mismatch、unload |

每个域还需登记稳定 Action IDs/groups/surfaces、Context schema/revision、state evaluator、typed request/result、owner/task policy、permissions、idempotency/concurrency、unavailable/stale/offline/partial/cancel/timeout/provider-unload 语义。表内 `*` 是候选拆分名，不是允许直接创建空文件的指令。

### 8.4 Phase 9 — 旧 API / 调用方 / 资源退休地图

**旧实现候选删除（确认实际存在与引用后处理）**
- `core/actions/src/main/java/com/zerostudio/idea/actions/ActionItem.kt`
- `ActionData.java`、`ActionMenu.kt`、`ActionStyle.kt`、`ActionsRegistry.kt`
- `EditorActionItem.kt`、`FillMenuParams.kt`、`OnActionClickListener.kt`、`SidebarActionItem.kt`、`actionUtils.kt`
- `internal/DefaultActionsRegistry.kt`、`locations/CodeActionsMenu.kt`

**直接迁移调用方集群**
- `core/app/.../utils/ActionMenuUtils.kt`
- `core/app/.../EditorSidebarActions.kt`、`EditorToolboxActions.kt`、`EditorActivityActions.kt`
- `core/app/.../handlers/FileTreeActionHandler.kt`
- `core/app/.../actions/code/**`、`cursor/**`、`editor/**`、`file/**`、`filetree/**`、`menu/**`、`sidebar/**`、`text/**`、`etc/**`

**构建/资源清理**
- `core/actions/build.gradle.kts`：只移除 legacy-only dependency；共享依赖迁移到实际 owner。
- `core/actions/src/main/AndroidManifest.xml`：只删除 legacy-only declarations。
- `core/actions/src/main/res/**`：菜单 XML、布局、drawable/string 逐个查 references。
- Version Catalog、consumer/proguard rules、旧 Fragment/menu resource、文档索引：以引用图为准。

删除顺序：caller 迁移 → 全仓引用扫描 → manifest/resource/dependency 扫描 → 旧源码删除 → legacy-only resource/test 删除。无兼容 facade/bridge。

### 8.5 Phase 10 — Hardening 生产代码责任地图（不含测试源码）

| 责任文件/现有扩展点 | 所属生产层 | 职责 |
|---|---|---|
| `core/registry/ActionRegistry.kt`、`ActionProviderRegistry.kt`（实际类名以源码为准） | Core Registry | generation-safe lifecycle、原子 snapshot、注册容量/异常边界 |
| `core/tree/ActionTreeResolver.kt`、缓存实现（实际类名以源码为准） | Core Tree | revision-keyed cache、动态组分页/限额、stale result fencing |
| `core/execution/ActionDispatcher.kt`、`ActionTaskRegistry.kt` | Core Execution | queue admission、active count、取消/超时/owner close、history bound |
| `core/context/ActionContext*.kt` | Core Context | immutable snapshot、revision consistency、Long byte offsets |
| `core/navigation/ScreenNavigator.kt`、`NavigationHost.kt` | Core Navigation | stack bounds、restore transaction、result delivery、Host invalidation |
| `compose/host/ComposeActionHost.kt` | Compose Host | snapshot collection、dispatch gate、resolution cancellation、host lifecycle |
| `compose/components/ActionToolbarLayoutPlanner.kt` | Renderer | bounded layout calculation、deterministic overflow、window resize |
| `compose/components/ActionCommandPalette.kt`、`ActionSearchResults.kt` | Renderer | bounded visible result count、stable key、IME and keyboard |
| `compose/interaction/ActionMotion.kt`、`ActionHapticFeedback.kt` | Renderer | interruptible/reduced motion、rate-limited semantic feedback |
| Feature Gateway owner modules | Integration | bounded IO, permission, retry/idempotency, external process/network failure |
| Host/Entry lifecycle binding | Android/Compose Host | subscriptions/tasks/snapshot leases release and restoration |

Hardening 不建立独立巨型模块。只有基线或 profiler 证明现有类职责无法承载时，才拆分新策略文件。测试源码、Benchmark source-set 与 instrumentation path 在 Maps/Plans Gate 完成后单独规划。

### 8.6 文件状态与批次

- EXISTING：当前分支 Git Tree 可证实。
- EXTEND：现有生产文件需补能力。
- CONDITIONAL NEW：先做 API gap audit，有真实消费者才创建。
- MIGRATE：真实调用方直接迁移到新 API。
- RETIRE：所有调用为零后删除。
- 每批 5–50 个有实质意义的文件；不能凑数；同一 PR #632 / branch。
- 所有测试源码计划和测试源码修改延后，当前只定义生产源码地图。


## 9. 2026-12-15 Phase 7 交互状态增量文件责任

本批新增/修正的正式生产文件：

| 文件 | 责任变化 |
|---|---|
| `core/actions/core/.../state/ActionState.kt` | 提供跨 Renderer 的 `isBusy` 语义；确定进度与 loading 一样阻止重复派发 |
| `compose/.../components/ActionButton.kt` | Button/IconButton 消费统一 busy 状态并提供忙碌/禁用状态描述 |
| `compose/.../components/ActionChip.kt` | Chip 的确定/不确定进度呈现与交互禁用一致 |
| `compose/.../components/ActionMenuItem.kt` | Menu row 的进度状态描述与 Core interactability 对齐 |
| `compose/.../components/ActionListItem.kt` | 列表行复用 Core busy 状态，不再自行重复定义 |
| `compose/.../components/ActionProgressItem.kt` | 进度主行不接受重复 Action dispatch；取消仍走独立回调 |
| `compose/.../components/ActionStatusItem.kt` | 忙碌状态优先向辅助技术说明当前进度 |

此增量属于 Phase 7 交互基础状态一致性修复；后续仍须逐控件完成焦点进入/返回、键鼠/D-pad、窗口适配、Reduced Motion、触觉事件所有权和精确 HEAD CI/设备验收。未新增测试源码。


## 10. Phase 7 navigation renderer interaction delta — 2026-12-15

| Production file | Change / responsibility | Remaining host boundary |
|---|---|---|
| `compose/.../components/ActionNavigationBar.kt` | Prevents duplicate dispatch when the checked destination is activated again; local focus group. | Navigation request/result, Back stack and focus restoration remain host-owned. |
| `compose/.../components/ActionNavigationRail.kt` | Rechecks effective state before dispatch and makes current-destination activation a no-op; local focus group. | Host chooses Rail/Bar/Drawer by window class and owns destination state. |
| `compose/.../components/ActionNavigationDrawer.kt` | Current checked destination does not re-dispatch; scrollable drawer entries form a focus group. | Drawer dismissal and Back/predictive Back remain controlled by host DrawerState/NavigationHost. |
| `compose/.../components/ActionNavigationTabs.kt` | Current destination is not re-dispatched from either Tab or overflow menu; composite focus group. | Host retains selected destination, restoration and typed navigation results. |

The source change closes a renderer-level reselect rule only. It is not evidence that Activity/Fragment/Compose Host migration or keyboard/D-pad focus restoration is complete.


## 11. Phase 7 nested menu disclosure state mapping — 2026-12-15

| File | Responsibility |
|---|---|
| `compose/.../components/ActionSubmenuItem.kt` | Projects the controlled expanded/collapsed state into accessibility `stateDescription`, without overriding a concrete disabled reason. |
| `compose/.../components/ActionDropdownMenu.kt` | Supplies the exact keyed transient expansion state to the submenu row; remains the sole owner of renderer-local submenu expansion. |

The current menu remains an inline nested projection. Cascading popup geometry, directional keyboard navigation, focus transfer/restoration and Escape/Back dismissal arbitration are not implemented by this delta and remain in the Phase 7/Host plan.


## 12. Phase 7 adaptive toolbar projection and allocation hardening — 2026-12-15

| Production file | Responsibility |
|---|---|
| `compose/.../components/ActionToolbar.kt` | Applies surface visibility during recursive flattening; emits separators only around groups with eligible visible descendants. |
| `compose/.../components/ActionToolbarLayoutPlanner.kt` | Uses checked Long arithmetic for item widths, spacing, primary budget and final allocation; validates conversion to the public Int-pixel result model. |
| `compose/.../components/ActionAdaptiveToolbar.kt` | Clamps a positive Dp overflow-trigger width to at least one pixel after density rounding. |

The allocator continues to preserve mandatory primary actions and source order for equal priorities. When mandatory actions cannot fit, the primary surface remains scrollable rather than silently dropping required actions. This delta does not change the host-supplied measurement/priority contract, and it does not claim responsive-device or keyboard-focus acceptance. No test source was modified.


## 2026-12-15 — 精确 Git Tree 文件归属与缺口校正

本节基于 PR #632 HEAD `c704a7874b300f24a29d6025a108ff369f97bd3` 的递归 Git Tree 核对。路径为已存在源码时明确标注 EXISTING；其余为缺口，不得作为已实现能力。

### Phase 5 — Navigation Host：Core 已有，真实平台 Navigation Host 尚未出现

**EXISTING — Core navigation contracts**
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/navigation/DestinationDefinition.kt`
- `.../DestinationRegistry.kt`
- `.../NavigationRequest.kt`
- `.../NavigationHost.kt`
- `.../ScreenNavigator.kt`

**EXISTING — Renderer Action surfaces（不是 Screen Navigation Host）**
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionNavigationBar.kt`
- `.../ActionNavigationRail.kt`
- `.../ActionNavigationDrawer.kt`
- `.../ActionNavigationTabs.kt`

这些组件表达 ActionTree 中的导航项选择/分组，不负责 ScreenEntry、BackStack、Activity/Fragment transaction 或 SavedState。不得把它们视为 Phase 5 Host 已完成。

**CONDITIONAL NEW — 在真实 app Host 审计后决定**
- Activity/Fragment/View Host adapter、SavedState bridge、Back/Predictive Back bridge、result bridge、Compose Screen Entry/Owner bridge、Dialog/Sheet/External destination host。
- 不预先假定独立 `:core:actions:host-android` Gradle 模块；优先落在真实资源和生命周期 owner 所属模块。

**MIGRATE — 真实现有应用导航**
- `core/git/src/main/java/com/zerostudio/idea/git/screen/AppScreenNavigator.kt` 是 Git 子应用的现有导航入口，需要先读取其路由模型与生命周期，再决定渐进适配。
- 全仓 Activity/Fragment/NavHost/Compose route 入口需按应用模块逐个建立 caller 清单；不得仅凭类名推断所有导航都应迁移到一个全局栈。

### Phase 8 — Editor 已有的真实垂直切片源码

**EXISTING — Core Providers/Trees**
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProvider.kt`
- `.../EditorSelectionActionProvider.kt`
- `.../EditorHistoryActionProvider.kt`
- `.../EditorActionTrees.kt`

**EXISTING — Runtime/Gateway**
- `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt`
- `.../EditorActionSessionHandle.kt`
- `.../EditorActionSessionContextResolver.kt`
- `.../EditorActionContextFactory.kt`
- `.../EditorSessionSelectionGateway.kt`
- `.../EditorSessionClipboardGateway.kt`
- `.../EditorSessionHistoryGateway.kt`
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/AndroidEditorActionRuntimeFactory.kt`
- `.../EditorActionSurfaceHost.kt`
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/clipboard/AndroidEditorClipboardPort.kt`
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/host/ComposeActionHost.kt`
- `.../ComposeActionHostState.kt`

**REMAINING — Phase 8 integration gaps**
- 真实 EditorEngine/EditorSession owner 尚未证明已在活动编辑器页面中创建/关闭 Runtime 并 attach session。
- 活动 Editor 页面是否订阅 Ready/Loading/Failed/Detached context 并把实际 ActionTree/Invoker 绑定到 renderer，仍需逐个页面验证；`EditorActionSurfaceHost` 的存在不等于所有编辑器 surface 已挂载。
- LSP、FileTree、Project、Tabs、Sidebar、Terminal、Build、Debugger、Git、Designer、Markdown、AI、Extensions 的 Provider/Gateway 仍按域逐项迁移；不得一次性注册没有真实 Gateway 的空 Provider。

### Phase 9 / 10 文件状态

- Phase 9：旧 `ActionItem` / `ActionData` / `ActionsRegistry` / `ActionMenu` 与旧 caller 仍须逐项做引用图；本阶段未授权删除。迁移顺序为 caller → resource/manifest/dependency → legacy source。
- Phase 10：只扩展 Core Registry/Tree/Execution/Context/Navigation、Renderer 和实际 Gateway owner 的现有生产文件；没有性能证据时不新建空的优化层。
- 本次 Git Tree 审计未将测试路径列入本阶段新增计划；测试源码仍冻结。
