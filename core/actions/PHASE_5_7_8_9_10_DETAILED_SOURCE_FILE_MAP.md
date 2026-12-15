# ZeroStudio core/actions — Phase 5 / 7 / 8 / 9 / 10 文件级责任地图（增补）

> 基线：PR #632 / `feat/unified-actions-production`。此地图以当前 repository tree 为事实基准。**EXISTING** 表示在当前分支已有文件；**EXTEND** 表示已有文件需扩展；**CONDITIONAL NEW** 表示经过缺口审计且存在消费者后才允许创建；**MIGRATE** 是调用方迁移目标；**RETIRE CANDIDATE** 不等于已获删除授权。测试源码路径不在此地图中（后置 Gate）。

## 0. 依赖层与所有权

```text
Feature Runtime / Host owners
  ├─ feature Provider + typed Gateway/Port
  ├─ Android Navigation Host adapters (owned by actual app host module)
  └─ Compose screen/Action surface assembly
          ↓
:core:actions:compose ─────→ :core:actions:core
Feature Provider definitions ─→ :core:actions:core
Legacy :core:actions aggregate (transitional public exposure)
```

禁止 Core 引用 Android/Compose；Compose 不持有 feature handler、长期 TaskOwner 或全局导航栈；Gateway 实现由资源所有者模块持有。新 Gradle 模块只有在现有 module dependency graph 无法满足隔离时才考虑。

## 1. Phase 5 — Navigation / Host

### 1.1 EXISTING：Core navigation contracts
Root: `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/navigation/`
- `DestinationDefinition.kt` — destination identity/typed args/restore policy。
- `DestinationRegistry.kt` — registration/query/provider lifetime。
- `NavigationRequest.kt` — typed request/launch behavior。
- `NavigationHost.kt` — Host/Entry/Snapshot/Host Registry contracts。
- `ScreenNavigator.kt` — serial navigation/back stack/transaction/restore model。
这些文件应先 API-gap audit；不要重复建模型。

### 1.2 EXISTING：Renderer navigation controls（仅 action surface）
Root: `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/`
- `ActionNavigationBar.kt`, `ActionNavigationRail.kt`, `ActionNavigationDrawer.kt`, `ActionNavigationTabs.kt`
责任是呈现 ActionTree navigation items 和 emit intents。它们不管理 ScreenEntry、Activity/Fragment transaction、BackStack 或 SavedState。

### 1.3 CONDITIONAL NEW：Core contract gap
Root: Core navigation package; only after comparing current declarations.
- `NavigationResultContract.kt` — one-shot typed result delivery/consumption/failure.
- `NavigationBackEvent.kt` — Back/Predictive Back progress/cancel/commit.
- `NavigationRestoreSnapshot.kt` — serializable host/entry restore envelope.
- `NavigationHostCapabilities.kt` — host-supported presentation/back/result capabilities.
- `NavigationEntryOwner.kt` — platform-neutral entry lifecycle owner contract.
- `NavigationHostFailure.kt` — typed host/destination/argument/restore errors.
No duplicated Destination/Request/Host/Snapshot API; candidate files can be omitted if existing types suffice.

### 1.4 CONDITIONAL NEW：Android adapter files
Location: actual app/navigation Host owner module, not presumed new Gradle module.
- `AndroidActionHostRegistry.kt` — capability/scope/priority matching, generation-safe handles.
- `ActivityNavigationHostAdapter.kt` — Intent, task stack, launch mode, activity result.
- `FragmentNavigationHostAdapter.kt` — Fragment/NavController and viewLifecycleOwner binding.
- `ViewNavigationHostAdapter.kt` — ViewGroup/ComposeView/Fragment container bridge.
- `AndroidNavigationResultBridge.kt` — one-time Activity/Fragment result mapping.
- `AndroidSavedStateBridge.kt` — serializable restore bridge.
- `AndroidBackDispatcherBridge.kt` — OnBackPressed/Predictive Back/Escape/IME arbitration.
- `AndroidHostLifecycleBinding.kt` — subscription/task/entry close ordering.
- `AndroidNavigationErrorMapper.kt` — platform failure to typed Core result.
Before adding, map existing host infrastructure and its owners.

### 1.5 CONDITIONAL NEW：Compose navigation
Potential package: `core/actions/compose/.../navigation/` or extend current `compose/host`.
- `ComposeScreenFactory.kt` — explicitly registered destination factory.
- `ComposeScreenEntry.kt` — stable entry identity, arguments, presentation.
- `ComposeScreenHost.kt` — entry rendering/disposal; no competing global stack.
- `ComposeEntryOwners.kt` — Lifecycle/SavedState/ViewModelStore owner bridge.
- `ComposeNavigationResultEffect.kt` — exactly-once result consumption.
- `ComposePredictiveBackHandler.kt` — progress/cancel/commit interaction.
- `ComposeOverlayHost.kt` — dialog/sheet/sidepanel/embedded presentation coordination.

### 1.6 MIGRATE：actual app routes
- `core/git/src/main/java/com/zerostudio/idea/git/screen/AppScreenNavigator.kt` — existing Git sub-app route model to audit and potentially adapt.
- Activity/Fragment/Compose routes across app/sidebar/settings/editor/project: build a repository-verified caller inventory before path-specific migration.
- Never assume all app routes belong to a single Actions-owned global stack.

## 2. Phase 7 — Compose Material 3 Renderer

### 2.1 EXISTING/EXTEND: Theme and interaction policy
Root: `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/`
- `theme/ActionTheme.kt` — MaterialTheme + Action token composition and overrides.
- `interaction/ActionHapticFeedback.kt` — semantic haptic policy, provider and rate limiting.
- `interaction/ActionMotion.kt` — shared motion tokens/pressed feedback/reduced-motion policy.
Extend in place; do not create a second generic interaction framework.

### 2.2 EXISTING/EXTEND: component groups
- Atomic controls: `components/ActionButton.kt`, `ActionIconButton.kt` (verify exact current naming against tree), `ActionChip.kt`, `ActionListItem.kt`, `ActionMenuItem.kt`, `ActionSubmenuItem.kt`.
- Menus/toolbars: `ActionDropdownMenu.kt`, `ActionContextMenu.kt`, `ActionOverflowMenu.kt`, `ActionToolbar.kt`, `ActionAdaptiveToolbar.kt`, `ActionToolbarLayoutPlanner.kt`, `ActionSelectionToolbar.kt`, `DispatchedActionSelectionToolbar.kt`.
- Navigation: `ActionNavigationBar.kt`, `ActionNavigationRail.kt`, `ActionNavigationDrawer.kt`, `ActionNavigationTabs.kt`.
- Dialog/Picker/Sheet: `ActionDialog.kt`, `ActionDialogPicker.kt`, `ActionDestructiveConfirmationDialog.kt`, `ActionBottomSheet.kt`.
- Command/input: `ActionCommandPalette.kt`, `ActionQuickActions.kt`, `ActionSearchResults.kt`, `ActionRecentItems.kt`, keyboard shortcut handler/invoker/mapping sources already in tree.
- Progress/state: `ActionProgressIndicator.kt`, `ActionProgressItem.kt`, `ActionTaskAggregateSummary.kt`, `ActionTooltip.kt`, `ActionContentStatePanel.kt`, `ActionMessageCard.kt`, `ActionNotificationCenter.kt`, `ActionStatusItem.kt` (exact status names must be tree checked).
- Business templates: Form/Filter/Settings/Properties/CommandDetails/SideInspector/SplitPane/ToolWindow sources currently listed in canonical catalog.
- Catalogs: `catalog/ActionComponentCatalog.kt`, `ActionTemplateCatalog.kt`, `MaterialComponentCatalog.kt`.
Responsibilities: shared state semantics, stable keys, host-owned action invocation, focus and accessibility, layout boundary handling, cancellation-safe motion and single terminal outcome observer. Keep template-level business state host-owned.

### 2.3 CONDITIONAL NEW: narrow policy helpers only
- `interaction/ActionFocusPolicy.kt` — if focus traversal/restoration cannot be expressed by existing semantics.
- `interaction/ActionGesturePolicy.kt` — if drag/gesture arbitration has multiple concrete consumers.
- `interaction/ActionInteractionSemantics.kt` — shared semantic state helper after duplicate implementations are demonstrated.
- `host/ActionOutcomeObserver.kt` — single terminal-result feedback boundary if current host assembly lacks one.
- `host/ActionFocusRestoration.kt` — actual cross-surface focus restore consumer only.
No helper file without consumer and acceptance contract.

## 3. Phase 8 — Provider migration owner map

### 3.1 EXISTING: Editor vertical slice
Core definitions/tree:
- `core/actions/core/.../feature/editor/EditorTextClipboardActionProvider.kt`
- `EditorSelectionActionProvider.kt`
- `EditorHistoryActionProvider.kt`
- `EditorActionTrees.kt`

Editor Runtime owner:
- `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt`
- `EditorActionSessionHandle.kt`
- `EditorActionSessionContextResolver.kt`
- `EditorActionContextFactory.kt`
- `EditorSessionSelectionGateway.kt`
- `EditorSessionClipboardGateway.kt`
- `EditorSessionHistoryGateway.kt`

Android/Compose integration:
- `editor-core/editor-core/.../actions/AndroidEditorActionRuntimeFactory.kt`
- `EditorActionSurfaceHost.kt`
- `editor-core/editor-core/.../clipboard/AndroidEditorClipboardPort.kt`
- `core/actions/compose/.../host/ComposeActionHost.kt`
- `ComposeActionHostState.kt`

Migration gap: prove active editor owner instantiates/closes Runtime, attaches real EditorSession, supplies canonical ActionTree and invoker, mounts surfaces, consumes context StateFlow and detaches without leaks. Presence of these source files alone is not feature-page integration proof.

### 3.2 CONDITIONAL NEW: domain Provider definitions (Core-only) and Gateway owners
Do not create all names in advance; audit actual feature modules and action inventories first.
- LSP/CodeAction: Core definition package `feature/lsp`; real Gateway in active LSP runtime.
- FileTree/Files: `feature/filetree`; operation Gateway in actual file/project owner.
- FileTabs: `feature/tabs`; Gateway in Editor/session owner.
- Project/Sidebar: `feature/project`, `feature/sidebar`; Gateway in active Project/navigation owner.
- Terminal: `feature/terminal`; PTY/session Gateway in terminal runtime.
- Build: `feature/build`; Gradle/build owner.
- Debugger: `feature/debugger`; debugger session owner.
- Git: `feature/git`; PuppyGit `:core:git` and app integration owner.
- Designer/Markdown/Preview: feature owner modules with document revision and preview lifecycle.
- AI: `feature/ai`; existing ChatAI request/session owner.
- Extensions: `feature/extensions`; extension manager with permission/version/unload lifecycle.
For every domain, map action IDs, groups, surfaces, schema, context revisions, policy, permissions, idempotency, timeout/cancel, partial/failure result and caller paths.

## 4. Phase 9 — Legacy retirement

### 4.1 RETIRE CANDIDATE: legacy model/API (after caller migration)
- `core/actions/src/main/java/com/zerostudio/idea/actions/ActionItem.kt`
- `ActionData.java`, `ActionMenu.kt`, `ActionStyle.kt`, `ActionsRegistry.kt`
- `EditorActionItem.kt`, `FillMenuParams.kt`, `OnActionClickListener.kt`, `SidebarActionItem.kt`, `actionUtils.kt`
- `internal/DefaultActionsRegistry.kt`, `locations/CodeActionsMenu.kt`
Candidates require current Git Tree and zero-reference proof before deletion.

### 4.2 MIGRATE: legacy caller clusters
- `core/app/.../utils/ActionMenuUtils.kt`
- `core/app/.../EditorSidebarActions.kt`, `EditorToolboxActions.kt`, `EditorActivityActions.kt`
- `core/app/.../handlers/FileTreeActionHandler.kt`
- `core/app/.../actions/code/**`, `cursor/**`, `editor/**`, `file/**`, `filetree/**`, `menu/**`, `sidebar/**`, `text/**`, `etc/**`
Paths are clusters from prior source inventory; refresh exact paths and callers from current branch before each retirement batch.

### 4.3 RETIRE candidate resources/dependencies
- `core/actions/build.gradle.kts`: remove only legacy-only deps after dependency graph proof.
- `core/actions/src/main/AndroidManifest.xml`: remove only legacy declarations.
- `core/actions/src/main/res/**`: menu XML/layout/drawable/string after resource-reference scan.
- Version catalog, R8/consumer rules, old Fragment/menu resources, docs/examples.
Delete in order: caller migration → symbol/reference scan → resources/manifest/dependency scan → legacy source deletion → final build/obfuscation evidence.

## 5. Phase 10 — production hardening responsibility map

EXTEND existing owners, not a new umbrella module:
- Core Registry: `registry/DefaultActionRegistry.kt`, `provider/ActionProviderRegistry.kt` — atomic snapshot, capacity, generation-safe lifecycle, failure isolation.
- Core Tree: `tree/ActionTreeResolver.kt`, dynamic group registry/provider — revision cache, bounded pagination, stale result fencing.
- Core Execution: `execution/ActionDispatcher.kt`, `task/ActionTaskRegistry.kt`, `task/ActionTaskOwner.kt` — queue admission/fairness, cancel/timeout/owner close, bounded history.
- Core Context: `context/ActionContext.kt`, state snapshot/context factory — revision consistency, Long byte offsets, bounded reads.
- Core Navigation: `navigation/ScreenNavigator.kt`, `NavigationHost.kt` — restore transaction, result delivery, stack limits and host invalidation.
- Compose Host: `compose/host/ComposeActionHost.kt`, `ComposeActionHostState.kt` — stale dispatch gate, resolution cancellation and owner boundary.
- Renderer: `ActionToolbarLayoutPlanner.kt`, `ActionCommandPalette.kt`, `ActionSearchResults.kt`, `ActionMotion.kt`, `ActionHapticFeedback.kt` — bounded layout/search, local recomposition, interruptible motion and semantic haptic rate limits.
- Feature Gateway owner modules — bounded IO, permission, retry/idempotency and external failure mapping.
- Host/Entry binding — deterministic subscription/task/snapshot release and restoration.

## 6. Status label rules
- EXISTING: confirmed in current branch tree.
- EXTEND: source exists; concrete behavior incomplete.
- CONDITIONAL NEW: API gap and real consumer confirmed; otherwise omit.
- MIGRATE: real caller to be switched directly to new contract.
- RETIRE CANDIDATE: deletion only after caller count zero and regression evidence.
- ACCEPTED: exact-head build/test/device gates met; document-only completion never qualifies.


## 场景覆盖补充（生产计划/源码地图）
- [Phase 5/7/8/9/10 全场景覆盖与完成计划](./PHASE_5_7_8_9_10_SCENARIO_COVERAGE_AND_COMPLETION_PLAN.md)
- [Phase 5/7/8/9/10 场景驱动源码责任补充地图](./PHASE_5_7_8_9_10_SCENARIO_DRIVEN_SOURCE_RESPONSIBILITY_MAP.md)

以上文件补充多项目/多窗口、生命周期恢复、异步竞争、输入与无障碍、失败/权限/partial、容量与安全等场景责任。它们不改变阶段状态；测试源码地图/源码开发仍须等生产开发计划和地图 Gate 完成。

## 当前 HEAD 源码核对补充
- [逐文件清单与Phase责任地图](./PHASE_5_7_8_9_10_CURRENT_HEAD_SOURCE_INVENTORY_AND_RESPONSIBILITY_MAP.md)

本补充区分Tree已存在的Core/Compose/Legacy源文件、feature owner候选及条件新增导航host路径。Action Navigation surfaces不等于应用Screen host；Editor Provider存在不等于实际EditorSession接线验收。测试源码规划不在本地图。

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
