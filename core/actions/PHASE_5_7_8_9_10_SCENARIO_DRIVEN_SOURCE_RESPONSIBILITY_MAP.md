# Phase 5/7/8/9/10 — 场景驱动源码责任补充地图

> 补充既有详细源码地图。路径须以branch当前Tree核对；CONDITIONAL NEW不授权直接创建。测试源码不在本地图内。

## 标记和模块边界
EXISTING=识别存在（仍核HEAD）；EXTEND=优先扩展；CONDITIONAL NEW=gap+consumer确认后；MIGRATE=真实caller迁移；RETIRE CANDIDATE=调用图清零后；AUDIT ONLY=先调查。actions-core为Kotlin/JVM；actions-compose为Compose Renderer/Host UI boundary；业务Provider/Gateway归Editor/Project/FileTree/Build/Terminal/Debugger/Git/LSP/Designer/AI/Extension owner；app导航复用唯一现有主栈。

## Phase 5 文件责任
| 场景 | 现有源族/候选路径 | 状态 | owner/说明 |
|---|---|---|---|
| destination/argument/version/identity | DestinationDefinition, DestinationId, NavigationRequest, argument schema | EXISTING/EXTEND | Core；schema/bounded serialization |
| registry/capability/scope/priority | DestinationRegistry, HostRegistry, registration family | EXISTING/EXTEND | generation-safe unregister |
| dispatch/result/back stack-neutral | NavigationHost, ScreenNavigator, request/result contract | EXISTING/EXTEND | single authoritative stack |
| Activity/Intent/task/result | ActivityNavigationHostAdapter.kt candidate | CONDITIONAL NEW | Android host；launch mode/result/restore |
| Fragment/NavController | FragmentNavigationHostAdapter.kt candidate | CONDITIONAL NEW | app nav；state-saved transaction/viewLifecycleOwner |
| View/ComposeView embedding | ViewContainerNavigationHostAdapter.kt candidate | CONDITIONAL NEW | actual container owner；attach/detach |
| Compose screen entry/factory | ComposeNavigationEntryHost.kt / ComposeDestinationFactoryRegistry.kt | CONDITIONAL NEW | Lifecycle/SavedState/VMStore owner |
| restore | NavigationSavedStateCodec.kt / NavigationRestoreCoordinator.kt | CONDITIONAL NEW/EXTEND | bounded versioned payload |
| one-shot result | NavigationResultToken / ResultDeliveryCoordinator | EXTEND/CONDITIONAL NEW | exactly-once |
| predictive/system Back | existing host back path; PredictiveBack adapter | EXTEND/CONDITIONAL NEW | IME/overlay/sheet precedence |
| real route callers | AppScreenNavigator and actual route/Activity/Fragment files | AUDIT/MIGRATE | inspect caller and owner before selecting slice |

## Phase 7 renderer responsibility groups
Exact path cross-reference `PHASE_5_7_10_SOURCE_MAP.md` + `INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md`; do not duplicate.
| source family | responsibility | new-file criteria |
|---|---|---|
| Action Compose Theme / token resolver | M3 ColorScheme precedence, typography/shapes/fontScale | theme adapter only if actual gap |
| ActionHapticFeedback/Policy/Event | semantic mapping, one owner, hardware/disabled policy | result observer only if absent |
| motion token/policy | animator scale/reduced motion, bounded transitions | resolver only if duplicate proven |
| Button/IconButton/Chip/ListItem/Selection primitives | state/semantics/focus/hover/min target/loading/error | real Action-semantic consumer |
| Toolbar/Overflow/Dropdown/Context/Selection menus | stable allocation/order/bounds/focus restore | coordinator only for real host-owned gap |
| NavigationBar/Rail/Drawer/Tabs | responsive host state/reselect no-op/focus | template if catalog and caller both lack |
| Dialog/Picker/Sheet/SidePanel | focus trap/IME/Back/restore | coordinator if host API inadequate |
| Palette/QuickActions/Search/Recent/shortcut mapper/invoker | scope/revision/debounce/cap/chord fallback/IME | coordinator with consumer |
| Progress/Task/Notification/Message | terminal states/bounded updates/stable identity | observer only if absent |
| Form/Filter/Settings/Properties/Selection Manager/SplitPane/ToolWindow | assemble primitives; feature owns state | template with real caller |
| Catalog/README | source parity and truthful status | no reflection/KSP discovery |

## Phase 8 resource-owner map
| domain | owner source family | required gateway/provider scenarios |
|---|---|---|
| Editor | editor-runtime/editor-core: EditorActionRuntime, EditorActionSessionContextResolver, EditorSessionSelectionGateway, EditorSessionClipboardGateway, Clipboard/Selection providers | session/document revision, readonly, detach, bounded selection, project isolation |
| LSP | actual LSP runtime | diagnostic/document version, restart/capability/timeout, workspace partial edits |
| FileTree/FileTabs/Project | actual feature owner | URI/SAF grant, readonly, collision, deletion, multi-root, partial |
| Sidebar/Nav | app route/sidebar owner | typed destination, panel lifecycle, one-shot result, project/window |
| Terminal | terminal session owner | process lifecycle, bounded output, env/cwd, interrupt, permission/redaction |
| Build | build orchestrator | variant/task lock, daemon/sync failures, cancel/retry/artifact/partial |
| Debugger | debug session owner | process exit, revision fence, capability, detach cleanup |
| Git | PuppyGit/actual Git owner | auth/offline/conflict/partial and credential redaction |
| Designer/Markdown/Preview | document/preview owner | revision invalidation, large input, parse/export |
| AI/Extensions | AI and extension owner | budget/privacy/consent, untrusted input, generation-safe unload/failure isolation |

Provider creation gate: actual owner + caller + consumer + context/revision + typed mutation gateway + lifecycle close contract required; evaluate reads snapshot, effects go through Gateway.

## Phase 9 retirement evidence
| candidate family | proof required | removal order |
|---|---|---|
| ActionItem/ActionData/old style/menu model | full symbol/caller/reflection/DI scan and replacement mapping | after callers migrate |
| old ActionsRegistry/DefaultActionsRegistry/execution chain | registration/lookup/dynamic references | after new registry/invoker actual wiring |
| EditorActionsMenu/ActionMenuUtils/SelectAllAction | Editor UI/runtime caller map and replacement surfaced | after editor migration |
| FileTreeActionHandle/FileTreeActionHandler | all tree operation callers and provider wiring | after FileTree migration |
| SidebarActionItem/EditorActionItem/FillMenuParams/OnActionClickListener | catalog/routes/dynamic caller scan | after feature migration |
| PopupMenu/MenuItem/Drawable/View bindings | module UI/dependency graph | after M3 migration |
| old nav/Sora-only bindings | route graph/module dependency scan | after Phase5 acceptance |
| resources/manifest/Gradle/R8/catalog/docs | usage/release proof | last |

## Phase 10 source owners
Registry/Provider/Snapshot: concurrency/generation/replacement. Tree/Resolver/cache: depth/node cap/stable order/invalidation. Invoker/Dispatcher/TaskOwner/ExecutionPolicy: fairness/bounded queue/cancel/timeout/owner close/result taxonomy. Context/resolver: multi-scope isolation/bounded payload. Navigation contracts/host entry: restore/result/back/teardown. Compose state/tree/menu/palette: local recomposition/stable keys/hot-path/input semantics. Provider/Host/Entry close: retained refs. Diagnostic mapper: correlation/redaction. Gradle/public API/R8: compatibility/release surface.

## Cross-scenario source owners
rapid duplicate invoke→Invoker/ExecutionPolicy/task state + renderer pending control; project/session stale→Context resolver/revision + feature Gateway; provider unload in flight→Registry generation/TaskOwner + tree invalidation; Back with IME/Sheet/Dialog→Android host arbiter + overlay renderer; process recreation→SavedState codec/Entry owner; result double-consume→result token + one observer; chord mismatch→shortcut mapper/invoker + focus host; permission revoked/partial→typed Gateway result + renderer status; giant tree/search→bounded Tree/Resolver + lazy surface; RTL/large font/TalkBack→M3 semantics/tokens; long task after screen pop→TaskOwner contract; secrets in Terminal/Git/AI→gateway redaction/diagnostics/message renderer.

## Completion rule
Every file grounded in current Tree/API audit; labels/owner/caller/consumer/scenario present; new candidates justified; source plan batch ordering linked; testing source map explicitly deferred.


## Current HEAD verified source owner supplement
- [Current HEAD Source Inventory and Responsibility Map](./PHASE_5_7_8_9_10_CURRENT_HEAD_SOURCE_INVENTORY_AND_RESPONSIBILITY_MAP.md)

将本地图中泛化的 source family落实到Tree已确认的Core contracts、Compose具体文件群与Legacy API文件。Phase8其他feature Provider目前在该Actions模块Tree中没有已确认源码文件，须先追踪真实owner/caller/consumer；不得以空Provider填充。