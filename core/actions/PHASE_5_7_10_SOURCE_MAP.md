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
- `core/actions/INTERACTION_UPGRADE_SOURCE_MAP.md`：交互升级源码地图。
- `core/actions/PHASE_5_7_10_DEVELOPMENT_PLAN.md`：Phase 5/7/8/9/10 开发计划。
- `core/actions/PHASE_5_7_10_SOURCE_MAP.md`：对应阶段源码地图。
- `core/actions/UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md`：稳定架构契约。
- `core/actions/UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md`：全量现有/目标源码索引，需在计划完成后同步新增地图链接。
- `core/actions/UNIFIED_ACTION_SYSTEM_ROADMAP.md`：阶段状态与门槛，需在计划完成后同步引用和状态。
