# Unified Actions — Phase 5 / 7 / 8 / 9 / 10 全面开发计划

> 基线分支：`feat/unified-actions-production`（PR #632）。  
> 规范依据：[UNIFIED_ACTION_SYSTEM_ROADMAP.md](./UNIFIED_ACTION_SYSTEM_ROADMAP.md)、[UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md](./UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md)、[INTERACTION_DESIGN_SYSTEM.md](./INTERACTION_DESIGN_SYSTEM.md)。  
> 本文只定义生产源码实施、模块边界、依赖与阶段门槛。按照当前工作顺序，测试源码地图/测试源码实施计划不在本轮展开；所有测试源码开发必须等本计划与对应源码地图完成后再单独立项。

## 0. 执行约束

- 不另建分支；所有变更继续进入 PR #632。
- Phase 5、7、8、9、10 的状态严格按实际代码和证据更新。Phase 8/9 不得因计划完成而视为开始或验收。
- 不以空接口、占位实现、Preview、Mock Provider、静态演示数据、TODO 返回成功、吞异常、硬编码页面状态替代真实功能。
- 先确认已有应用导航/编辑器/Project/Terminal 等宿主事实，再实现适配层；禁止未经评估引入第二套全局导航栈。
- Core 只包含 Kotlin/JVM 与平台无关协程契约；Android Host、Compose Renderer、业务 Provider 分层依赖。
- 新旧 API 迁移采用直接迁移；禁止建立旧 ActionItem/ActionData/ActionsRegistry 的长期包装适配层。
- 任务必须有明确 owner、取消语义、重复执行策略、错误转换、资源释放和页面销毁行为。
- 文件地图中的“计划新增”不是当前已存在源码；必须以仓库检查结果为准。

## 1. Phase 5 — Navigation / Host 迁移

### 1.1 当前基线与缺口

Core 已有 DestinationDefinition、DestinationRegistry、NavigationRequest、NavigationHost 契约和 ScreenNavigator/BackStack 逻辑。未完成部分是实际 Android/Compose/View/Fragment/Dialog/Sheet Host 适配、应用现有导航栈对接、Host Registry 生命周期、真实页面迁移和恢复语义。不能把 JVM Navigator 已存在等同于 Host 迁移完成。

### 1.2 目标架构

统一流程：

`Feature Provider → NavigationRequest → ScreenNavigator/NavigationHost contract → HostRegistry → Platform Host Adapter → Destination Entry → Feature Screen`

Host 负责把平台导航事件映射为 Core NavigationRequest，并把 Entry 生命周期、SavedState、ViewModelStore、结果通道和 Back 事件反馈给 Core。Renderer 仅呈现 UI，不直接管理业务导航栈。

必须复用 ZeroStudio 当前实际应用导航体系。实施前对 Activity/Fragment/Compose Nav/自定义页面栈/Drawer/Sheet 的真实使用进行调用图确认；如果现有导航栈可承载目标能力，优先通过 Adapter 对接，只有明确缺口才新增 Host 内部机制。

### 1.3 功能范围与场景

- Activity：外部/系统入口、任务栈与 Intent 参数；明确启动模式、结果回传、配置变更与进程死亡恢复。
- Fragment：现存 Fragment 页面与 Compose 页面混合；Fragment view lifecycle 与 Fragment lifecycle 分离；View 销毁后订阅必须释放。
- View Host：传统 View 页面嵌入 Compose/Action surfaces；禁止 View/Context 泄漏到 Core。
- Compose Screen：稳定 Entry identity、Composable factory、状态恢复、ViewModelStoreOwner、LifecycleOwner、SavedStateRegistryOwner。
- Dialog / BottomSheet / SidePanel / Embedded：作为导航呈现形式而非伪装成普通页面；支持返回、关闭、确认结果、宿主销毁。
- 多实例：同一 Destination 多实例、SINGLE_TOP、SINGLE_INSTANCE、REPLACE_TOP、popTo；Project/Editor/Window scope 隔离。
- 参数：typed arguments、schema/version、缺参/错参/未知字段策略、deep link 与外部输入校验。
- 结果：单次结果交付、接收者销毁、重复返回、超时与取消；结果不得跨 Entry 串线。
- Back：系统 Back、Predictive Back、Toolbar Back、Sheet 拖动关闭、键盘 Escape 统一协调；避免重复 pop。
- 生命周期：旋转/尺寸变化、Activity 重建、进程重建、Project close、Provider unload、导航期间异步任务。
- 失败：Destination 未注册、Host 不可用、参数错误、权限拒绝、目标资源失效、恢复失败、重复请求。
- 多窗口：同一 Project 多窗口、窗口级 BackStack 与焦点作用域隔离。

### 1.4 实施步骤

1. 盘点现有导航实现、依赖、调用点、页面入口与恢复机制；确认可复用的主导航栈。
2. 固化 Destination identity、argument schema、instance key、restore policy 与 result contract 的边界；避免重复定义 Core 已有模型。
3. 建立 HostRegistry 的注册/注销/选择规则，覆盖优先级、Host capability、作用域、generation-safe handle 和关闭语义。
4. 建立 Android Activity/Fragment/View adapters；所有 platform object 仅存在于 Android Host 模块。
5. 建立 Compose Screen Host 与 Entry owner 接线，明确 Lifecycle/SavedState/ViewModelStore 的创建、恢复和清理顺序。
6. 对接 Dialog/Sheet/SidePanel/Embedded host，统一 Back 与结果行为。
7. 把实际业务 Navigation Provider 接入目标 Host；禁止使用虚构 Destination。
8. 迁移 Sidebar、Settings、Editor/Project 页面入口；逐项移除旧导航直连。
9. 同步 API 文档、源码地图、依赖图和迁移记录。

### 1.5 Phase 5 完成门槛

- Activity/Fragment/View/Compose 混合 Host 能真实承载 Destination。
- 多实例和多 Project/Window 不共享错误状态。
- 配置变化、进程恢复、结果返回、Predictive Back 语义明确。
- Host/Entry 销毁后任务、监听、Flow、ViewModelStore 与引用正确释放。
- 应用原有导航系统被复用或有经证据说明的替代决策。
- 无第二套互相竞争的全局导航栈。
- 文档、依赖边界与调用方迁移清单同步。
- 测试/CI 作为后续单独阶段门槛；本轮不提前设计测试源码。

## 2. Phase 7 — Compose Material 3 Renderer 持续开发

### 2.1 当前基线与缺口

现有 Compose module 已包含 ActionTheme、Toolbar、Dropdown/Overflow、Navigation Bar/Rail/Drawer/Tabs、Palette、Dialog/BottomSheet、Selection Toolbar、模板、快捷键、Haptic/Motion 等正式源码。当前仍属于持续开发，不代表完整覆盖所有组件与状态矩阵。交互升级以 [INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md](./INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md) 为细化入口。

必须补齐的核心缺口：
- 所有控件状态矩阵与 ActionState/Task State 的统一映射。
- Checkbox/Switch/Radio、Slider、Menu Checkable、Tabs 等真实状态变化语义。
- 终态 ActionResult 到 Haptic/Status UI 的唯一 Host 边界。
- Tooltip/Progress/Empty/Error/Success/Partial/Cancelled 等完整状态体验。
- WindowInsets/IME/RTL/fontScale/窄屏/平板/多窗口。
- 鼠标 hover/right-click、键盘/D-pad/焦点恢复、TalkBack/Switch Access。
- 动画中断、系统动画缩放/reduced motion、状态切换不闪烁。
- 模板间行为一致性，防止模板重复实现控件逻辑。

### 2.2 组件域与交付顺序

1. 基础交互：Button、IconButton、Chip、ListItem、MenuItem、Submenu、Checkable/Radio/Switch、Segmented。
2. 工具栏与菜单：Toolbar、Adaptive Toolbar、Overflow、Dropdown、Context Menu、Selection Toolbar、Nested/Grouped Menu。
3. 导航：NavigationBar、Rail、Drawer、Tabs；导航选择与 Back 行为和 Phase 5 协同。
4. 弹层：Dialog、Picker、Destructive Confirmation、BottomSheet、Sheet Actions、Side Panel。
5. 命令工作流：Command Palette、Quick Actions、Recent Items、Search Results、Shortcut Hint/Sequence。
6. 执行反馈：Progress、Task Queue、Aggregate Summary、Status/Badge、Notification、Message、Empty/Error/Success。
7. 业务面板：Forms、Filter、Settings、Command Details、Properties Inspector、Selection Manager、Split Pane、Tool Window。
8. 模板收敛：只组合基础控件，清除重复的状态、触觉、动效和无障碍实现。

### 2.3 统一交互与呈现要求

- Theme：MaterialTheme ColorScheme/Typography/Shapes + Action tokens；Light/Dark/Dynamic/Custom；颜色角色语义稳定。
- 状态：Default/Pressed/Focused/Hovered/Selected/Disabled/Loading/Success/Error/Cancelled/Partial；不适用的状态要明确说明，不得静默缺失。
- 输入：Touch/Mouse/Keyboard/D-pad/Switch Access；快捷键序列失配、超时、焦点丢失、重复 KeyDown、KeyUp 都有明确行为。
- Haptic：Toggle/Segment/Context/LongPress/Gesture/Confirm/Reject 的事件所有权唯一；禁用、重复点击、Progress、滚动与 Pointer Move 不震动。
- Motion：尊重系统动画缩放与 reduced motion；动画可取消/打断；点击区域不随动画漂移。
- Layout：48dp 最小触控目标；支持 fontScale、RTL、WindowInsets、IME、窄屏、横屏、平板、多窗口。
- Accessibility：语义角色、状态描述、操作标签、焦点顺序、可访问错误信息；颜色不作为唯一状态表达。
- Execution：Pending 禁止重复提交；取消可恢复；成功/失败只在真实终态显示；不从 100% 进度推断 Success。
- Dynamic content：稳定 key、有界分页、加载/错误/空状态、revision 失效、过期结果丢弃。
- Performance：重组范围局部化；pointer 热路径不分配重对象；不在滚动/拖动/progress 每帧发触觉。

### 2.4 Phase 7 完成门槛

- 组件目录内所有正式组件都有明确的用途、状态契约和 token 消费者。
- 模板只组合组件，无第二套交互状态实现。
- Host 可观察任务终态并进行单次结果反馈。
- 各类输入、窗口、主题、字体和辅助技术有明确行为。
- 无 Demo/占位/虚假成功路径。
- 文档与源码地图同步；CI 与设备验证后再更新验收状态。

## 3. Phase 8 — Feature Provider Migration

### 3.1 当前基线

当前 Editor Runtime 已注册 Clipboard 与 Selection Provider，并有 EditorSession Gateway/Clipboard Port 的初步接线：`editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt`、`EditorActionSessionHandle.kt`、`EditorActionSessionContextResolver.kt`、`EditorSessionSelectionGateway.kt`、`EditorSessionClipboardGateway.kt`；Android 侧 `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/clipboard/AndroidEditorClipboardPort.kt` 与 `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionSurfaceHost.kt` 已存在。但 EditorActionSurfaceHost 尚未完成 Runtime/ActionTree/Compose Renderer 的完整装配，EditorSession 与 Sora widget 的正式绑定仍未完成。其他业务域仍需逐项盘点。旧 EditorActionsMenu、ActionMenuUtils、FileTreeActionHandler、SelectAllAction 和旧 Actions 调用点仍然存在。

### 3.2 统一 Provider 迁移契约

每个 Provider 必须具备：
- 稳定 ProviderId/ActionId/GroupId；Definition 不可变，版本化参数 Schema。
- evaluate 与 execute 分离；evaluate 只读取一致快照，不产生副作用。
- ActionContext 明确 Project/Editor/Document/Selection/Window/Permission/Resource revision；大文本通过有界 Gateway 读取。
- Gateway/Port 定义平台边界；Provider 不直接持有 Activity/View/Compose State。
- ExecutionPolicy、TaskOwner、重复执行策略、超时/取消和幂等规则。
- Result 覆盖 Success/Failure/Cancelled/Partial/Navigate/ConfirmationRequired/InputRequired。
- ActionTree surface 对应 Toolbar/Menu/Context/Palette/Shortcut/Navigation 等真实入口。
- 权限/资源失效/离线/只读/冲突/并发修改的行为明确。
- 页面/Project/Provider 关闭时释放注册、订阅与任务。
- 迁移采用新入口直连；禁止旧 API 包装器。

### 3.3 迁移顺序与域

1. Editor 基础：Selection、Cursor、Edit、Undo/Redo、Clipboard、Find/Replace、ReadOnly。
2. Editor Code Actions / LSP：Quick Fix、Refactor、Format、Organize Imports、Symbol/Navigation；处理 LSP 超时、版本过期、诊断失效。
3. File Tree / File Tabs / Project：Create/Rename/Delete/Move/Copy/Paste、Open/Close/Pin、Project sync；处理权限、只读、文件冲突、外部变更。
4. Sidebar / Navigation：页面打开、面板显示、Destination 参数与结果。
5. Terminal：启动/停止/重启、命令执行、会话、工作目录、环境、输出流、终止与权限。
6. Build：任务发现、构建/取消/重试、变体、输出、日志、并行任务与资源锁。
7. Debugger：Attach/Detach、断点、Step/Continue/Pause、变量/栈帧；处理目标进程消失和调试会话失效。
8. Git：Status、Diff、Stage/Unstage、Commit、Branch、Merge、Pull/Push；处理冲突、认证和远程不可用。
9. UI Designer：选择/编辑/预览/检查/导出；处理模型版本、预览失效和大型布局。
10. Markdown/Preview/AI：渲染、导出、预览刷新、AI 请求；处理网络、配额、取消、内容版本冲突。
11. Extensions：Provider 安装/启用/禁用/卸载、权限、版本兼容、故障隔离和运行中卸载。

### 3.4 每个业务域迁移流程

- 盘点现有入口、旧动作类、菜单注册、快捷键、调用方和行为。
- 定义 Provider、ActionDefinition、Schema、Context、Gateway、Owner 与 Result。
- 建立该域 ActionTree 分组和所有 surface 映射。
- 将 UI 入口逐项改为新 ActionInvoker/Navigation Host；不做旧 API 兼容桥。
- 删除旧入口后做全仓引用核对；保留必要的历史说明但不保留可执行旧实现。
- 同步域 README、架构图、源码地图、迁移矩阵和路线图。
- 处理权限/资源失效/页面退出/Provider 卸载/多 Project/多 Editor/多 Window 等运行场景。

### 3.5 Phase 8 完成门槛

- 主要业务域的 Provider 均注册到统一 Runtime。
- Editor/Project/Window context 隔离，动作不会跨会话执行。
- 主要调用方通过统一 Invoker/Host 触发。
- 旧 Actions API 依赖清单归零或有具体、有限、可审计的豁免。
- 没有长期双轨入口、包装适配层或无主任务。

## 4. Phase 9 — Legacy Retirement

### 4.1 退休原则

Phase 9 必须在 Phase 8 的实际调用方迁移完成后执行。不得先删后补，不得以“保留兼容层”绕过迁移。唯一允许保留的是明确隔离的 Legacy 数据读取/导入边界（如确有持久化历史格式需求），不能保留旧运行时 Action 对象模型。

### 4.2 退休范围

- ActionItem、ActionData、ActionMenu、ActionStyle、ActionsRegistry、DefaultActionsRegistry、FillMenuParams、OnActionClickListener 等旧模型/注册/执行链。
- SidebarActionItem、EditorActionItem、旧 actionUtils 与依赖旧对象的工具函数。
- 旧 PopupMenu/MenuItem/Drawable/View 绑定和直接 Fragment 导航耦合。
- 旧 EditorActionsMenu、ActionMenuUtils、FileTreeActionHandler、SelectAllAction 等旧调用点。
- 旧 Actions 对 Navigation/Sora/Material/View 的不必要依赖。
- 旧 Gradle 配置、资源、ProGuard、README、架构图和未使用入口。

### 4.3 安全退休顺序

1. 固化全仓引用清单和每项替代目标。
2. 对所有旧调用点完成 Phase 8 直接迁移，逐域核对运行入口。
3. 删除旧调用方和旧菜单注册；确认新 Provider/Tree/Host 覆盖所有用户可达行为。
4. 删除旧 Action 对象模型与 Registry/Dispatcher。
5. 清理 Android UI/Navigation/Sora 等不再需要的依赖；依赖必须由真实消费者决定。
6. 清理资源、manifest、consumer rules、proguard、构建脚本与文档。
7. 清理 package、空目录和死代码；保留清晰迁移记录。
8. 执行全仓旧符号/旧包/旧依赖搜索并记录豁免理由和责任人。
9. 发布说明明确不兼容变化与新的扩展方式。

### 4.4 Phase 9 完成门槛

- 全仓旧 API 运行引用清零或有严格边界的豁免。
- 无旧 API 兼容包装层。
- Release 构建、R8/混淆与实际入口运行验证。
- 所有旧依赖移除均有依赖图证据。
- 文档、模块图、源码地图与版本说明一致。

## 5. Phase 10 — Hardening

### 5.1 目标

在真实业务 Provider、Host、Renderer 与旧实现退休后，对统一系统进行容量、并发、恢复、内存、性能、兼容性和长期运行加固。没有固定设备/构建/数据集/重复次数的数据，不得声称性能提升或稳定性达标。

### 5.2 硬化领域

- Registry/Provider：大规模注册/注销、并发读取、冲突、generation handle、错误 Provider 隔离。
- Tree/Resolver：深层嵌套、动态分页、过期 revision、缓存命中/失效、异常节点、快速筛选。
- Execution：并发任务、队列公平性、DROP/JOIN/REPLACE/QUEUE/PARALLEL、取消传播、超时、阻塞 Handler、资源锁。
- Context：多 Project/Editor/Document/Window 隔离；文档版本变化与选择偏移失效；有界文本读取。
- Navigation：多实例 BackStack、并发请求、结果回传、配置变化、进程恢复、Predictive Back、Host 销毁。
- Compose：重组范围、帧时间、长列表、菜单/Palette 大数据集、动画中断、低端设备。
- Memory：Provider/Listener/Flow/Entry/Task/Context/缓存保留；Project 关闭与卸载后泄漏。
- Device/OS：低内存、低端 CPU、不同 Android API、触觉能力差异、窗口模式、动态字体与输入设备。
- Security/Robustness：不可信 Provider 元数据、参数 schema、deep link 参数、路径/资源权限、异常消息脱敏。
- Observability：有界日志/事件、可关联 ActionTaskId、错误分类、不可记录敏感文档内容。

### 5.3 初始容量矩阵（计划值，不是性能承诺）

沿用路线图中的 Registry 100/500/1,000/5,000 Actions；Provider 1/10/50/100；Tree 1/3/5 层、100/1,000 节点；Context 1/5/20 Editor Sessions；Concurrent Tasks 1/8/32/64；Search 100/1,000/5,000 命令；Navigation 1/10/50 BackStack Entries。先固定环境采集基线，再定义回归阈值，不预设无证据的绝对性能目标。

### 5.4 指标与数据规则

记录 p50/p95/p99 latency、allocation count/bytes、peak/retained heap、cache hit ratio、main-thread time、frame time/jank、recomposition count、cancellation latency、queue wait、restore success、failure rate。每组数据固定设备、Android 版本、构建变体、数据集、冷/热状态、执行轮数与采样方法。

### 5.5 Phase 10 完成门槛

- 关键容量矩阵有可复现基线和回归阈值。
- 无已知任务/Provider/Host/Entry 生命周期泄漏。
- 取消、超时、恢复与异常路径有可追踪结果。
- 性能回归在约定阈值内，性能声明附证据。
- 低端设备/多窗口/辅助输入场景无阻断问题。
- 发布版本可观测、可诊断、可回滚。

## 6. 阶段依赖与解锁关系

`Phase 5 Host` 与 `Phase 7 Renderer` 可并行推进接口契约，但导航组件最终行为依赖 Host Back/Entry 语义。Phase 8 迁移依赖稳定 Core、可用 Host 和足够完整的 Renderer。Phase 9 严格依赖 Phase 8 完成。Phase 10 以迁移后系统为主要硬化对象；Phase 7 的组件级缺口仍须在进入发布验收前关闭。

建议顺序：
1. Phase 5 Host 设计与实现；
2. Phase 7 Renderer/Interaction 逐域完善；
3. Phase 5 + 7 在实际页面完成 Host/Renderer 装配；
4. Phase 8 按业务域迁移；
5. Phase 9 退休旧 API；
6. Phase 10 对统一主路径硬化。

## 7. 本轮范围边界

本轮交付只包括：源码文件地图、模块职责、实施顺序、调用链、迁移矩阵、风险与阶段门槛。测试源码地图、测试类设计、测试代码、Benchmark 实现文件地图和详细测试流程均延后；不得在本轮自行创建这些文件或将其标记为已完成。


## 8. 2026-12-15 全场景实施补充与阶段解锁细则

本节细化每个 Phase 的异常路径、并发边界和真实宿主覆盖。它不改变阶段状态，也不提前解锁测试源码。

### 8.1 Phase 5 — Host 场景矩阵

| Host / 场景 | 必须覆盖的情况 | 责任归属 |
|---|---|---|
| Activity | internal/external Intent、deep link、result、启动模式、任务栈、配置变化、进程死亡、目标 Activity 不存在 | Android Host Adapter + 当前应用导航 |
| Fragment | Fragment/NavController/NavGraph、Fragment 与 View lifecycle 不同、transaction state saved、恢复、重复 navigate、返回结果 | Fragment adapter；不得创建第二个 Fragment back stack |
| View embedding | 自定义 View 容器、ComposeView、FragmentContainerView、detach/reattach、Context 不可用 | View/Android adapter；Core 不保存 View/Context |
| Compose full-screen | Entry identity、LifecycleOwner、SavedStateRegistryOwner、ViewModelStoreOwner、重组、导航转场中销毁 | Compose Host |
| Nested graph/editor pane | 嵌套目的地、编辑器多 pane、side inspector、split pane、焦点范围 | Host Entry scope |
| Modal destination | Dialog、BottomSheet、Drawer、SidePanel、Embedded overlay、外部 Back 与拖动关闭冲突 | Host modal coordinator |
| Multi-instance | 同一 Destination 多实例、SINGLE_TOP、SINGLE_INSTANCE、REPLACE_TOP、popTo inclusive/exclusive | ScreenNavigator + Host |
| Multi-window/project | 一个 Project 多 Window、一个 Window 多 Editor、跨 Project 切换、窗口焦点切换 | 独立 HostId/EntryId/Owner |
| Typed args/results | 缺参、类型错配、schema version、未知字段、重复结果、消费者已销毁、超时 | Core contract + Host bridge |
| Back/predictive Back | 系统 Back、Toolbar Back、Escape、Predictive Back progress/cancel/commit、IME 优先级 | Host Back bridge |
| Restore/failure | 部分 restore、Destination 未注册、参数失效、权限拒绝、外部目标缺失、回滚失败 | Host failure/result contract |
| Cleanup | Host dispose、Entry pop、Project close、Provider unload、订阅取消、task owner close | 唯一 Host/Entry lifecycle owner |

Host 实施必须先形成现有应用导航调用图：列出 NavController/NavHost、FragmentManager、Activity launcher、Drawer、Sheet、Editor/Project pane 的真实入口；按适配优先，禁止让新 ScreenNavigator 与现有主导航栈并行竞争 Back。

### 8.2 Phase 7 — Renderer 完成策略

- 逐个对照 `INTERACTION_DESIGN_SYSTEM.md` 和 `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md`，先审计现有实现，再修正 API/语义，不做大规模重写。
- primitive 先于 composite/template；基础组件状态由 host snapshot 派生，模板不得重复实现状态机。
- 触觉由语义 transition 发出；异步结果由唯一结果观察边界负责。Material 原生 toggle 反馈要先核实，避免双触觉。
- Focus/Back/IME/Pointer 分别定义输入优先级：编辑器文本输入 > 编辑器快捷键/Action Shortcut > 页面快捷键 > Host Back；仅在现有产品语义支持时应用该顺序。
- Toolbar overflow 使用稳定 priority + deterministic tie-breaker；窗口变化只重新分配展示位置，不改变 Action identity/order。
- Dropdown/Context/Selection surfaces 定义统一 dismissal reason（invoke/cancel/outside/back/host-dispose）；只有 invoke 允许业务派发。
- Dialog/Sheet 的 confirm callback 采用一次性 token 或 Host action state，避免双击/动画竞争重复执行。
- Catalog 的 IMPLEMENTED/PLANNED 必须与可编译生产实现同步；仅有模板元数据不算实现。
- 完成状态需包含真实设备和辅助输入证据；编译成功仅是必要条件，不是 Phase 7 验收。

### 8.3 Phase 8 — Provider 域迁移与错误模型

每个 Provider 的统一契约：
- IDs/groups/surfaces：稳定 ID、动作分组、Toolbar/Menu/Palette/Shortcut/Context surfaces。
- Context：schema、owner scope、document/project/session identity、revision 和 stale policy。
- State evaluator：visible/enabled/checked/progress/disabledReason 的确定性来源。
- Gateway：typed request/result；禁止 Core 直接操作 Android/Editor/Project 对象。
- Task policy：owner、dispatcher、DROP/JOIN/REPLACE/QUEUE/PARALLEL、幂等键、取消和超时。
- Failure model：unavailable、permission denied、stale context、offline、partial success、conflict、resource gone、provider unloaded。
- Cleanup：provider unregister 后阻止新 dispatch；在途任务按 owner policy cancel/drain；清理订阅和缓存。

域迁移矩阵：
1. Editor selection/clipboard/history/cursor/line/search/edit：当前 Selection/Clipboard gateway 基础上补齐 History/Cursor/Find/Replace/Edit；Sora widget 只做 EditorSession adapter，不回流 UI state 到 Core。
2. LSP/code actions：Quick Fix、Refactor、Format、Import、Symbol navigation；请求绑定 document/version/diagnostic identity，旧诊断和版本冲突必须拒绝或刷新。
3. File tabs/tree：open/close/pin/reorder/dirty、create/rename/delete/copy/move/open-with；文件权限、外部删除、重命名 URI 变化、dirty confirmation。
4. Project/sidebar/navigation：open/close/switch/recent/sync/settings/tool windows；多项目 owner、项目关闭取消和恢复。
5. Terminal：session create/close/split/switch/send command/resize/working directory；PTY 消失、进程退出、终端断开和危险命令审批。
6. Build：sync/variant/assemble/run/cancel/log/output navigation；并发任务、configuration cache、Gradle daemon 失败、部分 task failure。
7. Debugger：attach/detach/resume/pause/step/breakpoint/frame/evaluate；目标进程退出、断点失效、暂停态变化和敏感表达式权限。
8. Git：status/stage/unstage/commit/fetch/pull/push/branch/log/revert/conflict；凭据失效、网络离线、冲突、部分成功、仓库切换。
9. Designer/Preview：设计文档操作、预览刷新、组件选择、资源同步；预览进程崩溃、文档 revision 和外部资源缺失。
10. Markdown/AI：preview/export/AI explain/generate/refactor；网络、配额、取消、上下文隐私、AI 结果审查。
11. Extensions：安装/启用/禁用/更新/卸载/权限；Provider generation、版本兼容和在途任务退出。

### 8.4 Phase 9 — 直接迁移和删除顺序

1. 全仓列出旧 ActionItem/ActionData/ActionsRegistry/ActionMenu/ActionStyle/DefaultActionsRegistry 直接引用。
2. 按 Editor、FileTree、Sidebar、Project、Terminal/Build、Debugger/Git、Designer/Preview/AI 分组迁移真实调用者。
3. 每组迁移后检查调用方、资源、manifest、consumer rules、Gradle dependency 与反射字符串引用。
4. 只在调用数为零且新行为有真实 Host 时删除旧源码；不创建兼容 façade。
5. 删除专属旧资源与依赖；共享依赖移动到仍在使用的正确模块。
6. 最后删除 legacy-only tests/resources；测试源码工作仍受统一 gate 管控。

### 8.5 Phase 10 — 工作负载与证据模型

- Registry/Provider：100/500/1k/5k Actions；1/10/50/100 Providers；并发 register/query/unregister/replace。
- ActionTree：100/1k nodes；depth 1/3/5；动态组分页、缓存冷/热、Context revision churn。
- Execution：1/8/32/64 tasks；DROP/JOIN/REPLACE/QUEUE/PARALLEL；取消在 queued/running/progress/owner-close/provider-unload/timeout 各边界发生。
- Navigation：1/10/50 entries；多个 HostId；duplicate destination、typed args/results、restore/rollback、predictive Back。
- Compose：100/1k/5k actions；viewport density、recomposition、frame time、jank、allocation、动画中断和 reduced motion。
- Lifecycle：重复 Project/Editor/Host/Provider/Dialog/Sheet create-dispose；heap retaining path、subscription/task/snapshot lease。
- Device/accessibility：最低支持 API 与当前 API、低内存/低核、phone/tablet/foldable、landscape/split-screen、fontScale/RTL/high contrast、TalkBack/Switch Access/keyboard/D-pad/mouse/IME、no-haptic/reduced-motion、offline/permission denied。

每次报告必须绑定 commit SHA、workflow/run、Gradle/JDK/AGP/Kotlin/Compose 版本、设备/API、构建类型、数据集、运行次数和原始输出。统计 p50/p95/p99、allocation bytes/count、peak/retained heap、frame/jank、queue wait、cancel latency、restore success、failure rate、provider unload time。先测 baseline 再定阈值。

### 8.6 阶段门禁与文件批次

- Maps/Plans Gate：交互升级地图、Phase 5/7/8/9/10 开发计划、Phase 5/7/8/9/10 源码地图、总路线图/总源码地图交叉引用全部一致。
- Production Gate：按依赖顺序做真实生产源码；每批 5–50 个有意义文件，不能凑数。
- Test-source Gate：仅在 Maps/Plans Gate 完成且生产源码具备稳定边界后另行制定测试源码地图和测试实施计划；此前不得新增/扩展测试源码。
- Workflow exception：允许修复具体 CI 构建问题，但必须记录失败阶段、根因、修改源码和精确 HEAD 结果；不能以跳过任务、缩小编译范围或删除测试掩盖问题。


## 8.1 Workflow-driven source correction — Editor Runtime compile boundary (2026-12-15)

Actions Core Validation #49187926838 reached the Editor Runtime build after Core JVM and Compose production/test-source compilation succeeded. The failure was caused by three production API mismatches, not by the Action Core/Compose steps:
- wrong JDK package for `ConcurrentModificationException`;
- missing type argument / obsolete constructor call for `SubscriptionOptions`;
- stale EventSubscriber subscription API and misuse of `SubscriptionRegistry` as a lifecycle registry.

The correction is constrained to the existing shared Flow Event API: EditorEventHub now uses `EventSubscriber.subscribeIn`, a typed `SubscriptionOptions<EditorDomainEvent>`, and tracked `SubscriptionHandle` instances. Hub close cancels only its own handles; it does not close the caller CoroutineScope or shared bus. This avoids creating a second event bus or duplicating Flow Event Core lifecycle logic.

The existing test source was inspected for API compatibility but not edited. A new exact-head Actions Core Validation result is required before this correction can be called build-verified.


## 9. 2026-12-15 Phase 7 执行增量 — busy 状态统一

### 问题与决策

`ActionState.progress != null` 表示 Action 正在发布确定进度。旧 `isInteractable` 仅检查 `!loading`，因此某些组件会在确定进度期间继续响应主操作；`ActionProgressItem` 也只在 `loading` 时移除主行点击。这与统一异步状态契约中 Pending 阻止重复提交的要求冲突。

### 本批生产实现范围

- 在 Core `ActionState` 引入 `isBusy = loading || progress != null`，并令 `isInteractable` 排除 busy。
- 统一 Button、Chip、Menu、List、Progress、Status Renderer 的 busy 状态、状态描述和 dispatch gate。
- 确定进度 Chip 显示 determinate indicator；不确定进度继续显示 indeterminate indicator。
- Progress Item 的取消操作继续由 Host 单独控制，不与主操作重复派发路径混合。

### 后续工作

- 全量审查所有 `ActionState.isInteractable` 与直接 `loading/progress` 判断，确认没有遗漏或错误地把“可取消”与“可重复提交”混为一谈。
- 后续完成按钮/菜单/导航/Sheet/Dialog 的焦点回归、键鼠与 D-pad、fontScale/RTL/大屏、Reduced Motion、触觉事件 exactly-once 等交互闭环。
- 按门禁暂不新增测试源码；本批必须等待精确 HEAD Actions Core Validation，不能把旧 HEAD 的成功结果转移到新提交。


## 10. Phase 7 navigation renderer implementation delta — idempotent selection

The interaction specification explicitly states that activating the already-selected Tab/Navigation destination must not emit another action. The previous Bar/Rail/Drawer/Tab callbacks could still forward the selected item to the host. The renderer now treats `checked == true` as a no-op for the selection callback, while still leaving selection state authoritative in the immutable ActionState snapshot.

Implementation scope: `ActionNavigationBar`, `ActionNavigationRail`, `ActionNavigationDrawer`, and `ActionNavigationTabs`. Each surface also establishes a local focus group to keep its navigation controls within a predictable traversal boundary.

This does not imply a global reselect policy (such as pop-to-root), because that behavior varies by application and must be explicitly represented by the Host/navigation contract. The next navigation work remains focus entry/return, keyboard/D-pad traversal, selected-state restoration, modal Back/predictive Back coordination, and adaptive host integration. No test sources are changed under the current source-map/plan gate.


## 11. Phase 7 nested menu disclosure semantics

Nested submenu rows must expose whether their content is expanded, not only that the row can be activated. `ActionSubmenuItem` now receives the existing host-renderer-controlled `expanded` value and publishes `Expanded`/`Collapsed` through `stateDescription`; an actual disabled reason takes precedence. `ActionDropdownMenu` passes its keyed expansion state rather than introducing another mutable state owner.

This is a semantics projection only. It does not claim cascading popup placement, RTL-aware arrow-key navigation, focus transfer into child entries, focus restoration after collapse, or unified Escape/Back dismissal. Those remain explicit follow-up work and must be implemented against the actual host/menu lifecycle rather than inferred inside the row.


## 12. Phase 7 adaptive toolbar correctness slice — 2026-12-15

### Defect classes addressed

1. **Surface filtering after flattening:** previously a group could insert a separator based on raw children, then all its children could be removed by surface filtering. The resulting toolbar projection could retain an orphan separator or distort group boundaries.
2. **Pixel arithmetic overflow:** Int subtraction/addition could wrap while calculating the primary budget or total allocated width for extreme measurements, even though each individual input was valid.
3. **Sub-pixel overflow trigger:** a positive Dp trigger could round to zero pixels at low density or with a very small caller-supplied width, violating the planner's positive-width precondition.

### Production changes

- Filter visible actions against the requested `ActionSurface` during recursive flattening; construct group separators only when eligible descendants remain.
- Keep inherited disabled-group state and stable source order during recursive projection.
- Calculate aggregate widths, spacing, budgets and allocations with checked Long arithmetic; validate the Int-pixel result boundary explicitly rather than allowing wraparound.
- Clamp a positive overflow-trigger measurement to at least one pixel after density conversion.

### Explicitly unchanged boundaries

- The host remains responsible for supplying accurate complete rendered footprints and semantic action priorities.
- Mandatory primary actions are not silently discarded; an undersized primary region remains scrollable.
- No new state owner, Action dispatcher, navigation policy or compatibility layer is introduced.
- No test source was added or modified under the current source-map/plan-before-test gate. Exact-head CI is still required before build or renderer verification can be claimed.

 
### Focus-target identity correction

The focus handoff now reuses the incoming parent branch's FocusRequester when the first child target is itself a nested submenu disclosure. That same requester is attached to the nested disclosure row, so the parent branch can focus it and the nested branch can restore to it on collapse. The branch still creates its own requester unconditionally for local hook-order stability.

## 2026-12-15 — Nested submenu focus target coverage correction

A focused source audit found that `ActionDropdownMenu` assigned the child `FocusRequester` only to ordinary `ActionMenuItem` rows. When the first interactable submenu child used `CHECKBOX_MENU_ITEM`, `RADIO_MENU_ITEM`, or `SWITCH_MENU_ITEM`, the focus target was computed but its requester was not attached, so opening the submenu could fail to move focus to that row. The production renderer now passes the same `focusModifier` into all three specialized menu-item renderers. The existing toggle semantics, state ownership, dispatch callback and selection state are unchanged. This closes a concrete renderer-local focus handoff gap; it does not complete menu keyboard traversal, Escape/Back dismissal arbitration, host focus return or Phase 7 acceptance. No test source was added under the source-map-first gate; exact-head CI evidence is still required.



## 2026-12-15 — 跨应用场景与异常矩阵补全（Maps/Plans Gate）

本节是生产实现前必须满足的设计约束。Provider 只定义业务动作和 typed Gateway contract；Gateway 在真正拥有资源的模块实现。所有结果都必须映射到统一 Action/Task 结果，不允许将异常吞掉后返回 Success。

### 8.7 跨应用运行场景矩阵

| 场景维度 | 必须覆盖的情况 | 统一处理约束 | 主要阶段/Owner |
|---|---|---|---|
| 多工作区 | 多 Project、多 EditorSession、多 Terminal、多个 Window/Host 并存 | Context 必须携带稳定 owner/session identity；任务、注册和状态按 owner 隔离 | Phase 5 Host / Phase 8 Provider |
| 生命周期 | Activity/Fragment 重建、Compose 重组、窗口 detach、Project close、应用进程恢复 | 重组不创建第二个 Runtime；Host/Entry owner 明确创建/关闭；SavedState 只存可序列化状态，不保存平台对象 | Phase 5 / Phase 10 |
| 版本竞争 | 文档 revision、ActionTree revision、Provider generation、文件 URI、Git HEAD 在请求后变化 | 执行前重新校验 identity + revision；过期请求返回 Stale/Conflict，不对新资源误执行 | Phase 8 / Phase 10 |
| 权限变化 | SAF grant 撤销、剪贴板限制、文件只读、Git credential 失效、扩展权限变化 | Gateway 每次操作前检查当前权限；权限拒绝是可判别结果，不能仅依赖 UI 初始状态 | Phase 8 |
| 外部资源失效 | 文件被外部删除/移动、PTY 退出、Gradle daemon 崩溃、LSP server 重启、Debugger process exit | 返回资源不可用/会话失效；清理订阅和 owner；不得重放不可幂等副作用 | Phase 8 / Phase 10 |
| 网络与离线 | Git fetch/push、AI 请求、Extension 下载、远端同步 | 支持 timeout/cancel/offline；重试必须显式定义幂等键与重试策略；敏感请求不得隐式重放 | Phase 8 / Phase 10 |
| 部分成功 | 多文件操作、多个 Git ref、批量任务、并行 Provider action | 结果必须表达成功/失败子项和补偿能力；不得伪装为全成功；破坏性事务定义回滚边界 | Phase 8 / Phase 10 |
| 并发与重复 | 快速双击、相同 Action 并发、多个 surface dispatch、重复结果回调 | 按 ActionExecutionPolicy/幂等键处理 DROP/JOIN/REPLACE/QUEUE/PARALLEL；终态只发布一次 | Phase 3 / Phase 8 / Phase 10 |
| Provider 生命周期 | 注册、替换、卸载、重新注册、owner 关闭期间仍有任务 | Provider generation fencing；卸载后拒绝新请求并按策略取消/等待在途任务；释放自身订阅 | Phase 8 / Phase 10 |
| 用户输入 | 超长文本、无效 UTF-16、空路径、非法参数、超大选择、错误编码 | Core schema + Gateway 资源上限双重校验；错误反馈可定位，不把不可信输入直接传入 Shell/SQL/外部进程 | Phase 8 / Phase 10 |
| 恢复与导航 | Back、Predictive Back cancel/commit、重复 destination、恢复时 Provider 缺失 | Entry identity 稳定；恢复失败有明确策略；一次性结果不可重复消费；导航事务失败保持原栈或执行补偿 | Phase 5 / Phase 10 |
| 无障碍与布局 | RTL、字体缩放、高对比、TalkBack、键盘/D-pad、鼠标、窄屏/大屏 | 状态不可仅靠颜色/触觉；焦点顺序稳定；触控目标满足规范；布局收缩不能隐藏唯一可达操作 | Phase 7 / Phase 10 |

### 8.8 Provider 域级功能边界

每个 Provider 在开始迁移前必须提交以下完整契约：

1. Stable ActionId、ActionDefinition、ActionTree 分组、Surface 与 presentation kind。
2. Context schema：owner/session identity、revision/generation、权限、资源身份；不把 Activity/View/Compose state 放入 Core。
3. State evaluator：当前可见/启用/忙碌/只读/不可用原因；UI 初始判断不能代替执行时校验。
4. Typed Gateway request/result：参数边界、输出大小、错误类型、取消传播、timeout、幂等与部分成功语义。
5. Task policy：owner、并发策略、队列上限、取消点、任务关闭后的终态保留策略。
6. Lifecycle：注册/卸载/替换、session detach、Project close、Activity recreation 的资源释放顺序。
7. UI 接线：Host 如何收集 snapshot、如何 dispatch、如何显示 Pending/Progress/Partial/Error/Cancelled、如何从唯一终态观察点反馈。
8. 旧调用方清单：逐个 caller 的替代入口、资源/依赖影响和可删除条件；禁止兼容桥。

### 8.9 实施顺序修订

- **P0 — Maps/Plans Gate：** 对齐交互地图、Phase 5/7/8/9/10 地图、详细计划、总地图、路线图的路径、状态和验收术语；此 Gate 完成前不新增测试源码。
- **P1 — Phase 5 Host spine：** 先确认现有 app navigation container；将 Core ScreenNavigator 接入一个真实 Host，补齐 Entry owner、SavedState、Back/predictive Back、result delivery、恢复与错误映射；不创建第二套应用 BackStack。
- **P2 — Phase 8 Editor vertical slice：** 让真实 EditorSession owner 创建 Runtime、attach Session、构建 ActionTree、挂载 ComposeActionHost/ActionSurfaceHost，并通过实际编辑器页面完成 Copy/Cut/Paste/Select All/Clear/Undo/Redo 的端到端动作链；此切片稳定后再迁移 LSP/FileTree。
- **P3 — Phase 8 domain migration：** 按 File/Project/Tabs/Sidebar → Terminal/Build → Debugger/Git → Designer/Markdown/AI/Extensions 分批；每个域独立 owner 和 Gateway。
- **P4 — Phase 7 renderer closure：** 对全部现有组件和模板完成状态/焦点/键鼠/RTL/fontScale/reduced-motion/semantics/窗口验证；缺少真实消费场景才新增组件。
- **P5 — Phase 9 retirement：** 每个域 caller 为零后，按依赖图删除旧类、旧资源、旧 manifest 与 legacy-only dependencies。
- **P6 — Phase 10 hardening：** 在稳定生产链路上做压力、并发、生命周期泄漏、恢复、性能与设备矩阵；根据真实基线设阈值。

注：P4 与 P3 可并行做不改变接口的 Renderer 工作，但 Phase 7 验收依赖 Host/Provider 对交互和状态的真实端到端证据。以上顺序不授权提前开展测试源码工作。
