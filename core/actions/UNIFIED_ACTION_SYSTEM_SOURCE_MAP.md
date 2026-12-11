# Unified Action System — 源码文件地图

> 本文区分当前仓库已检索到的文件与目标架构建议新增文件。目标路径是设计建议，不代表这些文件已存在。

## 1. 当前模块入口

基线说明：旧 Actions 调用图以 `main` 为迁移前基线；新 Core/Compose 实施状态以 `refactor/actions-production-core`（PR #600）分支为准。`core/actions` 聚合模块仍为 Android Library，独立 `core` 子模块为 Kotlin/JVM，`compose` 子模块为 Android/Compose Renderer。

### 1.1 当前核心文件

| 当前文件 | 当前职责 | 目标迁移方向 |
|---|---|---|
| `core/actions/build.gradle.kts` | Android Library 插件和依赖 | 按 core/android/compose/legacy/testing 边界拆分 |
| `.../actions/ActionItem.kt` | Action ID、文本、Drawable、View、执行与状态 | 拆为 ActionDefinition、ActionHandler、ActionState、IconSpec |
| `.../actions/ActionMenu.kt` | 菜单及 MutableSet 子项 | ActionGroupDefinition、ActionTree |
| `.../actions/ActionStyle.kt` | 少量尺寸/字体字段 | 完整 Presentation Token |
| `.../actions/ActionData.java` | 任意对象上下文容器 | ActionContext + Typed Arguments |
| `.../actions/ActionsRegistry.kt` | Registry 抽象/单例入口 | ActionRegistry |
| `.../actions/internal/DefaultActionsRegistry.kt` | 注册、菜单填充、执行、监听器 | DefaultActionRegistry + Resolver + Dispatcher |
| `.../actions/FillMenuParams.kt` | Android Menu 填充参数 | ActionQuery / SurfaceRequest |
| `.../actions/OnActionClickListener.kt` | MenuItem 点击执行 | ActionDispatcher |
| `.../actions/SidebarActionItem.kt` | Fragment 页面绑定 | NavigationAction / DestinationDefinition |
| `.../actions/EditorActionItem.kt` | 编辑器动作基类/接口 | EditorActionMetadata / Editor Context Adapter |
| `.../actions/actionUtils.kt` | Action 辅助方法 | Core Utility 与 Android/Compose Adapter 拆分 |
| `.../actions/ActionExecListener.kt` | 执行事件监听 | ActionExecutionEvent / Flow projection |
| `.../actions/CodeActionsMenu.kt` | 代码动作菜单 | Editor ActionGroup Provider |

注：以上省略公共前缀 `core/actions/src/main/java/com/zerostudio/idea/`。

### 1.2 当前调用方/迁移入口

| 调用方 | 现有用途 | 迁移目标 |
|---|---|---|
| `core/app/src/main/java/com/zerostudio/idea/utils/ActionMenuUtils.kt` | PopupMenu 和 ActionData(Context) | 直接替换为 ActionTree + Compose Dropdown/ContextMenu surface，迁移完成后删除旧工具类 |
| `core/app/src/main/java/com/zerostudio/idea/utils/EditorSidebarActions.kt` | 注册 SidebarActionItem | NavigationActionProvider |
| `core/app/src/main/java/com/zerostudio/idea/fragments/sidebar/EditorSidebarFragment.kt` | Fragment Sidebar Host | Compose/Hybrid Navigation Host |
| `core/app/src/main/java/com/zerostudio/idea/handlers/EditorActivityLifecyclerObserver.kt` | 生命周期期间注册动作 | Application/Editor Scope Provider Lifecycle |
| `core/app/src/main/java/com/zerostudio/idea/handlers/FileTreeActionHandler.kt` | 文件树 Action Menu | FileTreeActionProvider + Context Menu Renderer |
| `core/app/src/main/java/com/zerostudio/idea/actions/code/CodeActionsMenu.kt` | 编辑器代码操作分组 | Editor ActionGroup Provider |
| `core/app/src/main/java/com/zerostudio/idea/actions/cursor/CursorActionsMenu.kt` | 光标操作分组 | Cursor ActionGroup Provider |
| `core/app/src/main/java/com/zerostudio/idea/actions/menu/EditorEditLineMenuAction.kt` | 编辑行菜单 | Editor ActionGroup Provider |
| `core/app/src/main/java/com/zerostudio/idea/actions/etc/FindActionMenu.kt` | 查找相关菜单 | Search ActionGroup Provider |
| `core/app/src/main/java/com/zerostudio/idea/actions/editor/SelectAllAction.kt` | 编辑器选择动作 | Editor Action Handler + Selection Context |
| `core/app/src/main/java/com/zerostudio/idea/actions/etc/markdown/MarkdownPreviewActions.kt` | Markdown Preview 动作注册 | Preview Destination + Action Provider |
| `editor/impl/.../EditorActionsMenu.kt` | 编辑器菜单入口 | Compose Editor Action Surface |

上表来自静态搜索到的调用点；迁移前必须再次全仓搜索 ActionItem、ActionData、ActionsRegistry、ActionMenu、SidebarActionItem、FillMenuParams、MenuItem 和 createActionView，补齐完整调用图。

## 1.3 已落地的独立 Core 模块

当前重构分支已建立物理 Kotlin/JVM 子模块 core/actions/core，并将其纳入 Gradle 项目图。它不继承 Android Library 插件，依赖面仅包含 Kotlin/JVM 与 Coroutines Core。

| 实际文件 | 职责 | 状态 |
|---|---|---|
| core/actions/core/build.gradle.kts | Kotlin/JVM 模块与 JVM 测试依赖 | 已创建，待 CI 验证 |
| .../model/ActionIdentity.kt | 强类型 Action/Provider/Group/Context/Task ID 与 Revision | 已实现 |
| .../model/ActionDefinition.kt | 不可变动作元数据、图标键、Surface、呈现语义、能力与参数 Schema 绑定 | 已实现 |
| .../model/ActionCapabilities.kt | 批量、撤销、进度、自动化、幂等性和前台能力声明 | 已实现 |
| .../model/ActionParameterSchema.kt | 版本化参数字段、类型约束、默认值、未知参数策略与校验错误 | 已实现 |
| .../model/ActionParameterSchemaTest.kt | 默认值、必填、类型、未知字段、重复字段和版本兼容测试 | 已创建，待执行 |
| .../context/ActionContext.kt | UI 无关上下文、选择快照与受控值类型 | 已实现 |
| .../state/ActionState.kt | 可见、启用、选择、加载、进度与禁用原因 | 已实现 |
| .../state/ActionStateSnapshot.kt | 版本化不可变状态快照与 Context 投影 | 已实现 |
| .../state/ActionStateStore.kt | ActionId + ContextId 状态存储契约 | 已实现 |
| .../state/DefaultActionStateStore.kt | 线程安全 copy-on-write 状态存储与清理 | 已实现 |
| .../state/DefaultActionStateStoreTest.kt | 多会话隔离、清理与版本测试 | 已创建，待执行 |
| .../execution/ActionExecutionRequest.kt | 类型化参数、Schema ID/Version、默认值应用与执行触发来源 | 已实现 |
| .../result/ActionResult.kt | 成功、失败、取消、导航、确认、输入、消息与部分成功 | 已实现 |
| .../handler/ActionHandler.kt | evaluate/execute 分离的 Handler 契约 | 已实现 |
| .../registry/ActionRegistry.kt | Registry 与 Registration 契约 | 已实现 |
| .../registry/DefaultActionRegistry.kt | 线程安全 copy-on-write Registry | 已实现 |
| .../registry/RegistrySnapshot.kt | 不可变版本化快照与确定性查询 | 已实现 |
| .../registry/ActionQuery.kt | Provider/Group/Surface/文本过滤 | 已实现 |
| .../registry/DefaultActionRegistryTest.kt | Registry 生命周期、替换与并发测试 | 已创建，待执行 |
| .../tree/ActionTreeIdentity.kt | ActionTree 与 Node 稳定身份 | 已实现 |
| .../tree/ActionTreeNode.kt | Action、Group、Submenu、Separator、Header 节点 | 已实现 |
| .../tree/ActionTreeDefinition.kt | 不可变树定义与 NodeId 唯一性校验 | 已实现 |
| .../tree/ActionTreeSnapshot.kt | 带状态与上下文版本的不可变解析结果 | 已实现 |
| .../tree/ActionTreeResolver.kt | 有界并发 evaluate、错误隔离、状态聚合、revision cache、动态组展开 | 已实现 |
| .../tree/ActionDynamicGroupProvider.kt | 分页动态组 provider、请求/结果与失败契约 | 已实现 |
| .../tree/ActionDynamicGroupRegistry.kt | 版本化动态组 Provider 注册表 | 已实现 |
| .../tree/ActionDynamicGroupRegistryTest.kt | 快照不可变、generation handle、重复注册和关闭测试 | 已创建，待执行 |
| .../navigation/DestinationDefinition.kt | 目标类型、参数 schema、实例/恢复策略 | 已实现 |
| .../navigation/DestinationRegistry.kt | 版本化、原子批量注册、Provider 注销 | 已实现 |
| .../navigation/NavigationRequest.kt | 类型化目标参数与导航启动模式 | 已实现 |
| .../navigation/NavigationHost.kt | Host/Entry/Snapshot/Host Registry 契约 | 已实现 |
| .../navigation/ScreenNavigator.kt | 串行导航、Back Stack、SINGLE_TOP/SINGLE_INSTANCE/REPLACE_TOP、popTo、回滚与恢复 | 已实现 |
| .../navigation/DestinationRegistryTest.kt | 目标注册原子性、参数类型/默认值、generation handle | 已创建，待执行 |
| .../navigation/ScreenNavigatorTest.kt | 导航事务、回滚、并发、恢复和 Entry ID 唯一性 | 已创建，待执行 |
| .../presentation/ActionPresentationTokens.kt | 颜色语义、布局、排版、形状、动效、Reduced Motion 与覆盖优先级 | 已实现 |
| .../presentation/ActionPresentationOverride.kt（内嵌类型） | 可选样式字段覆盖与默认值合并 | 已实现 |
| .../presentation/ActionPresentationResolver.kt | Definition/Surface/Kind 到最终样式 Token 解析 | 已实现 |
| .../presentation/ActionPresentationTokensTest.kt | Token 优先级、不可变性、尺寸与无障碍约束测试 | 已创建，待执行 |
| .../tree/ActionTreeNode.kt | DynamicGroupNode、Continuation、页大小限制 | 已实现 |
| .../execution/ActionExecutionPolicy.kt | Main/CPU/IO/继承/Serial/LimitedParallelism 调度与 DROP/JOIN/REPLACE/QUEUE/PARALLEL 策略 | 已实现 |
| .../execution/ActionExecutionContext.kt | Handler 进度上报与协程取消检查 | 已实现 |
| .../execution/ActionExecutionEvent.kt | 有界 SharedFlow 生命周期事件 | 已实现 |
| .../execution/ActionDispatcher.kt | Schema 强制校验、执行前状态复核、任务调度、超时、异常/取消转换 | 已实现 |
| .../task/ActionTask.kt | StateFlow 任务状态、进度、await 与取消 | 已实现 |
| .../task/ActionTaskOwner.kt | SupervisorJob owner 生命周期与取消传播 | 已实现 |
| .../task/ActionTaskRegistry.kt | 并发去重、队列/替换准入、有限终态历史 | 已实现 |
| .../provider/ActionProvider.kt | Feature Provider 契约 | 已实现 |
| .../provider/ActionProviderRegistry.kt | Provider 批量注册、卸载与 generation handle | 已实现 |
| .../execution/ActionDispatcherTest.kt | 成功/失败/取消/超时/去重/队列/进度、Schema defaults 与无 Schema 参数拒绝测试 | 已创建，待执行 |
| .../provider/ActionProviderRegistryTest.kt | Provider 原子注册、所有权和卸载测试 | 已创建，待执行 |

上述“已实现”仅指源码已写入重构分支；测试、编译、依赖集成验证完成前，不标记为已验收。旧 Android Action API 仍在迁移阶段，不能视为已完成替换。

## 1.4 当前分支已新增 Compose Renderer 模块

当前分支新增物理 Android Library：`:core:actions:compose`，由 `:core:actions` 通过 `api(projects.core.actions.compose)` 暴露。该模块只依赖 platform-neutral `:core:actions:core` 作为领域契约；Compose/Material3 类型不进入 JVM Core。

```text
core/actions/compose/
├── build.gradle.kts
├── consumer-rules.pro
└── src/
    ├── main/kotlin/com/zerostudio/idea/actions/compose/
    │   ├── ActionIconContent.kt
    │   ├── ActionInvoker.kt
    │   ├── theme/ActionTheme.kt
    │   └── components/
    │       ├── ActionButton.kt
    │       ├── ActionListItem.kt
    │       ├── ActionToolbar.kt
    │       ├── ActionDropdownMenu.kt
    │       ├── ActionContextMenu.kt
    │       ├── ActionSelectionToolbar.kt
    │       ├── DispatchedActionSelectionToolbar.kt
    │       ├── ActionNavigationRail.kt
    │       ├── ActionCommandPalette.kt
    │       ├── ActionDialog.kt
    │       └── ActionBottomSheet.kt
    └── androidTest/kotlin/com/zerostudio/idea/actions/compose/
        ├── ActionListItemTest.kt\n        └── ActionIconContentRegistryTest.kt
```

| 文件 | 职责 | 状态 |
|---|---|---|
| `theme/ActionTheme.kt` | renderer-neutral tokens 到 MaterialTheme ColorScheme/Typography/Shape 的映射 | 已写入，待 Android 编译和视觉验证 |
| `ActionIconContent.kt` | typed host icon resolver routes 与 Compose content contract | 已写入，待集成验证 |
| `ActionIconContentRegistry.kt` | copy-on-write resolver snapshot、duplicate rejection、generation-safe unregister、close 与 accessible fallback | 已写入，待 Android 编译和 instrumentation 验证 |
| `ActionIconContentRegistryTest.kt` | resolver dispatch、missing-route fallback、duplicate key、generation handle 幂等及动态注册/注销触发 Compose 重组 | 已写入，待 instrumentation 执行 |
| `ActionInvoker.kt` | 显式 TaskOwner/Context/Policy/Parameters 到 ActionDispatcher 的入口 | 已写入，待生命周期集成验证 |
| `ActionButton.kt` | FilledTonalButton 与 IconButton 的 Action 状态适配 | 已写入，待 UI 验证 |
| `ActionListItem.kt` | 列表项可见/禁用/选中/加载/进度/辅助文本/徽标/语义 | 已写入，含 instrumentation tests |
| `ActionToolbar.kt` | 多 surface 工具栏、组禁用传播、稳定快照投影 | 已写入，待 UI 验证 |
| `ActionDropdownMenu.kt` | 分组、子菜单、动态分页、菜单锚点偏移和执行后关闭 | 已写入，待 UI 验证 |
| `ActionContextMenu.kt` | 指针偏移锚定的上下文菜单 | 已写入，待 UI 验证 |
| `ActionSelectionToolbar.kt` | Selection surface 的工具栏适配 | 已写入，待 UI 验证 |
| `DispatchedActionSelectionToolbar.kt` | 收集 Editor Runtime 的 `StateFlow<ActionTreeSnapshot?>`；将 Selection Toolbar 动作节点交给 Runtime `invoke` 边界，并向宿主返回 Started/Joined/Dropped/Replaced/Rejected 准入结果 | 已写入；待 Compose 编译和宿主集成验证 |
| `ActionNavigationRail.kt` | Navigation surface 的 Material3 Rail 适配 | 已写入，待 UI 验证 |
| `ActionCommandPalette.kt` | context/tree/registry/provider revision 感知的多词搜索与限量结果 | 已写入，待 UI 验证 |
| `ActionCommandPaletteTest.kt` | 多词匹配 title/keywords 并排除非匹配项 | 测试源码已修正；当前 HEAD 的 Actions Core Validation 尚未完成，待最终编译与执行结果 |
| `ActionDialog.kt` | Dialog 容器和 ConfirmationRequest 呈现 | 已写入，待 UI 验证 |
| `ActionBottomSheet.kt` | 可 hoist SheetState 的 Material3 ModalBottomSheet 容器 | 已写入，待 UI 验证 |
| `ActionListItemTest.kt` | 点击、禁用、选中语义测试 | 已写入，待 instrumentation 执行 |

验证工作流现包含 `:core:actions:compose:assembleDebug` 和 `:core:actions:compose:compileDebugAndroidTestKotlin`；工作流通过前不得标记该模块编译或 UI 测试已验收。

## 2. 目标包结构

建议先在现有 namespace 下建立下列 package；物理模块拆分另行决策。

```text
core/actions/
├── build.gradle.kts
├── README.md
├── CORE_ACTIONS_REVIEW.md
├── UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md
├── UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md
├── UNIFIED_ACTION_SYSTEM_ROADMAP.md
└── src/
    ├── main/
    │   ├── java/com/zerostudio/idea/actions/
    │   │   ├── core/
    │   │   │   ├── identity/
    │   │   │   │   ├── ActionId.kt
    │   │   │   │   ├── ActionGroupId.kt
    │   │   │   │   ├── ActionProviderId.kt
    │   │   │   │   └── ActionTaskId.kt
    │   │   │   ├── definition/
    │   │   │   │   ├── ActionDefinition.kt
    │   │   │   │   ├── ActionHandler.kt
    │   │   │   │   ├── ActionParameters.kt
    │   │   │   │   ├── ActionCapabilities.kt
    │   │   │   │   └── ActionResult.kt
    │   │   │   ├── context/
    │   │   │   │   ├── ActionContext.kt
    │   │   │   │   ├── ActionContextId.kt
    │   │   │   │   ├── ActionContextSnapshot.kt
    │   │   │   │   └── ActionRevision.kt
    │   │   │   ├── state/
    │   │   │   │   ├── ActionState.kt
    │   │   │   │   ├── ActionStateStore.kt
    │   │   │   │   └── ActionStateKey.kt
    │   │   │   ├── registry/
    │   │   │   │   ├── ActionRegistry.kt
    │   │   │   │   ├── DefaultActionRegistry.kt
    │   │   │   │   ├── RegistrySnapshot.kt
    │   │   │   │   ├── ActionRegistration.kt
    │   │   │   │   └── ActionIndex.kt
    │   │   │   ├── tree/
    │   │   │   │   ├── ActionTreeDefinition.kt
    │   │   │   │   ├── ActionTreeNode.kt
    │   │   │   │   ├── ActionTreeSnapshot.kt
    │   │   │   │   ├── ActionTreeResolver.kt
    │   │   │   │   └── ActionQuery.kt
    │   │   │   ├── execution/
    │   │   │   │   ├── ActionDispatcher.kt
    │   │   │   │   ├── ActionExecutionRequest.kt
    │   │   │   │   ├── ActionExecutionPolicy.kt
    │   │   │   │   ├── ActionExecutionEvent.kt
    │   │   │   │   └── ActionExecutionException.kt
    │   │   │   ├── task/
    │   │   │   │   ├── ActionTask.kt
    │   │   │   │   ├── ActionTaskOwner.kt
    │   │   │   │   ├── ActionTaskState.kt
    │   │   │   │   ├── ActionTaskRegistry.kt
    │   │   │   │   └── ActionCancellationReason.kt
    │   │   │   └── provider/
    │   │   │       ├── ActionProvider.kt
    │   │   │       └── ActionProviderRegistry.kt
    │   │   ├── navigation/
    │   │   │   ├── DestinationId.kt
    │   │   │   ├── DestinationKind.kt
    │   │   │   ├── DestinationDefinition.kt
    │   │   │   ├── DestinationArguments.kt
    │   │   │   ├── DestinationRegistry.kt
    │   │   │   ├── NavigationRequest.kt
    │   │   │   ├── NavigationResult.kt
    │   │   │   ├── NavigationBackStack.kt
    │   │   │   ├── ScreenEntry.kt
    │   │   │   └── ScreenNavigator.kt
    │   │   ├── presentation/
    │   │   │   ├── icon/IconSpec.kt
    │   │   │   ├── text/ActionTextSpec.kt
    │   │   │   ├── style/ActionPresentationStyle.kt
    │   │   │   ├── style/ActionLayoutTokens.kt
    │   │   │   ├── style/ActionTypographyTokens.kt
    │   │   │   ├── style/ActionColorTokens.kt
    │   │   │   ├── style/ActionShapeTokens.kt
    │   │   │   ├── style/ActionMotionTokens.kt
    │   │   │   └── surface/ActionSurface.kt
    │   │   └── shortcut/
    │   │       ├── Shortcut.kt
    │   │       ├── ShortcutScope.kt
    │   │       ├── ShortcutRegistry.kt
    │   │       └── ShortcutConflict.kt
    │   ├── android/
    │   │   └── ... Android Host/Resource/Intent adapters
    │   ├── compose/
    │   │   ├── theme/ActionTheme.kt
    │   │   ├── theme/ActionDefaults.kt
    │   │   ├── theme/ActionStyleLocals.kt
    │   │   ├── icon/ComposeIconResolver.kt
    │   │   ├── components/ActionToolbar.kt
    │   │   ├── components/ActionMenu.kt
    │   │   ├── components/ActionContextMenu.kt
    │   │   ├── components/ActionCommandPalette.kt
    │   │   ├── components/ActionNavigationRail.kt
    │   │   ├── components/ActionBottomSheet.kt
    │   │   ├── components/ActionDialog.kt
    │   │   ├── components/ActionListItem.kt
    │   │   ├── components/ActionButton.kt
    │   │   ├── navigation/ComposeScreenFactory.kt
    │   │   ├── navigation/ComposeScreenEntry.kt
    │   │   ├── navigation/ComposeScreenHost.kt
    │   │   ├── navigation/ComposeScreenNavigator.kt
    │   │   ├── navigation/ComposeBackHandler.kt
    │   │   └── host/ComposeActionHost.kt
    │   ├── legacy/
    │   │   ├── menu/LegacyMenuRenderer.kt
    │   │   ├── view/LegacyActionViewAdapter.kt
    │   │   ├── drawable/LegacyIconAdapter.kt
    │   │   └── navigation/FragmentNavigationHost.kt
    │   └── test/
    │       ├── fakes/FakeActionRegistry.kt
    │       ├── fakes/FakeActionHost.kt
    │       ├── fakes/FakeScreenNavigator.kt
    │       ├── fixtures/ActionFixtures.kt
    │       └── benchmarks/...
    └── androidTest/
        ├── compose/...
        ├── navigation/...
        └── integration/...
```

说明：

- 该树是目标职责地图，不要求一次性创建所有文件。
- Android Gradle Plugin 的标准 sourceSet 需按最终模块结构调整；上图中的 `android/`、`compose/`、`legacy/` 可先作为 package，而非直接作为 sourceSet。
- 若拆成独立 Gradle 子模块，才将这些 package 移入各自 `src/main/kotlin`。
- `@Composable`、Painter、Compose State 等只允许在 compose 子模块。
- Fragment、Menu、Drawable、View 只允许在 legacy/android adapter。

## 3. 核心类依赖方向

```text
ActionDefinition ----+
ActionHandler -------+--> ActionRegistry --> RegistrySnapshot
ActionContext -------+             |
ActionState ---------+             v
ActionTreeDefinition ----------> ActionTreeResolver
                                      |
                                      v
                              ActionTreeSnapshot
                                      |
                          +-----------+-----------+
                          |                       |
                    Compose Renderer        Legacy Renderer
                          |
                    ActionDispatcher
                          |
                    Execution Engine
                          |
                     ActionResult
                          |
                   Host Gateway
                          |
                 Navigation / UI Effects
```

依赖只能向 Core 契约收敛。Core 不引用 Renderer；Renderer 不直接引用业务 Handler 实现。

## 4. 旧 API 到目标文件映射

| 旧 API | 目标文件/类型 |
|---|---|
| ActionItem | ActionDefinition + ActionHandler + ActionState |
| ActionMenu | ActionTreeDefinition + ActionTreeNode |
| ActionData | ActionContext + ActionParameters |
| ActionsRegistry | ActionRegistry |
| DefaultActionsRegistry | DefaultActionRegistry |
| ActionStyle | ActionPresentationStyle + Theme Tokens |
| FillMenuParams | ActionQuery + SurfaceRequest |
| OnActionClickListener | ActionDispatcher |
| SidebarActionItem | NavigationAction + DestinationDefinition |
| ActionExecListener | ActionExecutionEvent |
| createActionView | Compose Custom Content / Legacy View Adapter |
| Drawable | IconSpec |
| Menu/MenuItem | ActionTreeSnapshot Renderer |
| Fragment class route | DestinationKind.FRAGMENT Adapter |
| Compose Screen | DestinationKind.COMPOSE_SCREEN + ComposeScreenFactory |

## 5. 全仓迁移搜索清单

实施前/每阶段完成后执行全仓搜索，至少覆盖：

- `ActionItem`
- `ActionMenu`
- `ActionData`
- `ActionsRegistry`
- `DefaultActionsRegistry`
- `ActionStyle`
- `SidebarActionItem`
- `FillMenuParams`
- `OnActionClickListener`
- `ActionExecListener`
- `createActionView`
- `getShowAsActionFlags`
- `android.view.Menu`
- `android.view.MenuItem`
- `FragmentNavigatorDestinationBuilder`
- `fragmentClass`

对每个结果记录：调用模块、入口 Surface、上下文依赖、线程约束、生命周期 owner、替代实现、回归测试。未迁移调用方不得被静默删除。

## 6. 资源与文档地图

- `CORE_ACTIONS_REVIEW.md`：旧实现静态评审。
- `UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md`：目标设计规范。
- `UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md`：当前/目标源码地图。
- `UNIFIED_ACTION_SYSTEM_ROADMAP.md`：实施与验收计划。
- `README.md`：文档入口。

新增源码应为每个文件提供职责注释、稳定 API 文档、线程/生命周期契约和测试归属。


## 7. Material 3 控件目录、Action Components 与 Templates 目标文件地图

以下为建议新增文件和职责。实际 package/module 名称必须先与当前 Gradle 结构核对；这些是规划文件，不代表已经创建。

    core/actions/
    ├── MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md
    ├── compose/
    │   ├── catalog/
    │   │   ├── MaterialComponentCatalog.kt
    │   │   ├── MaterialComponentVersion.kt
    │   │   ├── ActionComponentCatalog.kt
    │   │   └── ActionTemplateCatalog.kt
    │   ├── theme/
    │   │   ├── ActionTheme.kt
    │   │   ├── ActionThemeTokens.kt
    │   │   ├── ActionDefaults.kt
    │   │   ├── ActionStyleLocals.kt
    │   │   ├── ActionDensity.kt
    │   │   └── ActionWindowVariant.kt
    │   ├── components/
    │   │   ├── buttons/
    │   │   ├── communication/
    │   │   ├── containment/
    │   │   ├── navigation/
    │   │   ├── selection/
    │   │   ├── inputs/
    │   │   └── menus/
    │   ├── templates/
    │   │   ├── menu/
    │   │   │   ├── StandardDropdownMenu.kt
    │   │   │   ├── GroupedMenu.kt
    │   │   │   ├── IconTextMenu.kt
    │   │   │   ├── CheckboxMenu.kt
    │   │   │   ├── RadioMenu.kt
    │   │   │   ├── NestedMenu.kt
    │   │   │   ├── ContextMenu.kt
    │   │   │   ├── SelectionToolbar.kt
    │   │   │   ├── OverflowMenu.kt
    │   │   │   └── CommandPalette.kt
    │   │   ├── panels/
    │   │   │   ├── ActionPanel.kt
    │   │   │   ├── SettingsCategory.kt
    │   │   │   ├── SettingsDetail.kt
    │   │   │   ├── InspectorPanel.kt
    │   │   │   ├── FilterPanel.kt
    │   │   │   ├── TaskProgressPanel.kt
    │   │   │   ├── SelectionManager.kt
    │   │   │   ├── ToolWindow.kt
    │   │   │   └── SideInspector.kt
    │   │   ├── forms/
    │   │   │   ├── StandardForm.kt
    │   │   │   ├── PickerDialog.kt
    │   │   │   └── DestructiveConfirmation.kt
    │   │   └── common/
    │   │       ├── EmptyState.kt
    │   │       ├── ErrorState.kt
    │   │       └── LoadingState.kt
    │   ├── showcase/
    │   │   ├── MaterialActionsGallery.kt
    │   │   ├── MenusGallery.kt
    │   │   ├── NavigationGallery.kt
    │   │   ├── SelectionGallery.kt
    │   │   ├── InputsGallery.kt
    │   │   ├── CommunicationGallery.kt
    │   │   ├── ContainmentGallery.kt
    │   │   ├── TemplatesGallery.kt
    │   │   ├── ThemeGallery.kt
    │   │   └── InteractionGallery.kt
    │   └── testing/
    │       ├── ActionComponentTestRule.kt
    │       ├── TemplateFixtures.kt
    │       └── ScreenshotScenarios.kt

### 7.1 关键职责与依赖

| 文件/目录 | 职责 | 依赖边界 |
|---|---|---|
| catalog/* | 组件元数据、版本/稳定性、模板注册 | Compose Presentation |
| theme/* | MaterialTheme 桥接、Action token、局部样式 | Material3/Compose |
| components/* | 原生控件的 Action 适配 | Material3 + Action contracts |
| templates/menu/* | 菜单组合模板 | ActionTreeSnapshot + components |
| templates/panels/* | IDE 工具面板和 Inspector | Action/Task/Navigation snapshots |
| templates/forms/* | 参数输入、Picker、确认表单 | typed model + Host effects |
| showcase/* | 可运行的示例目录 | compose components/templates |
| testing/* | Compose UI、截图和交互测试辅助 | Compose UI test |

### 7.2 重要架构边界

- core 不依赖 androidx.compose.material3。
- compose/catalog 不作为 Core 业务 Registry；它是 UI 能力和示例的索引。
- ActionRegistry、DestinationRegistry、MaterialComponentCatalog、ActionTemplateCatalog 是四个不同职责域，不合并为一个万能注册中心。
- 业务模块优先调用稳定的 Action/Template API；直接使用官方 Material3 primitives 仍然允许，不强制所有普通界面经过 Action 层。
- 所有目录条目都应有状态：planned / implemented / deprecated，并附 API version 与测试状态。


## 8. 本轮实现与测试映射（2026-12-12）

| 源码 | 状态 | 验证归属 |
|---|---|---|
| `compose/src/main/.../components/ActionDropdownMenu.kt` | 将 ActionDefinition.accessibilityLabel 映射为 contentDescription；将 ActionState.disabledReason 映射为 stateDescription，供辅助技术读取禁用原因 | Compose UI instrumentation |
| `compose/src/androidTest/.../ActionDropdownMenuTest.kt` | 覆盖自定义无障碍标签、enabled action 单次回调与 dismiss、disabled action 不触发 callback 及禁用原因 stateDescription | Android instrumentation workflow；尚待 CI 实际运行 |

此项是 Phase 7 Renderer 的可访问性补强，不代表旧 Action API 迁移阶段完成。旧 API 与调用方仍须按 Phase 8/9 直接替换和删除。


## 1.5 Phase 8 — Editor text clipboard provider（首批迁移）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProvider.kt` | 通过不可变 ActionDefinition、ActionHandler、ActionContext 与注入式 EditorTextClipboardGateway 提供 Copy/Cut/Paste；状态按 editor context 解析；执行委托给宿主并返回 typed ActionResult | Core Provider 已实现；JVM 测试待 CI 验证 |
| `core/actions/core/src/test/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProviderTest.kt` | 验证稳定 ID/顺序、只读与不可用状态、Context revision、typed dispatch 和取消传播 | 已写入，待 CI 执行 |

本批次替换目标为旧 `core/app/.../actions/editor/CopyAction.kt`、`CutAction.kt`、`PasteAction.kt`；旧注册入口 `EditorActivityActions.kt` 和旧 `EditorActionsMenu` 调用链尚未切换，因此旧文件暂时仍是未迁移业务源码，不是新 Core 的兼容入口。宿主 Gateway、编辑器会话级 Provider 注册和 ActionContext 构造已在本轮落地；Compose Selection Toolbar 的 Runtime 调用绑定组件已落地；Editor Runtime 已提供 `resolveClipboardActions()`、`invoker` 和带注册定义校验的 `invoke()`。Compose 组件已直接收集 Runtime 的 `clipboardActions` StateFlow；应用页面仍需将该组件放入实际 Editor Compose 宿主并传入 `IDEEditor.actionRuntime::invoke`，旧菜单/事件入口仍待整体替换。旧文件必须在新 UI 调用链完成回归后直接删除；不得把旧 `ActionData` 或 `BaseEditorAction` 包装进 Gateway。


## 10. Phase 8 — Editor Clipboard Provider 实际文件地图

| 实际文件 | 所属层 | 职责 | 当前状态 |
|---|---|---|---|
| `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProvider.kt` | Kotlin/JVM Core | 定义 Copy/Cut/Paste 稳定 Action ID、Definition、Handler、能力声明；按 ActionContext 评估状态；校验请求 ActionId 与 Editor Session；通过 `EditorTextClipboardGateway` 执行平台操作 | Provider 已实现；JVM 测试待 CI 验证 |
| `core/actions/core/src/test/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorTextClipboardActionProviderTest.kt` | JVM tests | 覆盖稳定 ID/分组、只读编辑器、缺失 Session、ActionId 不匹配、执行委派和取消传播 | 测试源码已更新；CI 重跑待确认 |
| `core/app/src/main/java/com/zerostudio/idea/actions/editor/CopyAction.kt` | 旧调用方 | 原复制 Action | 待新 Provider 接入并替换调用链后删除 |
| `core/app/src/main/java/com/zerostudio/idea/actions/editor/CutAction.kt` | 旧调用方 | 原剪切 Action | 待新 Provider 接入并替换调用链后删除 |
| `core/app/src/main/java/com/zerostudio/idea/actions/editor/PasteAction.kt` | 旧调用方 | 原粘贴 Action | 待新 Provider 接入并替换调用链后删除 |
| `editor/impl/src/main/java/com/zerostudio/idea/editor/ui/EditorActionsMenu.kt` | 旧 UI 调用链 | 旧 PopupWindow/RecyclerView/ActionRegistry 菜单和选择事件订阅 | 仍在 IDEEditor 生命周期中创建；必须与新的 Compose Editor Action Surface 整体迁移，不得仅删除菜单项 |
| `editor/impl/src/main/java/com/zerostudio/idea/editor/ui/EditorActionRuntime.kt` | Android/Editor Host | 每个 IDEEditor 独立持有 Registry/ProviderRegistry/Dispatcher/TaskOwner；注册 Clipboard Provider；构建 Selection Clipboard ActionTree；以新 Context + RegistrySnapshot 调用 ActionTreeResolver；监听 Sora SelectionChangeEvent/ContentChangeEvent、ClipboardManager 变化并发布 StateFlow 快照；暴露 editor-scoped ActionInvoker/invoke；主线程复核剪贴板操作 | Provider、Tree Resolver、Dispatcher、选择/剪贴板刷新与 StateFlow 已接通；Android 编译与运行时回归待 CI |
| `editor/impl/src/main/java/com/zerostudio/idea/editor/ui/IDEEditor.kt` | Editor Host | 创建/释放 editor-scoped action runtime；在 attach/detach 时触发动作快照刷新；保留旧菜单至 Compose surface 完成替换 | Runtime 生命周期和 attach/detach 刷新已接入；IDEEditor 旧菜单/事件入口仍待替换 |

### 本批次边界

Core Provider 不依赖 Android 或 Sora；Gateway 必须在能访问真实 `IDEEditor` 的宿主层实现。宿主执行时必须重新解析 Editor Session、校验会话仍有效、校验当前可编辑性/选区/剪贴板文本类型，并在主线程执行 Sora 编辑器及 Android ClipboardManager 操作。`EditorActionRuntime.createContext()` 使用稳定 session/context ID 和单调递增 revision；Runtime 不把 View/Context 放入 ActionContext，Gateway 仅持有 IDEEditor 的 WeakReference。Copy 明确调用 `copyText(false)`，避免 Sora 默认无选区时复制整行；Paste 从 text/plain 或 text/html ClipData 提取文本，并通过 `insertText` 替换当前选区，避免依赖可能不存在的 IME InputConnection。不得把 `IDEEditor` 或 Android `Context` 放入 `ActionContext`，不得把旧 `ActionData`/ `BaseEditorAction` 包装进新系统。

旧 Copy/Cut/Paste 源码只有在新 Provider 注册、ActionContext 构造、Dispatcher 调用入口和新 UI surface 在实际编辑器页面完成接线并通过回归后才删除；删除时同时移除旧注册，不建立兼容桥。


## 11. PR #600 当前实现与验收状态（2026-12-12）

当前核对基准：PR #600，分支 `refactor/actions-production-core`，HEAD `ec97f465b20079050496a3f35752ea805a7906e0`。PR 为 Open、非 Draft，当前变更 89 个文件。此处“已实现”仅表示源码存在；不得等同于 CI 通过或阶段验收完成。

### 11.1 已实现的源码范围

- **Kotlin/JVM Core：** identity/model/context/state/result/handler、参数 Schema、Action Registry/Snapshot、Provider Registry、Dispatcher/Task Owner/Task Registry、Action Tree/Resolver/DynamicGroup、Destination/Navigation Core、Presentation Tokens/Resolver 均已有实现源码。
- **Core tests：** 对应 contracts、registry/provider、state、tree/dynamic group、execution、navigation、presentation 与 Editor Clipboard Provider 已有测试源码；当前 HEAD 尚无完整通过结果。
- **Compose Renderer：** 已有 ActionTheme、ActionIconContent/Registry、ActionInvoker、ActionButton、ActionListItem、ActionToolbar、ActionDropdownMenu、ActionContextMenu、ActionSelectionToolbar、DispatchedActionSelectionToolbar、ActionNavigationRail、ActionCommandPalette、ActionDialog、ActionBottomSheet 等源码；完整组件目录、Templates、Catalog/Gallery 与全部 UI/交互矩阵仍未完成。
- **Editor Clipboard 首批迁移：** Core Provider 已实现 Copy/Cut/Paste；Editor Host Runtime 已注册 Provider、构建 Action Tree、发布 StateFlow 快照、监听 Sora selection/content、系统剪贴板及 attach/detach，并在 Runtime invoke 前校验注册定义。Compose dispatched toolbar 组件已具备接收快照和宿主 invoke callback 的能力。

### 11.2 明确未完成的调用方迁移

- `DispatchedActionSelectionToolbar` 尚未接入实际 Editor Compose 页面；没有证据证明用户可在真实编辑器页面通过新 Renderer 使用 Copy/Cut/Paste。
- `EditorActionsMenu.kt` 仍在 `IDEEditor.initEditor()` 中创建；旧 PopupWindow/RecyclerView/ActionRegistry 菜单与事件订阅仍存在。
- 旧 `EditorActivityActions` 注册入口和旧 `CopyAction.kt`、`CutAction.kt`、`PasteAction.kt` 尚未替换/删除。
- 其他 Editor Code Actions/LSP、File Tree/Tabs/Project、Sidebar、Terminal、Build、Debugger、Git、UI Designer、Markdown/Preview/AI、Extensions 等 Feature Provider 尚未完成迁移。
- Legacy retirement、完整 Android/Compose Host adapters、全仓旧 API 清理、Release/R8 与性能/内存/恢复验证尚未完成。

### 11.3 当前 HEAD 的 CI 记录

| Workflow | Run ID | 状态 | Job | 验收 |
|---|---:|---|---|---|
| Actions Core Validation | `48869044025` | pending | 暂无 Job 结果 | 未验收 |
| Editor Core API Validation | `48869043956` | in_progress | `editor-api` in_progress | 未验收 |
| Build Android APK | `48869043964` | in_progress | `build`、`tests` in_progress | 未验收 |

Combined Status 当前未提供已完成的 status checks。必须等上述 Run 结束并核对 job/step 结论后，才可更新相应源码条目的验证状态。

### 11.4 状态判定规则

- **已实现：** 目标源码文件存在，职责与当前实现相符。
- **已验证：** 当前 PR HEAD 对应的构建/测试任务成功，且覆盖该条目。
- **已完成：** 阶段所有源码、调用方迁移、测试、构建、生命周期/回归和文档门槛全部满足。
- **未完成：** 任一必要调用方、注册入口、UI surface、测试或验收门槛仍缺失。

当前不得把 Phase 1–8 标记为整体完成；Phase 1–4 为 Core 源码主体已实现、验收待定，Phase 5–6 为 Core contracts/tokens 已实现但 Host/Renderer 验收未完成，Phase 7 为部分 Renderer 已实现，Phase 8 仅 Editor Clipboard 首批迁移进行中，Phase 9–10 尚未开始。
