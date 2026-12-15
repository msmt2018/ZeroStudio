# Phase 5/7/8/9/10 — 全场景覆盖与完成计划

> 分支 `feat/unified-actions-production` / PR #632。补充既有阶段计划，重点完善跨层场景覆盖、责任与出口。非测试源码计划，不表示阶段已验收。

## 权威关系和开发纪律
- 交互契约：`INTERACTION_DESIGN_SYSTEM.md`；阶段状态与出口：`UNIFIED_ACTION_SYSTEM_ROADMAP.md`。
- 主实施和地图：`PHASE_5_7_10_DEVELOPMENT_PLAN.md`、`PHASE_5_7_10_SOURCE_MAP.md`、`PHASE_5_7_8_9_10_DETAILED_EXECUTION_PLAN.md`、`PHASE_5_7_8_9_10_DETAILED_SOURCE_FILE_MAP.md`。
- 当前HEAD源码树/API是文件路径依据；地图中的新增路径先进行 Tree/API-gap audit。
- 每批 5–50 个实质文件。禁止Demo、占位成功、空Provider、无消费者接口、兼容Facade/Bridge。Core JVM不依赖Android/Compose；Renderer不持有业务Handler、Activity/Fragment或长期Task Owner；业务Gateway归资源owner。
- 测试源码地图与测试源码开发后置，须等生产源码地图/计划Gate完成。workflow修复可并行但需日志和根因证据，禁止跳过任务绕过。

## 1. 全场景维度（各域逐项判断，N/A写明理由）
**作用域/运行环境**：单/多Project；Editor session切换、关闭重开；Activity/Fragment/View/ComposeView；单窗口、分屏、自由窗口、平板、resize、fold/unfold；Project/Editor/Window/Terminal/Build/Debug/Git隔离；Host/Provider动态注册、替换、卸载、重新加载；Host capability不匹配、Feature/route未注册。
**生命周期/恢复**：Recomposition、configuration change、Activity recreation、进程死亡恢复、entry push/pop、overlay dismiss、host detach、provider unregister、owner close；SavedState版本/schema不匹配、未知/损坏/超限payload；receiver销毁或缺失；collector/listener/VMStore/task确定性释放；result exactly-once token。
**执行/竞争**：Idle/Pending/Success/Error/Cancelled/Partial；determinate/indeterminate；rapid repeat、并发调用、同Action多实例、跨项目重复；stale context/revision；资源只读/锁定/删除/冲突；权限撤销；cancel before/during/after；timeout/dispatcher拒绝/owner close；幂等与非幂等、retry耗尽、partial side effects/补偿；异常typed mapping、用户可读错误、敏感日志脱敏。Progress 100%不等于成功，终态反馈仅由唯一observer发出。
**输入/无障碍**：Touch/stylus、mouse hover/right-click、hardware keyboard/D-pad/Switch Access/TalkBack、IME、Escape/Back、快捷键冲突、KeyDown repeat/KeyUp、chord timeout/fallback；focus进入/恢复/目标被删或禁用；focus跨菜单/Dialog/Sheet/Overlay；RTL、大fontScale、高对比、Light/Dark/Dynamic/Custom color、reduced motion、无触觉硬件。48dp target和非颜色单一状态表达。
**容量/性能/安全**：空/单/大量Action、深树、长label/缺icon/localized label、revision/cache失效、分页/搜索/Recent与权限过滤、高频progress/output、长期任务与owner churn；避免unbounded queue/flow/snapshot，pointer hot path不分配重对象。先按固定设备/API/build/dataset/warm-cold/repetitions采baseline再定阈值，不臆造性能改善。

## 2. Phase 5 Navigation / Host
N5-A **真实路由审计**：搜索Activity/Fragment/NavController/Compose route/deep link/Back/result/SavedState入口，记录caller、owner、scope、当前栈与恢复；复用唯一主导航栈。
N5-B **Core gap**：审计Destination ID、argument schema/version、instance identity、launch policy、entry state、result/back、Host capabilities；只补缺。payload有界且可序列化，平台对象/Throwable/大文本不得进入Core。
N5-C **Host registry**：capability/scope/priority/generation match，transaction ordering、unregister、close顺序；失败typed，禁止silent no-op。
N5-D **平台桥**：Activity Intent/task/result；Fragment/NavController/state-saved transaction/viewLifecycleOwner；View/ComposeView attach/detach/nested host；SavedState bridge；system/Predictive Back progress/cancel/commit；IME/Toolbar/Escape/Sheet/Dialog优先级，单次事件仅pop/dismiss一次。
N5-E **Compose entry**：显式Screen factory、稳定Entry ID、多实例隔离；LifecycleOwner/SavedStateRegistryOwner/ViewModelStoreOwner建立/restore/close；result token exactly-once；overlay分型；recomposition不重复dispatch。
N5-F **真实route slice**：caller inventory驱动Sidebar/Settings/Editor/Project等真实页面迁移 Provider→typed request→navigator→host→页面，不用假Destination。
N5-G **出口**：恢复、结果、Back、scope isolation、Host unregister/target unavailable的实现和精确HEAD证据符合roadmap。

## 3. Phase 7 Renderer
R7-A **原子控件**：Button/IconButton/Chip/ListItem/MenuItem/Checkbox/Switch/Radio/Segmented/Slider/Tooltip/Progress，明确enabled reason、checked owner、pending duplicate guard、semantics、focus/hover、48dp、loading尺寸保持、error文案。
R7-B **Toolbar/Menu**：adaptive mandatory/optional allocation、稳定overflow顺序、nested/grouped/context/selection菜单、键盘方向、Escape、focus transfer/restore、边界/anchor。
R7-C **Navigation surfaces**：Bar/Rail/Drawer/Tabs responsive状态由host输入，reselect no-op，Renderer不持有stack，disabled/overflow/focus group明确。
R7-D **Dialog/Sheet/Picker/SidePanel**：标题/主次/destructive层级、focus trap/restore、IME inset、Back/dismiss arbitration、拖动取消/threshold、恢复、异步确认只执行一次；dismiss不擅自cancel owner task。
R7-E **Command workflow**：Palette/Quick Actions/Search/Recent/shortcut hint/chord，scope、debounce/result cap、prefix timeout/fallback、IME/Escape/repeat KeyDown/focus失效。
R7-F **Task/Progress/Message**：aggregate/queue/partial/cancelled/error/success；高频合并、有界stable identity；100% progress不等于成功。
R7-G **Business templates**：Form/Filter/Settings/Properties/Command Details/Selection Manager/Split Pane/Tool Window只组装primitive；状态、验证、提交、persist属于feature owner。
R7-H **一致性**：按Interaction Design System逐文件核验state/haptic ownership/motion/reduced-motion/M3 tokens/RTL/fontScale/insets/IME/accessibility；catalog与源码对账；未执行CI不标verified。

## 4. Phase 8 Provider迁移域和边界
共同流程：caller inventory→资源owner/context/revision audit→IDs/schema→typed Gateway/Port→pure snapshot evaluate→tree/surface registration→real Invoker/Host wiring→直接caller迁移→legacy scan→地图同步。无owner/consumer不注册空Provider。
- M8-1 **Editor**：selection/cursor/edit/undo-redo/clipboard/find/replace/read-only；EditorSession/document revision fence、clipboard Android port owner、session detach/多项目隔离。
- M8-2 **LSP**：quick fix/refactor/format/import/definition/reference/symbol；document/diagnostic/server revision fence、restart/timeout/capability缺失、workspace edit partial apply。
- M8-3 **FileTree/FileTabs/Project**：create/rename/delete/move/copy/paste/open/close/pin/reorder/sync；SAF/URI grant撤销、readonly、collision、external deletion、多root/partial。
- M8-4 **Sidebar/Nav**：typed destination/panel lifecycle/result token，project/window scope。
- M8-5 **Terminal**：session lifecycle/cwd/env/command/interrupt/output；有界流、process exit、审批、secret redaction。
- M8-6 **Build**：discovery/variant/run/cancel/retry/log/artifact；daemon unavailable、sync、task lock、stale project、partial。
- M8-7 **Debugger**：attach/detach/breakpoint/step/continue/pause/stack/variables；target exit/revision/capability。
- M8-8 **Git**：status/diff/stage/unstage/commit/branch/merge/pull/push；auth/offline/conflict/partial ops/credential redaction，执行逻辑留在Git owner。
- M8-9 **Designer/Markdown/Preview**：document revision、preview invalidation、selection sync、parse/export failure、large document。
- M8-10 **AI/Extensions**：budget/quota/privacy/consent/untrusted input/cancel；extension capability/version/generation-safe unload/failure isolation。

## 5. Phase 9 Legacy Retirement
先建symbol→caller→replacement→module dependency→resource/manifest/R8/catalog→owner→evidence记录。严格caller-first：直接调用迁移；旧菜单注册/caller清零；handler/util删除；legacy model/registry/execution chain删除；Gradle/manifest/resources/consumer-R8/catalog/docs清理；Release/R8与真实入口确认。候选含ActionItem/ActionData/旧Registry/Menu/EditorActionsMenu/ActionMenuUtils/FileTreeActionHandler/SidebarActionItem/EditorActionItem/FillMenuParams/OnActionClickListener及PopupMenu/View/Drawable bindings。动态/reflection/manifest引用未知禁止删除。无compat bridge；豁免须符号、owner、理由、期限。

## 6. Phase 10 Hardening
Registry/Provider：concurrency、generation、duplicate identity、snapshot consistency。Tree/Resolver：depth/node bounds、deterministic order、revision invalidation、provider churn/search bounds。Execution/Task：fairness/bounded queue、cancel latency、timeout、owner close、idempotency/result taxonomy。Context：Project/Editor/Window隔离、stale revisions、bounded payload/reads。Navigation：restore/result exactly-once/Back arbitration/host teardown。Renderer：local recomposition/stable keys/pointer allocation/focus/accessibility/frame pacing。Memory：owner/collector/listener/entry/provider retained refs。Security/diagnostics：API compatibility/R8、permission boundary、correlation IDs、secret/payload redaction。先baseline后threshold，指标包括p50/p95/p99 latency、allocations、peak/retained heap、queue wait/cancel latency、frame/jank/recomposition、restore success/failure，记录设备/API/build/dataset/run count。

## 7. 生产计划Gate（测试地图/源码后置）
每文件有真实路径、EXISTING/EXTEND/CONDITIONAL NEW/MIGRATE/RETIRE标签、owner、caller/consumer；conditional new通过Tree/API-gap audit；feature owner/caller/consumer matrix覆盖；交互状态、触觉、动效、accessibility、输入/窗口/失败场景全覆盖或N/A理由；legacy caller与依赖退休证据明确；Phase10指标/baseline方案完整且不伪造阈值；README/roadmap/计划/地图链接与状态一致。过Gate后才能规划测试源码地图/测试源码开发；已有CI照常运行并基于证据修复。
