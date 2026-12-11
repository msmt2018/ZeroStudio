# Unified Action System — 源码文件地图

> 本文区分当前仓库已检索到的文件与目标架构建议新增文件。目标路径是设计建议，不代表这些文件已存在。

## 1. 当前模块入口

当前基准：仓库 `msmt2018/ZeroStudio`，`main`。已核对的模块 Gradle 文件仍为 Android Library，并直接暴露 Fragment Navigation/UI 依赖。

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
| `core/app/src/main/java/com/zerostudio/idea/utils/ActionMenuUtils.kt` | PopupMenu 和 ActionData(Context) | 直接迁移为 ActionTree/ActionQuery + Compose Menu Renderer |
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
    │   ├── android/
    │   │   ├── menu/AndroidMenuRenderer.kt
    │   │   ├── drawable/AndroidIconResolver.kt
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
- Android Host/Renderer 是平台边界，不是旧 Actions API 的兼容适配层；旧 ActionItem、ActionData、ActionsRegistry 不得通过包装继续存在。
- `@Composable`、Painter、Compose State 等只允许在 compose 子模块。
- Fragment、Menu、Drawable、View 只能出现在明确的 Android Host/Renderer 边界；该边界不得包装或保留旧 ActionItem/ActionData/ActionsRegistry API。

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
| createActionView | typed Compose custom-content contract；调用方直接迁移，不包装旧 ActionItem |
| Drawable | IconSpec |
| Menu/MenuItem | ActionTreeSnapshot Renderer |
| Fragment class route | DestinationDefinition + 独立 Navigation Host 实现 |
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

## 8. 实施状态（2026-12-12）

当前开发分支：`refactor/core-actions-phase1-contracts`。

| 目标文件 | 状态 | 验证 |
|---|---|---|
| `core/identity/ActionId.kt` | implemented | JUnit identity tests |
| `core/identity/ActionGroupId.kt` | implemented | JUnit identity tests |
| `core/identity/ActionProviderId.kt` | implemented | JUnit identity tests |
| `core/identity/ActionTaskId.kt` | implemented | identity unit tests |
| `core/context/ActionContextId.kt` | implemented | identity unit tests |
| `core/context/ActionContext.kt` | planned | — |
| `core/context/ActionContextSnapshot.kt` | planned | — |
| `core/context/ActionRevision.kt` | implemented | revision unit tests |

测试文件：`src/test/java/com/zerostudio/idea/actions/core/identity/ActionIdentityTest.kt`；`build.gradle.kts` 已添加 `testImplementation(libs.junit)`。

ActionContextId 按源码地图归入 `core/context/`；它是路线图中“状态按 ActionId + ContextId 隔离”要求的上下文身份契约。

本轮仅完成 Phase 1 的身份与版本基础，不将 Phase 1 标记为完成。旧 Action API 尚未迁移；没有建立兼容适配层。旧调用方将在新契约和执行链路具备完整替代能力后逐批直接迁移，并最终删除旧源码与旧依赖。
