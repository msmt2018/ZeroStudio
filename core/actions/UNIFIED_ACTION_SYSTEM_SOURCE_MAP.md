# Unified Action System — 源码文件地图

> 本文区分当前仓库已检索到的文件与目标架构建议新增文件。目标路径是设计建议，不代表这些文件已存在。

## 1. 当前模块入口

基线说明（2026-12-12 main 核对）：旧 Actions 调用图以迁移前 main 为基线；PR #600、#612、#618、#619 已合并。当前 :core:actions 仍是 Android Library；本轮已在 build.gradle.kts 通过 api(projects.core.actions.core) 与 api(projects.core.actions.compose) 接通两个新子模块。旧 Navigation/Sora/Android UI 依赖暂时保留，待旧调用方直接迁移后再清理。editor/impl 已由 editor-core/README.md 明确标记为历史废弃目录，其中的 EditorActionRuntime 不属于当前有效 Editor Host。新编辑器活动 Gradle 模块为 :editor-core:editor-core；本轮未发现其与 Unified Action Runtime/Renderer 的实际接线。

### 1.1 当前核心文件

| 当前文件 | 当前职责 | 目标迁移方向 |
|---|---|---|
| `core/actions/build.gradle.kts` | 当前 Android Library 依赖集合含旧 Navigation Fragment/UI、Sora、AndroidX/Material；本轮新增 api(projects.core.actions.core) 与 api(projects.core.actions.compose)，新 Core/Renderer 已通过聚合模块公开 | 必须完成聚合模块接线并清理旧耦合；不能仅凭 settings include 认为新系统已集成 |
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
| `.../actions/locations/CodeActionsMenu.kt` | 旧代码动作菜单 | Editor ActionGroup Provider；待确认当前调用方后直接迁移并删除旧实现 |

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
| 已废弃的历史 Editor Host | 旧编辑器菜单与剪贴板实现 | 不作为新 Actions 的宿主或迁移目标；待确认当前有效 Editor Host 后再整体迁移旧 Actions |

上表来自静态搜索到的调用点；迁移前必须再次全仓搜索 ActionItem、ActionData、ActionsRegistry、ActionMenu、SidebarActionItem、FillMenuParams、MenuItem 和 createActionView，补齐完整调用图。

## 1.3 已落地的独立 Core 模块

当前 main 已建立物理 Kotlin/JVM 子模块 core/actions/core，并将其纳入 Gradle 项目图。它不继承 Android Library 插件，依赖面仅包含 Kotlin/JVM 与 Coroutines Core。

| 实际文件 | 职责 | 状态 |
|---|---|---|
| core/actions/core/build.gradle.kts | Kotlin/JVM 模块与 JVM 测试依赖 | 已创建，待 CI 验证 |
| .../model/ActionIdentity.kt | 强类型 Action/Provider/Group/Context/Task ID 与 Revision | 已实现 |
| .../model/ActionDefinition.kt | 不可变动作元数据、图标键、Surface、呈现语义、能力、参数 Schema 与快捷键绑定 | 已实现 |
| .../model/ActionCapabilities.kt | 批量、撤销、进度、自动化、幂等性和前台能力声明 | 已实现 |
| .../model/ActionParameterSchema.kt | 版本化参数字段、类型约束、默认值、未知参数策略与校验错误 | 已实现 |
| .../model/ActionParameterSchemaTest.kt | 默认值、必填、类型、未知字段、重复字段和版本兼容测试 | 已创建；Core JVM CI #383 通过 |
| .../context/ActionContext.kt | UI 无关上下文、不可变文档元数据快照、版本绑定选择快照与受控值类型；选择偏移统一为 Long UTF-8 字节偏移，拒绝无文档/文档身份或版本不匹配/越界选择 | 已实现并补充测试 |
| .../context/ActionContextTest.kt | 64-bit UTF-8 选择偏移、文档版本/长度约束、折叠选择和防御性快照测试 | 已创建；当前 HEAD CI 待验证 |
| .../state/ActionState.kt | 可见、启用、选择、加载、进度与禁用原因 | 已实现 |
| .../state/ActionStateSnapshot.kt | 版本化不可变状态快照与 Context 投影 | 已实现 |
| .../state/ActionStateStore.kt | ActionId + ContextId 状态存储契约 | 已实现 |
| .../state/DefaultActionStateStore.kt | 线程安全 copy-on-write 状态存储与清理 | 已实现 |
| .../state/DefaultActionStateStoreTest.kt | 多会话隔离、清理与版本测试 | 已创建；Core JVM CI #383 通过 |
| .../execution/ActionExecutionRequest.kt | 类型化参数、Schema ID/Version、默认值应用与执行触发来源 | 已实现 |
| .../result/ActionResult.kt | 成功、失败、取消、导航、确认、输入、消息与部分成功 | 已实现 |
| .../handler/ActionHandler.kt | evaluate/execute 分离的 Handler 契约 | 已实现 |
| .../registry/ActionRegistry.kt | Registry 与 Registration 契约 | 已实现 |
| .../registry/DefaultActionRegistry.kt | 线程安全 copy-on-write Registry | 已实现 |
| .../registry/RegistrySnapshot.kt | 不可变版本化快照与确定性查询 | 已实现 |
| .../registry/ActionQuery.kt | Provider/Group/Surface/文本过滤 | 已实现 |
| .../registry/DefaultActionRegistryTest.kt | Registry 生命周期、替换与并发测试 | 已创建；Core JVM CI #383 通过 |
| .../tree/ActionTreeIdentity.kt | ActionTree 与 Node 稳定身份 | 已实现 |
| .../tree/ActionTreeNode.kt | Action、Group、Submenu、Separator、Header 节点 | 已实现 |
| .../tree/ActionTreeDefinition.kt | 不可变树定义与 NodeId 唯一性校验 | 已实现 |
| .../tree/ActionTreeSnapshot.kt | 带状态与上下文版本的不可变解析结果 | 已实现 |
| .../tree/ActionTreeResolver.kt | 有界并发 evaluate、错误隔离、状态聚合、revision cache、动态组展开 | 已实现 |
| .../tree/ActionDynamicGroupProvider.kt | 分页动态组 provider、请求/结果与失败契约 | 已实现 |
| .../tree/ActionDynamicGroupRegistry.kt | 版本化动态组 Provider 注册表 | 已实现 |
| .../tree/ActionDynamicGroupRegistryTest.kt | 快照不可变、generation handle、重复注册和关闭测试 | 已创建；Core JVM CI #383 通过 |
| .../navigation/DestinationDefinition.kt | 目标类型、参数 schema、实例/恢复策略 | 已实现 |
| .../navigation/DestinationRegistry.kt | 版本化、原子批量注册、Provider 注销 | 已实现 |
| .../navigation/NavigationRequest.kt | 类型化目标参数与导航启动模式 | 已实现 |
| .../navigation/NavigationHost.kt | Host/Entry/Snapshot/Host Registry 契约 | 已实现 |
| .../navigation/ScreenNavigator.kt | 串行导航、Back Stack、SINGLE_TOP/SINGLE_INSTANCE/REPLACE_TOP、popTo、回滚与恢复 | 已实现 |
| .../navigation/DestinationRegistryTest.kt | 目标注册原子性、参数类型/默认值、generation handle | 已创建；Core JVM CI #383 通过 |
| .../navigation/ScreenNavigatorTest.kt | 导航事务、回滚、并发、恢复和 Entry ID 唯一性 | 已创建；Core JVM CI #383 通过 |
| .../presentation/ActionPresentationTokens.kt | 颜色语义、布局、排版、形状、动效、Reduced Motion 与覆盖优先级 | 已实现 |
| .../presentation/ActionPresentationOverride.kt（内嵌类型） | 可选样式字段覆盖与默认值合并 | 已实现 |
| .../presentation/ActionPresentationResolver.kt | Definition/Surface/Kind 到最终样式 Token 解析 | 已实现 |
| .../presentation/ActionPresentationTokensTest.kt | Token 优先级、不可变性、尺寸与无障碍约束测试 | 已创建；Core JVM CI #383 通过 |
| .../shortcut/Shortcut.kt | 平台无关的逻辑键、修饰键、1–4 段快捷键序列、优先级和冲突判断 | 已实现；JVM 测试源码已添加 |
| .../shortcut/ShortcutScope.kt | Global/Application/Project/Editor/Component 层级作用域及祖先/后代冲突范围判定 | 已实现；JVM 测试源码已添加 |
| .../shortcut/ShortcutConflict.kt | 冲突请求与既有绑定的完整身份/作用域报告 | 已实现 |
| .../shortcut/ShortcutRegistry.kt | 原子注册、作用域冲突拒绝、不可变快照、按活动作用域解析、generation-safe 幂等注销与 close | 已实现；JVM 测试源码已添加 |
| .../shortcut/ShortcutSequenceResolver.kt | 基于不可变 RegistrySnapshot 的 1–4 段前缀解析；区分 NoMatch/Prefix/Complete/Deferred/Conflict，支持作用域隔离、确定性候选排序和不可变结果 | 已实现；JVM 测试源码已添加 |
| .../shortcut/ShortcutSequenceResolverTest.kt | 覆盖前缀、完整序列、单键回退延迟、作用域隔离、候选排序、长度边界和结果不可变性 | 已创建；Core JVM CI #383 通过 |
| .../shortcut/ShortcutTest.kt | 作用域层级隔离、不可变序列、序列长度、冲突范围、注册冲突/解析/注销/关闭和 ActionDefinition 快捷键能力测试 | 已创建；Core JVM CI #383 通过 |
| .../tree/ActionTreeNode.kt | DynamicGroupNode、Continuation、页大小限制 | 已实现 |
| .../execution/ActionExecutionPolicy.kt | Main/CPU/IO/继承/Serial/LimitedParallelism 调度与 DROP/JOIN/REPLACE/QUEUE/PARALLEL 策略 | 已实现 |
| .../execution/ActionExecutionContext.kt | Handler 进度上报与协程取消检查 | 已实现 |
| .../execution/ActionExecutionEvent.kt | 有界 SharedFlow 生命周期事件 | 已实现 |
| .../execution/ActionDispatcher.kt | Schema 强制校验、执行前状态复核、任务调度、超时、异常/取消转换；Serial 与 QUEUE 使用独立有序锁约束 | 已实现 |
| .../task/ActionTask.kt | StateFlow 任务状态、进度、await 与取消 | 已实现 |
| .../task/ActionTaskOwner.kt | SupervisorJob owner 生命周期与取消传播 | 已实现 |
| .../task/ActionTaskRegistry.kt | 并发去重、队列/替换准入、有限终态历史 | 已实现 |
| .../provider/ActionProvider.kt | Feature Provider 契约 | 已实现 |
| .../provider/ActionProviderRegistry.kt | Provider 批量注册、卸载与 generation handle | 已实现 |
| .../runtime/ActionRuntime.kt | Core 运行时组合根；统一拥有 Action/Provider/State/Task/DynamicGroup/Shortcut Registry、Dispatcher 与 Tree Resolver；对外仅发布只读 StateFlow 快照，状态写入校验 Action 注册归属；生命周期串行化、provider lease 代际安全状态清理、规范 DynamicGroupContinuation 分页入口和幂等关闭 | 已实现；当前尚未由新 Editor Host 装配 |
| .../feature/editor/EditorTextClipboardActionProvider.kt | Copy/Cut/Paste 定义、剪贴板/编辑器能力快照、Gateway 执行与会话校验 | Core Provider 源码已实现；仅在已废弃 editor/impl 历史 Runtime 中发现注册代码，不计为当前有效宿主接入 |
| .../feature/editor/EditorTextClipboardActionProviderTest.kt | Clipboard Provider 定义、能力状态、无效会话、Action ID 与 Gateway 执行测试 | 已创建；#383 曾在旧提交通过，不能代表当前 main HEAD 验证 |

| .../feature/editor/EditorSelectionActionProvider.kt | Select All/Clear Selection 生产 Provider；不可变能力快照、Context revision、宿主 Gateway、会话失效与取消语义 | 已实现；宿主接入待迁移 |
| .../runtime/ActionRuntimeTest.kt | Runtime Provider 注册/lease 注销、状态清理、显式卸载、幂等关闭、关闭后拒绝注册、快捷键生命周期、未注册 Action 状态写入拒绝、ActionTree 快照解析，以及 stale Provider lease 不得清理新一代 Provider 状态的回归测试 | 已创建；当前 HEAD CI 待验 |
| .../feature/editor/EditorSelectionActionProviderTest.kt | 稳定定义、空文档、全选状态、选择能力禁用、缺失会话、ID 校验与取消传播测试 | 已创建；#383 曾在旧提交通过；当前无有效 Editor Host 注册证据 |
| .../execution/ActionDispatcherTest.kt | 成功/失败/取消/超时/去重/队列/进度、Schema defaults、无 Schema 参数拒绝，以及 Serial + QUEUE 跨 Context 组合约束测试 | 已创建；当前 HEAD CI 待验证 |
| .../provider/ActionProviderRegistryTest.kt | Provider 原子注册、所有权和卸载测试 | 已创建；Core JVM CI #383 通过 |

上述“已实现”仅指源码已写入重构分支；测试、编译、依赖集成验证完成前，不标记为已验收。旧 Android Action API 仍在迁移阶段，不能视为已完成替换。

### 1.3.1 Editor Host 与 Actions 接线核对（main，2026-12-12）

| 核查对象 | 当前 main 证据 | 状态 |
|---|---|---|
| editor/impl/.../EditorActionRuntime.kt | 历史 View/Sora Editor Runtime；editor-core/README.md 明确说明根目录 editor/ 是 deprecated historical material | 不得作为新架构 Host 或 Phase 8 完成证据 |
| editor-core/editor-core/build.gradle.kts | 新 :editor-core:editor-core 模块已注册，并依赖 editor-api/runtime/presentation/tools/language/LSP/document 模块 | Gradle 集成模块存在；当前未找到 Action Runtime/Action Renderer 接线 |
| EditorRuntime.kt / EditorModuleGraph.kt | 在当前 main 搜索及目标模块预期路径核查中未发现对应生产源码 | 尚无新 Editor Host composition root 的可验证实现 |
| EditorTextClipboardActionProvider.kt | Core Provider 与 JVM 测试源码存在；历史 editor/impl Runtime 中有 Gateway 注册代码 | Provider 定义已实现；当前有效 Host 注册未实现/未证实 |
| EditorSelectionActionProvider.kt | Core Provider 与 JVM 测试源码存在 | 当前有效 Host 注册未实现/未证实 |
| core/actions/build.gradle.kts | 已新增 api(projects.core.actions.core) 与 api(projects.core.actions.compose)；旧 Navigation/Sora/Android UI 依赖暂留 | 聚合模块接线已完成；旧依赖需等业务调用链迁移后删除 |
| 旧 Actions API 调用方 | 仍检索到 ActionMenuUtils、FileTreeActionHandler、EditorActionsMenu、SelectAllAction 等旧调用 | 迁移未完成；旧定义和调用链仍需逐域替换 |

**重要更正：** 先前把 editor/impl 中的 EditorActionRuntime 认定为当前有效 Editor Host 是错误的。该目录属于已废弃的历史 View/Sora 编辑器栈。新架构的活动入口是 :editor-core:editor-core，但本轮没有找到它与 Unified Action System 的真实运行时接线；不能把旧 Runtime 的 Provider 注册、StateFlow 或 invoker 暴露为新编辑器已集成。

本轮已完成 core/actions/core 与 core/actions/compose 到 :core:actions 聚合模块的 Gradle api 接线，但不代表业务页面已迁移。后续仍需完成新 Editor Host 的生命周期/Context/Gateway 装配，并验证真实 Compose 页面订阅与 dispatch。

## 1.4 main 已包含 Compose Renderer 模块

当前 main 已注册物理 Android Library `:core:actions:compose` 与独立 Kotlin/JVM Core `:core:actions:core`。`core/actions/build.gradle.kts` 已通过 `api(projects.core.actions.core)` 与 `api(projects.core.actions.compose)` 接通并向下游暴露两者。Compose 模块自身依赖 Core 契约，Compose/Material3 类型不进入 JVM Core。旧 Navigation/Sora/UI 依赖暂时保留，待调用链完成迁移后再退役。

```text
core/actions/compose/
├── build.gradle.kts
├── consumer-rules.pro
└── src/
    ├── main/kotlin/com/zerostudio/idea/actions/compose/
    │   ├── ActionIconContent.kt
    │   ├── ActionInvoker.kt
    │   ├── keyboard/
    │   │   ├── AndroidShortcutKeyMapper.kt
    │   │   ├── ActionShortcutHandler.kt
    │   │   └── ActionShortcutInvoker.kt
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
    │       ├── ActionBottomSheet.kt
    │       ├── ActionProgressIndicator.kt
    │       └── ActionTooltip.kt
    │   ├── templates/menu/
    │   │   ├── ActionMenuTemplate.kt
    │   │   ├── StandardDropdownMenu.kt
    │   │   ├── GroupedMenu.kt
    │   │   ├── CheckboxMenu.kt
    │   │   ├── RadioMenu.kt
    │   │   ├── IconTextMenu.kt
    │   │   └── NestedMenu.kt
    │   └── templates/panels/
    │       └── TaskProgressPanel.kt
    └── androidTest/kotlin/com/zerostudio/idea/actions/compose/
        ├── ActionListItemTest.kt
        ├── ActionDropdownMenuTest.kt
        ├── ActionMenuTemplateTest.kt
        ├── ActionIconContentRegistryTest.kt
        ├── ActionProgressIndicatorTest.kt
        ├── ActionTooltipTest.kt
        └── templates/panels/TaskProgressPanelTest.kt
        └── keyboard/
            ├── AndroidShortcutKeyMapperTest.kt
            └── ActionShortcutHandlerTest.kt
```

| 文件 | 职责 | 状态 |
|---|---|---|
| `theme/ActionTheme.kt` | renderer-neutral tokens 到 MaterialTheme ColorScheme/Typography/Shape 的映射 | 已写入，待 Android 编译和视觉验证 |
| `ActionIconContent.kt` | typed host icon resolver routes 与 Compose content contract | 已写入，待集成验证 |
| `ActionIconContentRegistry.kt` | copy-on-write resolver snapshot、duplicate rejection、generation-safe unregister、close 与 accessible fallback | 已写入，待 Android 编译和 instrumentation 验证 |
| `ActionIconContentRegistryTest.kt` | resolver dispatch、missing-route fallback、duplicate key、generation handle 幂等及动态注册/注销触发 Compose 重组 | 已写入，待 instrumentation 执行 |
| `ActionInvoker.kt` | 显式 TaskOwner/Context/Policy/Parameters 到 ActionDispatcher 的入口 | 已写入，待生命周期集成验证 |
| `keyboard/AndroidShortcutKeyMapper.kt` | Android KeyEvent KeyDown 到 ShortcutStroke 的平台语义映射；AltGraph 归一化及已支持键集 | 已实现；mapper instrumentation source 已创建，CI 待验 |
| `keyboard/ActionShortcutHandler.kt` | Compose Preview key capture、active scope + immutable snapshot resolution、sequence timeout、Deferred fallback、ActionId callback；不直接调用 Handler | 已实现；Host instrumentation source 已创建，CI 待验 |
| `keyboard/ActionShortcutInvoker.kt` | 将 ActionId callback 通过 host-provided definition resolver 接入 ActionInvoker.invoke(..., SHORTCUT)；对 lookup miss 与 dispatch exception 显式回调 | 已实现；Editor Host composition root 尚需提供实际 Registry resolver/callback wiring |
| `keyboard/AndroidShortcutKeyMapperTest.kt` | Android key mapping、modifier normalization、Ctrl+RightAlt AltGraph 判定、普通 Ctrl+Alt 保留、KeyUp/repeat event suppression 和 numpad Enter 测试 | 已创建；当前 HEAD CI 待验 |
| `keyboard/ActionShortcutHandlerTest.kt` | Compose focus host 对单键 dispatch 及 chord mismatch 时 Deferred fallback 的 instrumentation | 已创建；CI 待验 |
| `ActionButton.kt` | FilledTonalButton 与 IconButton 的 Action 状态适配 | 已写入，待 UI 验证 |
| `ActionListItem.kt` | 列表项可见/禁用/选中/加载/进度/辅助文本/徽标/语义 | 已写入，含 instrumentation tests |
| `ActionToolbar.kt` | 多 surface 工具栏、组禁用传播、稳定快照投影 | 已写入，待 UI 验证 |
| `ActionDropdownMenu.kt` | Material3 下拉菜单渲染；按 ActionSurface 过滤并按 Snapshot revision 缓存节点；复合分组/子菜单/动态分页、复选/单选语义、不可见节点与多余分隔线归一化、祖先禁用原因、可选 header/footer 和动作后关闭策略 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionMenuTemplate.kt` | dropdown 模板公共引擎；模板 ID、呈现类型约束、Action Tree 快照和 slot 到组件渲染的组合 | 已实现；由具体模板入口复用 |
| `StandardDropdownMenu.kt` | 标准锚点下拉模板入口 | 已实现；待 CI 验证 |
| `GroupedMenu.kt` | 标题/分组/分隔线下拉模板入口 | 已实现；待 CI 验证 |
| `CheckboxMenu.kt` | 多选下拉模板；要求当前 Dropdown Surface 上的可见项均为 CHECKBOX_MENU_ITEM；可选 TriStateCheckbox Select All，选择状态和回调均由 Host 管理，动作后保持打开 | 已实现；待 CI 验证 |
| `RadioMenu.kt` | 单选下拉模板；可见 Dropdown Action 必须为 RADIO_MENU_ITEM、具有 ActionGroupId，且每个组恰好一个 checked 项；选择状态由 Host 管理 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `NestedMenu.kt` | 有界逐层级联菜单；Stable NodeId 路径、maximumDepth 1–8、菜单内 Back row、Compose BackHandler 与 Escape/Back/Backspace 键盘返回；执行和动态分页由 Host 管理 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `IconTextMenu.kt` | 图标/标题/辅助文本菜单；显示 ActionDefinition 中按优先级排序的主快捷键，支持 Apple/Windows/Linux/Android 修饰键标签，快捷键进入无障碍描述 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionMenuTemplateTest.kt` | 模板 ID、复选/单选语义、TriState Select All、dispatch/dismiss 策略、IconText 快捷键平台格式/优先级、类型约束、Surface 过滤、隐藏节点和分隔线归一化测试 | 测试源码已写入；待 CI 执行 |
| `ActionContextMenu.kt` | 指针偏移锚定的上下文菜单，支持目标 Surface 交集过滤、header/footer、快捷键标签和 Host 控制的关闭策略 | 已实现，待 UI 验证 |
| `ContextMenu.kt` | Editor/File Tree/Tab 三种规范上下文菜单模板；同时要求 CONTEXT_MENU 与目标 Surface，防止跨目标动作泄漏 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionContextMenuTemplateTest.kt` | 上下文模板 ID、文件树目标过滤、dispatch/dismiss、slot 行为测试 | 测试源码已写入，待 CI 执行 |
| `ActionSelectionToolbar.kt` | Selection surface 的工具栏适配 | 已写入，待 UI 验证 |
| `DispatchedActionSelectionToolbar.kt` | 收集 Editor Runtime 的 `StateFlow<ActionTreeSnapshot?>`；将 Selection Toolbar 动作节点交给 Runtime `invoke` 边界，并向宿主返回 Started/Joined/Dropped/Replaced/Rejected 准入结果 | 已写入；待 Compose 编译和宿主集成验证 |
| `ActionNavigationBar.kt` | Material3 Bottom Navigation；消费 NAVIGATION Surface、checked/visible/enabled 状态、祖先 Group/Submenu 禁用传播、badge 与宿主动作回调 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionNavigationRail.kt` | Navigation surface 的 Material3 Rail 适配 | 已写入，待 UI 验证 |
| `ActionNavigationDrawer.kt` | Material3 Modal/Dismissible/Permanent Drawer；消费 NAVIGATION Surface、checked selection、可见/禁用状态、祖先组禁用传播、可滚动内容及宿主 hoist 的 DrawerState | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionCommandPalette.kt` | context/tree/registry/provider revision 感知的多词搜索与限量结果 | 已写入，待 UI 验证 |
| `ActionCommandPaletteTest.kt` | 多词匹配 title/keywords 并排除非匹配项 | 测试源码已修正；当前 HEAD 的 Actions Core Validation 尚未完成，待最终编译与执行结果 |
| `ActionNavigationBarTest.kt` | Navigation Surface/visible 过滤、checked 语义、动作分派、祖先禁用阻断与 Submenu 展平 | 测试源码已创建；待 CI 编译与执行 |
| `ActionNavigationDrawerTest.kt` | Permanent/Modal/Dismissible Drawer、导航 Surface/visible 过滤、checked 语义、点击分派、内容呈现和父组禁用传播 | 测试源码已创建；待 CI 编译与执行 |
| `ActionDialog.kt` | Dialog 容器和 ConfirmationRequest 呈现 | 已写入，待 UI 验证 |
| `ActionBottomSheet.kt` | 可 hoist SheetState 的 Material3 ModalBottomSheet 容器 | 已写入，待 UI 验证 |
| `ActionProgressIndicator.kt` | Material3 determinate/indeterminate 进度呈现；校验有限 0..1 进度值，暴露进度范围、标签与状态语义，不接管任务生命周期 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `ActionTooltip.kt` | Material3 PlainTooltip 包装；支持调用方 hoist TooltipState，默认状态限于当前 Composition | 已实现；长按交互 instrumentation 源码已添加，待 CI 验证 |
| `ActionProgressIndicatorTest.kt` | 确定/不确定进度、百分比、说明文本及无障碍状态语义 | 已创建；待 CI 编译与执行 |
| `ActionTooltipTest.kt` | 验证长按 Action 控件显示 Tooltip | 已创建；待 CI 编译与执行 |
| `templates/panels/TaskProgressPanel.kt` | 基于 ActionTaskRegistry/StateFlow 的任务面板；支持 Owner 过滤、活动/终态排序、进度、协作取消、结果摘要和宿主详情 slot；任务生命周期仍由 ActionTaskOwner 管理 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `templates/panels/TaskProgressPanelTest.kt` | 真实 Dispatcher 任务的空状态、Owner 隔离、终态过滤和用户取消测试 | 测试源码已写入，待 CI 执行 |
| `ActionListItemTest.kt` | 点击、禁用、选中语义测试 | 已写入，待 instrumentation 执行 |

验证工作流现包含 `:core:actions:compose:assembleDebug` 和 `:core:actions:compose:compileDebugAndroidTestKotlin`；工作流通过前不得标记该模块编译或 UI 测试已验收。

### 1.5 当前 main 验证证据

| 验证项 | 证据 | 结果 |
|---|---|---|
| Core JVM cleanTest/test/check | Actions Core Validation #383，merge commit `170c0cd5bfb203c3b1b6d94db58b1a1a4c43ebc2` | 通过 |
| Compose Android 主源码/Android Test Kotlin 编译 | Actions Core Validation #531（commit `58d83a2`）`Compile Material3 Compose renderer and instrumentation test sources` 步骤 | Core JVM 与 Compose 主源码/AAR assemble 通过；Android Test Kotlin 编译失败：`ActionNavigationDrawerTest.kt`、`ActionTooltipTest.kt` 错误导入 `assertExists`。错误 import 已在后续 main 提交删除；NavigationBar 新增也待新 HEAD 验证 |
| 当前 main HEAD（本轮开发基线） | `58d83a22194472a7f39c3aedcad33c6897d30e54`；其后已有 test-import 修复与 NavigationBar 提交 | #531 在该旧 HEAD 失败；修复及新增组件尚无新 HEAD 结果。APK Build #3636 另因 Sora `androidx.collection`/`R` 编译问题失败。最新提交验证待执行 |

CI 详情：[Actions Core Validation #531](https://github.com/msmt2018/ZeroStudio/actions/runs/48970205448)；该 Run 的 Core JVM 通过，Compose instrumentation source compile 因两个错误 `assertExists` imports 失败，主 Compose Renderer/AAR assemble 已成功。两个 import 已删除，NavigationBar 已新增，但这些后续提交尚未由新 HEAD CI 验证。APK Build #3636 失败在独立的 `:editor-core:sora-editor:compileDebugKotlin`，错误涉及 `androidx.collection` 类型与 Sora `R` 资源符号，不是 Actions 编译错误。instrumentation tests 本身没有在该 workflow 执行。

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
- Android Gradle Plugin 的标准 sourceSet 需按最终模块结构调整；上图中的 `android/`、`compose/` 可先作为 package，而非直接作为 sourceSet。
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
                    Compose Renderer        Android Host Renderer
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

以下为 Compose Renderer 目录地图。已实现文件标记为 implemented；其余目录与文件仍是 planned，不能因出现在地图中就视为已创建。

    core/actions/
    ├── MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md
    ├── compose/
    │   ├── catalog/
    │   │   ├── MaterialComponentCatalog.kt
    │   │   ├── MaterialComponentVersion.kt
    │   │   ├── ActionComponentCatalog.kt
    │   │   ├── ActionTemplateDefinition.kt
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

### 7.1 已实现的目录源码与验证状态

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/src/main/.../catalog/MaterialComponentVersion.kt` | 严格 SemVer 与 Compose BOM 日历版本解析；记录 catalog API、Material3、Adaptive 与 Adaptive Navigation Suite 的独立依赖基线 | 已实现；版本边界测试源码已写入 |
| `compose/src/main/.../catalog/MaterialComponentCatalog.kt` | Material3/Compose UI 控件族目录；按类别、API 名称、依赖 artifact、稳定性、版本门槛、目录状态和文档链接检索 | 已实现；Adaptive Layout 需要明确 Adaptive 版本；Navigation Suite 独立 artifact 当前无显式版本，标记 planned |
| `compose/src/main/.../catalog/ActionComponentCatalog.kt` | 登记当前真实存在的 Action-aware Compose 组件、源码路径、测试路径、Surface 与 Material 组件映射 | 已实现；不保存 Composable、Handler 或生命周期对象 | 新增 Progress Indicator 与 Tooltip 的源码/测试登记。
| `compose/src/androidTest/.../catalog/ComponentCatalogTest.kt` | SemVer/BOM 解析、目录唯一性、检索、依赖版本门槛、组件源码/测试映射与验证状态 | 测试源码已写入；CI 尚未验证 |
| `compose/src/main/.../catalog/ActionTemplateDefinition.kt` | 模板 ID、参数类型约束、slot 基数、依赖、Surface、preset/fallback 与源码/测试验证契约 | 已实现；模板本身仍为 planned |
| `compose/src/main/.../catalog/ActionTemplateCatalog.kt` | 34 项菜单/视图模板元数据的不可变索引与查询 | 已实现；34 项中 9 项为 IMPLEMENTED / TEST_SOURCE_PRESENT、25 项仍为 PLANNED；不代表 CI 已验证 |
| `compose/src/androidTest/.../catalog/ActionTemplateCatalogTest.kt` | 模板全集、检索、依赖、唯一性、不可变性和参数/验证约束 | 测试源码已写入；待 CI 执行 |

目录 API 版本目前为 `1.0.0`。当前 Version Catalog 基线为 Compose BOM `2026.11.01`、Material3 `1.5.0`、Material3 Adaptive `1.3.0`。Navigation Suite 使用独立的 `androidx.compose.material3:material3-adaptive-navigation-suite` artifact；当前 Version Catalog 没有该 artifact 的明确版本，因此目录保留为 planned。Material3/Compose BOM 版本由调用方从 Version Catalog 显式提供；目录不参与 Gradle 依赖解析，也不宣称测试已通过。

### 7.2 关键职责与依赖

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

### 7.3 重要架构边界

- core 不依赖 androidx.compose.material3。
- compose/catalog 不作为 Core 业务 Registry；它是 UI 能力和示例的索引。
- ActionRegistry、DestinationRegistry、MaterialComponentCatalog、ActionTemplateCatalog 是四个不同职责域，不合并为一个万能注册中心。
- 业务模块优先调用稳定的 Action/Template API；直接使用官方 Material3 primitives 仍然允许，不强制所有普通界面经过 Action 层。
- 所有目录条目都应有状态：planned / implemented / deprecated，并附 API version 与测试状态。

## 8. 当前 main 状态与实施边界（2026-12-12）

当前实施分支为 `main`。PR #600 与 PR #612 已合并；本文件不再引用已完成合并的临时开发分支作为当前开发分支。

### 8.1 Phase 7 模板目录交付

已新增：
- `catalog/ActionTemplateDefinition.kt`：不可变模板契约；强类型 ID、类别、状态、验证等级、参数类型/约束、slot 基数、Action/Material 依赖、Surface、preset、fallback、源码与测试路径。
- `catalog/ActionTemplateCatalog.kt`：标准模板元数据索引，覆盖规范文档 §5 的 16 个菜单模板和 18 个视图模板，共 34 项；支持 ID、类别、Surface、状态、验证等级和文本/依赖检索。
- `catalog/ActionTemplateCatalogTest.kt`：目录完整性、状态真实性、查询、重复 ID、不可变性、参数约束和验证证据测试源码。

**状态边界：** 34 项目录中，9 个菜单模板（6 个 Dropdown 模板及 Editor/File Tree/Tab 三种上下文菜单）和 1 个视图模板（Task Progress Panel）已有正式入口，共 10 项标记为 `IMPLEMENTED` / `TEST_SOURCE_PRESENT`；其余 24 项仍为 `PLANNED`。`ActionMenuTemplate.kt` 提供共享渲染引擎，`ActionDropdownMenu.kt` 负责 Material3 组件呈现。Radio 已有独立模板入口并强制每个 ActionGroupId 恰好一个 checked 项；NestedMenu 已提供逐层 drill-down 导航、NodeId 路径、深度边界与 Back/Escape 返回；当前菜单呈现为一层面板并通过 Back row 恢复上级，而非同时弹出多个浮层。Core 已建立平台无关的 Shortcut/ShortcutScope 数据契约，并由 ActionDefinition 暴露有序快捷键备选项；IconText 显示优先级最高的快捷键。快捷键注册与冲突报告已由 ShortcutRegistry/ShortcutConflict 实现。本轮新增 compose/keyboard/AndroidShortcutKeyMapper.kt（Android KeyEvent 到平台无关 ShortcutStroke 的规范化映射，覆盖字母/数字/F1-F12/常见控制键及 AltGraph 归一化；过滤 KeyUp 与硬件长按 repeat events）、ActionShortcutHandler.kt（Compose Preview Key Event 捕获、作用域/快照 revision 失效、1–4 stroke 前缀匹配、可配置超时/Deferred fallback、失配时提交 fallback 并将当前 stroke 重新按 root binding 解析，向宿主发出 ActionId 而不直接调用业务 Handler）及 AndroidShortcutKeyMapperTest.kt（映射/修饰键/AltGraph/KeyUp/数字键盘 Enter instrumentation 测试源码）。该宿主层仅完成事件解析与 callback 发出；ActionId 到 ActionDispatcher/ActionInvoker 的 Editor Host composition root 绑定、焦点/生命周期实机验证尚未完成，不能标记快捷键功能验收。Gallery、独立 Shortcut 控件与完整无障碍/窗口矩阵仍未完成；Action Navigation Drawer、Tooltip 与 Progress Indicator 已有正式组件入口，仍待 CI/设备验证。目录不会实例化 Composable，不保存业务 Handler、回调或生命周期对象，也不会把依赖条目标记为已实现。

### 8.2 构建基线修复

`core/actions/build.gradle.kts` 原先引用不存在的 `libs.junit` Version Catalog accessor，GitHub Actions 在 Kotlin DSL 编译阶段失败。已修复为当前 Version Catalog 实际定义的 `libs.tests.junit`。修复提交之后的 Actions Core Validation、Compose Android 编译和 APK 构建必须重新执行；旧 SHA 上的失败不能用作修复后的验证结果。

### 8.3 旧 Actions 与废弃模块边界

- `editor/impl` 已废弃，不属于新 Actions 的宿主、迁移或实现目标。
- 旧 `ActionItem`、`ActionData`、`ActionsRegistry`、`ActionMenu` 等仍有调用方；迁移时按调用图直接替换定义和调用链，不增加 Adapter、Facade 或兼容桥。
- 旧文件只在其业务调用方尚未完成直接切换时作为待迁移源码存在；对应调用图切换并通过回归后删除。
- 当前 Core Provider 源码存在不等于业务 Feature 已接入；Phase 8 仍需确认有效宿主后逐个迁移并验收。
- Phase 9 Legacy Retirement 与 Phase 10 Hardening 均未完成。

### 8.4 验证记录

测试文件已提交不等于测试已执行。Actions Core Validation、Compose instrumentation、Android 编译和 APK 构建的状态，以当前 main HEAD 对应的 GitHub Actions run/job/step 为准；没有对应成功记录时一律标记为待验证。

## 9. 当前 main 接线与 CI 核对（2026-12-12）

- 核对分支：main；源码审计基准：cf35246e85d074b8977a4313b78b1e3ef36cb41f。
- `settings.gradle.kts` 已注册 `:core:actions`、`:core:actions:core`、`:core:actions:compose`；新 Editor Core 当前注册 11 个 `:editor-core:*` project。
- `core/actions/build.gradle.kts` 当前仍为旧 Android Library 依赖配置；没有 `api(projects.core.actions.core)` 或 `api(projects.core.actions.compose)`，并仍依赖 Navigation Fragment/UI、Sora 与 Android UI 相关库。
- `core/actions/core/build.gradle.kts` 是 Kotlin/JVM + Coroutines Core；`core/actions/compose/build.gradle.kts` 是 Android/Compose Renderer 并依赖 `projects.core.actions.core`。两个子模块各自存在不等于聚合模块已接通。
- `editor-core/editor-core/build.gradle.kts` 已建立新编辑器集成模块及对 editor-api/runtime/presentation/tools/language/LSP/document 模块的依赖；本轮未发现 EditorRuntime/EditorModuleGraph 或 Unified Action Runtime/Renderer 的有效接线。`editor/impl` 属于废弃历史 View/Sora 栈。
- 最新 push 工作流 Build Android APK #3332（Run ID `48936726678`）失败；APK build job `150511701811` 与 tests job `150511702072` 均在 `:editor-core:sora-editor:compileDebugKotlin` 失败。日志报告 `collection` / `IntSet` / `MutableIntList` 未解析，以及 Sora UI 源码中 `R` 未解析；APK 与 instrumentation 均未产出/执行。
- Actions Core Validation #383 的 Core JVM 通过属于旧提交历史证据，不代表当前 main HEAD。当前 HEAD 未取得 Actions Core / Compose Renderer 独立成功验证。
- 旧调用入口仍包括 `ActionMenuUtils`、`FileTreeActionHandler`、`EditorActionsMenu`、`SelectAllAction`；Legacy Retirement 未完成。

**地图结论：** Core contracts、Registry/Provider、Execution、Action Tree、Shortcut 与 Compose Renderer 的相当部分源码已存在；当前最大缺口不是继续堆叠组件数量，而是聚合模块依赖接线、新 Editor Host 装配、真实页面订阅/dispatch、旧调用链直接迁移，以及当前 HEAD 的独立构建和测试证据。

## 10. 本轮聚合模块接线（2026-12-12）

- 修改文件：`core/actions/build.gradle.kts`。
- 新增公开依赖：`api(projects.core.actions.core)`、`api(projects.core.actions.compose)`；确保聚合模块消费者可访问平台无关 Action contracts 与 Compose Material3 Renderer API。
- 旧 Navigation Fragment/UI、Sora、Android UI 依赖尚未删除；在旧 Actions 调用方直接迁移并通过回归前，贸然移除会破坏当前调用图。此处是增量接线，不是 Legacy Retirement 完成。
- 验证以本次代码提交触发的 Actions Core Validation 与 Android build run 为准；提交刚完成时 CI 尚未取得结论。


### 1.3.2 Core Runtime composition root（main，2026-12-12）

- 新增 `core/actions/core/.../runtime/ActionRuntime.kt`，将已有 ActionRegistry、ProviderRegistry、ActionStateStore、TaskRegistry、Dispatcher、DynamicGroupRegistry、ShortcutRegistry 与 ActionTreeResolver 装配为单一 Kotlin/JVM 生命周期对象。
- Runtime 由宿主注入 `ActionExecutionDispatchers`；不创建 Android/Compose 对象，也不持有 Activity/Fragment/View。任务 Owner 仍由 Application/Project/Editor/Screen 宿主按生命周期创建和关闭。
- Provider 注册/卸载与 Runtime close 串行化；注册 lease 关闭会同步清理该 Provider 的 ActionState；卸载 Provider 时取消其任务并清理状态。Runtime 对外只暴露 ActionRegistry 不可变 StateFlow 快照，不暴露可绕过 Runtime 生命周期的 Registry 写入口。
- Tree resolve / next-page resolve 在 Runtime 生命周期锁内捕获不可变 ActionRegistry 与 DynamicGroupRegistry 快照，再在锁外执行 suspend 解析；已开始解析允许按已捕获快照完成，关闭后禁止新注册和新解析。
- Runtime close 幂等，按 Provider → DynamicGroup → Shortcut → State → Resolver Cache → Action Registry 顺序释放。
- 新增 `ActionRuntimeTest.kt`，覆盖 Provider 注册/lease 注销、状态清理、显式 Provider 卸载、幂等关闭、关闭后拒绝注册和 ActionTree 解析。
- 边界：这只是 Actions Core 的正式组合根，不等于 `:editor-core:editor-core` 已建立 EditorRuntime/ModuleGraph，也不等于 Editor Clipboard/Selection Gateway 已连接真实编辑器文档与系统剪贴板。Phase 8 的新 Editor Host 装配和 Compose 页面接入仍未完成。


### 1.3.3 Runtime API ownership hardening（main，2026-12-12）

- `ActionRuntime` 不再公开可直接写入的 `ActionStateStore`、`ActionTaskRegistry`、`ActionTreeResolver` 或 `ActionRegistry` 实例；对宿主公开 `actionSnapshots`、`actionStateSnapshots`、`taskSnapshots` 等只读 StateFlow/快照视图，Action Dispatcher 仍作为唯一执行入口公开。
- 新增 `publishActionState(actionId, contextId, state)`，在 Runtime 生命周期锁内校验 Action 仍注册后才允许写入；`actionState(...)` 提供只读单项查询。Provider lease 注销仍清除该 Provider 所有 ActionState。
- Shortcut 快照读取与注册统一受 Runtime 生命周期保护；关闭后不再允许新快捷键注册或读取 Runtime 快捷键快照。
- Provider registration lease 的 close 采用 `try/finally`，确保底层注销异常时仍执行 Runtime 侧状态清理。
- Runtime 测试增加快捷键注册/注销生命周期和未注册 Action 状态发布拒绝用例。当前 CI 尚未验收。


### 1.4.1 Compose UI test runtime dependency correction（main，2026-12-12）

- `:core:actions:compose` 的 instrumentation 测试源码直接使用 `SemanticsNodeInteraction` 的断言扩展；仅声明 `ui-test-junit4` 在当前 Compose BOM 依赖解析下没有把 UI test API 提供给该 source set。
- Version Catalog 新增 `libs.androidx.compose.ui.test`（`androidx.compose.ui:ui-test`），Compose 模块显式声明 `androidTestImplementation(libs.androidx.compose.ui.test)`，并保留 `ui-test-junit4` 的 JUnit4 Rule 集成。
- `AndroidShortcutKeyMapperTest.kt` 改用 Android `KeyEvent(long, long, int, int, int, int)` 构造器，明确提供 downTime/eventTime，避免 Int/Long 参数错配。
- 当前 Actions Core Validation #467（Run ID `48954201519`）在 Core JVM 步骤通过后，Compose instrumentation Kotlin 编译失败；日志还发现上述 UI test API 缺失和 KeyEvent 构造参数类型错误。修复已提交，但本轮修复后的 CI 尚待执行，不能标记 Compose Android Test 编译通过。


### 1.4.2 Compose instrumentation assertion correction（main，2026-12-12）

- Actions Core Validation #481（Run ID `48956265757`）的 Core JVM verification 成功；Compose instrumentation source compile 仍失败，剩余明确错误为 `assertDoesNotExist` unresolved。此前新增 `androidx.compose.ui:ui-test` 依赖并不能消除该符号错误，因此不再把问题归因为单纯缺少依赖。
- 已将三个 Actions Compose instrumentation 测试中的不存在节点断言改为直接检查语义节点集合是否为空：`onAllNodesWithText(...).fetchSemanticsNodes().isEmpty()`，避免依赖当前构建环境无法解析的 `assertDoesNotExist` 扩展。
- 修改文件：
  - `compose/src/androidTest/.../ActionContextMenuTemplateTest.kt`
  - `compose/src/androidTest/.../ActionMenuTemplateTest.kt`
  - `compose/src/androidTest/.../templates/panels/TaskProgressPanelTest.kt`
- 同时保留前一轮 `AndroidShortcutKeyMapperTest.kt` 的六参数 `KeyEvent` 构造器修复，以及 `:core:actions:compose` 显式 `ui-test` API 依赖。没有更改生产 Action/Shortcut 语义。
- 最新修正已提交到 `main`，提交：`e186c9b`、`ef3bef9`、`9c6bd53`、`222b03a`、`a059d54`、`d60dde0`。前 3 个提交的替换表达式曾产生错误调用拼接，随后 3 个提交已逐文件修正；当前三个文件已复核，不含 `composeRuleassertTrue` 或 `assertDoesNotExist` 残留。
- 修复后完整 Compose Kotlin 编译仍待新 HEAD CI 结果；Core JVM 成功不等于 Compose 编译、instrumentation 执行或 APK 构建成功。Phase 7 继续保持未验收。


### 1.4.3 Compose UI test assertion API alignment（main，2026-12-12）

- Actions Core Validation #487（Run ID `48957491973`）的 Core JVM verification 成功；Compose instrumentation Kotlin 编译仍失败，日志明确指出三个测试文件中的 `assertExists` unresolved。此前仅替换 `assertDoesNotExist` 不足以通过当前依赖版本的编译。
- 对照 AndroidX 当前 `androidx.compose.ui:ui-test` API reference，`assertCountEquals(expectedSize)` 是公开的 `SemanticsNodeInteractionCollection` 断言；当前 API reference 未列出 `assertExists`。测试源码已统一改为通过 `onAllNodesWithText(text).assertCountEquals(1)` 验证节点存在，通过语义节点集合为空验证节点不存在。
- 三个测试文件均新增局部 `assertTextExists` helper，并删除 `assertExists` import；原有语义属性、交互点击和 Dispatcher 行为断言保持不变：
  - `ActionContextMenuTemplateTest.kt`
  - `ActionMenuTemplateTest.kt`
  - `TaskProgressPanelTest.kt`
- 修正提交：`74ca8c2`。复核三个文件均不再包含 `assertExists`、`assertDoesNotExist` 或先前误拼接的 `composeRuleassertTrue`。
- 该提交尚无对应 Actions Core Validation 完成结果。Core JVM #487 通过不代表 Compose instrumentation source compile 已通过；Phase 7 继续未验收。
- API 依据：[AndroidX Compose UI test package reference](https://developer.android.com/reference/kotlin/androidx/compose/ui/test/package-summary)。



### 1.4.4 Compose test API 根因最终校正（main，2026-12-12）

- 对照 AndroidX `SemanticsNodeInteraction` class API reference 后，确认 `assertExists()` 与 `assertDoesNotExist()` 是 `SemanticsNodeInteraction` 的公开成员方法，不是可导入的顶层扩展函数。#487 的实际编译错误来自三个测试文件中错误的 `import androidx.compose.ui.test.assertExists`，而非 Compose UI Test artifact 缺失。
- 已从三个测试文件移除错误的成员方法 import，恢复直接成员调用 `.assertExists()`；移除临时 `assertTextExists` / `assertCountEquals` helper，避免对原有语义断言增加“必须恰好一个匹配节点”的额外约束。不存在节点检查保留语义节点集合为空的实现。
- 修改文件：`ActionContextMenuTemplateTest.kt`、`ActionMenuTemplateTest.kt`、`TaskProgressPanelTest.kt`。复核结果：无 `assertExists` / `assertDoesNotExist` 错误 import、无临时 helper；三个文件共恢复 34 处直接 `assertExists()` 成员调用。
- 对应修正提交：`92abe45`、`f7f2241`、`85601b9`。最新 main HEAD 的 Actions Core Validation 仍需重新核验；在最新 HEAD CI 完成前，Compose source compile 与 Phase 7 均不验收。
- API 依据：[AndroidX SemanticsNodeInteraction API](https://developer.android.com/reference/kotlin/androidx/compose/ui/test/SemanticsNodeInteraction)。



### 1.3.4 ActionTaskRegistry active-count accounting（main，2026-12-12）

- 将 `ActionTaskRegistry.activeCount` 从每次遍历所有 active key 的 `sumOf` 改为锁内维护的 `activeTaskCount`，查询为 O(1)，准入容量检查也不再扫描所有 action/context/owner bucket。
- 普通准入在锁内将计数增加 1；REPLACE 准入以被替换任务数量计算净活动数，并在原子替换 active bucket 后写入新计数；finish 仅当对应 taskId 确实从当前 bucket 移除时扣减，避免旧 REPLACE 任务延迟结束时误减新任务的计数。
- 新增 `ActionTaskRegistryTest.replacementKeepsActiveCountConsistentWhenSupersededTasksFinishLater`，覆盖两个旧任务被替换、旧任务随后结束、新任务仍保持 active、最终归零的完整序列。
- 修改文件：生产源码 `ActionTaskRegistry.kt`；测试源码 `ActionTaskRegistryTest.kt`。提交：`ea304fa`、`ef22c6a`。
- 这是 Core Runtime 内部计数复杂度与替换生命周期一致性修复，不改变公开 ActionConcurrencyPolicy 行为。当前新提交 CI 尚待完成；不得提前标记为验证通过。


### 1.3.5 ActionDispatcher independent Serial/QUEUE lanes（main，2026-12-12）

- 修复 ActionDispatcher 将 ActionExecutionPolicy.Serial(key) 与 ActionConcurrencyPolicy.QUEUE 拼接为单一复合 lane 的缺陷。复合键会导致相同 Serial key 下不同 Action Context 的任务获得不同 Mutex，从而绕过本应跨 Context 生效的串行约束。
- 现在使用两组独立的有界 Mutex stripe：Serial lane 由 Serial.key 决定；Queue lane 由 ActionExecutionKey(actionId, contextId, ownerId) 决定。任务始终按 Serial → Queue → LimitedParallelism permit 的固定顺序获取约束，避免锁顺序反转。
- 新增 ActionDispatcherTest.serialAndQueuePoliciesRemainIndependentAcrossContexts：第一个任务持有共享 Serial lane 时，第二个不同 Context 的任务即使使用 QUEUE，也必须保持 QUEUED，直到第一个任务释放。
- 修改文件：生产源码 ActionDispatcher.kt；测试源码 ActionDispatcherTest.kt。提交：1349f27、10737ad。
- 此修复保留各策略原有身份范围：Serial 跨 Action/Context 共享 key；QUEUE 仅按 Action/Context/Owner 排队。当前 HEAD CI 尚待验证。


### 1.4.1 Phase 7 — Progress 与 Tooltip 独立控件（main，2026-12-12）

- 新增 `ActionProgressIndicator`：支持 indeterminate 与 determinate 两种状态；对进度值进行有限性及 0..1 范围校验；提供标签、辅助说明、百分比展示与 ProgressBarRangeInfo/stateDescription 无障碍语义。组件只渲染输入快照，不拥有任务或取消生命周期。
- 新增 `ActionTooltip`：基于 Material3 `TooltipBox`/`PlainTooltip`，支持调用方提供 TooltipState 协调键盘/宿主状态；默认 TooltipState 为 Composition-scoped。
- 新增对应 Android instrumentation tests，并将两项组件及其测试路径登记进 `ActionComponentCatalog.standard()`。
- 修改/新增：`ActionProgressIndicator.kt`、`ActionTooltip.kt`、两个组件测试、`ActionComponentCatalog.kt`、`ComponentCatalogTest.kt`。
- 本轮组件源码与测试已提交；最新 Actions Core Validation #504 只验证此前 HEAD，尚不包含本轮新增文件。当前 HEAD 必须等待后续 CI。


## 7. 2026-12-14 main 审计校正与后续源码地图

本节为本次审计后的权威补充，覆盖早期章节中关于新 Editor Runtime 不存在的过期描述。源码审计基线为 main commit `0ad73999b72cc0daddccd6ad1e3c84c434491bf8`（2026-12-13）；随后新增的本组提交仅完善规划文档。

### 7.1 Editor Runtime 当前状态

当前活动模块为 `:editor-core:editor-runtime`，生产源码：
- `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt`
- `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSessionHandle.kt`

它已尝试组合 Core ActionRuntime、注册 EditorSelectionActionProvider，并按 EditorSession 建立 TaskOwner、Context StateFlow 和关闭路径。它不是根目录 `editor/impl` 的历史 Runtime。

但递归 main tree 中未找到其引用的 `EditorActionContextFactory` 与 `EditorSessionSelectionGateway` 声明；EditorActionRuntime 也未注册已有的 EditorTextClipboardActionProvider。当前不能将其判定为可编译且完整的 Editor Host 集成。它与实际 Compose Editor 页面、ActionTree 快照订阅、ActionInvoker 分发的接线仍需完成。

### 7.2 Phase 5 / 7 / 8 / 9 / 10 规划文档

- [Interaction Design System](./INTERACTION_DESIGN_SYSTEM.md)
- [Interaction Design Upgrade Source Map](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)
- [Phase 5/7/8/9/10 Implementation Plan and Source Map](./PHASE_5_7_8_9_10_IMPLEMENTATION_PLAN_AND_SOURCE_MAP.md)

### 7.3 规划与迁移约束

- Phase 5 复用现有 DestinationRegistry、NavigationHostRegistry、ScreenNavigator；新增 Host adapter 前先盘点应用现有导航栈。
- Phase 7 在现有 Compose 组件上升级，不推倒重写；Haptic/Motion/Focus/Gesture policy 必须有真实消费者。
- Phase 8 先修复 Editor Runtime 缺失类型与 Clipboard Provider 注册，再接入实际 Compose Editor Host；随后按 Editor、File/Project、Terminal/Build、Debugger/Git、Designer/Preview/AI/Extensions 迁移。
- Phase 9 仅在调用图清零后删除旧 ActionItem/ActionData/ActionsRegistry/ActionMenu 及旧调用链，不增加兼容桥。
- Phase 10 以固定设备/构建/数据集的可复现基线为前提，覆盖并发、恢复、内存、Compose 帧时间和无障碍矩阵。

以上为计划状态，不代表阶段已实现或验收。


### 7.4 Phase 7 renderer adoption update — 2026-12-14

Latest production touchpoints updated on main:
- `core/actions/compose/.../components/ActionDropdownMenu.kt`: non-null state-description semantics assignment.
- `.../ActionNavigationRail.kt` and `.../ActionNavigationDrawer.kt`: transition-only navigation haptics; drawer selected/unavailable semantics.
- `.../ActionCommandPalette.kt`: IME Search dispatch for the first interactable command.
- `.../ActionDialog.kt`: confirmation haptic at the explicit confirm boundary.

These are current implementation changes only. They do not close the full Phase 7 scope or prove host integration, lifecycle restoration, focus restoration, predictive Back, or device accessibility behavior.


## 2026-12-15 — Phase 8 active Editor Runtime source-map delta

The following paths are now present in the active `:editor-core:editor-runtime` module:

| Path | Responsibility | Status |
|---|---|---|
| `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt` | Composition root; registers selection and clipboard providers, owns per-session handles and invalidates context state on detach | Implemented; exact-head build/runtime verification pending |
| `.../actions/EditorActionContextFactory.kt` | Captures a version-consistent, immutable ActionContext and closes the temporary DocumentSnapshot lease | Implemented |
| `.../actions/EditorSessionSelectionGateway.kt` | Live-session lookup, stale-context fencing, Select All and Clear Selection through EditorSession cursor APIs | Implemented |
| `.../actions/EditorSessionClipboardGateway.kt` | Android clipboard integration, bounded snapshot reads, 4 MiB explicit cap and version-bound Cut/Paste transactions | Implemented |
| `editor-core/editor-runtime/build.gradle.kts` | Exposes `:core:actions:core` as an API dependency | Updated |

The previous “missing ContextFactory / SelectionGateway” blocker is resolved at source level. The following integration is still absent: a production Compose editor host that observes `EditorActionSessionHandle.contextState`, resolves a stable ActionTree, collects the corresponding snapshots and routes invocations through a host-owned ActionInvoker. Do not mark Phase 8 complete until that path and the remaining feature domains are wired.


## 2026-12-15 source-map reconciliation note

Earlier baseline descriptions of the active Editor Runtime are superseded by the current roadmap addendum: `:editor-core:editor-runtime` contains Selection and Clipboard adapters and registers both providers. The principal integration gap is the live Compose Editor Host snapshot collection and host-owned ActionInvoker dispatch. Navigation Host adapters, broader feature-provider migrations, direct legacy caller migration/deletion and Phase 10 measured hardening remain open. Use the phase-specific plan/source-map document as the detailed source ownership record; do not infer acceptance from listed source files.
