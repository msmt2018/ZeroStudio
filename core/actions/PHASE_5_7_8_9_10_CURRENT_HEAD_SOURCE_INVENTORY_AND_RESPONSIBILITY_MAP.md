# Core Actions 当前 HEAD 源码清单与 Phase 5/7/8/9/10 责任增补

> 基于分支 `feat/unified-actions-production` Git Tree HEAD `70c4d37b77e95164a2c2726275979f4e6ff9bd83`。本文件为生产源码清单，不列测试源码计划。HEAD改变后重新审计。

## 1. 模块实况与责任

| Module | Tree-confirmed source root | responsibility |
|---|---|---|
| `:core:actions:core` | `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/` | Kotlin/JVM contracts/runtime; Phase5 navigation contracts, Phase8 action/provider contracts, Phase10 core hardening |
| `:core:actions:compose` | `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/` | Android Compose M3 Renderer/Host/interaction/templates; Phase7 |
| aggregate `:core:actions` | `core/actions/src/main/java/com/zerostudio/idea/actions/` | legacy API remains; Phase9 caller-first retirement |
| feature resource owners | editor-runtime/editor-core, active Project/FileTree/LSP/Terminal/Build/Debugger/Git/AI/Extension modules | Phase8 providers/gateways must be owned here |

## 2. Core exact source file map

**Context/model/execution/result**
- `context/ActionContext.kt`: context/scope/revision fences.
- `model/ActionCapabilities.kt`, `ActionDefinition.kt`, `ActionIdentity.kt`, `ActionParameterSchema.kt`, `ActionTreeIdentity.kt`: capabilities, stable ID, argument schema, tree/project scope.
- `execution/ActionDispatcher.kt`, `ActionExecutionContext.kt`, `ActionExecutionEvent.kt`, `ActionExecutionPolicy.kt`, `ActionExecutionRequest.kt`: admission/dispatch, owner cancel, bounded event, duplicate/concurrency/timeout/retry policy, validated invocation envelope.
- `handler/ActionHandler.kt`: execution boundary; business mutation stays at resource owner.
- `result/ActionResult.kt`: typed terminal result (success/failure/cancel/partial); progress is not terminal success.

**Registry/provider/runtime/state**
- `registry/ActionQuery.kt`, `ActionRegistry.kt`, `DefaultActionRegistry.kt`, `RegistrySnapshot.kt`: query, API, snapshot mutation, immutable revision.
- `provider/ActionProvider.kt`, `ActionProviderRegistry.kt`: provider registration, generation, replacement, unregister/close.
- `runtime/ActionRuntime.kt`: composition root and feature-owned lifetime.
- `state/ActionState.kt`, `ActionStateSnapshot.kt`, `ActionStateStore.kt`, `DefaultActionStateStore.kt`: action UI/execution state and snapshot consistency.

**Tree/task**
- `tree/ActionDynamicGroupProvider.kt`, `ActionDynamicGroupRegistry.kt`, `ActionTreeDefinition.kt`, `ActionTreeNode.kt`, `ActionTreeResolver.kt`, `ActionTreeSnapshot.kt`: dynamic group leases, node identity, bounds, resolution/caching/revision, immutable snapshot.
- `task/ActionTask.kt`, `ActionTaskAggregate.kt`, `ActionTaskOwner.kt`, `ActionTaskRegistry.kt`: lifecycle, progress/cancel/terminal status, aggregation, screen-independent ownership, retention bounds.

**Navigation/presentation/shortcut**
- `navigation/DestinationDefinition.kt`, `DestinationRegistry.kt`, `NavigationHost.kt`, `NavigationRequest.kt`, `ScreenNavigator.kt`: typed destination, registry, host-neutral seam, args/request, dispatch. Actual app stack owner is AUDIT ONLY; do not instantiate a parallel stack.
- `presentation/ActionPresentationResolver.kt`, `ActionPresentationTokens.kt`: theme/token mapping.
- `shortcut/Shortcut.kt`, `ShortcutConflict.kt`, `ShortcutRegistry.kt`, `ShortcutScope.kt`, `ShortcutSequenceResolver.kt`: chord model, collision, scope, timeout/fallback/repeat/focus revision.

**Existing Editor definitions**
- `feature/editor/EditorActionTrees.kt`, `EditorHistoryActionProvider.kt`, `EditorSelectionActionProvider.kt`, `EditorTextClipboardActionProvider.kt`.
- Integration owner inventory from existing roadmap/map: `editor-core/editor-runtime/.../actions/EditorActionRuntime.kt`, `EditorActionSessionHandle.kt`, `EditorActionSessionContextResolver.kt`, `EditorActionContextFactory.kt`, `EditorSessionSelectionGateway.kt`, `EditorSessionClipboardGateway.kt`, `EditorSessionHistoryGateway.kt`; `editor-core/editor-core/.../actions/AndroidEditorActionRuntimeFactory.kt`, `EditorActionSurfaceHost.kt`, `clipboard/AndroidEditorClipboardPort.kt`. Presence alone is not caller integration proof; resolve current actual active owner.

## 3. Compose exact source map

Root `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/`.

**Host/catalog**
- `ActionIconContent.kt`, `ActionIconContentRegistry.kt`, `ActionInvoker.kt`.
- `catalog/ActionComponentCatalog.kt`, `ActionTemplateCatalog.kt`, `ActionTemplateDefinition.kt`, `MaterialComponentCatalog.kt`, `MaterialComponentVersion.kt`.
- `host/ComposeActionHost.kt`, `ComposeActionHostState.kt`.

**Concrete components**
- Toolbar/menu: `components/ActionAdaptiveToolbar.kt`, `ActionToolbar.kt`, `ActionToolbarLayoutPlanner.kt`, `ActionOverflowMenu.kt`, `ActionDropdownMenu.kt`, `ActionContextMenu.kt`, `ActionMenuItem.kt`, `ActionSubmenuItem.kt`, `ActionSelectionToolbar.kt`, `DispatchedActionSelectionToolbar.kt`, `ActionTaskQueueMenu.kt`.
- Navigation: `ActionNavigationBar.kt`, `ActionNavigationRail.kt`, `ActionNavigationDrawer.kt`, `ActionNavigationTabs.kt`.
- Command/input: `ActionCommandPalette.kt`, `ActionQuickActions.kt`, `ActionRecentItems.kt`, `ActionSearchResults.kt`, `ActionSegmentedControl.kt`.
- Primitive rows: `ActionButton.kt`, `ActionChip.kt`, `ActionListItem.kt`, `ActionBadge.kt`, `ActionTooltip.kt`, `ActionBottomSheetActions.kt`, `ActionFeedbackMenuItem.kt`, `ActionFeedbackGlyph.kt`, `ActionFeedbackColors.kt`.
- Dialog/overlay: `ActionBottomSheet.kt`, `ActionDialog.kt`, `ActionDialogPicker.kt`, `ActionDestructiveConfirmationDialog.kt`.
- Task/status: `ActionContentStatePanel.kt`, `ActionMessageCard.kt`, `ActionNotificationCenter.kt`, `ActionProgressIndicator.kt`, `ActionProgressItem.kt`, `ActionStatusIndicator.kt`, `ActionStatusItem.kt`, `ActionTaskAggregateSummary.kt`.
- Business surfaces: `ActionCommandDetails.kt`, `ActionFilterPanel.kt`, `ActionForm.kt`, `ActionPanel.kt`, `ActionPropertiesInspector.kt`, `ActionSelectionManager.kt`, `ActionSettingsCategory.kt`, `ActionSettingsDetail.kt`, `ActionSideInspector.kt`, `ActionSplitPane.kt`, `ActionToolWindow.kt`.

**Interaction/keyboard/templates**
- Haptics exist in two families: `haptics/ActionHapticDefaults.kt`, `ActionHapticFeedback.kt`, `ActionHapticPolicy.kt`, `ActionHapticSettings.kt`, `ActionHapticType.kt`; and `interaction/ActionHapticFeedback.kt`, `ActionMotion.kt`, `ActionMotionPolicy.kt`, `ActionSelectionHaptics.kt`. Phase7 requires call graph audit, a single semantic feedback owner; do not blind-delete either.
- `keyboard/ActionShortcutHandler.kt`, `ActionShortcutInvoker.kt`, `AndroidShortcutKeyMapper.kt`: align with Core ShortcutSequenceResolver, IME, focus, KeyDown repeat and chord timeout.
- `theme/ActionTheme.kt`: M3 colors/typography/shapes and explicit system/dynamic/custom override policy.
- forms: `templates/forms/DestructiveConfirmation.kt`, `DialogPickerTemplate.kt`, `StandardForm.kt`.
- menu: `templates/menu/ActionMenuTemplate.kt`, `CheckboxMenu.kt`, `CommandPaletteTemplate.kt`, `ContextMenu.kt`, `FloatingSelectionToolbarTemplate.kt`, `GroupedMenu.kt`, `IconTextMenu.kt`, `MultiActionMenu.kt`, `NavigationDrawerTemplate.kt`, `NavigationRailTemplate.kt`, `NavigationTabsTemplate.kt`, `NestedMenu.kt`, `QuickActionsTemplate.kt`, `RadioMenu.kt`, `StandardDropdownMenu.kt`, `TaskQueueMenuTemplate.kt`.
- panels: `templates/panels/ActionPanelTemplate.kt`, `BottomSheetActionsTemplate.kt`, `CommandDetailsTemplate.kt`, `FilterPanelTemplate.kt`, `PropertiesInspectorTemplate.kt`, `RecentItemsTemplate.kt`, `SearchResultsTemplate.kt`, `SelectionManagerTemplate.kt`, `SideInspectorTemplate.kt`, `SplitPaneTemplate.kt`, `TaskAggregateSummaryTemplate.kt`, `TaskProgressPanel.kt`, `ToolWindowTemplate.kt`.
- settings/state: `templates/settings/SettingsCategoryTemplate.kt`, `SettingsDetailTemplate.kt`; `templates/state/ActionContentStateTemplates.kt`, `ActionMessageTemplate.kt`, `ActionStatusTemplate.kt`, `NotificationCenterTemplate.kt`.

Every renderer source group is checked against Interaction Design System: state layer, haptic single-owner, motion/reduced motion, focus/keyboard, accessibility semantics, IME/insets, RTL/font scale, window boundary and lifecycle; catalog claims must reflect actual sources.

## 4. Phase 5 candidates (conditional, not creation authorization)

Existing Core navigation sources: `navigation/DestinationDefinition.kt`, `DestinationRegistry.kt`, `NavigationHost.kt`, `NavigationRequest.kt`, `ScreenNavigator.kt`. Compose ActionNavigation* are action-surface widgets, not app screen hosts.
Candidate platform adapters: `ActivityNavigationHostAdapter.kt`, `FragmentNavigationHostAdapter.kt`, `ViewNavigationHostAdapter.kt`, `AndroidNavigationResultBridge.kt`, `AndroidSavedStateBridge.kt`, `AndroidBackDispatcherBridge.kt`, `AndroidHostLifecycleBinding.kt`, `AndroidNavigationErrorMapper.kt`.
Candidate Compose entry: `ComposeScreenFactory.kt`, `ComposeScreenEntry.kt`, `ComposeScreenHost.kt`, `ComposeEntryOwners.kt`, `ComposeNavigationResultEffect.kt`, `ComposePredictiveBackHandler.kt`, `ComposeOverlayHost.kt`.
Create only after actual route/Activity/Fragment/NavController inventory proves current stack can't fulfill. Git app candidate `core/git/src/main/java/com/zerostudio/idea/git/screen/AppScreenNavigator.kt` needs audit; do not assume all routes belong to Actions.

## 5. Phase 8 feature-owner map

Core current verified feature providers are Editor only (Section 2). Future domains remain AUDIT ONLY until exact owner/caller/consumer paths are verified:
- LSP/CodeAction: LSP runtime; diagnostic/document/server revision, restart/capability/timeout, workspace partial edit.
- FileTree/FileTabs/Project: project/file owner; SAF URI grants, read-only, collisions, external deletion, multi-root, partial IO.
- Sidebar/Nav: route/sidebar owner; typed destination, panel lifecycle, project/window scope and result tokens.
- Terminal: terminal session owner; process exit, bounded output, env/cwd, permission, redaction.
- Build: build orchestrator; daemon/sync/lock/variant/cancel/retry/artifact/partial.
- Debugger: debug session; process exit, stale frame, capability, detach cleanup.
- Git: `:core:git`/PuppyGit actual owner; auth/offline/conflict/partial, credential redaction.
- Designer/Markdown/Preview: document/preview owner; revision invalidation, large doc, parse/export.
- AI/Extensions: runtime owner; budget/privacy/consent/untrusted content/cancel and generation-safe unload.
For each provider: actual owner + direct caller + UI consumer + action IDs/schema + context revision + typed gateway + close contract + idempotency/failure policy are prerequisites.

## 6. Phase 9 legacy source inventory (Tree confirmed)
`core/actions/src/main/java/com/zerostudio/idea/actions/ActionData.java`, `ActionItem.kt`, `ActionMenu.kt`, `ActionStyle.kt`, `ActionsRegistry.kt`, `EditorActionItem.kt`, `FillMenuParams.kt`, `OnActionClickListener.kt`, `SidebarActionItem.kt`, `actionUtils.kt`, `internal/DefaultActionsRegistry.kt`, `locations/CodeActionsMenu.kt`.
Retirement needs full direct/indirect/reflection/DI/manifest/resource caller scan, actual migration and replacement integration proof. Legacy app callers in detailed map must be resolved from current Tree before delete.

## 7. Phase 10 source owners
- Registry/provider: `registry/DefaultActionRegistry.kt`, `provider/ActionProviderRegistry.kt` — concurrent mutations, generations, snapshots, bounded registrations, deterministic close.
- Tree: `tree/ActionTreeResolver.kt`, `ActionDynamicGroupRegistry.kt`, `ActionTreeSnapshot.kt` — revision/cache fences, bounds, cancellation/provider churn.
- Execution/tasks: `execution/ActionDispatcher.kt`, `ActionExecutionPolicy.kt`, `task/ActionTaskRegistry.kt`, `ActionTaskOwner.kt`, `ActionTaskAggregate.kt` — queue admission/fairness/cancel/timeout/owner close/history bounds.
- Context/state: `context/ActionContext.kt`, `state/DefaultActionStateStore.kt` — stale scope/revision, snapshot consistency, bounded payload.
- Navigation: `navigation/ScreenNavigator.kt`, `NavigationHost.kt`, `DestinationRegistry.kt` — restore/result/back/host teardown.
- Compose: `host/ComposeActionHost.kt`, `ComposeActionHostState.kt`, toolbar planner/palette/search/motion/haptic/catalog — stale dispatch, local recomposition, focus/input bounds.
- Feature gateways at their real owners; secret redaction for terminal/Git/AI.
No performance claims until baseline methodology and measurements exist.

## 8. Production planning Gate (test-source planning deliberately deferred)
All paths verified against current Tree; owner assigned; candidate new file has verified API gap+consumer+lifecycle/scenario; actual navigation host inventory complete; renderer/catalog parity and Interaction Design System gap matrix complete; provider owner/caller/surface/gateway map complete; legacy deletion proof standards complete; Phase10 hardening responsibilities include bounds/concurrency/lifecycle/diagnostics/security/compatibility; README/roadmap/maps synced to HEAD. Only after this Gate may test-source maps and test-source development be planned. This batch leaves existing tests untouched.
