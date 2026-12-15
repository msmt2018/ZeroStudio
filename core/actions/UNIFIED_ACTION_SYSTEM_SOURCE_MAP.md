# Unified Action System — 源码文件地图

> Phase 5/7/8/9/10 分阶段细化地图参见 [`PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md`](./PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md)，分批开发顺序与验收出口参见 [`PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md`](./PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md)。计划路径须经当前 Git Tree/API gap 审计，不能作为现存文件或已实现能力证据。


> 本文区分当前仓库已检索到的文件与目标架构建议新增文件。目标路径是设计建议，不代表这些文件已存在。

## 1. 当前模块入口

基线说明（2026-12-12 main 核对）：旧 Actions 调用图以迁移前 main 为基线；PR #600、#612、#618、#619 已合并。当前 :core:actions 仍是 Android Library；本轮已在 build.gradle.kts 通过 api(projects.core.actions.core) 与 api(projects.core.actions.compose) 接通两个新子模块。旧 Navigation/Sora/Android UI 依赖暂时保留，待旧调用方直接迁移后再清理。editor/impl 已由 editor-core/README.md 明确标记为历史废弃目录，其中的 EditorActionRuntime 不属于当前有效 Editor Host。新编辑器活动 Gradle 模块为 :editor-core:editor-core；:editor-core:editor-runtime 现包含 Unified Action 的 EditorSession Gateway、上下文工厂和本 PR 新增的 EditorActionRuntime composition root；:editor-core:editor-core/Compose Host 尚未装配该 runtime。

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
| .../execution/ActionDispatcher.kt | Schema 强制校验、执行前状态复核、任务调度、超时、异常/取消转换 | 已实现 |
| .../task/ActionTask.kt | StateFlow 任务状态、进度、await 与取消 | 已实现 |
| .../task/ActionTaskOwner.kt | SupervisorJob owner 生命周期与取消传播 | 已实现 |
| .../task/ActionTaskRegistry.kt | 并发去重、队列/替换准入、有限终态历史 | 已实现 |
| .../provider/ActionProvider.kt | Feature Provider 契约 | 已实现 |
| .../provider/ActionProviderRegistry.kt | Provider 批量注册、卸载与 generation handle | 已实现 |
| .../runtime/ActionRuntime.kt | Core 运行时组合根；统一拥有 Action/Provider/State/Task/DynamicGroup/Shortcut Registry、Dispatcher 与 Tree Resolver；对外仅发布只读 StateFlow 快照，状态写入校验 Action 注册归属；生命周期串行化、provider lease 代际安全状态清理、规范 DynamicGroupContinuation 分页入口和幂等关闭 | 已实现；当前尚未由新 Editor Host 装配 |
| .../feature/editor/EditorTextClipboardActionProvider.kt | Copy/Cut/Paste 定义、剪贴板/编辑器能力快照、Gateway 执行与会话校验 | Core Provider 已由当前 EditorActionRuntime 注册；EditorSessionClipboardGateway 与 AndroidEditorClipboardPort 已接线；Compose Editor Host 实例化仍待完成 |
| .../feature/editor/EditorTextClipboardActionProviderTest.kt | Clipboard Provider 定义、能力状态、无效会话、Action ID 与 Gateway 执行测试 | 已创建；#383 曾在旧提交通过，不能代表当前 main HEAD 验证 |

| .../feature/editor/EditorSelectionActionProvider.kt | Select All/Clear Selection 生产 Provider；不可变能力快照、Context revision、宿主 Gateway、会话失效与取消语义 | 已由当前 EditorActionRuntime 注册；Compose Editor Host 实例化仍待完成 |
| .../runtime/ActionRuntimeTest.kt | Runtime Provider 注册/lease 注销、状态清理、显式卸载、幂等关闭、关闭后拒绝注册、快捷键生命周期、未注册 Action 状态写入拒绝、ActionTree 快照解析，以及 stale Provider lease 不得清理新一代 Provider 状态的回归测试 | 已创建；当前 HEAD CI 待验 |
| .../feature/editor/EditorSelectionActionProviderTest.kt | 稳定定义、空文档、全选状态、选择能力禁用、缺失会话、ID 校验与取消传播测试 | 已创建；#383 曾在旧提交通过；当前无有效 Editor Host 注册证据 |
| .../execution/ActionDispatcherTest.kt | 成功/失败/取消/超时/去重/队列/进度、Schema defaults 与无 Schema 参数拒绝测试 | 已创建；Core JVM CI #383 通过 |
| .../provider/ActionProviderRegistryTest.kt | Provider 原子注册、所有权和卸载测试 | 已创建；Core JVM CI #383 通过 |

上述“已实现”仅指源码已写入重构分支；测试、编译、依赖集成验证完成前，不标记为已验收。旧 Android Action API 仍在迁移阶段，不能视为已完成替换。

### 1.3.1 Editor Host 与 Actions 接线核对（main，2026-12-12）

| 核查对象 | 当前 main 证据 | 状态 |
|---|---|---|
| editor/impl/.../EditorActionRuntime.kt | 历史 View/Sora Editor Runtime；editor-core/README.md 明确说明根目录 editor/ 是 deprecated historical material | 不得作为新架构 Host 或 Phase 8 完成证据 |
| editor-core/editor-core/build.gradle.kts | 新 :editor-core:editor-core 模块已注册，并依赖 editor-api/runtime/presentation/tools/language/LSP/document 模块 | Gradle 集成模块存在；当前未找到 Action Runtime/Action Renderer 接线 |
| EditorRuntime.kt / EditorModuleGraph.kt | 在当前 main 搜索及目标模块预期路径核查中未发现对应生产源码 | 尚无新 Editor Host composition root 的可验证实现 |
| EditorTextClipboardActionProvider.kt | Core Provider、JVM 测试、EditorSessionClipboardGateway、AndroidEditorClipboardPort 均存在 | 当前 EditorActionRuntime 已注册；真实 Editor Host 装配仍未完成 |
| EditorSelectionActionProvider.kt | Core Provider、JVM 测试和 EditorSessionSelectionGateway 均存在 | 当前 EditorActionRuntime 已注册；真实 Editor Host 装配仍未完成 |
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
    │   ├── host/
    │   │   ├── ComposeActionHost.kt
    │   │   └── ComposeActionHostState.kt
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
    │       ├── ActionNavigationDrawer.kt
    │       ├── ActionNavigationBar.kt
    │       ├── ActionNavigationTabs.kt
    │       ├── ActionContentStatePanel.kt
    │       ├── ActionPanel.kt
    │       ├── ActionCommandPalette.kt
    │       ├── ActionDialog.kt
    │       └── ActionBottomSheet.kt
    │   ├── templates/menu/
    │   │   ├── ActionMenuTemplate.kt
    │   │   ├── StandardDropdownMenu.kt
    │   │   ├── GroupedMenu.kt
    │   │   ├── CheckboxMenu.kt
    │   │   ├── RadioMenu.kt
    │   │   ├── IconTextMenu.kt
    │   │   ├── NestedMenu.kt
    │   │   ├── NavigationDrawerTemplate.kt
    │   │   ├── NavigationRailTemplate.kt
    │   └── templates/panels/
    │       ├── ActionPanelTemplate.kt
    │       └── TaskProgressPanel.kt
    └── androidTest/kotlin/com/zerostudio/idea/actions/compose/
        ├── ActionListItemTest.kt
        ├── ActionDropdownMenuTest.kt
        ├── ActionMenuTemplateTest.kt
        ├── ActionIconContentRegistryTest.kt
        ├── templates/panels/ActionPanelTemplateTest.kt
        ├── templates/panels/TaskProgressPanelTest.kt
        ├── host/
        │   └── ComposeActionHostTest.kt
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
| `host/ComposeActionHost.kt` | 生命周期中立的 Compose Host binding；按 tree/context/registry/retry generation 解析；拒绝过期快照与不可交互动作；禁止在 Host dispose 后再次派发 | Run #475 编译通过；instrumentation 尚未设备执行 |
| `host/ComposeActionHostState.kt` | Loading/Ready/Failed 状态；Ready 固定 tree definition 与 resolution generation；Failed 不保留 Throwable | Run #475 编译通过 |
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
| `ActionNavigationRail.kt` | Navigation surface 的 Material3 Rail 适配；祖先 Group/Submenu 禁用状态向下传播 | 已写入；模板和 instrumentation source 已登记，待 CI 验证 |
| `ActionNavigationDrawer.kt` | Material3 Modal/Dismissible/Permanent Drawer；消费 NAVIGATION Surface、checked selection、可见/禁用状态、祖先组禁用传播、可滚动内容及宿主 hoist 的 DrawerState | 已实现；模板和 instrumentation source 已登记，待 CI 验证 |
| `ActionCommandPalette.kt` | context/tree/registry/provider revision 感知的多词搜索与限量结果 | 已写入，待 UI 验证 |
| `ActionCommandPaletteTest.kt` | 多词匹配 title/keywords 并排除非匹配项 | 测试源码已修正；当前 HEAD 的 Actions Core Validation 尚未完成，待最终编译与执行结果 |
| `ActionDialog.kt` | Dialog 容器和 ConfirmationRequest 呈现 | 已写入，待 UI 验证 |
| `ActionBottomSheet.kt` | 可 hoist SheetState 的 Material3 ModalBottomSheet 容器 | 已写入，待 UI 验证 |
| `templates/panels/TaskProgressPanel.kt` | 基于 ActionTaskRegistry/StateFlow 的任务面板；支持 Owner 过滤、活动/终态排序、进度、协作取消、结果摘要和宿主详情 slot；任务生命周期仍由 ActionTaskOwner 管理 | 已实现；instrumentation 源码已添加，待 CI 验证 |
| `templates/panels/TaskProgressPanelTest.kt` | 真实 Dispatcher 任务的空状态、Owner 隔离、终态过滤和用户取消测试 | 测试源码已写入，待 CI 执行 |
| `ActionListItemTest.kt` | 点击、禁用、选中语义测试 | 已写入，待 instrumentation 执行 |
| `host/ComposeActionHostTest.kt` | 验证 Runtime/Provider/Dispatcher 实际派发、retry 期间旧快照拒绝、Host dispose 后拒绝新派发且已提交任务继续完成 | Run #475 编译通过；未在设备执行 |

验证工作流现包含 `:core:actions:compose:assembleDebug` 和 `:core:actions:compose:compileDebugAndroidTestKotlin`；工作流通过前不得标记该模块编译或 UI 测试已验收。

### 1.5 当前 main 验证证据

| 验证项 | 证据 | 结果 |
|---|---|---|
| Core JVM cleanTest/test/check | Actions Core Validation #383，merge commit `170c0cd5bfb203c3b1b6d94db58b1a1a4c43ebc2` | 通过 |
| Compose Android 主源码/Android Test Kotlin 编译 | 同一工作流的 `Compile Material3 Compose renderer and instrumentation test sources` 步骤 | 失败：`TaskProgressPanelTest.kt` unresolved reference `assertDoesNotExist` |
| 当前 main HEAD（本轮文档核对基线） | `d80f0665a9bdc7a1c943f2ee45b48199339d8085` | 后续文档提交触发的 #386/#387 被更新提交取消；最后一份完整结果仍为 #383，当前 HEAD 尚无成功验证结论 |

CI 详情：[Actions Core Validation #383](https://github.com/msmt2018/ZeroStudio/actions/runs/48932481565)；后续文档提交触发的验证 Run #386/#387 均因同一分支有更新提交而取消。因此 Core JVM 测试可记为 #383 通过；Compose 模块不得记为编译通过，instrumentation 也尚未执行。当前 HEAD 的验证结论待最新 Run。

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
│   │   ├── NavigationTabsTemplate.kt
│   │   ├── ActionContentStateTemplates.kt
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
| `compose/src/main/.../catalog/ActionComponentCatalog.kt` | 登记当前真实存在的 Action-aware Compose 组件、源码路径、测试路径、Surface 与 Material 组件映射 | 已实现；不保存 Composable、Handler 或生命周期对象 |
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

**状态边界：** 34 项目录中，9 个菜单模板（6 个 Dropdown 模板及 Editor/File Tree/Tab 三种上下文菜单）和 1 个视图模板（Task Progress Panel）已有正式入口，共 10 项标记为 `IMPLEMENTED` / `TEST_SOURCE_PRESENT`；其余 24 项仍为 `PLANNED`。`ActionMenuTemplate.kt` 提供共享渲染引擎，`ActionDropdownMenu.kt` 负责 Material3 组件呈现。Radio 已有独立模板入口并强制每个 ActionGroupId 恰好一个 checked 项；NestedMenu 已提供逐层 drill-down 导航、NodeId 路径、深度边界与 Back/Escape 返回；当前菜单呈现为一层面板并通过 Back row 恢复上级，而非同时弹出多个浮层。Core 已建立平台无关的 Shortcut/ShortcutScope 数据契约，并由 ActionDefinition 暴露有序快捷键备选项；IconText 显示优先级最高的快捷键。快捷键注册与冲突报告已由 ShortcutRegistry/ShortcutConflict 实现。本轮新增 compose/keyboard/AndroidShortcutKeyMapper.kt（Android KeyEvent 到平台无关 ShortcutStroke 的规范化映射，覆盖字母/数字/F1-F12/常见控制键及 AltGraph 归一化；过滤 KeyUp 与硬件长按 repeat events）、ActionShortcutHandler.kt（Compose Preview Key Event 捕获、作用域/快照 revision 失效、1–4 stroke 前缀匹配、可配置超时/Deferred fallback、失配时提交 fallback 并将当前 stroke 重新按 root binding 解析，向宿主发出 ActionId 而不直接调用业务 Handler）及 AndroidShortcutKeyMapperTest.kt（映射/修饰键/AltGraph/KeyUp/数字键盘 Enter instrumentation 测试源码）。该宿主层仅完成事件解析与 callback 发出；ActionId 到 ActionDispatcher/ActionInvoker 的 Editor Host composition root 绑定、焦点/生命周期实机验证尚未完成，不能标记快捷键功能验收。Gallery、Drawer、独立 Shortcut/Tooltip/Progress 控件与完整无障碍/窗口矩阵仍未完成。目录不会实例化 Composable，不保存业务 Handler、回调或生命周期对象，也不会把依赖条目标记为已实现。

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

- 核对分支：main；源码审计基准：5bc52749c81eeb50badbc240b18204a5a50c38e9。
- `settings.gradle.kts` 已注册 `:core:actions`、`:core:actions:core`、`:core:actions:compose`；新 Editor Core 当前注册 11 个 `:editor-core:*` project。
- `core/actions/build.gradle.kts` 已通过 `api(projects.core.actions.core)` 与 `api(projects.core.actions.compose)` 接通新 Core/Renderer；旧 Navigation Fragment/UI、Sora 与 Android UI 依赖仍暂留，需待旧调用链直接迁移后清理。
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


## 11. Compose Action Host binding（持续开发分支，2026-12-12）

本批次在 `feat/unified-actions-production` 上新增正式 Compose Host binding，尚未合并至 main：

| 文件 | 职责 | 当前状态 |
|---|---|---|
| `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/host/ComposeActionHostState.kt` | Loading/Ready/Failed 状态；Ready 固定 tree definition 与 retry generation；Failed 不保留 Throwable | Run #475 编译通过 |
| `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/host/ComposeActionHost.kt` | 连接 ActionRuntime、ActionTaskOwner、ActionContext、ActionTreeDefinition、ActionInvoker；按 tree/context/registry/retry generation 解析；拒绝过期树、不可交互动作和 dispose 后派发 | Run #475 编译通过 |
| `core/actions/compose/src/androidTest/kotlin/com/zerostudio/idea/actions/compose/host/ComposeActionHostTest.kt` | 使用真实 Runtime/Provider/Dispatcher 验证派发、retry 失效、Owner 任务跨 Composition dispose 完成 | Run #475 编译通过；未在设备执行 |

**生命周期边界：** ComposeActionHost 不创建或关闭 ActionRuntime/ActionTaskOwner。离开 Composition 只取消本组件尚未完成的树解析，不会取消已经交给外部 Owner 的任务。Application/Project/Editor/Screen 宿主必须负责创建与关闭对应 Owner。

**调用约束：** invoke 只接受当前解析树中的 ActionId，并核对 ActionContextId/Revision 与 Registry version；UI 层预检查不代替 ActionDispatcher 的执行前 evaluate。旧 ActionItem/ActionData/ActionsRegistry 未被包装或暴露；旧调用方迁移和旧源码删除仍未完成。

## 12. 当前分支验证阻塞与修复记录（2026-12-12）

- main 基线提交：`5bc52749c81eeb50badbc240b18204a5a50c38e9`。
- Actions Core Validation Run #467（Run ID `48954201519`）：`:core:actions:core:compileKotlin`、`:core:actions:core:compileTestKotlin` 和隔离 Core JVM verification 成功；`:core:actions:compose:compileDebugAndroidTestKotlin` 失败。
- 失败日志明确指出 `ActionContextMenuTemplateTest.kt`、`ActionMenuTemplateTest.kt`、`TaskProgressPanelTest.kt` 的 `assertExists` / `assertDoesNotExist` 导入无法解析，以及 `AndroidShortcutKeyMapperTest.kt` 的 KeyEvent 时间戳参数存在 Int/Long 类型不匹配。
- 持续分支已将存在性断言改为受支持的显示语义断言，并通过 `onAllNodesWithText(...).fetchSemanticsNodes()` 验证缺失节点；KeyEvent 测试改用明确的 Long downTime/eventTime 构造参数。PR #632 head `973257953b1d7438e772a57e964c2e1e7325cdc0` 的 Actions Core Validation Run #469（Run ID `48955098485`）已成功：Core JVM verification、Compose Renderer assemble 与 Android Test Kotlin source compilation 全部成功。instrumentation 测试只完成源码编译，尚未在设备上执行。
- 同一 main 提交的 Build Android APK Run #3492 中，APK build job 在 `apt-get update` 读取 Microsoft Ubuntu 源时收到 HTTP 403，尚未进入 Gradle APK 编译；tests job 在原生测试依赖构建步骤运行中。此环境失败不能归因于 Actions 源码，也不能作为构建成功证据。
- 新增的 ComposeActionHost instrumentation 测试源码已由 Run #469 编译，但尚未在设备上执行。PR #632 head 对应 Build Android APK Run #3494（Run ID `48955098597`）目前 pending。Phase 7/8 均未验收；Phase 9 Legacy Retirement 未开始。


## 13. Legacy API 清理与调用图审计（基线 main `5bc52749c81eeb50badbc240b18204a5a50c38e9`）

### 13.1 已删除的重复身份源码

以下 6 个位于 aggregate 旧模块 `core/actions/src/main/java/.../actions/core/` 的重复身份类型，与新 `:core:actions:core` 的 `model` 类型并存，且 GitHub 全仓代码搜索未发现外部调用；原唯一测试只验证这些旧副本，已一并删除：

- `core/actions/src/main/java/com/zerostudio/idea/actions/core/context/ActionContextId.kt`
- `core/actions/src/main/java/com/zerostudio/idea/actions/core/context/ActionRevision.kt`
- `core/actions/src/main/java/com/zerostudio/idea/actions/core/identity/ActionId.kt`
- `core/actions/src/main/java/com/zerostudio/idea/actions/core/identity/ActionGroupId.kt`
- `core/actions/src/main/java/com/zerostudio/idea/actions/core/identity/ActionProviderId.kt`
- `core/actions/src/main/java/com/zerostudio/idea/actions/core/identity/ActionTaskId.kt`
- 对应旧测试 `core/actions/src/test/java/com/zerostudio/idea/actions/core/identity/ActionIdentityTest.kt`

这些不是兼容层，也没有保留包装类；canonical identity 类型只保留在新 Core 模块。

### 13.2 Legacy 调用图搜索基线

基于 main 基线的 GitHub code search，后续迁移必须覆盖实际调用方，而不是只重写 core API：

- `execAction(`：94 个仓库命中，其中 85 个位于 `core/app/src/main/java/com/zerostudio/idea/actions/`。目录分布：`filetree` 23、`editor` 13、`menu` 13、`etc` 13、`code` 10、`file` 3、`build` 3、`sidebar` 3、`cursor` 2、`text` 2。
- `ActionsRegistry.getInstance`：5 个调用点；包含 `ActionMenuUtils`、`EditorSidebarActions`、`EditorActivityActions`、`FileTreeActionHandler` 与 Markdown preview 注册路径。
- `ActionData(`：10 个命中，集中于 `ActionMenuUtils`、`EditorSidebarActions`、`FileTreeActionHandler`、`EditorHandlerActivity`。
- `ActionItem`：55 个仓库命中，48 个位于 app/actions 与旧核心调用路径。
- 旧 aggregate API 源码仍有 12 个文件：`ActionData.java`、`ActionItem.kt`、`ActionMenu.kt`、`ActionStyle.kt`、`ActionsRegistry.kt`、`EditorActionItem.kt`、`SidebarActionItem.kt`、`FillMenuParams.kt`、`OnActionClickListener.kt`、`actionUtils.kt`、`internal/DefaultActionsRegistry.kt`、`locations/CodeActionsMenu.kt`。

### 13.3 直接迁移规则与前置条件

- 不得建立 `ActionItemAdapter`、`ActionDataAdapter`、旧 `ActionsRegistry` Facade 或双写注册机制。
- 先完成新 Editor Host composition root，再按 Editor/Text/Selection、Code Actions、Menu、File Tree/Git、Build、Preview、Sidebar/Navigation 分域迁移 Provider/Handler/Tree/Context 与实际 UI 调用方。
- 当前 `editor-core/editor-core` 只有 `EditorLineIndex`、`SoraCodeEditor`、`SoraCodeEditorState` 等过渡渲染源码；`editor-api` 有 `EditorSession` / `EditorFacade` / `EditorEngine` 契约，但全仓尚未找到生产级 `EditorSession` 实现。不得以旧 `EditorHandlerActivity` 或旧 `editor/impl` 作为新 Host 兼容层。该缺口必须先由 Editor Host 实现解决。
- 每个域的调用方完成迁移、行为回归通过后，删除对应旧 Action 类；所有旧 API 引用清零后再删除本节列出的 12 个 aggregate API 文件及旧 Android Navigation/Sora 依赖。


## 1.4 新 Editor Session 的 Selection Action 接线（PR #632，2026-12-12）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `editor-core/editor-runtime/.../actions/EditorActionContextFactory.kt` | 从同一 DocumentSnapshot / EditorState 版本捕获 ActionDocumentSnapshot 与方向性 UTF-8 byte selection；不复制文本、不持有快照 | 已实现；测试源码已添加 |
| `editor-core/editor-runtime/.../actions/EditorSessionSelectionGateway.kt` | 将 Select All / Clear Selection 通过稳定 session resolver 直接委派给 EditorSession；执行前校验文档身份、版本、长度、只读元数据及主光标方向性选择端点，并以全部光标判断是否存在选区 | 已实现；测试源码已添加 |
| `editor-core/editor-runtime/build.gradle.kts` | 以 API 依赖暴露 Unified Actions Core 契约 | 已接入；CI 待验证 |
| `EditorSelectionActionProvider` | 复用已有平台无关 Provider 定义，不复制 Action 定义或增加旧 API 适配 | Provider 已存在；本批提供真实 EditorSession Gateway |

历史记录：该阶段最初只覆盖 Editor Selection Provider。2026-12-13 后续批次已增加 Clipboard Gateway/Provider 和统一 Editor Runtime composition root；Compose Editor Host 注册/StateFlow 消费及旧 Sora/Legacy 调用链迁移仍未完成；不能将本批记为 Phase 8 验收。


## 1.5 当前 Editor Runtime 的 Actions 接线（PR #632）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `editor-core/editor-runtime/.../actions/EditorActionContextFactory.kt` | 从同一版本的 DocumentSnapshot / EditorState 捕获不可变 ActionContext；有界重试；只携带文档元数据和主光标方向性端点 | 已实现；JVM 测试源码已存在 |
| `editor-core/editor-runtime/.../actions/EditorSessionSelectionGateway.kt` | 每次操作通过 session ID 解析真实 EditorSession；重新验证 document ID/version/length/lineCount/read-only/主光标选区；实现 Select All / Clear Selection | 已实现；JVM 测试源码已存在 |
| `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt` | 真实 Editor Runtime composition root；统一创建 ActionRuntime 并注册 Clipboard + Selection Provider；按 session ID 管理会话句柄；串行关闭 Provider、Runtime 与会话 Owner | 本批扩展；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorActionSessionHandle.kt` | 每个 EditorSession 独立的 ActionTaskOwner、单调递增 ContextRevision、Loading/Ready/Failed StateFlow Context 发布、固定长度 SHA-256 全 EditorState 指纹和 detach 生命周期 | 本批新增；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorSessionSelectionGatewayTest.kt` | Selection Gateway 与 Runtime Provider 注册、上下文发布、重复 session ID、owner 关闭和次级光标选区测试 | 已扩展；CI 待验证 |
| `editor-core/editor-runtime/build.gradle.kts` | 暴露 Editor API 与 Actions Core；Android Coroutine dispatcher 依赖 | 已接线 |

边界：该 composition root 当前已注册 EditorSelectionActionProvider 与 EditorTextClipboardActionProvider。Compose Editor Host 的实际 Runtime/Tree/Renderer 装配、Sora widget 到 EditorSession 的正式绑定、旧业务调用链直接迁移仍未完成。历史 `editor/impl/EditorActionRuntime` 不属于本实现，也未被复用。


## 1.6 Editor Session Clipboard Gateway（PR #632）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `editor-core/editor-runtime/.../actions/EditorActionSessionContextResolver.kt` | 统一验证 session ID、Context ID/Revision、Document ID/version/byteLength/lineCount/read-only、主光标方向性选择和完整 EditorState SHA-256 指纹；返回显式拥有 DocumentSnapshot lease 的对象 | 新增；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorClipboardPort.kt` | Host-owned suspend plain-text clipboard port；readPlainText(maxBytes) 在平台边界按 UTF-8 字节预算读取；Core Runtime 不持有 Android Context/ClipboardManager | 新增；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorSessionClipboardGateway.kt` | Copy/Cut/Paste；多光标 selection coalesce；按 UTF-8 byte range 有界读取；256 KiB 默认/512 KiB 上限；Cut/Paste 经 AdvancedEditorCommand.ReplaceSelections 提交 | 新增；JVM 测试源码已添加 |
| `editor-core/editor-runtime/.../actions/EditorSessionSelectionGateway.kt` | 复用统一 Context Resolver；Select All / Clear Selection 在 mutation 前再次验证 Context | 重构；原有 JVM 测试需复验 |
| `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt` | 注册 Clipboard + Selection 两个正式 Provider；关闭时按逆注册顺序释放 Provider | 已接线；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorSessionClipboardGatewayTest.kt` | 多光标 Copy/Cut、事务命令、Paste、只读、过大文本、stale Context、非法 UTF-16 和取消传播测试 | 新增；CI 待验证 |
| `editor-core/editor-core/.../clipboard/AndroidEditorClipboardPort.kt` | application-scoped Android ClipboardManager 实现；主线程访问；只读取 text/plain，不将 URI/Intent/HTML-only 强制转换为文本 | 新增；instrumentation 待执行 |
| `editor-core/editor-core/.../clipboard/AndroidEditorClipboardPortTest.kt` | Android plain-text 读写、多条目顺序、非文本 payload 拒绝和调用方 byte budget 测试 | 新增；instrumentation 待执行 |

**安全与资源边界：** Clipboard Gateway 只从同一版本的 DocumentSnapshot 读取被选中范围，不调用 document-wide text API；所有读取受最大字节数限制。Cut 先成功写入剪贴板，再提交 session 的 selection-replacement command，避免 clipboard 写入失败导致文档文本丢失。命令结果仍由 EditorSession/Document transaction pipeline 决定。Snapshot lease 在所有正常、失败和取消路径关闭。

| `editor-core/editor-core/build.gradle.kts` | 以 API 依赖暴露 Editor Runtime host contracts；注册 Android instrumentation runner 与测试依赖 | 已接线；CI 待验证 |
| `.github/workflows/actions-core-validation.yml` | 验证 Actions Core、Compose Renderer、Editor Runtime JVM Gateway、Android Editor clipboard adapter 及 instrumentation Kotlin source compile | 已扩展；CI 待验证 |

**尚未完成：** 当前 Editor Host 尚未装配 AndroidEditorClipboardPort、EditorActionRuntime、ComposeActionHost 和真实 ActionTree；Sora/旧业务调用链尚未迁移。此批不构成 Phase 8 或 Phase 9 验收。


## 1.5 Material3 NavigationBar badge API correction (PR #632, 2026-12-13)

- `ActionNavigationBar.kt` 的 `NavigationBarItem` 调用移除了当前 Material3 API 不存在的 `badge` named argument。该调用在 Actions Core Validation #558 的 Compose Renderer/Test Source Compile 步骤中导致 Kotlin 编译失败。
- ActionState badge text 现由 icon slot 中的 `Box` + Material3 `Badge` overlay 呈现；图标/标题、checked/enabled state 和 host-owned action callback 语义保持原样。Badge 只在非空文本时渲染。
- 这是基于当前 CI 编译诊断的 API 修复。修复提交后新 HEAD 的 Actions Core Validation 仍需重新运行；Phase 7 继续不验收。

## 1.6 Editor action catalog and canonical surface trees (PR #632, 2026-12-13)

| File | Responsibility | Status |
|---|---|---|
| `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorActionTrees.kt` | Exposes stable `EditorActionIds` and immutable canonical ActionTree definitions for Editor context menu, selection toolbar and command palette; trees reference the registered provider action IDs and contain no Android/Compose dependencies | Added; JVM test source added |
| `core/actions/core/src/test/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorActionTreesTest.kt` | Verifies per-surface action membership, stable tree identities, deterministic ordering and unique node IDs | Added; CI pending |
| `.../EditorTextClipboardActionProvider.kt` | Uses shared `EditorActionIds` rather than private duplicated action ID literals | Refactored |
| `.../EditorSelectionActionProvider.kt` | Uses shared `EditorActionIds` rather than private duplicated action ID literals | Refactored |

**Integration boundary:** These canonical trees make the already registered Editor actions addressable from the new Core/Compose host without recreating legacy ActionItem/Menu objects. They are catalog definitions, not a claim that the active editor UI has been mounted; the real Editor Host still must supply live ActionContext, ActionTaskOwner, runtime lifecycle and ComposeActionHost binding. Legacy Sora runtime remains deprecated and is not used as an integration path.


## 1.7 Editor Document History Actions（PR #632，2026-12-13）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `core/actions/core/.../feature/editor/EditorHistoryActionProvider.kt` | 新增平台无关 Undo/Redo Provider、不可变能力快照、稳定 ActionId、上下文绑定的 evaluate/execute 与取消传播 | 已实现；JVM 测试源码已添加 |
| `core/actions/core/.../feature/editor/EditorActionTrees.kt` | 新增 `ide.editor.history.undo` / `ide.editor.history.redo`；Context Menu 与 Command Palette 加入 History 分组，Selection Toolbar 不暴露历史动作 | 已扩展 |
| `core/actions/core/src/test/.../feature/editor/EditorHistoryActionProviderTest.kt` | 覆盖稳定定义、历史可用状态、缺失 session、执行委派、Action ID mismatch 与 cancellation | 新增；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorSessionHistoryGateway.kt` | 对当前 ActionContext/session/document snapshot 执行完整 stale-context 校验；读取 EditorDocument.canUndo/canRedo；Undo/Redo 直接委派 EditorDocument.undo()/redo() 并映射 HistoryOperationResult | 新增；CI 待验证 |
| `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt` | 统一注册 History、Selection、Clipboard Provider；close 时按逆注册顺序注销 | 已扩展；CI 待验证 |
| `editor-core/editor-runtime/src/test/.../EditorSessionSelectionGatewayTest.kt` | 增加真实 EditorSession History Gateway 委派、不可用历史与 stale context 拒绝测试；Runtime 注册数与 Undo/Redo action identity 断言 | 已扩展；CI 待验证 |
| `core/actions/core/src/test/.../EditorActionTreesTest.kt` | 验证 Context Menu/Command Palette 包含 History actions，Selection Toolbar 仍仅包含剪贴板动作 | 已扩展；CI 待验证 |

**历史权威边界：** 新 Provider/Gateway 不创建平行 undo stack，不缓存历史游标，也不直接修改 Piece Tree。文档历史仍由 `EditorDocument` 独占；Gateway 只在当前 Context 有效时调用 `undo()` / `redo()`。UI 的 enabled 状态是快照提示，执行边界再次读取 canUndo/canRedo，且仍处理文档并发导致的 HistoryOperationResult.Unavailable。

**当前验证状态：** 最新提交前一轮 Actions Core Validation 的 Core JVM 与 Compose Renderer 编译步骤成功，但 Editor Runtime Gateway 步骤被 `:editor-core:document-engine:compileDebugKotlin` 中的 PieceTreeUtf8CoordinateIndex 未解析符号阻塞；当前新增 History Provider/Gateway 尚未取得 CI 验证。Editor Host Compose 页面装配、历史快捷键绑定与旧 Action caller 迁移仍未完成。Phase 8/9 不验收。


## 1.8 Editor Compose Action Surface integration（PR #632，2026-12-13）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `editor-core/editor-runtime/.../actions/EditorActionSessionHandle.kt` | 新增终态 `EditorActionContextState.Detached`；使用 publication lock 将 closed 标记与 Detached 状态原子发布，避免正在执行的 Context capture 在 detach 后重新发布 Ready/Failed/Loading | 已修改；JVM 回归测试已扩展 |
| `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt` | 新增 `ownsSession(handle)`，在 runtime 生命周期锁内验证 exact handle identity、attached 状态与 runtime open 状态 | 已修改；JVM 回归测试已扩展 |
| `editor-core/editor-core/.../actions/EditorActionSurfaceHost.kt` | 新增正式 Compose Editor Action Surface：订阅 Session Context StateFlow；处理 Loading/Failed/Detached；Ready 时将当前 context、session owner、ActionTree 和策略传给 ComposeActionHost；所有调用仍经 ActionInvoker/Dispatcher | 新增；由 Editor Core Android compile 验证 |
| `editor-core/editor-core/.../actions/AndroidEditorActionRuntimeFactory.kt` | 使用 application Context 创建 AndroidEditorClipboardPort 并注入 EditorActionRuntime；dispatchers 和 clipboard dispatcher 可注入；Factory 不拥有创建出的 Runtime | 新增 |
| `editor-core/editor-core/src/androidTest/.../actions/AndroidEditorActionRuntimeFactoryTest.kt` | 验证 Android factory 创建的 Runtime 注册 Copy/Cut/Paste、Selection、Undo/Redo 七个 built-in actions，close 后注销 Provider | 新增；instrumentation source compile 待 CI |
| `editor-core/editor-core/build.gradle.kts` | 以 API 依赖暴露 `:core:actions:compose`，并显式声明 Android Coroutines dispatcher artifact，支持默认 Main.immediate clipboard dispatch | 已修改 |

**生命周期边界：** EditorActionSurfaceHost 不创建/关闭 EditorActionRuntime 或 ActionTaskOwner。Runtime/Session handle 由 Editor owner 持有；handle detach 会先发布不可逆的 Detached 状态，再从 resolver 移除 session、关闭 task owner 和 collector。错误 runtime、已 detach handle 或已关闭 runtime 不得 dispatch。ComposeActionHost 仍执行 tree/context/registry revision 检查，ActionDispatcher 仍负责执行前权威 evaluate。

**尚未完成且不可混淆：** 本批提供真实的 Editor Session → Compose Action Host 接线组件和 Android Runtime factory，但没有将其伪装成完整编辑器页面集成。当前 `:editor-core:editor-core` 尚未提供可核验的生产 EditorEngine/EditorSession 实现；现有 Sora Compose 过渡桥接不等于新的 EditorSession 双向事务实现。因此上层活动 Editor 页面仍需由真实 EditorSession/EditorEngine owner 创建 runtime、attach session、选择 EditorActionTrees 并消费 EditorActionSurfaceHost。旧 Editor Action 调用链也尚未迁移/删除。Phase 8/9 继续不验收。


## 1.9 Action Overflow Menu surface（PR #632，2026-12-13）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `core/actions/compose/.../components/ActionOverflowMenu.kt` | 受控状态的 Material3 Overflow Menu；默认垂直省略号触发器可替换；复用 ActionDropdownMenu 的 OVERFLOW_MENU Surface、动态分页、快捷键标签、头尾插槽、目标 Surface 过滤与 dispatch/dismiss 策略 | 新增；CI 待验证 |
| `core/actions/compose/src/androidTest/.../ActionOverflowMenuTest.kt` | 覆盖受控展开/关闭、动作只分发一次、Surface 过滤与多选后保持打开 | 新增；CI 待验证 |
| `core/actions/compose/.../catalog/ActionComponentCatalog.kt` | 将 action.overflow-menu 登记为真实组件，关联源码、Material3 DropdownMenu/IconButton 与测试路径 | 已更新 |
| `core/actions/compose/src/androidTest/.../catalog/ComponentCatalogTest.kt` | 验证 Overflow Menu 的目录记录与测试源码状态 | 已更新 |

**边界：** 该组件只提供完整的 Overflow 菜单入口，不负责自动测量 Toolbar 可用宽度或拆分主操作/溢出操作；拆分策略需要独立的确定性布局模型与窗口尺寸测试。expanded 由宿主持有，所有动作仍通过原 Action host callback 进入统一执行链。此批不代表 Phase 7 验收。


## 1.10 Reusable Action Menu Item renderers（PR #632，2026-12-13）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `core/actions/compose/.../components/ActionMenuItem.kt` | 独立渲染已解析 Action 的标准、Checkbox、Radio 菜单项；统一处理 parent enabled、disabledReason、destructive 文本语义、subtitle、icon、badge、loading、shortcut label 和 Checkbox 三态/Radio selected 语义 | 新增；CI 待验证 |
| `core/actions/compose/.../components/ActionDropdownMenu.kt` | 移除内嵌重复菜单行实现，按 presentationKind 委派到 ActionMenuItem / ActionCheckboxMenuItem / ActionRadioMenuItem；树过滤、分组、子菜单、动态分页与 dismiss 语义保留 | 重构；CI 待验证 |
| `core/actions/compose/src/androidTest/.../ActionMenuItemTest.kt` | 覆盖 Checkbox Indeterminate/Role、Radio selected/disabledReason、普通菜单项单次 dispatch | 新增；CI 待验证 |
| `core/actions/compose/.../catalog/ActionComponentCatalog.kt` | 登记标准、Checkbox、Radio 三种菜单项组件与对应 Surface/PresentationKind/Material API | 已更新 |
| `core/actions/compose/src/androidTest/.../catalog/ComponentCatalogTest.kt` | 验证三种菜单项目录项与测试源码状态 | 已更新 |

**设计边界：** Menu Item renderer 只消费 immutable resolved node，不修改 ActionState、不持有 ActionHandler，也不直接调用 Dispatcher。Checkbox/Radio 的 checked/indeterminate 值来自宿主提供的 ActionState；Radio 分组互斥仍由 RadioMenu 模板校验。ActionDropdownMenu 只负责树遍历、分组/子菜单和 Surface 过滤，避免不同菜单模板各自复制状态语义。


## 1.11 Action Switch / Segmented / Chip controls（PR #632，2026-12-13）

| 实际文件 | 职责 | 状态 |
|---|---|---|
| `core/actions/core/.../model/ActionDefinition.kt` | 扩展 `ActionPresentationKind`：`SWITCH_MENU_ITEM`、`SEGMENTED_ITEM`、`CHIP`；Core 仍不依赖 Compose | 已修改 |
| `core/actions/compose/.../components/ActionMenuItem.kt` | 新增 `ActionSwitchMenuItem`；使用宿主发布的 checked 状态，提供 Switch role/toggleableState、disabledReason、图标、快捷键和加载语义 | 已实现；instrumentation 源码已添加 |
| `core/actions/compose/.../components/ActionDropdownMenu.kt` | 将 `SWITCH_MENU_ITEM` 路由到独立 Switch row，保持统一 Action callback 与 dismiss policy | 已修改 |
| `core/actions/compose/.../components/ActionSegmentedControl.kt` | 使用 Material 3 SingleChoiceSegmentedButtonRow；校验至少两个可见选项、单一非空 ActionGroupId、唯一 ActionId/NodeId、无 indeterminate 且恰好一个 checked option；不在本地修改选择状态 | 新增；instrumentation 源码已添加 |
| `core/actions/compose/.../components/ActionChip.kt` | 使用 Material 3 FilterChip；读取 checked/visible/enabled/loading/badge，拒绝不兼容的 indeterminate 状态；支持 Action surface tokens | 新增；instrumentation 源码已添加 |
| `core/actions/compose/.../components/ActionToolbar.kt` | 将 CHIP presentation 路由到 ActionChip；其他按钮继续走既有 Button/IconButton renderer | 已修改 |
| `core/actions/compose/.../catalog/ActionComponentCatalog.kt` | 登记 Switch Menu Item、Segmented Control 和 Action Chip 的真实源码、Surface、PresentationKind、Material3 对应控件及测试路径 | 已修改 |
| `core/actions/compose/src/androidTest/.../ActionMenuItemTest.kt` | 增加 Switch role、On/Off toggleable semantics 与 exactly-once dispatch 测试 | 已扩展 |
| `core/actions/compose/src/androidTest/.../ActionSegmentedControlTest.kt` | 覆盖 host-owned selected state、dispatch、空选择及混合 ActionGroup 拒绝 | 新增 |
| `core/actions/compose/src/androidTest/.../ActionChipTest.kt` | 覆盖 FilterChip dispatch、selection 不被本地修改及 disabled state | 新增 |
| `core/actions/compose/src/androidTest/.../catalog/ComponentCatalogTest.kt` | 校验三个新组件的目录注册和源码/测试映射 | 已扩展 |

**行为边界：** Switch/Chip/Segmented 的 checked 状态均来自不可变 ResolvedActionTreeNode.ActionState。UI 只发起 Action callback，不自行更新 Core 状态。Segmented Control 是单选 ActionGroup renderer，不能把同组节点拆成独立按钮；ActionChip 是二态 FilterChip，不接受 indeterminate。该批只补齐三个控件族，不代表 Phase 7 完成。

**验证状态：** 本批源码与测试已推送至 PR #632 当前分支；当前 HEAD 的 Actions Core Validation 尚未取得结果。instrumentation test source compile 与设备执行必须分别记录，不提前标记通过。


### 1.11 Nested dropdown template integration and renderer compilation corrections (PR #632, 2026-12-13)

| 文件 | 修改职责 | 状态 |
|---|---|---|
| `compose/.../templates/menu/ActionMenuTemplate.kt` | `NESTED` template ID routes to `NestedMenu` drill-down renderer; exposes and validates maximumDepth 1–8 (default 5) | 已修改 |
| `compose/.../templates/menu/NestedMenu.kt` | Leaf rows use shared `ActionMenuItem`, reusing selection semantics, destructive style, shortcut labels, badge/loading, icons and disabled reasons; host-owned dispatch | 已修改 |
| `compose/.../components/ActionChip.kt` | Cache cross-module nullable icon/badge properties in locals to fix Kotlin smart-cast compile errors | 已修改 |
| `compose/.../components/ActionMenuItem.kt` | Cache cross-module nullable icon/badge properties in locals to fix Kotlin smart-cast compile errors | 已修改 |
| `compose/.../components/ActionSegmentedControl.kt` | Cache cross-module nullable icon property in local to fix Kotlin smart-cast compile error | 已修改 |
| `compose/.../components/ActionDropdownMenu.kt` | Add explicit Material3 `DropdownMenuItem` import | 已修改 |
| `compose/.../androidTest/.../ActionMenuTemplateTest.kt` | Exercise nested traversal through canonical `ActionMenuTemplateKind.NESTED` and configured depth; retain direct boundary coverage | 已修改 |
| `compose/README.md` | Document NestedMenu routing, state/dispatch ownership and depth contract | 已更新 |

CI diagnosis: Actions Core Validation #618 isolated Core JVM verification succeeded, but Compose renderer Kotlin compilation failed on the above smart-cast and missing-import diagnostics. These fixes are pushed; only a workflow run against the new HEAD can verify compilation. The old failure is not marked passed.


## 1.12 Adaptive Action Toolbar overflow allocation（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionToolbarLayoutPlanner.kt` | 纯 Kotlin 确定性宽度分配；强制主操作、可溢出操作、优先级与稳定顺序；预留溢出触发器和间距；检查重复 NodeId、负宽度与整数溢出 | 新增；CI 待验证 |
| `compose/.../components/ActionAdaptiveToolbar.kt` | 使用 BoxWithConstraints 获取可用宽度；按 host 提供的完整 action footprint 分配主工具栏与溢出菜单；保留原 snapshot 的 Context/Tree/Registry revision；过滤后继续复用 ActionToolbar/ActionOverflowMenu | 新增；CI 待验证 |
| `compose/.../components/ActionToolbar.kt` | 新增可配置 itemSpacing，使测量分配和实际 Toolbar spacing 使用同一值 | 修改；CI 待验证 |
| `compose/.../catalog/ActionComponentCatalog.kt` | 注册 action.adaptive-toolbar、Material3 Row/DropdownMenu 依赖和 instrumentation source | 修改 |
| `compose/src/androidTest/.../ActionToolbarLayoutPlannerTest.kt` | 覆盖无溢出、优先级与稳定顺序、强制主操作、零宽度和重复身份 | 新增；CI 待验证 |
| `compose/src/androidTest/.../ActionAdaptiveToolbarTest.kt` | 覆盖受限宽度下动作进入溢出菜单以及宿主 dispatch 回调 | 新增；CI 待验证 |
| `compose/README.md` | 记录 actionWidth 测量契约、overflow eligibility、优先级、状态与生命周期边界 | 更新 |

**分配规则：** 只有同时声明 TOOLBAR 和 OVERFLOW_MENU 的 Action 才能从主工具栏移入溢出菜单；仅声明 OVERFLOW_MENU 的动作始终显示在溢出菜单；其余工具栏动作是 mandatory，不会被静默隐藏。溢出触发器宽度和主工具栏/触发器间距会在 optional allocation 前预留。优先级相同时保留树中的原始顺序。

**限制与验证：** 宿主必须提供每个 Action 的完整实际宽度（包括控件自身水平 padding）；该组件不通过标题字符数估算尺寸。mandatory actions 无法在剩余宽度内放下时，主工具栏保留这些动作并依赖其既有横向滚动，不会将其错误地移入 overflow。当前新增测试只有源码，尚未执行；需要对窄屏/宽屏、动态窗口 resize、RTL、fontScale 和不同触控密度继续扩展测试。Phase 7 不验收，Phase 8/9 不推进。


## 1.13 Action message / status / progress feedback system（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `components/ActionFeedbackColors.kt` | ActionFeedbackStatus 与 success/warning/error/info/neutral 颜色映射；默认绿色成功、琥珀色警告、Material error、primary 信息色；支持宿主逐项覆盖 | 新增；CI 待验证 |
| `components/ActionStatusIndicator.kt` | DOT / BADGE / INLINE 三种状态样式；统一无障碍 contentDescription/stateDescription | 新增；CI 待验证 |
| `components/ActionMessageCard.kt` | INLINE / COMPACT / BANNER / CARD 消息样式；severity 映射语义色；dismiss/action slot 由宿主负责 | 新增；CI 待验证 |
| `components/ActionProgressIndicator.kt` | LINEAR / CIRCULAR / RING / DOTS；determinate/indeterminate、中心百分比、尺寸/线宽/颜色、reduced-motion dots 与进度语义 | 重构；CI 待验证 |
| `templates/state/ActionMessageTemplate.kt` | 消息模板：标题、样式、色板、宿主动作与关闭回调 | 新增；CI 待验证 |
| `templates/state/ActionStatusTemplate.kt` | 状态卡片：状态、说明、进度样式、取消、详情与动作 slots | 新增；CI 待验证 |
| `theme/ActionTheme.kt` | 增加菜单进度样式与反馈色板覆盖；暴露 reduced-motion 读取边界 | 修改；CI 待验证 |
| `components/ActionMenuItem.kt` | 将 ActionState.loading/progress/progressText 接入共享进度 Renderer | 修改；CI 待验证 |
| `templates/panels/TaskProgressPanel.kt` | 复用统一状态和进度 Renderer，开放样式与颜色配置 | 修改；CI 待验证 |
| Catalog / instrumentation / README / Roadmap | 注册组件与模板、覆盖状态/颜色/进度样式和回调测试，更新开发地图 | 修改；CI 待验证 |

**状态映射：** SUCCESS→绿色；WARNING/PARTIAL_SUCCESS→琥珀色；ERROR→Material error；RUNNING/INFO→primary；QUEUED/IDLE/CANCELLED→neutral。状态事实仍来自 Core ActionMessage/ActionTaskSnapshot，颜色只属于 Renderer 投影。

**进度规则：** `null` 表示 indeterminate；有限 0..1 表示 determinate。LINEAR/CIRCULAR 使用 Material3 ProgressIndicator；RING 使用 Canvas 圆弧以支持完整轨道和中心内容；DOTS 提供低占用的简约反馈。所有样式都保留 ProgressBarRangeInfo/stateDescription。Reduced Motion 下 DOTS 停止脉冲动画。

**模板目录：** 本批把已有 `menu.toolbar.overflow` 提升为已实现，并新增 `view.message.notice`、`view.state.status`。目录总数 36：14 implemented / 22 planned。状态仅代表源码与测试路径存在，不代表 CI_VERIFIED 或设备 UI 验收。




## 1.14 Action Quick Actions surface and template（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionQuickActions.kt` | 新增正式 Quick Actions 面板；基于不可变 ActionTreeSnapshot，只呈现显式声明 QUICK_ACTIONS surface 的可见动作；宿主提供 pinned/recent/frequent/suggested 四类稳定 NodeId 排序 | 新增；CI 待验证 |
| `compose/.../templates/menu/QuickActionsTemplate.kt` | 实现 `menu.quick.actions` 正式模板入口；提供 host-owned header/footer/empty slots、可本地化分组标签和每组数量上限 | 新增；CI 待验证 |
| `compose/src/androidTest/.../ActionQuickActionsTest.kt` | 覆盖宿主排序、跨分组去重、过期/隐藏/非 QUICK_ACTIONS 节点过滤、父级禁用传播、空状态 slot 与重复排名拒绝 | 新增；CI 待验证 |
| `catalog/ActionComponentCatalog.kt` | 登记 action.quick-actions、QUICK_ACTIONS surface、Material3 ListItem/Surface 依赖与测试路径 | 修改 |
| `catalog/ActionTemplateCatalog.kt` | 将既有 `menu.quick.actions` 从 PLANNED 提升为 IMPLEMENTED / TEST_SOURCE_PRESENT；总计 36 项，14 implemented / 22 planned | 修改 |
| Catalog instrumentation / README / Roadmap | 验证组件与模板映射、更新模板计数和生命周期/排序契约 | 修改；CI 待验证 |

**数据与生命周期边界：** 最近使用、频率统计、固定项持久化、建议排序和数据同步由宿主负责；UI 不写入偏好、不自行更新 ActionState、不调用 Handler/Dispatcher。排名使用 NodeId 绑定当前树，树变化后无法解析的旧 NodeId 会被安全忽略。跨分组重复节点只显示在优先级最高的第一个分组（Pinned → Recent → Frequent → Suggested）。所有 dispatch 仍将原始 ResolvedActionTreeNode.Action 交还宿主。

**验证状态：** 当前提交只声明 TEST_SOURCE_PRESENT。Actions Core Validation 的 Core JVM 与 Compose Renderer/Android test-source compile 曾通过；Editor Runtime Gateway 被 document-engine 的 `PieceTreeUtf8CoordinateIndex.forSnapshot` 未解析引用阻塞。Quick Actions 新增测试需要在最新 HEAD 重跑，不标记 CI_VERIFIED 或设备测试通过。


## 1.15 Navigation Tabs surface and template（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionNavigationTabs.kt` | 新增 Material 3 固定/可滚动 Primary Tabs；消费不可变 NAVIGATION snapshot，唯一 checked destination 作为选中项；支持图标、Badge、禁用祖先传播与宿主回调 | 新增；当前 HEAD CI 待验证 |
| `compose/.../templates/menu/NavigationTabsTemplate.kt` | 实现规范模板 `menu.navigation.tabs`，只配置 tabs 的布局和 overflow 上限，不创建导航栈 | 新增；当前 HEAD CI 待验证 |
| `compose/src/androidTest/.../ActionNavigationTabsTest.kt` | 覆盖 fixed/scrollable、Surface/visible 过滤、resolved selection、overflow 选中项保留、溢出目标 dispatch 和禁用祖先传播 | 新增；当前 HEAD CI 待验证 |
| `catalog/ActionComponentCatalog.kt` | 登记 `action.navigation-tabs`、NAVIGATION surface、Material3 tabs/dropdown/badge 依赖及测试路径 | 修改 |
| `catalog/ActionTemplateCatalog.kt` | 将既有 `menu.navigation.tabs` 提升为 IMPLEMENTED / TEST_SOURCE_PRESENT；模板总数 36，当前 15 implemented / 21 planned | 修改 |
| Catalog instrumentation / Compose README / Source Map / Roadmap | 对齐组件与模板证据路径、API 使用边界和当前进度 | 修改；CI 待验证 |

**行为约束：** 非空导航树必须且只能有一个 checked destination；该状态完全来自 Core ActionState。设置 `maximumVisibleTabs`（1–50）后，当前选中目标始终保留在 TabRow，其他目标进入 DropdownMenu；可见和溢出目标均保留原始树顺序。祖先 Group/Submenu 禁用会向下传播。所有点击均将原始 ResolvedActionTreeNode.Action 交还宿主，组件不操作 DestinationRegistry/ScreenNavigator，也不维护第二份 back stack。

**验证边界：** 本批新增 instrumentation source 并登记为 TEST_SOURCE_PRESENT，不代表设备执行或 CI_VERIFIED。还需覆盖 RTL、fontScale、不同窗口宽度、键盘焦点/方向键、TalkBack 和快速切换时的状态快照更新。Phase 7 未验收；Phase 8/9 不开始迁移。


## 1.16 Empty / Loading / Error / Permission / Offline / Read-only templates（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionContentStatePanel.kt` | 统一 EMPTY/LOADING/ERROR/PERMISSION_REQUIRED/OFFLINE/READ_ONLY 状态呈现；INLINE/CARD/OUTLINED_CARD；状态 Badge、进度、leading/details/actions slots、主次操作回调与语义状态颜色 | 新增；当前 HEAD CI 待验证 |
| `compose/.../templates/state/ActionContentStateTemplates.kt` | 提供 Empty、Loading、Error、Permission、Offline、ReadOnly 六个正式模板 API；状态副作用全部由宿主处理 | 新增；当前 HEAD CI 待验证 |
| `compose/src/androidTest/.../ActionContentStateTemplatesTest.kt` | 覆盖空态主操作、加载百分比/取消、错误重试、权限申请、离线重试、只读访问请求和 Inline/Dots/本地化状态标签 | 新增；当前 HEAD CI 待验证 |
| `catalog/ActionComponentCatalog.kt` | 登记 `action.content-state-panel` 与 Material3 Card/Badge/Button/Progress 依赖 | 修改 |
| `catalog/ActionTemplateCatalog.kt` | 实现 `view.empty.error`，新增 `view.state.permission` / `view.state.offline` / `view.state.read-only`；模板总数 39，当前 19 implemented / 20 planned | 修改 |
| Catalog instrumentation / Compose README / Source Map / Roadmap | 对齐组件、模板源文件、测试路径、状态语义和宿主责任边界 | 修改；CI 待验证 |

**生产约束：** 模板只发出 retry/request-permission/request-edit 等用户意图，不直接调用权限 API、不执行重试、不探测网络、不更改只读策略。按钮文案与回调必须成对提供；进度仅允许用于 LOADING 状态且必须为有限 0..1 数值。状态颜色使用共享语义色板，支持宿主覆盖和状态标签本地化。

**验证边界：** instrumentation source 已创建并登记为 TEST_SOURCE_PRESENT；尚未取得当前 HEAD 的 CI 编译/测试通过结果。还需设备级验证 TalkBack、字体缩放、RTL、窄宽布局和减少动态效果。


## 1.17 Content-state instrumentation compile correction（PR #632，2026-12-13）

| 文件 | 变更 | 状态 |
|---|---|---|
| `compose/src/androidTest/.../templates/state/ActionContentStateTemplatesTest.kt` | 增加缺失的 `ActionContentStatePanel` import，修复直接调用统一状态面板时的 Unresolved reference | 已提交；新 HEAD CI 待复验 |

**CI 证据：** Actions Core Validation Run #49058222330 的 isolated Core JVM verification 成功；Compose/Android Test Kotlin compilation 在该测试文件报出唯一已定位的 `Unresolved reference 'ActionContentStatePanel'`。生产 `ActionContentStatePanel.kt` 已进入 renderer 编译步骤，日志没有报告其自身符号错误。修复提交为 `442c4651375a0b41753f5d6429492597003feb57`。此记录不代表新 HEAD 已通过编译，也不代表 instrumentation 已在设备执行。


## 1.18 Floating selection toolbar template（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../templates/menu/FloatingSelectionToolbarTemplate.kt` | 使用 Material 3 elevated Surface 将 ActionSelectionToolbar 叠加在宿主内容上；visible/alignment/offset/底层内容由 Host 控制；只呈现 SELECTION_TOOLBAR surface | 新增；最新 HEAD CI 待验证 |
| `compose/src/androidTest/.../templates/menu/FloatingSelectionToolbarTemplateTest.kt` | 覆盖显示/隐藏、底层内容持续呈现、非 selection surface 过滤和原始 Action dispatch | 新增；最新 HEAD CI 待验证 |
| `compose/.../catalog/ActionTemplateCatalog.kt` | 将原计划项 `menu.selection.floating` 绑定到真实模板/组件/test source | 修改 |
| `compose/src/androidTest/.../catalog/ActionTemplateCatalogTest.kt` | 校验模板实现状态、源码/测试路径、SELECTION_TOOLBAR surface 与目录数量 | 修改 |
| `compose/README.md` | 记录 host-owned selection geometry、窗口碰撞策略和模板职责边界 | 更新 |

**模板目录：** 39 项，20 implemented / 19 planned。IMPLEMENTED/TEST_SOURCE_PRESENT 仅表示源码和测试路径存在，不代表 CI_VERIFIED 或设备运行通过。

**布局契约：** Host 必须提供根据选区和窗口尺寸计算的 Alignment/DpOffset；模板不读取 pointer position、不负责碰撞避让、不持有 selection state。隐藏时仅不组合浮动 toolbar，底层内容仍正常组合。动作只通过宿主回调返回原始 resolved Action 节点。


## 1.19 Reusable Action badge / progress / status / submenu rows（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionSubmenuItem.kt` | Material 3 submenu row；祖先禁用传播、可访问的打开子菜单语义、宿主自定义 trailing slot；只发出 open intent | 新增；最新 HEAD CI 待验证 |
| `compose/.../components/ActionBadge.kt` | LABEL / COUNT / DOT 三种徽标；数字上限显示、完整数量无障碍描述、可选语义状态色 | 新增；最新 HEAD CI 待验证 |
| `compose/.../components/ActionProgressItem.kt` | 要求 ActionState.loading 或 progress；LINEAR / DOTS / CIRCULAR / RING；宿主负责进度快照和取消 | 新增；最新 HEAD CI 待验证 |
| `compose/.../components/ActionStatusItem.kt` | 明确接收宿主 ActionFeedbackStatus；DOT / BADGE / INLINE；支持只读和可点击状态 | 新增；最新 HEAD CI 待验证 |
| `compose/.../components/ActionDropdownMenu.kt` | 子菜单入口改为复用 ActionSubmenuItem，避免重复实现菜单行语义 | 修改；最新 HEAD CI 待验证 |
| `compose/src/androidTest/.../components/ActionAuxiliaryComponentsTest.kt` | 覆盖数字徽标截断与完整无障碍值、DOT 描述、进度行 dispatch、显式成功状态、子菜单祖先禁用及打开回调 | 新增；最新 HEAD CI 待验证 |
| `compose/.../catalog/ActionComponentCatalog.kt` | 登记 action.submenu-item / action.badge / action.progress-item / action.status-item 和 Material3 依赖 | 修改 |
| `compose/src/androidTest/.../catalog/ComponentCatalogTest.kt` | 验证四个组件的 TEST_SOURCE_PRESENT 与 surface 契约 | 修改 |
| `compose/README.md` | 记录状态/进度来源、徽标语义和 host-owned 行为边界 | 更新 |

**状态边界：** ActionProgressItem 不把 100% 自动解释为 SUCCESS；ActionStatusItem 的 status 必须由 Host 明确提供。Badge 的 COUNT 可视觉截断，但 contentDescription 保留原始数值。SubmenuItem 只发出打开意图，路径状态仍由 NestedMenu/菜单 Host 持有。

**验证边界：** 本节登记源码和 instrumentation source；不表示当前 HEAD 已通过 Kotlin 编译、Android Test 执行或设备 UI 验收。模板数量不变，仍为 39 项（20 implemented / 19 planned）。本批不迁移任何旧 Actions 调用方。


## 1.20 Multi-action command menu template（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../templates/menu/MultiActionMenu.kt` | 规范 `menu.multi.action` 模板；KEEP_OPEN / DISMISS_AFTER_ACTION 两种显式关闭策略；复用 ActionDropdownMenu，不引入第二套 Action Tree 或 dispatch | 新增；最新 HEAD CI 待验证 |
| `compose/src/androidTest/.../templates/menu/MultiActionMenuTest.kt` | 验证连续独立动作 dispatch、默认保持打开、Surface 过滤和显式关闭策略 | 新增；最新 HEAD CI 待验证 |
| `compose/.../catalog/ActionTemplateCatalog.kt` | 增加 canonical template ID、source/test path 与 IMPLEMENTED / TEST_SOURCE_PRESENT 登记 | 修改 |
| `compose/src/androidTest/.../catalog/ActionTemplateCatalogTest.kt` | 验证 MultiActionMenu source/test path、surface 和目录总量 | 修改 |
| `MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md` | §5.1 新增 menu.multi.action；§13.3 记录其职责边界 | 更新 |
| `compose/README.md` | 记录多命令菜单连续 dispatch 和宿主执行边界 | 更新 |

**模板目录最新计数：** 40 项，21 implemented / 19 planned。较早的 1.18/1.19 节保留其提交时的历史计数；本节为当前累计状态。

### 同批组件完善

- `ActionProgressItem` 新增可选 `onCancel` 与可本地化 `cancelLabel`，仅在 loading 时呈现宿主取消按钮。loading 状态不再通过父级 disabled clickable 阻断子级 Cancel Button；普通动作点击仅在非 loading 时启用。
- `NestedMenu` 与 `ActionDropdownMenu` 统一复用 `ActionSubmenuItem`；最大深度由 `enabledOverride` 映射为 disabled semantics，菜单路径和 Back/Escape 仍由 NestedMenu 管理。
- 新增相应 cancellation test，并补齐 NestedMenu 对 ActionSubmenuItem 的显式 import。
- 最新 HEAD Actions Core Validation 需要在上述所有代码和文档提交后重新完成；历史 run 不能作为当前 HEAD 的编译证据。


## 1.21 Command Palette template entry point and badge API correction（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionBadge.kt` | 修复 Material3 Badge 默认 content color API：使用 `MaterialTheme.colorScheme.onErrorContainer`，状态覆盖仍使用共享语义色 | 已提交；新 HEAD CI 待复验 |
| `compose/.../components/ActionCommandPalette.kt` | 增加可本地化文案、Host Header/Footer slots、快捷键标签；保留 Group/Submenu 分组标题；Up/Down 跳过禁用项并循环、Enter 安全分派、Escape dismiss，键盘选中项自动滚动；结果数限制 1–5,000 | 已修改；CI 待验证 |
| `compose/.../templates/menu/CommandPaletteTemplate.kt` | 新增 canonical `menu.command.palette` 生产模板入口，委托既有 renderer，不创建第二套 Action Tree/dispatch | 新增；CI 待验证 |
| `compose/src/androidTest/.../ActionCommandPaletteTest.kt` | 通过模板入口验证搜索过滤、分组标题、本地化搜索标签、快捷键呈现和 Enter dispatch | 已修改；CI 待验证 |
| `compose/.../catalog/ActionTemplateCatalog.kt` | 为 `menu.command.palette` 登记组件源文件、模板入口和专用 instrumentation source | 已修改 |
| `compose/src/androidTest/.../catalog/ActionTemplateCatalogTest.kt` | 校验 Command Palette 模板状态、源码路径、测试路径、surface 与累计数量 | 已修改；CI 待验证 |
| `compose/README.md` | 记录模板入口、结果上限、Host 文案/slot 和执行责任边界 | 已更新 |
| `UNIFIED_ACTION_SYSTEM_ROADMAP.md` | 记录本批完成内容、验证边界与未完成的键盘/分组/无障碍工作 | 已更新 |

**目录累计：** 41 项，22 implemented / 19 planned。此处 IMPLEMENTED / TEST_SOURCE_PRESENT 仅说明生产入口和测试源码路径存在；不等同于 CI_VERIFIED、设备执行或 Phase 7 验收。

**剩余 Palette 验收项：** 焦点恢复、RTL、TalkBack、fontScale、窗口尺寸变化与设备级键盘/鼠标测试。Phase 8/9 继续冻结。


## 1.22 Navigation Drawer / Rail canonical templates（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../templates/menu/NavigationDrawerTemplate.kt` | 为 `menu.navigation.drawer` 提供正式模板入口；将 adaptive mode、hoisted DrawerState、gesture policy、header/footer 与 resolved NAVIGATION snapshot 传入既有 Material3 Drawer renderer | 新增；当前 HEAD CI 待验证 |
| `compose/.../templates/menu/NavigationRailTemplate.kt` | 为 `menu.navigation.rail` 提供正式模板入口；暴露 icon resolver、alwaysShowLabel、header/footer，不创建第二份 selected destination 或 back stack | 新增；当前 HEAD CI 待验证 |
| `compose/src/androidTest/.../templates/menu/NavigationSurfaceTemplatesTest.kt` | 覆盖 Permanent/Modal Drawer、Host DrawerState、header/footer、选中状态、Rail 的 surface/visible 过滤、祖先禁用传播与原始 Action dispatch | 新增；当前 HEAD CI 待验证 |
| `catalog/ActionTemplateCatalog.kt` | 将既有 `menu.navigation.drawer` / `menu.navigation.rail` 计划项提升为 IMPLEMENTED / TEST_SOURCE_PRESENT，登记组件/模板/测试路径 | 修改 |
| `catalog/ActionComponentCatalog.kt` | 为 ActionNavigationRail 登记导航模板 instrumentation 路径 | 修改 |
| Catalog tests / Compose README / Source Map / Roadmap / Material3 spec | 同步模板状态、文件地图、Material3 布局模式与宿主责任边界 | 修改；CI 待验证 |

**模板目录：** 43 项，24 implemented / 19 planned。Drawer 模式（MODAL / DISMISSIBLE / PERMANENT）仍由 Host 的窗口尺寸策略决定；DrawerState、导航、选中状态恢复和点击后的关闭行为仍由 Host 拥有。Rail 只呈现 resolved NAVIGATION surface，继承祖先禁用状态。目录 TEST_SOURCE_PRESENT 不等同于 CI_VERIFIED 或设备 UI 验收。


## 1.23 Action panel template（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionPanel.kt` | Material3 面板容器：语义标题/副标题、可选 header slot、resolved TOOLBAR actions、body/footer slots；受控展开/关闭、主题色/shape/elevation/padding 覆盖 | 新增；当前 HEAD CI 待验证 |
| `compose/.../templates/panels/ActionPanelTemplate.kt` | canonical `view.action.panel` 入口，保持模板参数显式并委托唯一 renderer | 新增；当前 HEAD CI 待验证 |
| `compose/src/androidTest/.../templates/panels/ActionPanelTemplateTest.kt` | 覆盖 header/body/footer、Action dispatch、关闭意图、折叠后 body/footer 不组合及非 TOOLBAR action 过滤 | 新增；当前 HEAD CI 待验证 |
| `catalog/ActionComponentCatalog.kt` / `ActionTemplateCatalog.kt` | 登记 `action.panel` 与 `view.action.panel` 的真实 source/test paths | 修改 |
| Catalog tests / Compose README / Material3 spec / Source Map / Roadmap | 同步实现证据、模板职责与累计计数 | 修改；CI 待验证 |

**模板目录：** 44 项，25 implemented / 19 planned。面板不拥有展开状态、导航、任务或业务 Action 状态；折叠时保留 header/toolbar，body/footer 不组合。动作快照和回调必须成对提供，ActionToolbar 仅投影 `TOOLBAR` surface 并向 Host 回传原始 resolved node。当前仅登记源码和 instrumentation source，尚未标记 CI_VERIFIED 或设备验收。


## 1.24 Settings Category / Detail canonical templates（PR #632，2026-12-13）

| 文件 | 职责 | 状态 |
|---|---|---|
| `compose/.../components/ActionSettingsCategory.kt` | settings category renderer：host-controlled selected category；TWO_PANE navigation list 与 SINGLE_PANE FilterChip selector；keyed LazyColumn setting list、badge/status/validation、control slot、empty state | 新增；CI 待验证 |
| `compose/.../templates/settings/SettingsCategoryTemplate.kt` | canonical `view.settings.category` 模板入口，不持有 preference/navigation state | 新增；CI 待验证 |
| `compose/.../components/ActionSettingsDetail.kt` | grouped settings detail renderer：section virtualization、semantic heading、status/validation、host controls/header/footer | 新增；CI 待验证 |
| `compose/.../templates/settings/SettingsDetailTemplate.kt` | canonical `view.settings.detail` 模板入口 | 新增；CI 待验证 |
| `compose/src/androidTest/.../templates/settings/SettingsTemplatesTest.kt` | 双栏/单栏分类选择、禁用分类阻断、control slot、section/validation/empty/footer | 新增；CI 待验证 |
| Action Component/Template Catalog + Catalog tests | 登记 renderer/template/test paths 与累计数量 | 修改；CI 待验证 |
| Compose README / Material3 specification / Roadmap | 同步宿主责任、UI 结构、状态与验收边界 | 修改 |

**模板目录累计：** 46 项，27 implemented /19 planned。Switch/Checkbox/Slider/TextField/selector 由 Host 提供 control slot；renderer 不内建 preferences store、mutation 或 navigation state。TEST_SOURCE_PRESENT 仅登记源码与测试源码，不标记 CI_VERIFIED。Phase 8/9 仍冻结。


### 1.25 Properties Inspector template (PR #632 follow-up)

- Added `ActionPropertiesInspector` and canonical `PropertiesInspectorTemplate` for `view.inspector.properties`.
- Property groups/items validate stable unique identities; renderer virtualizes rows, presents host-localized values/supporting/status/validation text, and forwards explicit activation/editor slots without owning data mutation or persistence.
- Read-only activation is prohibited by contract; editor slot receives enabled policy and cannot be combined with a display value. Header/footer and empty projection are supported.
- Added `PropertiesInspectorTemplateTest` for grouped projection, status/validation, empty state and slots. Catalog source/test paths and counts are synchronized.


### 1.26 Action Component Catalog — Properties Inspector

- Registered `action.properties-inspector` with production source and instrumentation path in `ActionComponentCatalog`.
- Added `ComponentCatalogTest` assertions for source path, test path and `TEST_SOURCE_PRESENT` validation. Material3 dependency references are limited to existing `surface`, `list-item`, and `badge` catalog entries.


### 1.27 Filter Panel template

- Added `ActionFilterPanel` and canonical `FilterPanelTemplate` for `view.filter.panel`, including controlled query, facet chips, count text and host slots.
- Query/facet values and commit/reset semantics remain host-owned. Stable facet ID uniqueness and disabled-state intent blocking are enforced. Added instrumentation test source and synchronized both catalog indexes and documentation.

## 1.28 Search Results renderer and canonical template (PR #632 follow-up)

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionSearchResults.kt` | Controlled Material 3 query field; grouped, stable-keyed LazyColumn results; initial/empty/searching/error/result states; progress variants; bounded pagination; host callbacks | Added; CI pending |
| `compose/.../templates/panels/SearchResultsTemplate.kt` | Canonical `view.search.results` entry point delegating to the single renderer | Added; CI pending |
| `compose/src/androidTest/.../templates/panels/SearchResultsTemplateTest.kt` | Group projection, enabled/disabled activation, query clear, cancellation, error/retry and pagination-state tests | Added; CI pending |
| `compose/.../catalog/ActionComponentCatalog.kt` | Registers `action.search-results` and exact source/test paths | Updated |
| `compose/.../catalog/ActionTemplateCatalog.kt` | Promotes `view.search.results` from PLANNED to IMPLEMENTED / TEST_SOURCE_PRESENT | Updated |
| Catalog instrumentation tests | Assert component/template registration and update canonical counts | Updated |

**Ownership boundary:** Host owns query execution, debounce, query revision increments, stale-response rejection, cancellation implementation, result ranking, pagination and persistence. The renderer accepts immutable projections and emits selection/retry/cancel/load-more intents only. Search work is never started by a Composable, and result rows do not retain Action handlers or task owners.

**Catalog accounting:** 47 templates total; 30 IMPLEMENTED / 17 PLANNED. TEST_SOURCE_PRESENT is not CI_VERIFIED. Phase 7 remains open; Phase 8/9 remain frozen.


## 1.29 Selection Manager template (PR #632 continuation, 2026-12-13)

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionSelectionManager.kt` | Grouped, stable-keyed LazyColumn selection renderer; immutable item/group projections; select-visible, invert-visible, clear-all; selection-limit enforcement; off-projection ID preservation; optional host batch-Action slot | Added; CI pending |
| `compose/.../templates/panels/SelectionManagerTemplate.kt` | Canonical `view.selection.manager` entry point delegating to the single renderer | Added; CI pending |
| `compose/src/androidTest/.../templates/panels/SelectionManagerTemplateTest.kt` | Covers grouped rendering, per-item selection, select-visible, invert-visible, disabled/non-selectable rows, hidden-ID preservation, max-selection boundary and clear-all | Added; CI pending |
| `compose/.../catalog/ActionComponentCatalog.kt` | Registers `action.selection-manager` and Material3 Checkbox/ListItem/Surface/Button dependencies | Updated |
| `compose/.../catalog/ActionTemplateCatalog.kt` | Promotes `view.selection.manager` with exact production/test paths | Updated |
| Catalog instrumentation tests | Assert the component/template source and test ownership and updated totals | Updated |
| Compose README / Material3 specification / Roadmap | Record host ownership, projection semantics and implementation evidence | Updated |

**Current catalog accounting:** 47 templates total; 31 implemented / 16 planned. `TEST_SOURCE_PRESENT` means production and instrumentation source paths are registered; it does not mean CI compilation, device execution, accessibility or visual verification has passed.

**Selection contract:** Selection is host-controlled. Select-visible and invert-visible preserve selected IDs not present in the current projection; clear-selection clears the full selected-ID set. The optional `selectionActions` slot receives the selected count so the host can render the canonical Action toolbar and route commands through ActionDispatcher. The renderer does not execute batch work or infer transaction semantics.

**Migration boundary:** No old Actions callers were migrated, no compatibility adapter/facade was added, and no legacy source was deleted. Phase 8/9 remain frozen until all planned Actions source families and verification gates are complete.


## 1.30 Command Details template (PR #632 continuation, 2026-12-13)

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionCommandDetails.kt` | Material3 command detail renderer; immutable section/item projections; globally unique lazy keys; sensitive-value redaction; host-owned typed parameter slot with explicit enabled policy; empty/loading/error state slots; explicit host-published execution presentation with opt-in run capability; shared status/progress rendering; run/cancel capability enforcement; header/details/footer slots | Added; exact-head CI pending |
| `compose/.../templates/panels/CommandDetailsTemplate.kt` | Canonical `view.command.details` entry point delegating to the renderer | Added; exact-head CI pending |
| `compose/src/androidTest/.../templates/panels/CommandDetailsTemplateTest.kt` | Covers grouped metadata, host slots, run/cancel callbacks, RUNNING progress, disabled capabilities, sensitive redaction, invalid progress/status combinations and duplicate IDs | Added; exact-head CI pending |
| `compose/.../catalog/ActionTemplateCatalog.kt` | Promotes existing `view.command.details` planned entry with production/test source paths | Updated |
| `compose/.../catalog/ActionComponentCatalog.kt` | Registers reusable `action.command-details` renderer and Material3 dependencies | Updated |
| Catalog instrumentation tests | Assert template/component status, exact source/test paths and current 47-template totals | Updated |
| Compose README / Material3 specification / Roadmap | Document execution ownership, sensitive-data defaults, status/progress contract and current counts | Updated |

**Catalog accounting:** 47 templates total; 32 implemented / 15 planned. This is a promotion of an existing planned ID, not a new template ID. TEST_SOURCE_PRESENT means source/test paths are registered; it is not a CI/device verification claim.

**Execution boundary:** the host supplies the current immutable execution presentation and owns parameter resolution, validation, ActionInvoker/Dispatcher invocation, task lifetime, cancellation policy and subsequent state publication. The renderer never starts work, changes execution state or treats 100% as success. Sensitive values are redacted unless the host explicitly enables their display.

**Migration boundary:** no legacy caller migration, compatibility adapter/facade or legacy source retirement was performed. Phase 8/9 remain frozen until all planned Actions source families and verification gates are complete.

## 1.31 Standard Form template (PR #632 continuation, 2026-12-13)

| File | Responsibility | Status |
|---|---|---|
| compose/.../components/ActionForm.kt | Material 3 form container; immutable section/field projections; globally unique stable IDs; host-owned input slots with effective enabled policy; required/supporting/validation presentation; explicit submit/cancel intents; active-submission progress and host cancellation | Added; exact-head CI pending |
| compose/.../templates/forms/StandardForm.kt | Canonical view.form.standard entry point delegating to the single form renderer | Added; exact-head CI pending |
| compose/src/androidTest/.../templates/forms/StandardFormTest.kt | Grouped fields, validation copy, submit/cancel, disabled/invalid policy, active RING progress/cancellation and empty/error state | Added; exact-head CI pending |
| compose/.../catalog/ActionComponentCatalog.kt | Registers action.form with Material3 Surface/TextField/Button/Progress dependencies and exact test path | Updated |
| compose/.../catalog/ActionTemplateCatalog.kt | Promotes existing view.form.standard planned entry with exact production/test paths | Updated |
| Catalog instrumentation tests | Assert component/template registration and updated planned/implemented counts | Updated |
| Compose README / Material3 specification / Roadmap | Document form structure, host ownership and validation boundaries | Updated |

Catalog accounting: 47 templates total; 33 implemented / 14 planned. This promotes an existing planned template ID; it does not increase the total. Source/test registration is not CI_VERIFIED or device acceptance.

Ownership boundary: Form values, validation computation, IME/focus traversal, submit work, cancellation implementation, persistence and result publication remain host-owned. The renderer emits only submit/cancel intents and never treats 100% progress as successful completion. No legacy Actions caller migration or compatibility adapter was introduced; Phase 8/9 remain frozen.

## 1.32 Destructive confirmation template (PR #632 continuation, 2026-12-13)

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionDestructiveConfirmationDialog.kt` | Material 3 destructive confirmation; warning semantics; optional exact phrase challenge; Cancel receives initial focus; confirm guarded by phrase, host enablement and busy state; Back/outside dismissal and both actions blocked while busy; details/footer/error slots | Added; exact-head CI pending |
| `compose/.../templates/forms/DestructiveConfirmation.kt` | Canonical `view.confirmation.destructive` template forwarding the complete controlled contract | Added; exact-head CI pending |
| `compose/src/androidTest/.../templates/forms/DestructiveConfirmationTemplateTest.kt` | Safe focus, host intent isolation, phrase mismatch/match, busy lockout, error/details/footer and hidden state | Added; exact-head CI pending |
| `ActionTemplateCatalog.kt` / template instrumentation | Registers component/template source/test paths and promotes the existing planned template | Updated |
| `ActionComponentCatalog.kt` / component instrumentation | Registers dedicated destructive-confirmation component and Material 3 dependency metadata | Updated |
| README / Roadmap / Material3 specification | Documents safety contract, Host ownership and catalog status | Updated |

Catalog: 47 total; 34 implemented / 13 planned. TEST_SOURCE_PRESENT does not imply CI_VERIFIED or device acceptance. No legacy caller migration or compatibility adapter was introduced; Phase 8/9 remain frozen.

Safety boundary: host must revalidate target identity and authorization immediately before dispatch, make destructive operations idempotent where possible, own the operation lifecycle and close the dialog only after publishing a terminal state. The renderer emits intents only.

## 1.33 Complete canonical surface-template implementation — PR #632 continuation (2026-12-14)

The six remaining canonical entries in the existing template catalog are now implemented. This closes the planned-source inventory for the current 40-entry catalog; it does not mark Phase 7 acceptance complete.

| Canonical template | Production component | Template entry | Instrumentation source |
|---|---|---|---|
| `view.tool.window` | `components/ActionToolWindow.kt` | `templates/panels/ToolWindowTemplate.kt` | `templates/panels/AdvancedActionSurfacesTest.kt` |
| `view.side.inspector` | `components/ActionSideInspector.kt` | `templates/panels/SideInspectorTemplate.kt` | same |
| `view.bottom.sheet.actions` | `components/ActionBottomSheetActions.kt` | `templates/panels/BottomSheetActionsTemplate.kt` | same |
| `view.dialog.picker` | `components/ActionDialogPicker.kt` | `templates/forms/DialogPickerTemplate.kt` | same |
| `view.split.pane` | `components/ActionSplitPane.kt` | `templates/panels/SplitPaneTemplate.kt` | same |
| `view.recent.items` | `components/ActionRecentItems.kt` | `templates/panels/RecentItemsTemplate.kt` | same |

Contracts:
- Tool Window and Side Inspector expose host-controlled expansion, pinning, close and optional Action toolbar projection. Workspace docking, focus, persistence and task ownership remain outside the renderer.
- Bottom Sheet Actions reuses the single Material3 sheet host and resolved Action toolbar. Sheet visibility/state and all action execution remain host-owned.
- Dialog Picker is controlled and supports single/multiple selection, bounded search input, disabled options and a maximum selection count. The host owns selection staging, validation, commit and dismissal.
- Split Pane supports horizontal/vertical orientation, a controlled ratio, minimum pane fraction and a draggable divider with range/state semantics. Pane navigation and state restoration remain host-owned.
- Recent Items accepts immutable host projections, stable unique IDs, sections, optional search, pin/remove/open/clear intents and host-localized timestamp labels. Ordering, recency computation and persistence remain host-owned.

Catalogs now register all six component/template source and instrumentation paths. Canonical template catalog accounting is **40 total / 40 implemented / 0 planned**. `TEST_SOURCE_PRESENT` is source inventory only; exact-head CI, device execution, accessibility, RTL, fontScale and adaptive-window validation are still required. Phase 8/9 migration and legacy retirement remain frozen.


## 1.34 Accessible status feedback glyph — PR #632 continuation

| File | Responsibility | State |
|---|---|---|
| `compose/.../components/ActionFeedbackGlyph.kt` | Canvas-based status glyph for IDLE/QUEUED/RUNNING/INFO/SUCCESS/PARTIAL_SUCCESS/WARNING/ERROR/CANCELLED; SYMBOL/FILLED/OUTLINED treatment; palette and direct color override; accessible label/state semantics; no icon-font dependency or task-state ownership | Added; exact-head CI pending |
| `compose/src/androidTest/.../ActionFeedbackGlyphTest.kt` | Verifies status semantics, custom palette/color override, outlined/filled modes and status enum coverage | Added; test source compilation pending |
| `catalog/ActionComponentCatalog.kt` | Registers `action.feedback-glyph` with exact production/test source paths | Updated |

This complements existing `ActionStatusIndicator`, `ActionMessageCard` and `ActionProgressIndicator` APIs; it does not duplicate their label/badge/progress roles. Glyph status is purely visual and must not be used as a substitute for authoritative ActionTask/ActionResult state. Source/test presence is not CI/device verification. Phase 7 remains unaccepted; Phase 8/9 migration and legacy retirement remain open.


## 1.35 Feedback-aware message, status and menu renderers — PR #632 continuation (2026-12-14)

| File | Responsibility | State |
|---|---|---|
| `compose/.../components/ActionMessageCard.kt` | Reworked severity-aware message surface with INLINE/COMPACT/BANNER/CARD treatments, semantic status descriptions, severity border/container colors and host-owned dismiss/follow-up intents | Updated |
| `compose/.../templates/state/ActionStatusTemplate.kt` | Expanded operation status template with INLINE/COMPACT/BANNER/CARD/OUTLINED_CARD, all nine feedback states, determinate/indeterminate progress, LINEAR/CIRCULAR/RING/DOTS, percentage, host labels, details and cancellation intents | Updated |
| `compose/.../components/ActionFeedbackMenuItem.kt` | New menu-row facade for STANDARD/STATUS/PROGRESS presentations; requires host-published status for STATUS and authoritative loading/progress state for PROGRESS; dispatch/cancel remain host-owned | Added |
| `compose/src/androidTest/.../templates/state/ActionFeedbackTemplatesTest.kt` | Covers message severity/dismissal, custom palette, indeterminate dots, determinate ring/percentage, terminal-state independence and queued circular progress semantics | Expanded |
| `compose/src/androidTest/.../ActionFeedbackMenuItemTest.kt` | Covers standard dispatch, explicit status rendering and progress/cancel intents | Added |
| `catalog/ActionComponentCatalog.kt` | Registers `action.feedback-menu-item` with exact source/test paths and Material3 dependencies | Updated |

The status template deliberately keeps task status independent from progress. A full progress value does not imply success; callers must publish the terminal status from the execution owner. Indeterminate progress is represented by `showProgress=true` and `progress=null`. Status color defaults are resolved by the shared feedback palette and can be overridden through `ActionFeedbackColors`; message/status renderers do not own execution lifecycle or automatic dismissal.

Source/test inventory only. Exact-head CI, Android instrumentation execution, TalkBack, RTL, fontScale, adaptive-window and animation-interruption validation remain pending. Phase 7 is not accepted; Phase 8/9 migration and legacy retirement remain frozen.

- Additional catalog verification: `compose/src/androidTest/.../catalog/ActionComponentCatalogTest.kt` asserts that both feedback components are uniquely discoverable, marked IMPLEMENTED, and linked to their exact source and instrumentation paths.

## 1.36 Task queue menu and aggregate progress (PR #632)

| File | Responsibility | Status |
|---|---|---|
| `core/actions/core/src/main/.../task/ActionTaskAggregate.kt` | Pure Kotlin immutable aggregate of queued/running/succeeded/partial/failed/cancelled task snapshots; deterministic work-completion fraction, indeterminate propagation, percentage and count invariants | Added; JVM test source added |
| `core/actions/core/src/test/.../task/ActionTaskAggregateTest.kt` | Weighted progress, unknown running progress, terminal failure semantics, empty aggregate and duplicate identity tests | Added; CI pending |
| `core/actions/compose/src/main/.../components/ActionTaskQueueMenu.kt` | Host-controlled Material3 task queue dropdown; bounded stable task projection, aggregate summary, status/progress rows and explicit open/cancel/clear intents | Added; instrumentation source added |
| `core/actions/compose/src/main/.../templates/menu/TaskQueueMenuTemplate.kt` | Canonical `menu.task.queue` template entry point | Added |
| `core/actions/compose/src/androidTest/.../templates/menu/TaskQueueMenuTest.kt` | Aggregate percentage, indeterminate state, task status, cancellation and clear-history intent tests | Added; CI pending |
| `compose/catalog/ActionTemplateCatalog.kt` / `ActionComponentCatalog.kt` | Register task queue template/component source, test path, OVERFLOW_MENU surface and Material3 dependencies | Updated |
| `ActionTemplateCatalogTest.kt` / `ActionComponentCatalogTest.kt` | Verify 41 canonical templates and unique task-queue component/template registrations | Updated; CI pending |
| `ActionFeedbackGlyph.kt` | Correct Canvas `drawCircle` calls to pass Stroke through the named `style` argument | CI failure fix committed; exact-head verification pending |

**Aggregate semantics:** progress is completed work, not successful work. Queued tasks count as zero; running tasks contribute only a known fraction; terminal tasks count as complete work while failure/partial/cancelled counts remain independently visible. Unknown progress from any running task makes the aggregate indeterminate. The host remains the sole owner of task lifecycle and side effects.

No legacy Actions migration, compatibility adapter or legacy deletion was performed. Phase 8/9 remain frozen until the full Actions source family and verification matrix are complete.


## 1.37 Material 3 常用控件组合范围与自动发现方案取消

| 文件/模块 | 职责 | 状态 |
|---|---|---|
| `core/actions/ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md` | 常用 Material 3 控件组合、显式注册、Host/Renderer 边界及自动发现非目标决策 | 已更新；替代此前宽泛 Widget Catalog 方案 |
| `:core:actions:compose` | 基于 ActionTreeSnapshot 的常用菜单、工具栏、导航、Dialog/Sheet、Command Palette、设置/筛选/属性/任务反馈模板 | 持续实现；优先完善已有组件 |
| `:core:widgets:*` / `:editor-core:widget-designer` | 通用 Widget Catalog、Processor、任意控件设计器与批量适配 | **取消规划；不创建模块、不引入依赖** |

**架构决策（2026-12-14）：** 不做运行时反射/classpath 扫描，不做自定义注解批量发现，不做 KSP Processor 或自动生成 Provider Registry。Action、Provider、模板和 renderer 均通过普通 Kotlin API 显式声明与注册。Material Component/Template Catalog 是静态维护的文档与测试索引，不是运行时发现系统。Compose 组件通过类型明确的 Composable 参数/slot 组合；业务需要的第三方控件由业务模块显式依赖和适配。

**范围收敛：** 保留常用 Material 3 菜单、工具栏、导航、BottomSheet、Dialog、Command Palette、Settings、Filter、Properties、Task/Status 等控件组合。取消全量 Android/AndroidX/Material/第三方控件目录、通用 WidgetPropertySchema/WidgetLayoutSchema、Widget Designer、Radial/Pie Menu 与 Expandable FAB 的当前交付计划。具体产品需求出现后再单独立项，不纳入 Unified Actions 默认架构。

## 1.38 Reusable aggregate task feedback surface — PR #632 continuation

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionTaskAggregateSummary.kt` | Reusable accessible aggregate summary with INLINE/COMPACT/BANNER/CARD/OUTLINED_CARD, LINEAR/CIRCULAR/RING/DOTS, custom feedback palette, explicit localized labels, status breakdown, indeterminate propagation and work-completion semantics | Added |
| `compose/.../templates/panels/TaskAggregateSummaryTemplate.kt` | Canonical `view.task.aggregate-summary` wrapper over an immutable `ActionTaskAggregate`; no task owner or execution lifecycle | Added |
| `compose/.../templates/panels/TaskProgressPanel.kt` | Adds owner-scoped aggregate summary while preserving the aggregate across the display-only `includeTerminal=false` filter | Updated |
| `compose/.../components/ActionTaskQueueMenu.kt` | Reuses the canonical aggregate summary instead of maintaining a separate status/progress header implementation | Updated |
| `compose/src/androidTest/.../ActionTaskAggregateSummaryTest.kt` | Determinate weighted work progress, independent failure outcome, indeterminate DOTS, empty state and custom palette coverage | Added |
| `compose/src/androidTest/.../templates/panels/TaskAggregateSummaryTemplateTest.kt` | Verifies canonical template parameter projection and aggregate display | Added |
| `compose/src/androidTest/.../templates/panels/TaskProgressPanelTest.kt` | Verifies owner-scoped aggregation and that hidden terminal rows remain included in aggregate status/progress | Updated |
| `compose/src/androidTest/.../templates/menu/TaskQueueMenuTest.kt` | Updated assertions for the shared aggregate summary surface | Updated |
| `catalog/ActionComponentCatalog.kt` / `catalog/ActionTemplateCatalog.kt` | Registers the summary component and `view.task.aggregate-summary` template with exact source/test paths; canonical template catalog becomes 42 entries | Updated |
| `compose/src/androidTest/.../catalog/ActionComponentCatalogTest.kt` / `ActionTemplateCatalogTest.kt` | Verifies unique component/template registration and source/test paths | Updated |

**Behavioral contract:** the aggregate is a pure projection of immutable task snapshots. The summary does not subscribe to task owners or issue cancel/clear/open commands. A terminal failure can have 100% completed-work progress while its aggregate status remains ERROR. Unknown progress from any running task remains indeterminate. In TaskProgressPanel, owner filtering defines the aggregate scope; hiding terminal cards does not rewrite the aggregate's denominator or outcomes.

Source/test registration is present; exact-head CI, Android device instrumentation, RTL/fontScale/TalkBack and visual verification remain pending. Phase 7 is not accepted. Phase 8/9 migration and legacy retirement remain frozen.


## 1.39 Notification Center — message collection surface (PR #632 continuation)

| File | Responsibility | Status |
|---|---|---|
| `compose/.../components/ActionNotificationCenter.kt` | Host-ordered notification collection; stable LazyColumn keys; STACKED/COMPACT/BANNER/INLINE presentation; unread count; finite positive max-height virtualization (1–4096 dp); bounded expansion; explicit per-ID dismiss and per-entry action slots; no persistence/timer/read-state ownership | Added; exact-head CI pending |
| `compose/.../templates/state/NotificationCenterTemplate.kt` | Canonical `view.message.center` wrapper over the shared notification renderer | Added; exact-head CI pending |
| `compose/src/androidTest/.../ActionNotificationCenterTest.kt` | Host ordering, unread semantics, bounded expand/collapse, stable-ID dismissal, style/palette/action slot and empty state | Added; exact-head CI pending |
| `compose/src/androidTest/.../templates/state/NotificationCenterTemplateTest.kt` | Canonical template projection, host-controlled expansion/dismissal and per-entry action slot | Added; exact-head CI pending |
| `catalog/ActionComponentCatalog.kt` / `ActionTemplateCatalog.kt` | Registers `action.notification-center` and `view.message.center` with exact production/test paths | Updated |
| Catalog instrumentation tests | Assert component/template identity, source/test paths and the corrected 43-template total | Updated |

**Ownership:** The host owns notification ordering, immutable snapshot publication, unread-state mutation, persistence, retention, timeout policy, navigation and all action execution. The renderer never mutates the input collection or treats dismiss as local removal. A stable unique ID is required for every visible entry. A collection exceeding `maxVisibleItems` must provide the host expansion callback; no entries are silently made unreachable.

**Catalog correction:** The live template definition/source map contained 42 implemented IDs, while `ActionTemplateCatalogTest` still asserted 41 implemented entries. This batch corrects the baseline assertion and promotes `view.message.center`, yielding 43 total / 43 implemented / 0 planned. This is source/test registration, not CI_VERIFIED or device acceptance.


## Actions Core Validation follow-up — Compose compile corrections

- The exact-head run for `b72dfb21f460952657ada3a66f0728d3d74de21a` passed isolated Core JVM verification but failed Compose Kotlin compilation on two actionable source issues: Canvas `drawArc` overload argument mismatch in `ActionFeedbackGlyph.kt` and unresolved `ActionTaskAggregate` in `ActionTaskQueueMenu.kt` due to a missing import.
- This increment fixes both issues and strengthens the existing instrumentation source assertions for status semantics and failure-vs-work-completion distinction.
- Re-trigger and inspect Actions Core Validation against the updated exact branch head. Do not claim the fix passes until that run completes. Phase 7 remains open; migration and legacy retirement remain deferred.


## Exact-head Actions Core Validation follow-up — Kotlin test source syntax

- Run `49156358833` on head `9a454ce85138315110a0a8a512bb6112c1986c6c`: isolated Actions Core JVM verification succeeded; Compose renderer + instrumentation Kotlin compilation failed at `ActionFeedbackMenuItemTest.kt:52` because one test body contained literal `\\n` escape sequences instead of line breaks.
- Rewrote that test as ordinary formatted Kotlin while preserving its semantics assertion for host-published ERROR state (`Failed`) and action title.
- This source correction is committed on the same PR branch. A new exact-head workflow result is required; this record does not claim compilation/test success. Phase 7 remains unaccepted; migration and legacy retirement remain frozen.


## 1.6 Interaction design and haptic policy

| File | Responsibility | Status |
|---|---|---|
| `INTERACTION_DESIGN_SYSTEM.md` | Precision Tooling visual language; Material 3 color/state/typography; component state matrices; semantic haptics; motion; accessibility; layout; acceptance and anti-patterns | Added on PR #632; implementation remains incremental |
| `compose/.../interaction/ActionMotion.kt` | Shared pressed scale (0.98), press/release durations and graphics-layer-only visual feedback driven by the same Material InteractionSource | Implemented; exact-head Compose compile pending |\n| `compose/.../interaction/ActionHapticFeedback.kt` | Compose-only `ActionHapticPolicy`, `ActionHapticEvent`, `ActionHapticProvider`/`LocalActionHapticPolicy`, terminal `ActionResult` mapping, platform adapter and 40ms default frequent-tick throttle; Core JVM remains UI-free | Implemented; exact-head Android compile pending |
| `compose/src/androidTest/.../interaction/ActionHapticFeedbackTest.kt` | Disabled-policy silence, semantic mapping and opt-in keyboard activation | Test source added; CI/device execution pending |
| `compose/.../components/ActionButton.kt` | Enforce minimum 48dp touch target for filled and icon actions; preserve Material3 state/dispatch behavior | Implemented; UI verification pending |
| `compose/.../components/ActionListItem.kt` | Enforce minimum 48dp list-row touch height | Implemented; UI verification pending |
| `compose/.../components/ActionChip.kt` | Enforce minimum 48dp chip touch height | Implemented; UI verification pending |

Haptic events are intentionally not fired blindly from renderer click callbacks: those callbacks only dispatch an action and cannot know whether an asynchronous operation succeeded or failed. Hosts must emit Confirm/Reject from the single authoritative result observation point. Selection/toggle integrations must account for Material/Foundation's own feedback to avoid double vibration. This batch establishes the policy API and first touch-target corrections; it does not claim every Action control has completed integration.


## 12. 2026-12-14 交互升级与未完成阶段专题地图

以下专题文档用于细化本总地图，不替代本文件中的现有源码索引：

- [INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)：现有 Compose 控件与模板的交互设计升级地图。
- [PHASE_5_7_10_SOURCE_MAP.md](./PHASE_5_7_10_SOURCE_MAP.md)：Phase 5、7、8、9、10 的当前源码、计划源码、迁移入口与退休目标。
- [PHASE_5_7_10_DEVELOPMENT_PLAN.md](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)：对应阶段的详细实施计划和门槛。

专题地图中的计划路径均为目标建议，必须先核对当前分支的实际文件与 API，再决定新增或扩展；不可据此推断目标文件已经存在。测试源码地图和测试源码实施规划暂缓，按当前工作顺序在所有开发计划与源码地图完成后另行建立。


## 2026-12-15 — 专题地图与当前实现状态对齐

持续开发分支 PR #632 的专题地图以以下文件为准：
- [交互升级源码地图](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md)：现有 Renderer 控件逐项升级责任。
- [Phase 5/7/8/9/10 开发计划](./PHASE_5_7_10_DEVELOPMENT_PLAN.md)：场景、迁移顺序、错误/生命周期模型和阶段门禁。
- [Phase 5/7/8/9/10 源码地图](./PHASE_5_7_10_SOURCE_MAP.md)：Core/Host/Renderer/Provider/Legacy/Hardening 文件 owner。

PR #632 当前精确 head 为 `15ea54891c8b7aa03f430189d5f7e81113bdf56b`。Actions Core Validation 的 Core JVM 与 Compose production/test-source compilation 步骤通过，但 Editor Runtime compile 失败；Phase 7、8、9、10 均未验收。完整根因和模块边界见路线图 2026-12-15 CI 记录。测试源码地图/新测试源码工作仍受 Maps/Plans Gate 限制。

## 2026-12-15 — Compose Context Menu focusGroup CI correction

The exact PR HEAD `9b48116f87fd1e08da0717d3933f16333b62845f` Actions Core Validation run `49436637085` passed isolated Core JVM verification but failed Compose renderer compilation because `ActionContextMenu.kt` imported `focusGroup` from `androidx.compose.ui.focus`. The API belongs to `androidx.compose.foundation`; the production source import is corrected accordingly. This is a compile-only API-package correction; the Context Menu still delegates pointer-coordinate conversion and trigger ownership to its host, and this change does not claim right-click/long-press integration or full keyboard dismissal behavior.

The same exact-head CI wave also exposed independent non-Actions failures: Editor Renderer has a `FoldingState` constructor mismatch; Editor Core/Flow Event validation fails in its own compilation path; APK build fails on unresolved `DocumentCursor` in the document engine. Those are recorded as separate migration/build blockers and are not masked by this Actions fix. No test source was added or modified. A new exact-head validation run is required before claiming the import correction compiles.



## 2026-12-15 — Compose focusGroup import audit correction

A branch-local audit after the Context Menu import fix found two additional incorrect/duplicate imports of `focusGroup`:

- `compose/components/ActionDropdownMenu.kt` imported `androidx.compose.ui.focus.focusGroup` without the Foundation import.
- `compose/components/ActionToolbar.kt` imported both `androidx.compose.foundation.focusGroup` and the invalid `androidx.compose.ui.focus.focusGroup` symbol.

Both invalid UI-focus imports have been removed. The `Modifier.focusGroup()` calls remain and resolve through `androidx.compose.foundation.focusGroup`. `ActionContextMenu.kt` already uses the Foundation package. This correction changes imports only; it does not alter menu focus traversal, focus restoration, pointer-trigger ownership, or host Back handling. The exact current PR head's Actions Core Validation was still running at audit time, so the fix requires a new exact-head workflow result before compile success can be claimed. No test source was added under the source-map-first gate.


## 2026-12-15 — Phase 7 ActionButton semantic adoption

Production path: `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionButton.kt`.

The FilledTonal and icon-only renderers now share a presentation-kind-aware semantics mapping. Only checkbox/radio/switch presentation kinds expose toggle roles and checked state; ordinary actions expose Button role. Busy progress and published disabled-reason semantics are resolved consistently, and the IconButton target remains at least 48dp. This is renderer accessibility work only; it does not represent Phase 7 acceptance or change Core/Host execution ownership.


## 2026-12-15 — Reduced-motion propagation into pressed-state feedback

The exact source audit found that `ActionTheme` exposed a host/system reduced-motion policy but `Modifier.actionPressedScale` still animated the pressed scale unconditionally. The interaction modifier now reads the resolved theme policy: reduced motion keeps the scale at its resting value and resolves the transition duration to zero; normal motion retains the existing 0.98 pressed scale and 100/150 ms press/release timing. This affects the shared modifier used by Action button surfaces without changing click handling, Material indication, hit-test geometry or Action state ownership.

This closes one shared custom-motion consumer gap. It does not claim that every Material3 internal animation can be overridden by the host policy; those surfaces remain part of the component-by-component audit. No test source was added under the source-map-first gate.


## 2026-12-15 — Reduced-motion behavior for indeterminate progress

Production path: `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionProgressIndicator.kt`.

The previous reduced-motion branch only stopped the custom DOTS animation; indeterminate Material3 Linear/Circular indicators continued their platform animation. The DOTS fallback also rendered every dot fully filled, visually resembling completion despite the parent state remaining indeterminate. The renderer now uses a non-animated track-only representation for indeterminate LINEAR, CIRCULAR and RING styles when reduced motion is active, and equal neutral opacity for indeterminate DOTS. Determinate progress remains unchanged and continues to report the actual 0..1 range; indeterminate state is not converted into a fabricated percentage or success state. Normal-motion mode retains native Material3 indicators and the existing DOTS animation. No haptics are emitted for progress updates.


## 2026-12-15 — Shared reduced-motion progress renderer adoption

Production paths:
- `components/ActionListItem.kt`
- `components/ActionChip.kt`

The list item previously rendered independent Material3 Circular/Linear indicators, and the chip rendered its own Circular indicator. Those paths bypassed the shared Action reduced-motion behavior. They now delegate their loading and determinate progress visuals to `ActionProgressIndicator`, preserving compact circular dimensions, determinate values, existing list trailing-content precedence, and the list's supporting progress text. Indeterminate states therefore inherit the shared static track-only reduced-motion representation; no fabricated percentage, completion state, or progress haptic is introduced. The Task Progress Panel and Action Progress Item already consumed the shared renderer and require no duplicate implementation.

This is renderer consistency work, not Phase 7 acceptance. Material3-native interactions outside the shared progress renderer still require their own reduced-motion and accessibility audit. Test source remains frozen under the source-map-first gate.


### DOTS reduced-motion correction

A follow-up readback caught that the first DOTS fallback edit had not been applied even though the track-only LINEAR/CIRCULAR/RING branches were present. The DOTS indeterminate reduced-motion branch now renders every dot at equal neutral opacity (0.5) rather than filling every dot, which could imply completion. Determinate DOTS retain filled/unfilled progress representation. This correction is included in the source and source-map audit; exact HEAD Actions Core validation remains the acceptance gate.


## 2026-12-15 — Phase 7 dialog picker and destructive confirmation

- `compose/components/ActionDialogPicker.kt` now exposes correct single-choice and multi-choice accessibility semantics through Foundation selectable/toggleable APIs, including keyboard activation, selected state, stable identity and maximum-selection behavior. Repeated single-choice activation is a no-op. Haptic feedback is emitted only when the selected-ID set changes: SegmentTick for single choice, ToggleOn/ToggleOff for multiple choice.
- `compose/components/ActionDestructiveConfirmationDialog.kt` uses the shared reduced-motion-aware Action progress renderer for its compact busy indicator and emits one Confirm haptic for a valid explicit confirmation intent before dispatching the host callback. The host remains responsible for the destructive task and terminal result.
- This does not complete Phase 7 or migrate feature callers. Test source remains frozen until the full source-map/plan gate is satisfied.


## 2026-12-15 — Phase 7 segmented control and command palette

- `ActionSegmentedControl.kt` now emits SegmentTick only when the host-published selected ActionId changes; it does not vibrate at dispatch time and does not dispatch a redundant click on the already-selected segment. The renderer does not optimistically mutate selection.
- `ActionCommandPalette.kt` bounds query input to 512 characters, retains bounded result count and immutable-snapshot search, and makes IME Search dispatch the currently keyboard-selected interactable result, consistent with Enter. Clear resets query and selection index.
- Host remains authoritative for ActionTree snapshot, dispatch and operation results. No test source was added; Phase 7 remains unaccepted.


## 2026-12-15 — Phase 7 split-pane divider

`compose/components/ActionSplitPane.kt` now presents its divider as a keyboard-focusable, assistive-technology-adjustable Slider. The visual separator is 1dp by default; its interactive region is 48dp on the active axis. Pointer, keyboard and semantic set-progress operations share the same bounded ratio range. Horizontal keyboard direction follows LTR/RTL; vertical uses Up/Down. Host supplies ratio state, optional localized content/state descriptions and persistence. No test source changes; this is not Phase 7 acceptance.
Pointer drag uses a gesture-start ratio plus cumulative pixel deltas, avoiding stale-snapshot delta loss between recompositions; the accumulator is transient and does not replace host-owned ratio state.

## Exact-head CI correction — 2026-12-15

Actions Core Validation #1280 on HEAD `202e69af0d1a129671eccac3910a619758f6813f` exposed two production renderer compile errors: Foundation `selectable` expects a zero-argument activation callback (fixed in `ActionDialogPicker.kt`, now passes the inverse of the host-published selected state), and the Compose semantics Role enum in this dependency does not provide `Role.Slider` (removed from `ActionSplitPane.kt`; its focusable node retains `ProgressBarRangeInfo`, state description and `setProgress` adjustment semantics). These corrections are committed on the same PR branch; a fresh exact-head Actions Core validation is required. Flow Event/Editor Core and Renderer failures from that run remain separate unrelated compile/test blockers and are not changed in this Actions batch. No CI pass is claimed.


## 2026-12-15 — PR #632 当前 HEAD 文件地图同步

当前核对 HEAD：`c704a7874b300f24a29d6025a108ff369f97bd3`。当前持续开发专题地图为：
- `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md`：交互控件逐文件升级地图。
- `PHASE_5_7_10_DEVELOPMENT_PLAN.md`：跨应用场景、迁移顺序和阶段门禁。
- `PHASE_5_7_10_SOURCE_MAP.md`：按 EXISTING/EXTEND/CONDITIONAL NEW/MIGRATE/RETIRE 分类的文件地图。

### 现状纠正

1. `ComposeActionHost` 是 Action Snapshot/Resolution/Dispatch Host，不是 Screen Navigation Host；不能据此将 Phase 5 标记完成。
2. `ActionNavigationBar/Rail/Drawer/Tabs` 是 Action surface renderer，不负责 Screen BackStack、SavedState 或 Activity/Fragment transaction。
3. 当前 Core `ScreenNavigator` 与 Host contracts 已存在；当前 Git Tree 尚未发现对应的正式 Activity/Fragment/View/Compose Screen Navigation adapter 文件。真实 app route 的迁移仍是 Phase 5 缺口。
4. Phase 8 已有 Editor Provider、Runtime、Session Gateways、Android Clipboard Port、Compose Action Host 和 Editor Action Surface Host 的生产源码，但真实编辑器页面的 EditorSession owner/Runtime/Tree/Invoker 端到端挂载仍未完成验证；其他 feature domains 未迁移。
5. Phase 9 仍未开始旧 caller 直接迁移和删除；Phase 10 仍未完成压力/生命周期/恢复/性能证据。

### 精确 HEAD 工作流状态

- Actions Core Validation #1308 / run `49503910179`：失败。日志显示 Compose production compile 已完成；失败位置是 `:editor-core:editor-runtime:compileDebugKotlin`，包括 `EditorEventSubscriptions.kt` 的旧 Event API 类型/属性用法，以及 `EditorActionRuntime.kt` 的 `CoroutineDispatcher` unresolved reference。该失败不等于 Compose Renderer 编译失败。
- Editor Core and Flow Event Validation #2010 / run `49503910201`：失败于 Flow Event editor 模块 API drift（例如 `DocumentCursor`、`SubscriptionId`、`DocumentChangeStream` 类型使用）。
- Editor Renderer Validation #402 / run `49503910243`：失败；按该 workflow 日志归档独立 Editor Renderer 阻塞，不得归因于 Actions Renderer。
- Build Android APK #4444 / run `49503910218`：失败；Build job 与 Tests job 分别存在构建/依赖解析阻塞。

上述 run 均绑定 HEAD `c704a7874b300f24a29d6025a108ff369f97bd3`。不得把其中 Compose 单步成功扩大为 Actions Core workflow 通过；也不得将失败模块的修复混入 `:core:actions` 的无关改动。测试源码地图/新测试源码仍受 Maps/Plans Gate 限制。


## Phase 5/7/8/9/10 场景补全索引
- [全场景覆盖与完成计划](./PHASE_5_7_8_9_10_SCENARIO_COVERAGE_AND_COMPLETION_PLAN.md)
- [场景驱动源码责任补充地图](./PHASE_5_7_8_9_10_SCENARIO_DRIVEN_SOURCE_RESPONSIBILITY_MAP.md)

此补充扩展跨域场景与文件职责核查要求，不改变当前阶段验收状态。测试源码地图/源码开发继续后置于生产计划与源码地图 Gate。