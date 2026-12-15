# ZeroStudio core/actions — Phase 5 / 7 / 8 / 9 / 10 执行细化计划

> 维护基线：`feat/unified-actions-production`，PR #632。本文补充既有 `PHASE_5_7_10_DEVELOPMENT_PLAN.md` 的实施拆解与阶段出口，不替代总路线图/交互设计系统。当前五个阶段均未整体验收。本文为生产开发计划；测试源码规划依旧后置，CI/工作流修复不得绕过真实失败。

## 0. 目标、原则与执行治理

### 0.1 目标状态
- Phase 5：真实平台 Navigation Host 与现有应用路由协同，支持 typed destination/arguments、entry 生命周期、保存恢复、Back/Predictive Back、一次性结果及多 Project/Window 隔离。
- Phase 7：现有 Compose Material 3 Renderer 达到完整且一致的交互状态、输入设备、无障碍、窗口适配和终态反馈契约，逐项验收。
- Phase 8：业务动作由实际 feature-owned Provider/Gateway 提供，并由统一 Runtime/Tree/Invoker/Host 驱动，旧调用方按业务域直接迁移。
- Phase 9：仅在迁移清单及调用图证实无调用后，按 caller→资源/依赖→旧模型顺序退休 Legacy。
- Phase 10：在真实集成与 Legacy 收敛后，完成可复现容量、并发、恢复、内存、性能与设备硬化。

### 0.2 不可违反的架构约束
1. Core 为 Kotlin/JVM，禁止 Android UI、Compose、Activity、Fragment、View 引用。
2. Renderer 只负责投影 Core snapshot 和用户意图；不拥有业务任务/Runtime/长生命周期 Owner。
3. Feature Provider 的真实 Gateway 放在实际拥有 Editor/Project/Terminal/Build 等资源的模块；禁止把业务实现集中塞入 actions-core。
4. 迁移不引入 ActionItem/ActionData/ActionsRegistry 的兼容 Adapter/Facade/Bridge。
5. 不创建空接口、静态演示、Mock Provider、占位成功、吞异常、虚构 Destination 或无消费者文件。
6. 新增文件前先检查现有类和模块；文件地图标为 CONDITIONAL NEW 的项目必须经 API-gap audit。
7. 每批改动限 5–50 个有实质意义文件；测试源码与测试地图在开发计划/生产源码地图 Gate 完成后单独推进。
8. CI 结果按精确 HEAD 记录；测试源码“存在”不等于已编译/执行/验收。性能结论须有数据。
9. 工作流只修复经日志证实的构建根因，不禁用测试/任务以制造绿灯。
10. 每批同步 README、roadmap、source map、变更日志/迁移矩阵。

### 0.3 工作项追踪模板
每个迁移单元必须记录：Domain/Surface；旧入口文件与调用者；新 ProviderId/ActionId/GroupId；Definition/Schema 版本；Context 与 revision；Gateway/Port owner；ExecutionPolicy/TaskOwner/重复策略；权限/幂等/取消/超时；ActionTree surfaces；Result 映射；生命周期关闭；生产源码改动；待测项（后置）；CI 精确 HEAD/结果；全仓旧引用搜索证据；文档状态。

## 1. Phase 5 — Navigation / Host 迁移

### 1.1 现状判定
Core navigation 模型（DestinationDefinition/Registry、NavigationRequest、NavigationHost、ScreenNavigator）已存在；ActionNavigationBar/Rail/Drawer/Tabs 是 renderer action surfaces，并非 Screen Host。尚不能据此认定 Activity/Fragment/View/Compose Screen Host 已迁移。应用现有导航入口需逐模块审计；Git 子应用 AppScreenNavigator 是候选既有路由入口，必须先读其 route、生命周期与恢复行为。

### 1.2 目标结构与职责
`Feature Provider → NavigationRequest → ScreenNavigator/Core contract → HostRegistry → existing app navigation adapter → destination entry/screen`
- Core：类型化目标、参数 schema、启动策略、entry identity、BackStack transaction、结果 contract、可序列化恢复模型。
- Android Host：Intent/Activity result、Fragment/NavController、SavedStateRegistry、OnBackPressed/Predictive Back、权限/平台失败映射。
- Compose Host：Composable factory、Entry owners、Lifecycle/SavedState/ViewModelStore owner、结果单次消费、Overlay Host。
- Feature：真实页面 factory、业务 Context、Owner 与资源关闭。
- Host 不得将平台对象泄漏给 Core；不得平行创建全局第二导航栈。

### 1.3 实施批次
**N5-A 导航现状审计与决策**
- 收集所有 Activity/Fragment/NavHost/Compose route/自定义栈/deep link/result 的实际入口和依赖。
- 对照现有主导航栈能力，输出复用/Adapter/缺口决策及 caller inventory。
- 标注 Project/Editor/Window scope，确定状态保存责任方。
出口：路由事实与依赖图可追溯；没有未审计的新增导航栈决定。

**N5-B Core contract gap closure（仅补缺）**
- 核对 Destination identity、argument schema/version、instance key、restore policy、result delivery、Back event、Host capability。
- 仅对现有模型确实缺少的语义扩展；兼容性策略为显式版本/拒绝未知输入，不复制既有模型。
- Navigation result 单次消费，Entry destroyed/receiver unavailable 时定义明确 failure/cancel。
出口：Core contract 可序列化/可判别、无 Android 类型。

**N5-C Host Registry 与平台桥**
- 注册匹配规则：Host capability、scope、priority、generation-safe unregister、close order。
- Activity adapter 对接 Intent/task stack/launch mode/result。
- Fragment adapter 对接 FragmentManager/NavController 与 viewLifecycleOwner；View adapter 负责 ComposeView/容器嵌入。
- SavedState bridge 只持久化安全、可序列化 arguments/entry state；不得持久化 Throwable、View、Context、任意大文本。
- Back bridge 统一系统 Back、Predictive Back commit/cancel、Toolbar Back、Escape、IME、Sheet close 的优先级，保证单次 pop。
出口：平台生命周期和 Core Entry 生命周期映射表完整。

**N5-D Compose Screen Entry**
- Screen factory 显式注册；Entry ID 稳定且多实例隔离。
- 建立 LifecycleOwner/SavedStateRegistryOwner/ViewModelStoreOwner 的创建、恢复、清理顺序。
- Composition pop/dispose 不误取消 owner-owned 已派发任务；Entry close 必须清理 collector/listener/VM store。
- 结果 Effect 以消费 token 防止重组重复发放。
- Overlay/Dialog/Sheet/SidePanel 作为不同 presentation 类型，Back 与 dismiss 与主栈协调。
出口：无重组重复导航、无跨 Entry 结果串线。

**N5-E 真实业务页面迁移**
- 从经审计清单选定一个小而真实的 route slice，连接 Provider→NavigationRequest→Host adapter→实际页面。
- 迁移 Sidebar/Settings/Editor/Project 等逐项推进；不得使用假 Destination。
- 保留旧入口只作为迁移中的未改调用点，不做 compatibility facade。
出口：caller inventory 对迁移页更新，路由与恢复证据记录。

**N5-F 恢复与发布 Gate**
- 配置变化、Activity recreation、进程死亡恢复、多窗口、多 Project、结果回传、Predictive Back、Host unregister/目标缺失的全链行为逐项核对。
- 文档同步，CI/设备验收后才标阶段通过。

## 2. Phase 7 — Compose Material 3 Renderer 持续开发与验收

### 2.1 统一 Renderer contract
- 输入为 immutable ActionTreeSnapshot/ActionState/ActionTask state；输出仅用户意图，经 ActionInvoker/Host。
- 状态映射矩阵：Default、Pressed、Focused、Hovered、Selected、Disabled、Loading/Busy、Success、Error、Cancelled、Partial；组件不适用项要有文档理由。
- ActionResult 终态反馈由单一 host observer 发出；Composable click 不猜成功/失败，不重复触觉。
- MaterialTheme ColorScheme/Typography/Shapes 与 Action tokens 合并优先级固定；Light/Dark/Dynamic/Custom。
- Stable keys、局部订阅、取消可中断 motion、系统动画缩放/Reduced Motion 尊重。
- 48dp touch target；TalkBack/Switch Access、键盘/D-pad/鼠标 hover/right-click、焦点进入与恢复。
- WindowInsets/IME/RTL/fontScale/窄屏/横屏/平板/多窗口均有确定行为。

### 2.2 按组件域开发清单
**R7-A 原子交互控件**：Button/IconButton/Chip/ListItem/MenuItem/Submenu/Checkbox/Switch/Radio/Segmented/Slider。逐个明确 enabled/checked/loading/busy/disabledReason、状态语义、事件去重、focus semantics、haptic ownership、最小尺寸。
**R7-B Toolbar/Menu**：Toolbar/adaptive allocation/overflow/dropdown/context/selection/nested/grouped menu。处理宽度分配稳定性、mandatory action、菜单边界、cascade/inline 策略、键盘方向导航、Escape、focus transfer/restore。
**R7-C Navigation surfaces**：Bar/Rail/Drawer/Tabs。选中项 reselect no-op；Renderer 不持有 destination stack；host 决定 responsive surface 和选中状态；focus group 和 Back/dismiss host boundary 明确。
**R7-D Dialog/Picker/Sheet/Side panel**：语义标题、主次操作、destructive confirmation、IME/focus trap、dismiss/back arbitration、恢复状态、操作完成只触发一次。
**R7-E Command workflow**：Command Palette/Quick Actions/Search/Recent/Shortcut hint/sequence。查询 debounce 和结果限额归 host；键序列超时、prefix fallback、scope、IME/Escape/重复 KeyDown、焦点丢失规则确定。
**R7-F Progress/Task/Notification/Message**：determinate/indeterminate、queue、aggregate、badge、notification、empty/error/success/partial/cancelled。不得以 progress=100% 推断成功；状态更新有界且稳定 key。
**R7-G Business panels/templates**：Form/Filter/Settings/Properties/Command Details/Selection Manager/Split Pane/Tool Window。模板仅组装基础组件，业务值/提交/persistence由 host；不重复建状态机。
**R7-H 收敛验收**：逐组件目录与实际源码比对，删除重复行为；检查 Material3 API 兼容、Catalog真实状态、文档无漂移；精确 HEAD Android编译、instrumentation source compile、设备运行分别记录。

### 2.3 Renderer 分层工作与出口
1. UI/UX 逐文件地图与交互设计系统作为规范源；差异记录。
2. 补缺口优先，不按“新增组件数量”交付。
3. 同步 Component Catalog/Template Catalog/README/source map/roadmap。
4. UI 自动测试计划与测试源码冻结，待 Maps/Plans Gate；开发期间仅保留现有验证流水线的真实输出。
出口：全部正式组件契约、状态映射和可访问性/输入行为齐全；Android/Compose CI 与设备验收有证据，阶段状态才转 Accepted。

## 3. Phase 8 — Feature Provider Migration

### 3.1 迁移共用契约
Provider 定义稳定 IDs/Schema，evaluate 为纯读取且使用一致 snapshot；执行经 typed Gateway/Port；Context携带 resource identity/revision；Owner与execution policy显式；取消/timeout/idempotency/permissions/stale/partial/error有明确定义；ActionTree与真实 surfaces登记；Provider unregister与任务close deterministic。Provider不直接持有 UI对象。

### 3.2 域顺序与具体动作
**M8-1 Editor基础**：Selection/Cursor/Edit/Undo-Redo/Clipboard/Find-Replace/ReadOnly。优先接通真实 EditorSession owner、Runtime factory、ActionTree、Compose surface host，验证session attach/detach及状态flow消费；后续再扩 LSP。
**M8-2 LSP/Code Actions**：Quick Fix/Refactor/Format/Organize Imports/Definitions/References/Symbol navigation；按document version/diagnostic version fence，server restart/timeout/capability缺失可恢复。
**M8-3 FileTree/FileTabs/Project**：create/rename/delete/move/copy/paste/open/close/pin/sync；SAF/URI权限、外部删除、只读、冲突、部分成功与多项目隔离。
**M8-4 Sidebar/Navigation**：页面/面板操作通过 typed Destination Request，关联 Phase5 Host capabilities/result。
**M8-5 Terminal**：session lifecycle、start/stop/restart、cwd/env、output flow、process exit、危险命令审批；输出流有界。
**M8-6 Build**：task discovery、variant、run/cancel/retry/log/output、daemon failures、task locks、并发策略、partial results。
**M8-7 Debugger**：attach/detach、breakpoint、step/continue/pause、stack/variables；目标进程退出与session revision fencing。
**M8-8 Git**：status/diff/stage/unstage/commit/branch/merge/pull/push；auth/offline/conflict/partial ops，接 PuppyGit real owner。
**M8-9 Designer/Markdown/Preview**：document revision、preview invalidation、export/parse/render failure。
**M8-10 AI/Extensions**：budget/quota/privacy/untrusted inputs/cancel；extension permission/version/generation-safe unload/failure isolation。
每个域需有 caller inventory→provider/tree/gateway contract→real wiring→direct caller migration→legacy symbol scan→docs update 的顺序。无实际owner时只做审计和记录，不注册空 Provider。

### 3.3 Phase 8 Gate
主要业务域动作可通过新 Runtime/Invoker/Host真实触发；上下文和owner隔离；旧调用点清单归零或逐项批准的有限豁免；无双轨包装桥；CI与回归验证有证据。

## 4. Phase 9 — Legacy Retirement（Phase 8之后解锁）

### 4.1 删除候选
ActionItem/ActionData/ActionMenu/ActionStyle/ActionsRegistry/DefaultActionsRegistry/FillMenuParams/OnActionClickListener/SidebarActionItem/EditorActionItem/actionUtils、旧 PopupMenu/MenuItem/Drawable/View绑定、旧 EditorActionsMenu/ActionMenuUtils/FileTreeActionHandler/SelectAllAction、legacy-only Android navigation/Sora dependencies/resources/manifest/Proguard/catalog references。候选不是直接删除授权，必须依赖调用图核验。

### 4.2 顺序与批次
L9-A 全仓符号/包/资源/依赖扫描并映射 replacement。
L9-B 完成残留caller迁移、删除旧菜单注册。
L9-C 删除旧调用方类与工具；每次删除前引用数必须为零。
L9-D 删除旧模型/Registry/执行链。
L9-E 清理 Gradle依赖、Manifest、资源、version catalog、consumer/R8规则、文档与空包。
L9-F Release build/R8 mapping/实际入口验证并发布迁移说明。
严禁先删模型再补调用方；不保留 runtime adapter。

### 4.3 Gate
旧API运行引用清零（或有范围、原因、owner、期限的书面豁免）；无compat facade；依赖图证明移除合理；Release构建与混淆后入口通过。

## 5. Phase 10 — Hardening

### 5.1 Hardening stream
H10-A Registry/Provider concurrency & generation safety; H10-B Tree/Resolver deep nesting/cache revision/dynamic paging; H10-C Dispatcher/Task queue fairness/cancel/timeout/owner close; H10-D Context multi-project/editor/window isolation and bounded reads; H10-E Navigation restore/result/back/host disposal; H10-F Renderer recomposition/frame/input/accessibility; H10-G memory retained references and leak diagnosis; H10-H OS/device compatibility/security/observability.
先用固定环境采集 baseline，再定义 threshold；无数据不定绝对指标，不宣称改善。

### 5.2 Initial workload matrix (planning values)
Registry 100/500/1k/5k Actions; Provider 1/10/50/100; Tree 1/3/5 levels, 100/1k nodes; Context 1/5/20 Editor Sessions; Tasks 1/8/32/64 concurrent; search 100/1k/5k commands; BackStack 1/10/50 entries。采集 p50/p95/p99 latency、allocations/bytes、peak/retained heap、cache hit、main-thread time、frame/jank、recomposition、cancel latency、queue wait、restore success、failure rate。固定设备/API/build variant/dataset/cold-hot/run count。

### 5.3 Gate
可复现基线与阈值；无生命周期泄漏；异常/取消/恢复可追踪；关键设备与多窗口/辅助输入无阻断；Release可诊断。Benchmark/test source-set规划后置于生产地图Gate。

## 6. 依赖图与顺序

- Phase 5 Host audit/contract and Phase 7 Renderer component work may proceed in parallel.
- Phase 5/7 integration required before broad Phase 8 navigation/UI call migration.
- Phase 8 domain migration must be complete before Phase 9 deletion.
- Phase 10 baseline can be collected incrementally, final hardening acceptance follows real integrations and retirement.
- Proposed execution order: N5-A/B → R7-A/B/F critical → N5-C/D/E → R7-C/D/E/G/H → M8-1 through M8-10 → L9-A–F → H10-A–H; interleave CI fixes on proven root cause.
- Phase status is updated only with exact source inventory and exact-head validation evidence.

## 7. Definition of Done per batch
- 5–50 substantial files max (do not pad); exact module ownership reviewed.
- No placeholders/fake success/legacy wrapper.
- Existing app route and real feature owner are wired, not mocked.
- Cancellation/lifecycle/result and permissions specified.
- Current-source map and roadmap synchronized.
- Exact commit and CI runs recorded, outcomes distinguished (compiled vs tests executed vs device validation).
- All outstanding gaps explicitly retained; no premature phase acceptance.


## 场景覆盖补充（生产计划/源码地图）
- [Phase 5/7/8/9/10 全场景覆盖与完成计划](./PHASE_5_7_8_9_10_SCENARIO_COVERAGE_AND_COMPLETION_PLAN.md)
- [Phase 5/7/8/9/10 场景驱动源码责任补充地图](./PHASE_5_7_8_9_10_SCENARIO_DRIVEN_SOURCE_RESPONSIBILITY_MAP.md)

以上文件补充多项目/多窗口、生命周期恢复、异步竞争、输入与无障碍、失败/权限/partial、容量与安全等场景责任。它们不改变阶段状态；测试源码地图/源码开发仍须等生产开发计划和地图 Gate 完成。

## Current HEAD source inventory and planning refinement
参照 [Current HEAD Source Inventory and Responsibility Map](./PHASE_5_7_8_9_10_CURRENT_HEAD_SOURCE_INVENTORY_AND_RESPONSIBILITY_MAP.md) 做生产源码责任核验。后续实施按依赖次序：真实 Navigation caller/host inventory → Phase7 interaction gap逐组件群修补 → Editor真实runtime/session caller验证 → feature domain owner/caller/consumer mapping → caller-first Legacy retirement → Core/Host/Renderer/feature-owner Hardening。新增源码只在当前API gap与实际consumer都成立时创建；测试源码规划在生产计划/地图Gate之后。

## 2026-12-16 — Production source plan expansion (test-source Gate remains closed)

The following Phase-specific production responsibility plans were added as focused companion maps. They do not imply source implementation or phase acceptance. Conditional files require Tree/API-gap audit plus real caller and consumer. Testing source map/planning/development remains deferred until all production plans/maps pass the Gate.

### Phase 5 — Navigation/Host
- [Destination and argument schema](./PHASE_5_NAVIGATION_ARGUMENTS_AND_DESTINATION_PLAN.md)
- [Host registry and platform adapters](./PHASE_5_HOST_REGISTRY_AND_PLATFORM_ADAPTER_PLAN.md)
- [Back/IME/overlay arbitration](./PHASE_5_BACK_IME_OVERLAY_ARBITRATION_PLAN.md)
- [Result token and SavedState restoration](./PHASE_5_RESULT_DELIVERY_AND_RESTORE_PLAN.md)
- [Compose entry owner and real route migration](./PHASE_5_COMPOSE_ENTRY_OWNER_AND_REAL_ROUTE_MIGRATION_PLAN.md)

### Phase 7 — Compose Material 3 Renderer
- [Atomic control state and semantics](./PHASE_7_ATOMIC_RENDERER_STATE_AND_SEMANTICS_PLAN.md)
- [Toolbar/menu/layout/focus](./PHASE_7_TOOLBAR_MENU_LAYOUT_FOCUS_PLAN.md)
- [Adaptive navigation surfaces](./PHASE_7_NAV_SURFACES_AND_ADAPTIVE_LAYOUT_PLAN.md)
- [Dialog/sheet/picker/focus/IME](./PHASE_7_DIALOG_SHEET_PICKER_FOCUS_IME_PLAN.md)
- [Command palette/search/recent/shortcut](./PHASE_7_COMMAND_PALETTE_SHORTCUT_SEARCH_PLAN.md)
- [Task/progress/outcome feedback](./PHASE_7_TASK_PROGRESS_OUTCOME_FEEDBACK_PLAN.md)
- [Business templates and catalog parity](./PHASE_7_BUSINESS_TEMPLATES_AND_CATALOG_PARITY_PLAN.md)
- [Accessibility/input/window compatibility](./PHASE_7_ACCESSIBILITY_INPUT_WINDOW_COMPATIBILITY_PLAN.md)

### Phase 8 — Provider migration by resource owner
- [Editor real-owner integration](./PHASE_8_EDITOR_REAL_OWNER_INTEGRATION_AND_MIGRATION_PLAN.md)
- [LSP/FileTree/FileTabs/Project](./PHASE_8_LSP_FILETREE_PROJECT_PROVIDER_PLAN.md)
- [Terminal/Build/Debugger](./PHASE_8_TERMINAL_BUILD_DEBUGGER_PROVIDER_PLAN.md)
- [Git/Designer/AI/Extensions](./PHASE_8_GIT_DESIGNER_AI_EXTENSION_PROVIDER_PLAN.md)

### Phase 9/10 — Retirement and hardening
- [Caller-first legacy retirement](./PHASE_9_CALLER_FIRST_LEGACY_RETIREMENT_PLAN.md)
- [Registry/tree/execution hardening](./PHASE_10_REGISTRY_TREE_EXECUTION_HARDENING_PLAN.md)
- [Navigation/renderer/memory/security hardening](./PHASE_10_NAV_RENDERER_MEMORY_SECURITY_HARDENING_PLAN.md)

### Cross-phase production Gate
- [Production source Gate and batch order](./PHASE_5_7_8_9_10_PRODUCTION_GATE_AND_BATCH_ORDER.md)
- [Scenario matrix by owner](./PHASE_5_7_8_9_10_SCENARIO_MATRIX_BY_OWNER.md)
