# Unified Action System — 架构与完整设计规范

> 项目：ZeroStudio  
> 模块：`core/actions`  
> 目标 UI：Jetpack Compose + Material 3  
> 兼容对象：Activity、Fragment、传统 View、Android Menu、Compose Screen、扩展页面和自定义 Host  
> 文档性质：目标架构规范；除明确标注的现状外，不表示相关代码已经实现或通过测试。

## 1. 设计目标

构建 IDE 级通用 Action 基础设施，而不是只负责填充 Android Menu 的工具类。系统应满足：

1. **统一身份与执行**：一个 Action 可被多个入口触发，执行语义不因入口变化。
2. **UI 解耦**：Core 不依赖 Compose、View、Drawable、Menu、Fragment、Activity。
3. **多页面模型**：支持 Activity、Fragment、View、Compose Screen、Dialog、Bottom Sheet、Side Panel、Embedded Screen、External Destination。
4. **全量表现配置**：图标、标题、副标题、描述、尺寸、密度、布局、字体、字重、字距、颜色、形状、边框、阴影、主题、状态、动画和交互均可配置。
5. **多形态 Renderer**：Toolbar、Overflow Menu、Dropdown、Popup、Context Menu、Command Palette、Quick Actions、Navigation Rail/Drawer、Bottom Sheet、Dialog、Editor Gutter、Touch Bar 等。
6. **多上下文安全**：同一 Action 在多个 Project、Editor Session、窗口和页面中的状态相互隔离。
7. **运行时可靠**：任务可取消、可观察、可恢复、可超时；异常隔离；资源所有权明确。
8. **高性能**：注册与查询低开销；状态解析可缓存；Compose 更新局部化；避免无意义分配、全树重算和主线程阻塞。
9. **可扩展**：Feature Provider、插件、动态动作、权限声明、快捷键和组合动作可按稳定契约接入。
10. **可测试**：核心可在 JVM 测试；Android/Compose/导航 Host 可分别做集成和 UI 测试。

## 2. 非目标与硬边界

- 不把 Compose API 放入 Core；`@Composable` 工厂只存在于 Compose Adapter。
- 不在 Action Definition 中保存 Activity、Fragment、View、Context、Drawable、MenuItem 或可变 UI 状态。
- 不以全局单例 Scope 承载所有编辑器/项目任务。
- 不让 Composable 在组合期间执行有副作用的 Action evaluate/prepare。
- 不把主题设置复制到每个 Action 实例；使用 Theme/Style Token 和局部 Override。
- 不把 Destination 路由工厂塞进 ActionRegistry；Action Registry、Destination Registry、Host Registry 分工。
- 不假定每个导航目标都是 Fragment；Compose Screen 是一等页面类型。
- 不把一次 UI 动画的进度当作业务执行状态。
- 不承诺跨数据库、文件系统、网络等外部副作用的“原子事务”；组合动作需定义补偿策略。

## 3. 总体分层

```text
Feature Providers
  Editor / Project / File / Terminal / Build / Debugger / LSP / Git / Designer / AI / Extensions
                         |
                         v
              Action Definition API
                         |
             Action Registry + Index
                         |
        Action Context + State Resolver
                         |
                  Action Tree
                         |
              Action Dispatcher
                         |
        Execution Engine + Task Runtime
                         |
            Action Result / Event Stream
                         |
             Host Gateway / Effects
                         |
       +-----------------+-------------------+
       |                 |                   |
 Compose Material3   Legacy Android       Automation /
 Renderer            View/Menu Adapter    Tests / Shortcuts
       |
 Navigation Host Integration
       |
 Activity / Fragment / View / Compose Screen / Dialog / Sheet / External
```

建议先在现有 `core/actions` 内完成包边界，再根据依赖图决定是否物理拆 Gradle 模块。第一轮不应为了“模块数量”制造循环依赖或迁移阻塞。

### 3.1 推荐 Gradle 边界（目标态）

| 模块 | 职责 | 允许依赖 |
|---|---|---|
| `:core:actions:core` | Action 契约、Registry、Resolver、Tree、Dispatcher、Task 模型 | Kotlin、Coroutines Core、shortcuts-core |\n| `:core:shortcuts:core` | 独立快捷键模型、Scope、Registry、Chord、冲突检测、Keymap Profile 与 JSON | Kotlin、Coroutines Core、Kotlinx Serialization |\n| `:core:shortcuts:android` | Android KeyEvent / USB HID / DataStore 适配 | shortcuts-core、AndroidX DataStore |\n| `:core:shortcuts:compose` | 通用快捷键输入、HUD 与 ShortcutRecorder | shortcuts-core、shortcuts-android、Compose |
| `:core:actions:android` | Android Context/资源/Intent/系统能力适配 | AndroidX Core 等 |
| `:core:actions:compose` | Compose Runtime、Foundation、Material3 Renderer 与 Compose Navigation Host | actions-core、Compose |
| `:core:actions:legacy` | 旧 Menu、View、Drawable、Fragment Navigation 适配 | actions-core、Android UI |
| `:core:actions:testing` | Fake Registry、Fake Host、测试 DSL、测试规则 | actions-core、测试库 |

实际拆分必须先检查现有 Gradle catalog、模块命名和消费者依赖。若一次拆分风险过高，先保持单模块、按 package 分层，随后再拆。

## 4. 核心领域模型

### 4.1 身份

- `ActionId`：全局稳定字符串 ID，建议带域前缀，例如 `editor.selection.selectAll`。
- `ActionGroupId`：菜单组/命令组身份。
- `ActionProviderId`：动作提供者身份。
- `DestinationId`：页面路由身份。
- `ActionTaskId`：一次执行实例身份。
- `ActionContextId`：Project/Editor/Window 等运行上下文身份。

所有身份都以字符串或强类型包装类表达；不能使用 `String.hashCode()` 作为业务唯一标识。Android Menu 的整数 ID 只在 Legacy Adapter 内分配并维护映射。

### 4.2 ActionDefinition（不可变定义）

建议字段：

- identity：id、providerId、groupId
- text：title、subtitle、description、accessibilityLabel
- icon：IconSpec（资源键、矢量键、图标字体键、异步图标键或自定义 Icon Provider Key）
- organization：order、priority、keywords、category、separator policy
- presentation：默认呈现类型、紧凑/完整标签策略、允许的 Renderer
- behavior：参数 schema、执行策略、可取消、是否需要确认、是否破坏性操作
- capabilities：支持多选、支持批量、支持快捷键、支持最近使用、支持命令面板
- visibility policy：静态过滤条件声明；实际状态由 Resolver 计算
- shortcut declarations：快捷键候选和上下文范围
- destination：可选 NavigationRequest 模板（不存页面实例）

Definition 创建后不可变。运行状态不回写定义对象。

### 4.3 ActionState（上下文派生状态）

每个 Action 在指定上下文和版本下的状态：

- visible、enabled、checked、indeterminate
- loading、progress、progressText
- badge、counter、secondaryText
- disabledReason、confirmationRequired
- resolvedIconState、resolvedPresentation
- stateRevision、evaluatedAt（仅诊断，不作为 UI 主键）

状态 key 至少包含 `ActionId + ActionContextId`。多编辑器、多个窗口、不同选区不得共享可变状态对象。

### 4.4 ActionContext

Core 只携带稳定标识、不可变值和受控服务接口，不长期持有 UI 对象：

- applicationId / projectId / editorSessionId / windowId
- currentFile URI、languageId、selection snapshot、cursor snapshot
- project revision、document revision、selection revision
- source surface（toolbar、context menu、palette、shortcut、automation）
- locale/theme/accessibility capability snapshot（需要时由 Presentation 层提供）
- permission/capability snapshot
- typed service locator 或显式依赖接口

Activity、Fragment、View、Compose State 不应进入可长期缓存的 Context。短期 UI 请求通过 Host Gateway 提供，不由后台任务持有。

### 4.5 参数与类型安全

优先使用参数类型和 schema，而不是任意 `Map<Class<*>, Any>`：

- 小型动作：具体 data class 参数。
- 动态插件动作：带 schema/version 的受控参数对象。
- 类型擦除边界：只在 Registry/Plugin Adapter 一处集中处理，并进行校验。
- 参数序列化：仅对可恢复/跨进程数据启用；不得序列化 Activity、View、Editor 实例。

### 4.6 ActionResult

统一结果类型至少覆盖：

- Success（可携带类型化输出）
- Failure（错误分类、用户可读消息、cause、是否可重试）
- Cancelled（用户取消、owner 销毁、超时等原因）
- Navigate（NavigationRequest）
- RequestConfirmation（确认描述和 continuation token）
- RequestInput（表单/参数补充请求）
- ShowMessage / ShowSnackbar（通过 Host Gateway 处理）
- OpenExternal（受控外部 Intent/URI 请求）
- PartialSuccess（批处理部分成功）
- Deferred（任务已排队/接管）

结果不直接返回任意 UI 对象。错误和 UI Effect 由宿主处理。

## 5. Registry、Provider 与动态扩展

### 5.1 ActionRegistry

契约能力：

- register(definition, handler) → Registration
- unregister(ActionId, owner)
- find(ActionId)
- query(ActionQuery)
- snapshot() → immutable RegistrySnapshot
- registerBatch / unregisterProvider
- registryVersion

规则：

1. 默认拒绝重复 ActionId；覆盖必须显式 replace。
2. 注册和注销原子化。
3. 读取使用不可变快照或版本化索引，避免在读路径创建空 Map。
4. 返回不可变结果，不暴露内部 MutableMap。
5. 注销后不再接收新任务；已运行任务根据 owner policy 完成或取消。
6. Provider 卸载必须取消归属任务、移除快捷键和菜单索引、释放订阅。
7. 同一 Provider 重复初始化应幂等，关闭时 Registration 可安全重复 close。

### 5.2 索引

至少支持按 ActionId、ProviderId、GroupId、Location/Surface、关键词和快捷键查询。索引应由 Registry Snapshot 构建，不在每次 UI 重组时全量扫描。

### 5.3 Action Provider

Feature Provider 只负责声明本域动作及上下文策略。建议按域拆分：

- EditorActionProvider
- ProjectActionProvider
- FileActionProvider
- TerminalActionProvider
- BuildActionProvider
- DebuggerActionProvider
- LspActionProvider
- GitActionProvider
- DesignerActionProvider
- AiActionProvider
- ExtensionActionProvider

Provider 不直接操作具体 Composable；通过 Action Definition、Handler 和可选 ActionGroup Provider 提供能力。

## 6. Action Tree 与菜单解析

### 6.1 节点类型

- ActionNode
- GroupNode
- SubmenuNode
- SeparatorNode
- HeaderNode
- DynamicGroupNode
- RecentActionsNode
- InlineContentNode（仅 Presentation Adapter 可渲染）
- DestinationNode（导航入口可投影为 Action，但路由由 Navigation 系统管理）

树节点使用稳定 NodeId 和明确 order。禁止使用 MutableSet 作为 UI 顺序来源。

### 6.2 Resolver

输入：ActionTreeDefinition + ActionContextSnapshot + RegistrySnapshot + PresentationCapabilities。  
输出：不可变 ActionTreeSnapshot（包含排序后的节点和状态）。

Resolver 要求：

- 每次解析完整计算当前树的可见性和 enabled 关系，不使用短路遍历漏算状态。
- evaluate 应是纯计算或显式标注的可取消异步查询；不得在 Composable composition 阶段执行。
- 子菜单只解析一次，多个 Renderer 消费同一快照。
- 父组可见性由可见子节点、组策略共同决定。
- 父组 enabled 规则必须明确（所有子项不可用、部分可用、组本身可用等）。
- Separator 去重：禁止首尾分隔符和连续分隔符。
- 排序稳定：order、priority、注册顺序作为明确排序键。
- DynamicGroup 必须分页/限量，避免一次生成数千节点。
- 最近使用、固定项、扩展动作必须有稳定合并规则。

### 6.3 缓存和失效

缓存 key 至少包括：

`RegistryVersion + ActionContextId + ContextRevision + GroupId + PresentationCapabilityRevision`

仅当动作声明的依赖发生变化时失效。主题/字体/密度变化只影响 Renderer Style Snapshot，不应导致业务 Action 全量 evaluate。执行进度更新只更新对应 ActionTask/ActionState，不重算整棵菜单树。

## 7. 执行引擎与运行时

### 7.1 Handler 契约

Handler 分离：

- evaluate(context) → ActionState
- execute(request, taskScope) → ActionResult

evaluate 与 execute 不共享可变的 UI 属性。耗时 evaluate 必须可取消，且应声明依赖与缓存策略。

### 7.2 ExecutionPolicy

建议策略：

- Main：只用于短小 UI 操作；必须设置主线程耗时预算。
- Default/CPU：CPU 密集任务。
- IO：阻塞文件、网络、进程等 I/O。
- Serial(key)：同一文件/编辑器/资源的串行修改。
- LimitedParallelism(key, n)：有界并行。
- Immediate/Caller：仅允许已证明非阻塞、无 UI 依赖的短操作。

调度器通过依赖注入提供；Action 不自行创建全局 Dispatcher。不要仅用 `requiresUIThread: Boolean` 表达执行策略。

### 7.3 Task Owner 与生命周期

owner 层级：

- Application：全局索引、后台同步等。
- Project：项目级构建/索引。
- Editor Session：文档级格式化、重构、语言请求。
- UI Host：仅页面可见期间有效的短交互。
- Detached Task：用户明确启动并允许页面离开后继续的任务。

关闭策略：

- Editor Session 销毁 → 取消其专属任务。
- Project 关闭 → 取消项目任务并释放缓存。
- UI Host 销毁 → 取消 UI-only 任务，不取消明确转交给 Project/Application 的任务。
- Provider 卸载 → 阻止新任务并按策略取消/排空旧任务。
- CancellationException 必须继续传播，不能误报为 Failure。
- 不得让后台任务长期持有 Activity/Fragment/View/Composable 闭包。

### 7.4 Task 状态与进度

状态机：Created → Queued → Running ↔ Waiting → Succeeded / Failed / Cancelled。  
允许定义 Paused，但必须说明恢复语义。每个 Task 有 taskId、owner、startedAt、updatedAt、cancellation reason、progress 和诊断信息。

进度事件应使用 StateFlow/合并最新值；高频进度不得无限堆积 SharedFlow 缓冲。UI 只订阅当前可见任务或聚合任务。任务事件（完成、导航、错误）使用明确的一次性事件语义，避免配置变更重复消费。

### 7.5 错误隔离与资源清理

- 单个 Handler 异常不能使 Registry 或其他任务失效。
- Listener 以快照通知；每个 Listener 独立异常隔离并记录。
- finally 中完成任务状态、资源关闭和 owner 注销。
- 关闭流程幂等。
- 重复点击通过任务策略去重（DROP、JOIN、REPLACE、QUEUE、PARALLEL）。
- 对文件修改/重构等动作提供 revision check，避免对过期文档执行。
- 需要重试的任务必须声明幂等性；非幂等任务不能自动盲目重试。

## 8. Navigation 与页面类型体系

Action 和 Navigation 是协作系统，不是同一个 Registry。

### 8.1 DestinationDefinition

建议字段：

- DestinationId
- DestinationKind
- typed argument schema
- title/label/icon metadata
- presentation preference
- deep link declarations
- required capabilities/permissions
- restoration policy
- launch/reuse policy
- optional transition metadata key

### 8.2 DestinationKind

至少支持：

| 类型 | 说明 |
|---|---|
| ACTIVITY | 独立 Activity |
| FRAGMENT | Fragment 页面 |
| VIEW | 自定义 View 内容/容器 |
| COMPOSE_SCREEN | 原生 Compose Screen，一等类型 |
| DIALOG | 对话框页面 |
| BOTTOM_SHEET | 底部 Sheet |
| SIDE_PANEL | IDE 侧栏/检查器 |
| EMBEDDED | 父页面内部嵌入内容 |
| EXTERNAL | 外部 App、URI 或系统设置 |
| CUSTOM | 插件或宿主自定义页面类型 |

DestinationKind 与展示模式分离。一个 Compose Screen 可以以 FULL_SCREEN、SIDE_PANEL、DIALOG 或 EMBEDDED 方式展示；不能将“页面技术类型”和“呈现位置”绑死。

### 8.3 Compose Screen Factory

`@Composable` 工厂必须放在 Compose 模块，不可放进纯 Kotlin Core：

```kotlin
fun interface ComposeScreenFactory {
    @Composable
    fun Content(entry: ComposeScreenEntry, navigator: ComposeScreenNavigator)
}
```

ComposeScreenEntry 代表一次页面实例，不只是 DestinationId。多个相同 DestinationId 可以拥有不同 args、SavedState、ViewModelStore 和独立任务 owner。

### 8.4 Screen Entry 与恢复

每个 ScreenEntry 管理：

- entryId、destinationId、typed args
- lifecycle state
- SavedStateRegistry
- ViewModelStore
- screen-scoped task owner
- result channel
- restoration metadata

要求：

- 当前可交互页面为 RESUMED。
- 被覆盖页面按 Host 策略进入 STARTED/CREATED。
- 从 Back Stack 移除时清理 ViewModelStore、任务和订阅。
- 配置变化保留 entry 状态。
- 进程重建只恢复可序列化参数和 SavedState，不恢复对象引用。
- 动画退出中的页面可短暂保留 Composition，但业务 lifecycle 与可见性规则必须明确。
- Predictive Back、系统 Back、Escape、工具栏返回统一经过 Navigator。

### 8.5 Navigator API

Core 定义无 UI 的请求：

- navigate(destinationId, args, launchOptions)
- pop()
- popTo(destinationId, inclusive)
- replace(destinationId, args)
- finish(entryId)
- deliverResult(entryId, key, value)
- save/restore state

Compose Host 实现 ComposeScreenNavigator；Android Adapter 实现 Activity/Fragment/View Host。避免建立第二套与应用现有导航系统冲突的 Back Stack。实施前先盘点 ZeroStudio 现有导航容器，选择复用或渐进适配。

### 8.6 Host Registry

DestinationRegistry 负责路由元数据；HostRegistry 负责 DestinationKind → Host Adapter 的分发。未知类型必须返回可诊断错误或委托 Custom Host，不能通过巨大 if/when 隐式吞掉。

## 9. 全面 Presentation、菜单样式与主题系统

Presentation 是独立层。Action Definition 只提供语义默认值；Renderer 从全局 Theme、组件 Style、Surface Variant 和局部 Override 解析最终样式。

### 9.1 Style 层级与优先级

从低到高：

1. Design System Default
2. App Theme（Light/Dark/Dynamic/Custom）
3. Component Family Style（Toolbar/Menu/Palette/ContextMenu 等）
4. Surface Variant（Compact、Dense、Touch、Desktop、Floating）
5. Action Group / Action Override
6. Runtime State（disabled/loading/checked/destructive/focused）
7. Accessibility Override（font scale、contrast、reduced motion、touch target）

高优先级只覆盖对应 token，不应复制整套 Style 对象。

### 9.2 IconSpec 与图标呈现

支持：

- Material Symbols / Material Icons
- Vector resource key
- Painter Provider key
- Image asset key
- Plugin icon provider
- Badge overlay / count / status dot
- Leading、trailing、inline、avatar-like icon slot
- Filled、outlined、rounded、sharp 等图标变体
- 默认尺寸、紧凑尺寸、大尺寸、自适应尺寸
- tint policy：OnSurface、Primary、Secondary、Error、Success、Custom、Original
- 状态变体：normal、selected、disabled、loading、warning、destructive
- 图标缺失 fallback 与资源加载失败占位

Core 仅保存 IconSpec/key，不保存 Painter、Drawable 或 ImageBitmap。Compose Renderer 负责 Painter 解析和缓存。图标加载失败不得影响动作执行。

### 9.3 标题、文本和语义

支持 title、subtitle、description、supportingText、badge、shortcutLabel、accessibilityLabel、tooltip、disabledReason、progressText。标题可本地化；不得将本地化后的字符串作为 ActionId。提供单行、省略、多行、最大行数、自动缩放策略。长按/悬停 Tooltip 和无障碍语义应使用统一文本来源。

### 9.4 尺寸与布局 Token

尺寸必须使用 dp/sp 语义值，避免在 Core 存像素。配置至少包括：

- iconSize、iconContainerSize
- minWidth、preferredWidth、maxWidth
- minHeight、preferredHeight、minTouchTarget
- horizontal/vertical padding
- content spacing、icon-text spacing
- rowHeight、itemHeight、menuWidth
- cornerRadius、borderWidth、elevation/shadow level
- divider thickness/indent
- toolbar height、navigation item size
- sheet peek height、max height、content inset
- palette width、max content width
- density profile：comfortable、compact、dense、touch、desktop

布局规则：

- 根据窗口宽度和 WindowSizeClass 自适应。
- 手机优先可触达和纵向空间；平板/桌面支持多列、宽菜单和键盘导航。
- 不允许用固定宽高裁切长文本。
- 支持 RTL、字体缩放和显示尺寸缩放。
- 触控目标遵循 Material 可访问性尺寸要求；紧凑视觉不应压缩实际触控区域。
- 内容高度受窗口和 IME Insets 约束，弹层不得被键盘遮挡。

### 9.5 字体与文字样式

支持：

- fontFamily / fallback family
- fontSize（sp）
- fontWeight
- fontStyle
- letterSpacing
- lineHeight
- textDecoration
- fontFeatureSettings（可选）
- textAlign / maxLines / overflow
- label visibility：icon-only、text-only、icon+text、adaptive
- title/subtitle hierarchy
- tabular number / code font variant
- locale fallback、CJK 字体 fallback、emoji fallback

不要在 Core 引入 Android Typeface 或 Compose TextStyle；Core 使用语义 token，Compose Renderer 将其映射到 TextStyle。

### 9.6 颜色、形状与材质

主题至少支持：

- Material 3 ColorScheme：primary、secondary、tertiary、surface、surfaceVariant、background、outline、error 等语义角色。
- Light/Dark/System、Dynamic Color、品牌自定义色板、高对比色板。
- 状态颜色：hover、focus、pressed、selected、disabled、loading、error、warning、success、destructive。
- Surface elevation / tonal elevation。
- Shape scale：extraSmall、small、medium、large、extraLarge、pill、custom。
- Border/outline、shadow、scrim、container transparency。
- Selection/checked indicator、focus ring、ripple。
- 高对比模式与颜色之外的状态表达（图标/文本/形状）。

业务 Action 不直接指定任意 RGB 作为默认方案；允许品牌/插件局部颜色，但必须通过语义 token 并保证对比度。

### 9.7 菜单类型与组件目录

| Surface | 主要用途 | 必备能力 |
|---|---|---|
| Toolbar | 页面常用操作 | 固定主操作、Overflow、响应式折叠 |
| Overflow Menu | 次级操作 | 分组、图标、快捷键提示、禁用原因 |
| Dropdown Menu | 锚点选择/命令 | 锚点定位、边界翻转、滚动 |
| Context Menu | 选区/文件/编辑器上下文 | 上下文感知、延迟加载、触控/鼠标 |
| Command Palette | IDE 全局命令 | 模糊搜索、最近使用、分组、快捷键 |
| Quick Actions | 高频短操作 | 紧凑、低延迟、可配置优先级 |
| Navigation Rail | 主区域切换 | Destination、选中态、徽标 |
| Navigation Drawer | 宽屏/层级导航 | 分组、展开、持久/临时模式 |
| Bottom App Bar | 移动端主操作 | FAB/主操作集成 |
| Bottom Sheet | 参数、操作详情 | 半屏/全屏、拖拽、IME、返回手势 |
| Dialog | 确认/短表单 | 焦点管理、按钮顺序、恢复 |
| Editor Gutter/Inline | 编辑器局部动作 | 行/符号/诊断绑定、滚动同步 |
| Tab Context Menu | 文件/页面管理 | 关闭、固定、拆分、移动 |
| Tree Context Menu | 文件树操作 | 多选、剪切/复制/重命名、权限 |
| Selection Toolbar | 文本选区 | 动态可见、位置跟随、避免遮挡 |
| Status/Notification Action | 后台任务和状态 | 进度、取消、结果入口 |

所有 Surface 使用同一 ActionId 和 Handler；不同 Surface 只决定展示方式和上下文来源。

### 9.8 Component Style API（概念模型）

目标 API 采用可组合 token，不规定最终类名必须一字不差：

```kotlin
data class ActionPresentationStyle(
    val icon: IconStyleTokens,
    val text: TextStyleTokens,
    val layout: ActionLayoutTokens,
    val colors: ActionColorTokens,
    val shape: ShapeTokens,
    val motion: MotionTokens,
    val state: StateVisualTokens,
)
```

Compose 层提供 `ActionTheme`、`ActionDefaults`、`LocalActionStyle` 和组件级 Style 参数。所有默认值必须可被主题覆盖；局部 Override 不应导致全局 Theme 变更。

## 10. UX、交互与动效规范

### 10.1 交互状态机

所有可交互组件统一考虑：

- Rest
- Hovered（鼠标/触控板）
- Focused（键盘/无障碍）
- Pressed
- Selected / Checked
- Disabled
- Loading
- Progress
- Error
- Expanded / Collapsed
- Dragging / DropTarget
- LongPressed
- Contextual

状态组合要有优先级。例如 Disabled 不应继续显示 Pressed；Loading 默认阻止重复触发，除非 Action 明确允许并行。

### 10.2 输入方式

- Touch：tap、long press、swipe、drag、edge gesture。
- Mouse：hover、primary/secondary click、wheel、drag。
- Keyboard：Tab/Shift+Tab、方向键、Enter/Space、Escape、快捷键。
- Stylus：hover/press/secondary button（设备支持时）。
- Accessibility：TalkBack/语音访问/开关控制。
- Predictive Back：导航和 Sheet/Dialog 退出。
- IME：编辑器快捷键与输入法组合键冲突检测。

所有操作必须可通过至少一种无障碍方式完成；不能仅依赖颜色、悬停或手势表达状态。

### 10.3 动效类别

- Enter/Exit：菜单、弹层、Sheet、Dialog、Screen。
- State Transition：hover、pressed、selected、checked、disabled。
- Layout：尺寸变化、标签显隐、工具栏折叠、重排。
- Navigation：共享元素（可选）、页面切换、Predictive Back。
- Feedback：ripple、触觉反馈（平台支持时）、成功/错误提示。
- Progress：线性/环形/不确定进度。
- Drag：拖动预览、占位、目标高亮、自动滚动。
- Search：命令面板结果变化和高亮匹配。

### 10.4 Motion Tokens

使用语义 token，而不是在每个 Composable 写死毫秒数：

- duration：short、medium、long、emphasized
- easing：standard、standardDecelerate、standardAccelerate、emphasized
- spring：stiffness、dampingRatio
- distance：small、medium、large
- fade/scale/slide/expand/collapse 配置
- reducedMotion policy
- animation interruption policy

具体时长由 Material 3 规范、平台体验和测试结果确定。动效应可中断、可逆向、避免多个动画竞争同一属性。高频状态变化使用适当动画或直接跳变，不能造成输入延迟。

### 10.5 手势和拖放

- 长按阈值、拖动 slop、触发边界和速度曲线集中配置。
- 自动滚动采用距离边缘的连续速度曲线，并设置最大速度、加速度和停止条件。
- 拖动预览与真实列表数据源保持同一排序状态；不维护脱离数据源的影子顺序。
- 第一项、末项、嵌套滚动、快速拖动、慢速拖动、边缘拖动均需测试。
- 触摸事件不能被 Popup/Overlay 无意拦截；拖动状态结束必须在取消、页面销毁和异常时清理。

### 10.6 UX 一致性规则

- 危险操作使用明确语义、确认策略和撤销能力（可行时）。
- 禁用操作应能解释原因（可选但重要）。
- Loading 不应阻塞整个菜单；只锁定对应 Action 或明确的互斥组。
- 快捷键提示在桌面/硬件键盘场景显示，移动触屏场景可隐藏。
- 菜单项排序与分组稳定，不因异步加载无故跳动。
- 空状态、加载失败、无权限、离线和部分结果必须有定义。
- 点击反馈与执行完成反馈分离；不能把按下态误作成功。
- 所有浮层都定义焦点进入、焦点恢复、Back/Escape 行为和窗口边界策略。

## 11. 快捷键、搜索和组合动作

### 11.1 Shortcut Engine

- 支持单键、组合键、序列快捷键（可选）。
- 优先级：当前编辑器/输入组件 > 页面上下文 > 全局。
- 检查系统保留键、IME 冲突、平台差异和扩展冲突。
- 快捷键冲突必须可诊断；不允许静默覆盖。
- 支持按键盘布局和平台修饰键适配。
- 命令面板显示快捷键并可搜索别名、关键词和分类。

### 11.2 Command Palette

- 倒排/前缀/模糊索引与最近使用索引。
- 搜索输入不触发全 Registry 重算。
- 结果按相关性、上下文、最近使用和 Provider 权重排序。
- 支持命令分组、二级命令、参数输入、确认步骤。
- 大规模动作集采用增量查询、取消旧查询和结果限量。
- 最近使用数据持久化时只保存 ActionId 和必要元数据，不保存 UI 对象。

### 11.3 Composite Action

支持 Sequential、Parallel（有界）、Best Effort、Cancellable、Compensating。每一步有独立结果和取消策略。只有在所有子操作本身具备事务支持时才能宣称事务性；文件/网络/外部系统操作需要补偿或部分成功结果。

## 12. Compose Material3 Renderer

目标组件族：

- `ActionHost`：连接 Registry、Resolver、Dispatcher、Task State、Navigation Host。
- `ActionToolbar` / `ActionOverflowMenu`
- `ActionDropdownMenu` / `ActionContextMenu`
- `ActionCommandPalette`
- `ActionNavigationRail` / `ActionNavigationDrawer`
- `ActionBottomSheet` / `ActionDialog`
- `ActionButton` / `ActionIconButton` / `ActionListItem`
- `ActionCheckboxItem` / `ActionRadioItem`
- `ActionProgressItem` / `ActionBadge)
- `ActionShortcutLabel` / `ActionTooltip)
- `ActionEmptyState` / `ActionErrorState)

Renderer 规则：

1. 只消费不可变 Snapshot 和 StateFlow/Compose State 投影。
2. 点击通过 Dispatcher 发出 ActionRequest；Composable 不直接调用业务 Handler。
3. 使用 MaterialTheme.colorScheme、typography、shapes，并由 ActionTheme 提供 Action 专属 token。
4. 使用稳定 key（ActionId/NodeId），避免列表重排错误复用。
5. 只订阅当前可见 Surface 所需状态；进度变化不触发整个应用重组。
6. 动态列表使用 LazyColumn/LazyRow 等惰性组件，并为菜单限制合理最大高度。
7. 处理 WindowInsets、IME、RTL、fontScale、foldable posture 和桌面窗口尺寸。
8. 提供语义描述、Role、状态和自定义无障碍动作。

## 13. 应用场景覆盖矩阵

| 场景 | Context | Surface | 重点机制 |
|---|---|---|---|
| 编辑器工具栏 | Editor Session | Toolbar/Overflow | 常用动作、折叠、快捷键 |
| 文本选区 | Selection Snapshot | Context Menu/Selection Toolbar | 选区版本校验、快速响应 |
| 光标/行操作 | Cursor/Document Revision | Context Menu | 编辑器线程约束、过期校验 |
| 代码诊断 | LSP Diagnostic | Inline/Quick Fix | 异步查询、取消、批量修复 |
| 文件树 | Project/File URI | Context Menu | 多选、文件锁、权限 |
| 文件标签 | Open File Set | Tab Context Menu | 多窗口、关闭确认、拆分 |
| 项目面板 | Project Context | Drawer/Tree | 动态分组、懒加载 |
| 终端 | Terminal Session | Toolbar/Palette | 会话 owner、串行输入 |
| 构建 | Build Task | Progress/Notification | 任务脱离页面、取消和日志入口 |
| 调试器 | Debug Session | Toolbar/Context Menu | 状态约束、命令串行化 |
| Git | Repository State | Menu/Palette | 异步刷新、冲突状态 |
| UI Designer | Design Surface | Context Menu/Inspector | 选中对象版本、拖放 |
| AI/聊天 | Conversation Context | Toolbar/Sheet | 请求取消、流式进度 |
| 导航侧栏 | Destination | Rail/Drawer | Compose/Fragment 混合页面 |
| 系统集成 | External Capability | Dialog/External | 权限、Intent 失败处理 |
| 插件 | Provider Context | 任意 Surface | 沙箱能力、卸载和版本兼容 |
| 批处理 | Selection/Batch Context | Palette/Sheet | 部分成功、取消、进度 |
| 无障碍 | Accessibility Snapshot | 所有 Surface | TalkBack、焦点、触控目标 |
| 多窗口/平板 | Window Context | Adaptive Toolbar/Pane | WindowSizeClass、独立上下文 |
| 离线/异常 | Runtime Capability | Error/Retry UI | 可重试、离线状态、诊断 |

每个 Action 应声明支持的 Surface、上下文前置条件、权限、可取消性、重复执行策略和生命周期 owner。

## 14. 高性能设计

### 14.1 读写路径

- Registry 写入采用原子更新，读取使用不可变快照。
- 以 ActionId/GroupId/ProviderId 建索引，避免热路径线性扫描。
- Resolver 按 ContextRevision 和依赖声明缓存。
- 搜索索引增量更新，不在每次键入时扫描所有对象。
- Action Tree 使用结构共享，局部变化只替换受影响分支。
- 大菜单/命令集采用分页、限量和懒加载。

### 14.2 Compose 性能

- Action Definition、Tree Snapshot、Style Snapshot 尽量不可变。
- 稳定 key；状态粒度按 ActionId/TaskId 分离。
- 将高频进度从低频定义状态拆分。
- 不在 composition 中执行 IO、注册监听器、evaluate 或创建任务。
- 避免每次重组分配整棵 Action Tree 和大批 Lambda。
- 对重型 Icon/Subtitle/Description 按 Surface 可见性延迟加载。
- 使用基准测试验证 recomposition、allocation、frame time，而不是凭主观感受判断。

### 14.3 主线程预算

主线程只做短小状态投影和 UI 交互。文件扫描、索引、搜索、构建、网络、解析等放到适当后台调度器。为菜单首次打开、快捷键响应和点击反馈设置明确延迟预算；若预算无法满足，应异步预加载或缓存。

## 15. 稳定性、并发与故障恢复

- 所有共享 Registry 更新原子化；无锁读取只基于不可变快照。
- 所有监听器通知基于快照，单个回调异常隔离。
- Action Handler 通过明确 dispatcher 和 owner 运行。
- 任务重复策略明确；禁止隐式并发修改同一文档/文件。
- 文档/项目 revision 在执行前后校验。
- 页面移除、项目关闭、Provider 卸载和 App 退出都能触发正确清理。
- 任务结果 exactly-once 的 UI 消费需通过 task/result token 或持久化状态设计；不能依赖易丢失的瞬时事件。
- 崩溃/异常信息包含 ActionId、ProviderId、TaskId、ContextId、Surface、耗时和错误分类；日志需脱敏，不记录敏感文件内容。
- 持久化只存可恢复状态；不存 Activity/Fragment/View、闭包或运行时对象。
- 插件动作声明权限和能力边界，Host 对外部 URI/Intent/文件操作做校验。

## 16. 可观测性

指标建议：

- Registry：action count、provider count、register/query latency、snapshot rebuild count。
- Resolver：resolve latency、cache hit/miss、node count、state evaluation count。
- Execution：queue wait、run duration、cancel latency、failure/cancel ratio、duplicate suppression。
- Compose：first render、recomposition count、frame time、allocation、jank。
- Navigation：navigate/pop latency、restore success、stale entry cleanup。
- UX：菜单打开延迟、搜索首结果延迟、键盘响应延迟。

日志使用结构化事件并可按 ActionId/TaskId 关联。性能日志不能包含源代码、文件正文、访问令牌等敏感数据。

## 17. 测试与质量策略

- Core JVM：身份、Registry 并发、Resolver、状态机、缓存、执行策略、取消和错误隔离。
- Android Instrumented：Context/Intent/资源适配、Activity/Fragment/View Host。
- Compose UI：主题、字体缩放、RTL、焦点、键盘、触控、菜单定位、IME Insets、动画中断。
- Navigation：Compose Screen 生命周期、SavedState、ViewModelStore、进程恢复、Predictive Back、结果返回。
- Stress：大量 Action、频繁注册注销、多 Editor Session、并发任务、Provider 热卸载。
- Benchmark：注册/查询/解析/搜索/渲染/重组/内存。
- Integration：已迁移业务调用方通过新 Definition/Handler/Provider/Context/Renderer 的行为回归。

测试必须覆盖成功、失败、取消、超时、重复触发、页面销毁、项目关闭、无权限、离线、资源缺失和恢复失败。

## 18. 安全与权限

- Action 可声明所需 Capability/Permission；UI 状态仅作提示，执行入口必须再次校验。
- 外部 URI、Intent、文件路径和插件参数都需校验。
- 破坏性操作必须有确认/撤销/备份策略（按动作风险）。
- 不把敏感上下文放进命令搜索历史或日志。
- 插件不能直接获取宿主 Activity/Editor 内部对象；通过最小化服务接口授权。
- 导航参数必须校验类型、大小和可序列化范围。

## 19. 直接替换与迁移原则

不建立 Legacy Adapter、兼容 façade 或旧 API bridge。旧调用链按业务域直接迁移到新 contracts；每个迁移批次在新调用方完成回归后删除该批次旧源码：

- ActionItem → ActionDefinition + ActionHandler + ActionState
- ActionData → ActionContext / typed arguments
- ActionMenu → ActionGroupDefinition / ActionTree
- ActionsRegistry → ActionRegistry
- DefaultActionsRegistry → DefaultActionRegistry + Dispatcher
- ActionStyle → ActionPresentationStyle / Theme Tokens
- FillMenuParams → ActionQuery / SurfaceRequest
- OnActionClickListener → ActionDispatcher
- SidebarActionItem → NavigationAction + DestinationDefinition
- FragmentNavigatorDestinationBuilder → Fragment Host Adapter
- createActionView → Compose Custom Content slot/provider；原 View-based action view 直接迁移并移除旧入口
- Drawable → IconSpec
- `requiresUIThread` → ExecutionPolicy / Host Effect

不允许只改 core/actions 后就删除旧类。必须先迁移并验证所有消费者，再删除 Legacy API。

## 20. 决策记录与待验证项

1. Compose Navigation Host 应复用当前应用导航还是引入 Navigation 3：先盘点现有导航栈、状态恢复和多 Pane 需求后决定。
2. Action Core 是否物理拆分：先完成包级隔离和依赖检查，再决定。
3. 样式持久化：全局主题与用户自定义 Surface Style 可持久化；运行时 ActionState 不持久化。
4. 动效参数：使用 Material 3 语义默认值，具体时长由视觉验收与基准确定。
5. 性能阈值：在基准设备/CI 环境建立基线后设定，不预先伪造结果。
6. 插件 ABI：需要版本化参数 schema、能力权限和卸载语义后再对外承诺稳定 API。

## 21. 验收总原则

只有在 Core API、Android/Compose Host、主要调用方迁移、自动化测试、构建、性能基准和文档同步完成后，才能将某阶段标记为完成。仅创建接口或文档不等于功能落地。


## 14. Material 3 原生组件库、Action 组件与模板库

本系统不应只实现少量自定义菜单控件。Compose Presentation 层必须提供“官方 Material 3 控件可直接使用 + Action 语义适配 + 可复用组合模板”三层能力。完整控件目录、模板 ID、示例画廊、版本治理与验收要求见 [MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md](./MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md)。

### 14.1 组件复用原则

1. 官方 Material 3 已有合适控件时，直接使用官方实现，不复制 Button、Card、TextField、Navigation、Dialog 等基础控件。
2. ZeroStudio Action 组件只增加 ActionId、ActionState、ActionTask、Shortcut、权限原因、导航和统一执行入口。
3. 模板由多个官方控件和 Action 组件组合而成；通过 typed model、slot、preset 和 callback 注入业务内容。
4. Material 3 版本升级后，组件目录和 API adapter 必须同步检查，禁止长期复制过期签名。
5. Material 3 Adaptive、Wear Material 3 和 phone/tablet/desktop Material 3 要分清 Artifact 与目标平台。

### 14.2 组件目录与模板目录分离

- MaterialComponentCatalog：官方控件族、变体、API 版本、experimental/opt-in 状态和适用窗口。
- ActionComponentCatalog：Action-aware 控件与其支持的 ActionState 能力。
- ActionTemplateCatalog：菜单、设置、工具窗口、Inspector、Picker、Form、Task 等组合模板。
- ActionShowcase：可运行示例、交互状态和参数说明；不得仅为静态截图集合。

Core 只保存可序列化的模板 ID、参数模型和语义 metadata；Composable factory、Modifier、Painter、TextStyle 和 slot lambda 仅存在于 Compose Presentation 模块。

### 14.3 必备 Material 3 组件族

至少覆盖 Actions（Button、IconButton、FAB、SegmentedButton）、Communication（Badge、Progress、Snackbar、Tooltip、PullToRefresh）、Containment（Card、ListItem、Carousel、Dialog、BottomSheet、Divider、Surface、Scaffold）、Navigation（Top/Bottom App Bar、NavigationBar、Drawer、Rail、Tabs、Adaptive Navigation）、Selection（Checkbox、TriStateCheckbox、Radio、Switch、Slider/RangeSlider、Chips、Date/Time Picker、Menus）和 Text Inputs（TextField、OutlinedTextField、SearchBar、ExposedDropdown）。具体官方 API 名称按目标 Compose Material3 版本核验。

### 14.4 模板与样板的交付要求

每个模板必须定义：TemplateId、用途、参数模型、默认 Material 组件、slots、交互状态、Action/Navigation 接口、窗口尺寸策略、Theme/Density variants、无障碍行为、测试用例和 fallback。至少提供标准/分组/图标文本/Checkbox/Radio/嵌套/上下文/Overflow/Command Palette 菜单，以及 Settings、Inspector、Filter/Search、Task Progress、Selection Manager、Form、Picker、Tool Window 等视图模板。

### 14.5 不允许的实现方式

- 不将任意 Composable lambda 存入 Core Registry 或持久化 ActionDefinition。
- 不用反射按字符串类名创建任意 Composable。
- 不复制一套与 Material3 API 长期分叉的基础控件。
- 不让模板持有 Activity/View/Fragment 或业务 Handler 的强引用。
- 不让菜单和模板的每个 UI 项自行创建 Scope、Dispatcher 或 Task Runtime。
- 不以静态 Preview 代替真实交互、无障碍、窗口和性能测试。


## 15. Material 3 常用控件组合边界

Unified Actions 的 UI 范围是常用 Jetpack Compose Material 3 控件组合与明确用途的菜单/面板模板，不建设覆盖全部 Android/AndroidX/Material/第三方 View 与 Compose 控件的通用 Widget Catalog 或 Widget Designer。

Action、Provider、ActionTree、Composable renderer 和模板由普通 Kotlin API 显式声明与注册。Material Component/Template Catalog 是静态维护的元数据索引，不是运行时自动发现系统。禁止运行时反射/classpath 扫描、自定义注解批量发现、KSP Processor、自动生成 Provider Registry，以及从项目 JSON 动态加载任意类。Compose UI 通过类型明确的参数和 slot 组合；确有业务需要的第三方控件由业务模块显式依赖和适配。

当前范围包括常用 Dropdown（标准/分组/复选/单选/嵌套）、Context Menu、Selection Toolbar、Toolbar/Overflow、NavigationBar/Rail/Drawer、BottomSheet、Dialog/Picker、Command Palette、Settings/Filter/Properties、Snackbar/Banner/Inline Notice、Badge/Progress/Task Feedback。通用 WidgetPropertySchema/WidgetLayoutSchema 编辑平台、`:core:widgets:*`、`:editor-core:widget-designer`、Radial/Pie Menu 与 Expandable FAB 均不属于当前实施计划。

具体控件范围、显式注册规则和验收要求见 [ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md](./ANDROID_WIDGET_EXTENSION_AND_ACTION_SURFACES.md)。

## 15. Command Palette 与模糊搜索（已实现首版）

命令面板是 Action 的统一发现入口，不拥有独立命令注册表。Core 的 `ActionSearchEngine` 从 `ActionDefinition` 与树投影元数据构造搜索文档；Compose 的 `ActionCommandPalette` 只消费当前 `ActionTreeSnapshot` 并向 Host 发出已解析 Action 节点。

- 搜索字段：title、subtitle、description、ActionId、aliases、keywords/tags、Group/Submenu 分类路径、pinyin initials、单词首字母和 camel-hump 缩写。
- 匹配算法：多字段加权 subsequence fuzzy matching，结合连续字符、单词边界、前缀和精确命中加分；每个 query token 必须命中至少一个字段。
- 排序：文本相关性 + capped logarithmic invocation-frequency bonus + exponential recency decay；默认历史半衰期为 7 天，所有权重可配置。
- 过滤：精确分类路径和层级 `ShortcutScope`；scope 过滤沿用现有祖先 Scope 对活动 Scope 的覆盖规则。
- 历史：Core 提供 `ActionHistory` 契约与有界线程安全内存实现；生产 Host 应使用持久化实现，并只在成功执行后记录，所有入口共用同一历史源。
- 中文拼音：Core 不引入 Android/ICU 依赖；由 Host 注入 `ActionPinyinInitialsProvider` 或在 `ActionDefinition.pinyinInitials` 提供显式拼音首字母。
- 快捷键：`ActionCommandPaletteShortcut` 通过现有 `ShortcutRegistry` 注册 Ctrl+Shift+P；冲突显式返回，不覆盖用户绑定。
- Compose：支持实时搜索、高亮、分类/Scope 筛选、快捷键 `ActionBadge`、上下键导航、Enter 执行、Escape 关闭。执行、成功历史记录、导航和权限校验仍属于 Host。

实现细节、复杂度边界、接入示例和测试覆盖见 [COMMAND_PALETTE_AND_SEARCH.md](COMMAND_PALETTE_AND_SEARCH.md)。这代表首版源码和测试已加入，不等同于 CI 已通过。
\n\n## Keyboard shortcut ownership\n\n快捷键基础设施由 `core/shortcuts` 独立维护。它只识别通用 `ShortcutCommandId`，不依赖 ActionId 或 Action 执行。Actions 通过边界适配器把 ActionId 映射为命令 ID；插件、编辑器和其它功能模块可以直接使用 shortcuts API，而不依赖 Actions。\n