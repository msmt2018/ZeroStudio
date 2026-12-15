# Unified Actions — Phase 5 / 7 / 8 / 9 / 10 Implementation Plan and Source Map

> Audit baseline: `main` commit `0ad73999b72cc0daddccd6ad1e3c84c434491bf8` (2026-12-13).
> Normative references: `UNIFIED_ACTION_SYSTEM_ARCHITECTURE.md`, `UNIFIED_ACTION_SYSTEM_ROADMAP.md`, `UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md`, `INTERACTION_DESIGN_SYSTEM.md`.
> This is a planning/source-map artifact. It does not mark any phase accepted and does not add test implementation.

## 1. Global architecture constraints

1. Keep Core JVM-only. It owns Action contracts, registries, state, tree resolution, execution and framework-neutral Navigation contracts.
2. Reuse the existing `ActionRuntime`; do not create a competing global runtime, duplicate registry or second Action dispatcher.
3. Keep Navigation Registry, Action Registry and Host Registry separate.
4. Host owns framework lifecycle, saved state, ViewModelStore, UI state, focus, back handling and conversion to/from framework objects.
5. Renderer consumes immutable Core snapshots and invokes only through a host-owned invoker/dispatcher bridge.
6. Feature Provider owns domain action definitions and delegates editor/project/file/build/terminal/Git/etc. operations through typed gateways.
7. No old ActionItem/ActionData/ActionsRegistry compatibility facade or bridge. Each caller migrates directly to the new contracts; delete old source only after all callers are migrated.
8. Do not remove legacy dependencies before their actual callers and navigation hosts have moved.
9. No production Demo, fake business data, TODO placeholder, empty API shell or metadata-only component presented as implemented.
10. Each implementation batch changes 5–50 meaningful files. If a coherent dependency slice cannot reach five files, expand the slice with necessary production integration/docs/config rather than padding with no-op files.
11. Test source planning/implementation starts only after all phase plans and source maps are complete. Existing test files are audited as current repository material, not expanded in this planning pass.
12. A source file existing is not proof of compilation, runtime integration or acceptance.

## 2. Current verified baseline and corrections

### 2.1 Existing modules and files

- `:core:actions:core` is the Kotlin/JVM contract/runtime module.
- `:core:actions:compose` is the Android/Compose Material3 renderer.
- `:core:actions` is the Android aggregation module and currently exposes Core and Compose through `api(projects.core.actions.core)` and `api(projects.core.actions.compose)`.
- Core Navigation already contains `DestinationDefinition.kt`, `DestinationRegistry.kt`, `NavigationRequest.kt`, `NavigationHost.kt` and `ScreenNavigator.kt`.
- Compose already contains ActionTheme, buttons, list item, toolbar, dropdown/context/selection surfaces, NavigationBar/Rail/Drawer, Dialog, BottomSheet, CommandPalette, ProgressIndicator, Tooltip, shortcut handling, template/catalog metadata and task panel.
- `:editor-core:editor-runtime` is an active module. It contains `EditorActionRuntime.kt` and `EditorActionSessionHandle.kt`. Do not confuse it with deprecated root `editor/impl`.
- The current EditorActionRuntime attempts to register EditorSelectionActionProvider and attach EditorSession lifetimes. It is not yet evidence of a fully integrated Editor Compose host or full Feature migration.

### 2.2 Concrete Phase 8 source blockers found in current tree

The two files under `editor-core/editor-runtime/.../editorcore/actions/` reference `EditorActionContextFactory` and `EditorSessionSelectionGateway`, but neither declaration exists anywhere in the current recursive main tree. These are unresolved production references, not merely missing tests. The runtime also registers Selection Provider only; it does not register the existing EditorTextClipboardActionProvider. The current host-facing path does not yet expose a complete ActionTree/StateFlow + ActionInvoker wiring contract to the Compose editor surface.

These are first-order implementation blockers. Resolve them with real typed adapters; do not hide them with stubs or fake success results.

### 2.3 Documentation drift to correct

The existing source map says no active editor runtime/action composition root exists. That is stale: `:editor-core:editor-runtime` now has an EditorActionRuntime and session handle. Update it to the precise status above. Do not treat this as proof that editor-core UI has completed the integration.

The interaction spec path `core/actions/INTERACTION_DESIGN_SYSTEM.md` was absent on the audited main baseline; the uploaded design specification is being formalized as that file.

## 3. Phase 5 — Navigation / Host migration

### Objective

Connect the existing framework-neutral Destination/ScreenNavigator contracts to real Android and Compose hosts while preserving the application's existing navigation stack. Support multiple host types and destination classes without creating a competing back stack.

### 3.1 Required scenario coverage

- Activity destinations: internal activity, external activity result, deep link/intent handoff, unavailable target and permission failure.
- Fragment destinations: existing FragmentContainer/NavController integration during migration; Fragment recreation and state restoration.
- View destinations: embedded/custom View host where a screen must remain in an existing View hierarchy.
- Compose destinations: full screen, nested navigation graph, embedded editor pane, side panel, modal sheet and dialog.
- Multiple windows/projects/editors: independent HostId, EntryId, arguments, task owner and saved state.
- Navigation operations: push, pop, pop-to, clear, single-top, single-instance, replace-top, result return, cancelled/rejected transaction and rollback.
- Lifecycle: created/started/resumed/stopped/destroyed; configuration changes; process death; host detach/reattach.
- System behavior: predictive Back, Back/Escape, focus restore, keyboard, accessibility and window-size changes.
- Failure conditions: destination missing, invalid/unknown arguments, unavailable host, host rejects open/close, partial multi-pop failure and restore failure.
- Security: typed argument schema, explicit external URI/Intent allowlist and no arbitrary serialized object graph in saved state.

### 3.2 Planned source map

Existing Core sources (modify only if contract gaps are proven):
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/navigation/DestinationDefinition.kt`
- `.../DestinationRegistry.kt`
- `.../NavigationRequest.kt`
- `.../NavigationHost.kt`
- `.../ScreenNavigator.kt`

Planned Android Host module (first evaluate whether a new `:core:actions:android` module is justified; architecture document already describes this boundary):
```text
core/actions/android/
├── build.gradle.kts
└── src/main/kotlin/com/zerostudio/idea/actions/android/navigation/
    ├── AndroidNavigationHost.kt
    ├── ActivityNavigationHost.kt
    ├── FragmentNavigationHost.kt
    ├── ViewNavigationHost.kt
    ├── ExternalNavigationHost.kt
    ├── AndroidDestinationContentRegistry.kt
    ├── AndroidNavigationSavedState.kt
    ├── AndroidNavigationLifecycleOwner.kt
    ├── AndroidNavigationResultBridge.kt
    └── AndroidPredictiveBackBridge.kt
```

Planned Compose Host sources under existing `:core:actions:compose`:
```text
core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/navigation/
├── ComposeNavigationHost.kt
├── ComposeScreenHost.kt
├── ComposeScreenFactory.kt
├── ComposeScreenEntry.kt
├── ComposeDestinationRegistry.kt
├── ComposeNavigationState.kt
├── ComposeNavigationEffects.kt
├── ComposeNavigationResultBridge.kt
├── ComposeNavigationBackHandler.kt
├── ComposeNavigationFocusCoordinator.kt
└── ComposeNavigationWindowPolicy.kt
```

Integration/ownership sources to assess:
- `editor-core/editor-core/src/main/kotlin/.../navigation/EditorNavigationHost.kt` (only if the editor owns an actual nested host; otherwise keep app host ownership).
- `core/app/src/main/java/com/zerostudio/idea/navigation/ZeroStudioNavigationCompositionRoot.kt` (actual app composition root; exact package/location must follow existing app navigation structure).
- `core/actions/build.gradle.kts`, `settings.gradle.kts`, Version Catalog only when module boundaries require them.

### 3.3 Implementation work packages

**P5-A — Host inventory and integration decision**
- Inventory current app NavController/NavHostFragment/Activity navigation and Compose navigation usage.
- Map each DestinationKind to exactly one registered host or an explicit custom host.
- Decide whether Android adapters are a new module or package inside existing Android aggregation; no duplicate navigation stack.
- Freeze typed argument and result serialization rules.

**P5-B — Android host adapters**
- Implement Activity, Fragment, View and External adapters with explicit lifecycle owners.
- Ensure open/close are transactional: rejected operation leaves Host state unchanged.
- Maintain stable EntryId to platform-instance mapping; never key business identity by hashCode.
- Handle configuration changes and process restoration through versioned saved state.
- Do not let Core retain Activity/Fragment/View references after host detach.

**P5-C — Compose host**
- Implement ScreenFactory and entry registry, content lookup by DestinationId and typed arguments.
- Own per-entry composition/lifecycle state; preserve state on configuration changes.
- Handle Back/Escape/predictive Back and focus restoration.
- Support modal/embedded/side-panel/sheet/dialog destination presentations without a second unrelated stack.
- Use window-size policy supplied by host; no hard-coded width threshold inside renderer.

**P5-D — Navigator integration**
- Bind ScreenNavigator to host registry and destination registry.
- Wire Navigate ActionResult to NavigationRequest at the host boundary.
- Add result-return contract, host rejection reporting and rollback diagnostics.
- Ensure task owners/subscriptions close only when their owning entry/session is removed.

**P5-E — app/editor integration**
- Register actual hosts in app composition root.
- Connect editor nested destinations only where editor navigation owns them.
- Migrate one real navigation flow end-to-end before expanding to all destination types.
- Keep old navigation dependencies until all consumers have moved; then Phase 9 removes them.

### 3.4 Phase 5 acceptance

- Mixed Activity/Fragment/View/Compose navigation works without a competing stack.
- Multiple instances of one Destination remain isolated.
- Arguments are validated and defaults normalized before host invocation.
- Failed open/close/restore leaves a coherent prior stack or returns a diagnosable rollback failure.
- Configuration/process restoration preserves stable EntryId, arguments, navigation state and owner policy.
- Popping an entry releases its ViewModelStore, subscriptions and UI-only tasks.
- Predictive Back, Escape, TalkBack and keyboard focus behave correctly.
- All host types have production implementations; unsupported host types fail explicitly.
- No Phase 5 completion claim based solely on Core contracts.

## 4. Phase 7 — Compose Material 3 Renderer

### Objective

Complete the existing Renderer as a production-grade component system. Preserve and upgrade existing source; fill genuine gaps from the Material3 catalog. The renderer must consume immutable ActionTree/ActionState/Presentation snapshots and host callbacks.

### 4.1 Component family scope

1. Action primitives: Button, IconButton, FAB, SegmentedButton.
2. Communication: Badge, Progress, Snackbar, Tooltip.
3. Containment: Card, ListItem, Carousel, Dialog, BottomSheet, Divider, Surface, Scaffold.
4. Navigation: Top/Bottom AppBar, NavigationBar, NavigationRail, NavigationDrawer, tabs and navigation indicators.
5. Menus: standard dropdown, grouped, checkbox, radio, nested, icon-text, context, selection toolbar and overflow.
6. IDE surfaces: ActionToolbar, CommandPalette, task progress, empty/error/loading state, quick action panel and selection toolbar.
7. Input/device behavior: touch, stylus where supported, mouse hover/right-click, keyboard shortcuts, D-pad and Switch Access.

Catalog metadata marked PLANNED must remain PLANNED until its production component and acceptance evidence exist.

### 4.2 Planned source map

Existing files to upgrade in place:
- `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/theme/ActionTheme.kt`
- `.../components/ActionButton.kt`
- `.../components/ActionListItem.kt`
- `.../components/ActionToolbar.kt`
- `.../components/ActionDropdownMenu.kt`
- `.../components/ActionContextMenu.kt`
- `.../components/ActionSelectionToolbar.kt`
- `.../components/DispatchedActionSelectionToolbar.kt`
- `.../components/ActionNavigationBar.kt`
- `.../components/ActionNavigationRail.kt`
- `.../components/ActionNavigationDrawer.kt`
- `.../components/ActionDialog.kt`
- `.../components/ActionBottomSheet.kt`
- `.../components/ActionCommandPalette.kt`
- `.../components/ActionProgressIndicator.kt`
- `.../components/ActionTooltip.kt`
- `.../keyboard/ActionShortcutHandler.kt`
- `.../keyboard/ActionShortcutInvoker.kt`
- `.../keyboard/AndroidShortcutKeyMapper.kt`
- `.../templates/menu/*.kt`
- `.../templates/panels/TaskProgressPanel.kt`
- `.../catalog/ActionComponentCatalog.kt`
- `.../catalog/ActionTemplateCatalog.kt`
- `.../catalog/ActionTemplateDefinition.kt`
- `.../catalog/MaterialComponentCatalog.kt`
- `.../catalog/MaterialComponentVersion.kt`

New shared interaction policy paths (create only with actual consumers):
```text
core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/
├── haptics/
│   ├── ActionHapticType.kt
│   ├── ActionHapticPolicy.kt
│   ├── ActionHapticDefaults.kt
│   ├── ActionHapticSettings.kt
│   └── ActionHapticFeedback.kt
└── interaction/
    ├── ActionMotionPolicy.kt
    ├── ActionFocusPolicy.kt
    ├── ActionGesturePolicy.kt
    └── ActionInteractionSemantics.kt
```

Catalog-backed component additions to verify:
`ActionFloatingActionButton.kt`, `ActionSegmentedButton.kt`, `ActionBadge.kt`, `ActionSnackbar.kt`, `ActionCard.kt`, `ActionCarousel.kt`, `ActionTopAppBar.kt`, `ActionScaffold.kt`, `ActionDivider.kt`, `ActionSurface.kt`.
Do not create a file if Material3 catalog shows an existing component already covers the required contract or if no Action-specific behavior exists.

### 4.3 Implementation work packages

**P7-A — Component/catalog reconciliation**
- Compare every MaterialComponentCatalog and ActionTemplateCatalog record with actual production source.
- Correct PLANNED/IMPLEMENTED/VALIDATED distinctions.
- Define slots, ownership, supported surfaces, state inputs, accessibility and host callbacks for every component.
- Reject unimplemented metadata presented as a working template.

**P7-B — Shared interaction infrastructure**
- Add semantic haptic mapping, opt-out settings, system capability fallback and duplicate-event prevention.
- Reuse ActionPresentationTokens.motion; propagate system animator/reduced-motion state and host override through ActionTheme.
- Define focus entry/return, pointer and keyboard gesture arbitration.
- Keep all Android feedback APIs outside Core.

**P7-C — Foundational component upgrade**
- Upgrade buttons, icon buttons and list items first.
- Fix 48dp target, semantic labels, state layers, loading geometry, disabled behavior and nested click boundaries.
- Provide one invocation path; component must not dispatch twice.

**P7-D — Menus and templates**
- Unify focus/keyboard/Back/Escape, anchored placement, separators, nested navigation, selection semantics and dismissal.
- Checkbox/radio selection remains host-owned.
- Dynamic pagination uses Core continuation contract and is bounded.
- Context menu target resolution and coordinate conversion remain host responsibilities.

**P7-E — Navigation and modal surfaces**
- Upgrade NavigationBar/Rail/Drawer, Dialog and BottomSheet.
- Host controls responsive mode, state retention, navigation and close-on-select.
- Support focus restoration and predictive Back.

**P7-F — Command and status surfaces**
- Complete CommandPalette IME/focus/search/empty/error behavior.
- Complete progress/task lifecycle, snackbar/message delivery and tooltip semantics.
- No business operation or long-lived TaskOwner inside a Composable.

**P7-G — Remaining Material3 families**
- Add only the catalog-backed missing families.
- Each new component must expose real Action semantics, not just a renamed Material component.

### 4.4 Phase 7 acceptance

- All declared component families have real implementations and catalog links.
- Light/Dark/Dynamic Color/custom theme, fontScale, RTL, high contrast and compact/expanded windows work.
- Keyboard/mouse/touch navigation, TalkBack, focus restoration, IME and Predictive Back work.
- Reduced motion disables nonessential motion; haptic opt-out and unsupported devices work.
- Loading/success/error/cancelled states preserve geometry and do not double-dispatch.
- Animations are interruptible and do not move hit targets.
- Renderer does not own Action Handler, TaskOwner or navigation stack.
- Android compile, instrumentation source compile and actual device/emulator UI behavior are separately recorded; source compilation is not UI acceptance.

## 5. Phase 8 — Feature Provider Migration

### Objective

Migrate real business entry points into the new Action Provider/Dispatcher/Tree/Renderer system. Provider source alone is not migration: a provider must be registered by a live owner, its state must be observed by the real surface, and dispatch must reach the domain gateway.

### 5.1 Required domains and scenario matrix

| Domain | Action groups / scenarios | Context and owner |
|---|---|---|
| Editor basics | Copy/Cut/Paste, Select All/Clear Selection, undo/redo, cursor movement, line operations, search | EditorSession; document revision and selection snapshot |
| Editor language | LSP Quick Fix, code actions, formatting, imports, refactor, symbol navigation | EditorSession + language/server capability |
| File tabs | Open/close/close others/reorder/pin/dirty state | Project + tab host |
| File tree | New file/folder, rename, delete, copy path, open-with, Git status/actions | Project + file-tree target snapshot |
| Project | Open/close/switch, sync, project settings, recent projects | Project/Application owner |
| Sidebar/navigation | Open tool windows, switch panels, close project, navigate destinations | NavigationHost + Project |
| Terminal | New/close/split/switch terminal, command operations, task attach/cancel | Terminal session owner |
| Build | Sync, build variants, assemble, run tasks, cancel, output/navigation | Project + build invocation owner |
| Debugger | Attach/detach, run/pause/step, breakpoints, frames, evaluate | Debug session owner |
| Git | Stage/unstage, commit, fetch/pull/push, branch, log, revert, conflict operations | Repository/Project owner |
| UI Designer | Open designer, preview, inspect, layout actions | Project + designer session |
| Markdown/Preview | Open preview, refresh, navigate source, media preview | Document/Preview entry |
| AI | Explain, generate, edit, summarize, attach context, cancel | AI request owner + privacy scope |
| Extensions | Install/enable/disable, contributed actions, permissions, unload | Extension Provider lease and permission context |

All actions must define unavailable capability, permission denial, offline/network failure, stale context, cancellation, partial success and owner disposal behavior.

### 5.2 Current Editor integration gap

Current production sources:
- `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/editor/EditorSelectionActionProvider.kt`
- `.../EditorTextClipboardActionProvider.kt`
- `editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/EditorActionRuntime.kt`
- `.../EditorActionSessionHandle.kt`

Missing referenced production types found by repository-wide tree audit:
- `EditorActionContextFactory`
- `EditorSessionSelectionGateway`

Required Editor additions:
```text
editor-core/editor-runtime/src/main/kotlin/com/zerostudio/idea/editorcore/actions/
├── EditorActionContextFactory.kt
├── EditorSessionSelectionGateway.kt
├── EditorSessionTextClipboardGateway.kt
├── EditorActionSessionSnapshot.kt
├── EditorActionTreeFactory.kt
├── EditorActionInvokerFactory.kt
└── EditorActionProviderSet.kt
```

The exact names may be adjusted to existing package conventions, but responsibilities are mandatory:
- Build version-bound ActionContext from EditorSession state and document snapshot; reject stale publication.
- Resolve session on every gateway call; reject closed/stale session; use the correct editor dispatcher.
- Register both Selection and Clipboard providers; do not silently omit existing Clipboard provider.
- Publish read-only ActionTree/ActionState snapshots for the active editor session.
- Build ActionInvoker with explicit EditorSession ActionTaskOwner, context supplier, parameter/policy resolvers and dispatcher.
- Close registration, subscription and task owner before detaching the EditorSession; do not close the EditorSession from Actions runtime.
- Wire the actual Compose Editor host to observe snapshots and invoke actions. No legacy `editor/impl` runtime counts as integration evidence.

Potential editor-core host integration (verify exact current host structure before file creation):
- `editor-core/editor-core/src/main/kotlin/com/zerostudio/idea/editorcore/host/EditorActionHostBinding.kt`
- `.../host/EditorActionSurfaceState.kt`
- `.../host/EditorActionShortcutBinding.kt`
- `.../host/EditorActionLifecycleBinding.kt`

### 5.3 Feature Provider source map

Use domain-specific packages in a stable feature integration module. First inspect module ownership; do not create a new Gradle module per provider by default.

Proposed layout:
```text
core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/feature/
├── editor/
│   ├── EditorSelectionActionProvider.kt        # existing
│   ├── EditorTextClipboardActionProvider.kt    # existing
│   ├── EditorHistoryActionProvider.kt
│   ├── EditorCursorActionProvider.kt
│   ├── EditorLineActionProvider.kt
│   ├── EditorSearchActionProvider.kt
│   └── EditorCodeActionProvider.kt
├── file/
│   ├── FileActionProvider.kt
│   ├── FileTabActionProvider.kt
│   └── FileTreeActionProvider.kt
├── project/ProjectActionProvider.kt
├── navigation/NavigationActionProvider.kt
├── terminal/TerminalActionProvider.kt
├── build/BuildActionProvider.kt
├── debugger/DebuggerActionProvider.kt
├── git/GitActionProvider.kt
├── designer/DesignerActionProvider.kt
├── preview/PreviewActionProvider.kt
├── ai/AiActionProvider.kt
└── extension/ExtensionActionProvider.kt
```

Important boundary: Core may contain provider contracts and pure definitions, but any provider that requires Android, editor implementation, LSP, Git or project runtime APIs belongs in an appropriate feature integration module, not the JVM Core module. Adjust the proposed paths accordingly after dependency inspection.

### 5.4 Migration sequence

1. Editor session runtime blockers + Clipboard/Selection + real Compose editor host.
2. Editor cursor/history/line/search and LSP/code actions.
3. File tabs and File Tree.
4. Project and sidebar/navigation actions.
5. Terminal and Build.
6. Debugger.
7. Git.
8. UI Designer and Preview/Markdown.
9. AI.
10. Extensions and third-party provider lifecycle.

For every provider record: legacy source/callers, new provider, ActionIds, surfaces, context schema, state evaluator, gateway, execution policy, owner, concurrency policy, permission model, error/cancel behavior, and direct deletion list.

### 5.5 Phase 8 acceptance

- Every migrated provider is registered by a real Application/Project/Editor/Session/Extension owner.
- Real UI subscribes to current ActionTree/ActionState snapshots.
- All user entry points dispatch through ActionDispatcher/ActionInvoker.
- Context is revision-fenced; stale session/document requests are rejected.
- Success, failure, cancellation, timeout, permission denied, offline and owner disposal are explicit.
- Provider unload removes registrations, shortcuts, dynamic groups and subscriptions; active tasks follow owner policy.
- All major old call sites are migrated directly; no compatibility bridge remains.
- Domain behavior parity is demonstrated through real workflows, not provider unit tests alone.

## 6. Phase 9 — Legacy Retirement

### Objective

Delete old Action object model and obsolete Android UI coupling only after every caller is migrated and verified. No transitional adapter may preserve the old model.

### 6.1 Retirement inventory

Existing legacy Core sources to remove after call graph is empty:
- `core/actions/src/main/java/com/zerostudio/idea/actions/ActionItem.kt`
- `ActionData.java`
- `ActionMenu.kt`
- `ActionStyle.kt`
- `ActionsRegistry.kt`
- `EditorActionItem.kt`
- `FillMenuParams.kt`
- `OnActionClickListener.kt`
- `SidebarActionItem.kt`
- `actionUtils.kt`
- `internal/DefaultActionsRegistry.kt`
- `locations/CodeActionsMenu.kt`
- legacy tests and resources under `core/actions/src/test` that exclusively validate the removed API.

Known app caller clusters to migrate then delete:
- `core/app/.../utils/ActionMenuUtils.kt`
- `EditorSidebarActions.kt`, `EditorToolboxActions.kt`, `EditorActivityActions.kt`
- `handlers/FileTreeActionHandler.kt`
- `actions/code/*`, `actions/cursor/*`, `actions/editor/*`, `actions/file/*`, `actions/filetree/*`, `actions/menu/*`, `actions/sidebar/*`, `actions/text/*`, `actions/etc/*`
- Legacy Fragment/menu XML resources only after resource references are zero.
- Deprecated root `editor/impl` must not be reactivated as a migration shortcut.

### 6.2 Dependency retirement

- Inspect `core/actions/build.gradle.kts` and remove only dependencies proven exclusive to old APIs: Navigation Fragment/UI, Sora, legacy Material/View support and old utility integrations as applicable.
- Keep dependencies still required by real Android Host adapters or unrelated consumers; move them to the correct adapter module instead of deleting blindly.
- Update `settings.gradle.kts`, version catalog and consumer rules only when module graph changes.
- Remove old manifest/resources only after full resource and manifest merge reference checks.
- Update docs, module README and source map; no docs should imply old APIs are still supported.

### 6.3 Phase 9 acceptance

- Repository-wide search for old types and entry points yields zero production references.
- Every remaining textual occurrence is documentation/history or a narrowly documented external contract exemption.
- No old adapter/facade/bridge module remains.
- Android dependency graph no longer pulls legacy Navigation/Sora/UI dependencies through Core unless a real host owns them.
- Debug/Release app builds, R8/minified build and runtime smoke flows pass.
- Resource/manifest references are clean; no dead XML/layout/menu resources remain.
- Migration behavior is preserved across editor, file, project, terminal, build, debugger, Git, designer, preview, AI and extensions.

## 7. Phase 10 — Hardening

### Objective

Establish reproducible correctness, recovery, memory and performance evidence across realistic multi-session IDE workloads. No performance improvement claim without a measured baseline and comparable measurement.

### 7.1 Work packages

**P10-A — Reproducible baseline**
- Fix commit, Gradle/JDK/AGP/Kotlin/Compose versions, device model/API, build variant and test dataset.
- Capture warm/cold startup and baseline registry/tree/dispatch/navigation/render timings.
- Record existing CI failures separately from product regressions.

**P10-B — Registry/Provider/Tree stress**
- 100/500/1,000/5,000 Actions; 1/10/50/100 Providers; 100/1,000 nodes; 1/3/5 nesting depth.
- Concurrent register/query/unregister/replace, repeated Provider load/unload, dynamic pagination and cache churn.
- Verify deterministic snapshots, no lost updates, no stale lease cleanup and bounded memory.

**P10-C — Execution/task stress**
- 1/8/32/64 concurrent tasks; DROP/JOIN/REPLACE/QUEUE/PARALLEL.
- Cancellation at queue wait, execution start, progress, owner close, Provider unload and timeout.
- Measure queue fairness, cancellation latency, rejection rate, task retention and exception isolation.
- Define explicit persistence policy: which task types are cancelled, reattached or restarted after process death. Never restore an arbitrary in-flight coroutine.

**P10-D — Navigation recovery**
- 1/10/50 back-stack entries, multiple HostIds, same destination multi-instance, typed arguments, result return, restore and rollback failure.
- Activity recreation, process death, Fragment recreation, Compose entry removal and predictive Back.
- Verify ViewModelStore/task/subscription cleanup and no duplicate destination instances.

**P10-E — Compose/UI performance**
- Recomposition counts and frame time for large Action trees and high-frequency state updates.
- Toolbar/menu/palette rendering at 100/1,000/5,000 actions with bounded visible results.
- Profile allocations, retained heap, jank and main-thread time.
- Verify animation interruption, reduced motion and no pointer-event object churn.

**P10-F — Memory and lifecycle**
- Repeated open/close of Project, Editor Session, Host, Provider and modal surfaces.
- Heap snapshots and retained-path analysis for Activity, Fragment, View, Context, EditorSession, listener, coroutine scope and snapshots.
- Confirm owner close and Provider unregister release all subscriptions and tasks.

**P10-G — Device and accessibility matrix**
- Minimum supported API and current API.
- Low-memory/low-core device, mainstream phone, tablet/foldable, landscape/split-screen.
- Font scale, RTL, high contrast, TalkBack, Switch Access, keyboard, D-pad, mouse and IME.
- No haptic hardware and haptic disabled; reduced-motion enabled.
- Offline, permission denial, storage unavailable and external destination missing.

### 7.2 Metrics and reporting

Record p50/p95/p99 latency, allocation count/bytes, peak and retained heap, cache hit ratio, main-thread time, frame time/jank, recomposition count, queue wait, cancellation latency, restore success rate, failure rate and provider unload latency.

The current roadmap's stress scales remain the starting workload, not a claimed user profile. Define thresholds only after baseline collection; report device/build conditions and run count.

### 7.3 Phase 10 acceptance

- All Phase 5/7/8/9 correctness gates already pass.
- No unbounded registry, tree, task, event, menu or cache growth.
- No lifecycle leaks across repeated owner creation/disposal.
- Navigation and task recovery behavior is explicit and deterministic.
- Performance regression thresholds are measured and enforced in CI where practical.
- Accessibility and device matrix has recorded outcomes, not only source-level assertions.
- Every failure has reproduction data and a root cause; no blanket flaky-test suppression.

## 8. Dependency graph and sequencing

```text
Interaction Design System + source maps
             |
Phase 5 Host contracts already in Core
             |
Phase 5 Android / Compose Hosts
             |
Phase 7 Renderer host integration + interaction upgrade
             |
Phase 8 Editor Provider + live Editor Compose host
             |
Phase 8 File / Project / Build / Terminal / Debugger / Git / Designer / AI / Extensions
             |
Phase 9 direct caller migration and legacy deletion
             |
Phase 10 stress / recovery / memory / performance / device hardening
```

Phase 5 Core contracts and Phase 7 existing component source can be audited in parallel, but actual host-dependent renderer acceptance waits for Phase 5. Phase 8 Editor host work depends on the editor runtime integration and Phase 7 invocation/surface contract. Phase 9 deletion depends on Phase 8 caller migration. Phase 10 final hardening depends on all previous phases, although baseline instrumentation planning can be prepared earlier.

## 9. File batch policy

- 5–50 meaningful production/documentation/config files per implementation batch.
- Keep a batch within one dependency slice; do not mix unrelated domains to reach a count.
- Each batch lists created/modified/deleted files and why each is necessary.
- Never add files solely to satisfy the count.
- If a critical fix is smaller than five files (e.g. workflow hotfix), treat it as an explicitly authorized exception and do not pad it.
- Test source is a later planned workstream; do not start test-source implementation until all requested source maps and plans are completed.

## 10. Workflow/build handling

The current `.github/workflows/actions-core-validation.yml` uses `ZEROSTUDIO_SKIP_NYX=true`, runs Core JVM cleanTest/test/check, then assembles Compose and compiles Android test Kotlin sources. It does **not** execute instrumentation tests. A workflow failure may be fixed independently during planning, but distinguish:
- workflow YAML/action setup failure,
- dependency resolution failure,
- production Kotlin compilation failure,
- test-source compilation failure,
- test execution failure,
- device/runtime failure.

Never label a phase accepted from a workflow that only compiled instrumentation sources.

## 11. Final release gates

A phase is accepted only when:
- production API and module boundaries match the architecture;
- source maps and roadmap match current main;
- affected production modules compile;
- relevant unit/integration/UI/device checks execute and pass;
- full caller inventory is reviewed;
- lifecycle, concurrency, cancellation and ownership behavior is explicit;
- no old API bridge was introduced;
- accessibility, responsive behavior and error paths are evidenced;
- performance claims have reproducible benchmark/profiler output.


## 2026-12-15 implementation delta — Phase 8 Editor Runtime adapters

This dated section supersedes the earlier blocker statement in §2.2 for the current source tree. It records source implementation only; exact-head compilation and runtime acceptance remain pending.

### Production files added or changed

| Path | Change | Responsibility / safety boundary |
|---|---|---|
| `editor-core/editor-runtime/build.gradle.kts` | Added public dependency on `:core:actions:core` | Makes the ActionRuntime and provider contracts used by the public runtime composition root available to this module and downstream hosts. |
| `.../actions/EditorActionRuntime.kt` | Replaced the incomplete registration setup | Registers both EditorSelection and EditorTextClipboard providers; requires application Context for the Android clipboard adapter; invalidates per-session Action state on detach; retains deterministic provider/runtime close ordering. |
| `.../actions/EditorActionContextFactory.kt` | New | Captures immutable document identity/version/length/line count, read-only state, language ID and primary cursor endpoints from one version-consistent snapshot; closes the snapshot lease before returning. |
| `.../actions/EditorSessionSelectionGateway.kt` | New | Resolves the live session on every call; rejects stale session/document/selection context; uses stable cursor identity and UTF-8 byte offsets for Select All/Clear Selection; preserves multi-cursor identities. |
| `.../actions/EditorSessionClipboardGateway.kt` | New | Android clipboard boundary; Copy/Cut/Paste use bounded document snapshot reads, revision-fenced edit transactions, explicit 4 MiB clipboard limit, and typed failure results. |

### Explicit behavior

- No editor text is stored in ActionContext or ActionDefinition.
- No Activity/View/Compose reference is retained by Core or provider definitions.
- Clipboard selection text is read in bounded chunks (128 KiB per read) and never silently truncated. Selections above 4 MiB are rejected with an explicit failure.
- Cut publishes clipboard content before attempting the version-bound deletion; if the document transaction conflicts or fails, the document remains unchanged and the clipboard still contains the copied text.
- Paste and Cut use the authoritative EditorDocument transaction path and do not introduce a second undo/history implementation.
- Contexts include the primary cursor endpoints even when collapsed, so stale caret/selection actions can be rejected rather than applying to a newer cursor location.

### Remaining Phase 8 work

- Expose ActionTree resolution and ActionInvoker dispatch through an actual Compose Editor Host binding; this increment does not claim that a visible editor page consumes the snapshots.
- Add providers for undo/redo, cursor/line operations, search, language/LSP, file tree, project, build, terminal, Git and other domains only after each domain gateway and owner lifecycle are identified.
- Keep provider registrations scoped to the owning EditorActionRuntime; project/application providers require their own owner and teardown.
- Phase 8 remains IN PROGRESS until live host registration, snapshot collection, invocation, cancellation, stale-context rejection and domain migration are integrated and validated.

No test source was added or planned in this implementation increment, in accordance with the source-map-first gate.


## 2026-12-15 source-map reconciliation — active Editor Runtime and host dependencies

This addendum supersedes stale descriptions in earlier sections that state the Editor Runtime gateways are absent. Current documentation/source references identify active production adapters in `:editor-core:editor-runtime`:

- `actions/EditorActionRuntime.kt`: registers Selection and Text Clipboard providers; owns provider/runtime lifecycle and session attach/detach.
- `actions/EditorActionContextFactory.kt`: captures immutable, revision-bound editor context from a consistent document snapshot.
- `actions/EditorSessionSelectionGateway.kt`: resolves live session and fences stale context for selection operations.
- `actions/EditorSessionClipboardGateway.kt`: Android clipboard boundary with bounded reads and revision-fenced transactions.

Do not treat these adapters as the complete Phase 8 host integration. The critical next dependency slice is the actual active Compose Editor Host binding: collect ActionTree/ActionState snapshots for the active session and dispatch through a host-owned ActionInvoker, with context supplier, explicit owner, cancellation and detach disposal. Proposed host file names in §5.2 remain conditional on inspection of the active editor-core host structure; do not create speculative or duplicate host abstractions.

### Navigation Host scenario completeness requirements

The Phase 5 file map must retain explicit ownership and behavior for: Activity handoff/result/deep links; existing Fragment NavController/NavGraph integration and recreation; View embedding; Compose full-screen/nested/editor-pane/side-panel/modal destinations; multi-project/multi-editor independent HostId; typed arguments/results; process death and saved-state restore; predictive Back/Escape; permission/target-unavailable failures; duplicate destination policies; host disposal and task/subscription cleanup. Do not introduce a second application Back Stack.

### Phase dependency and source-only gate

1. Finish/reconcile all source maps and plan artifacts (Phase 5 host map, Phase 7 renderer+policy map, Phase 8 domain-provider map, Phase 9 deletion/caller map, Phase 10 measurement/workload map).
2. Implement production source batches in dependency order; every batch changes 5–50 meaningful files, without padding.
3. Only after all maps/plans are complete, author or expand test source. Existing tests may be read as repository evidence but must not be used to bypass this gate.
4. Workflow repair may be performed independently when a concrete Actions workflow failure is identified; record workflow/config, dependency, production compile, test-source compile, test execution and device/runtime failures separately.

### Phase 8 domain migration scenario requirements

For each provider domain, map Action IDs/groups/surfaces, context schema and revision, state evaluator, typed gateway, owner/task policy, permission boundary, concurrency/idempotency, unavailable capability, stale context, offline/network failure, partial success, cancellation/timeout and provider unload. Domains in scope: Editor selection/clipboard/history/cursor/line/search/LSP; file tabs/tree; project and navigation/sidebar; terminal; build; debugger; Git; designer; Markdown/preview; AI; extensions. Android/editor/LSP/Git/project implementations must reside in appropriate integration modules, not JVM Core.

### Phase 9 deletion source map

Before removal, inventory production callers, resources, manifest declarations and Gradle dependencies for ActionItem/ActionData/ActionsRegistry/ActionMenu/ActionStyle/SidebarActionItem/FillMenuParams/OnActionClickListener/EditorActionItem/actionUtils and old DefaultActionsRegistry. Directly migrate each caller; no facade or compatibility bridge. Remove legacy XML/menu/resources/dependencies only after reference counts are zero and active host replacements are verified. Preserve unrelated dependencies with actual consumers.

### Phase 10 evidence map

Measurement source planning must identify reproducible benchmark fixtures and instrumentation ownership for registry/provider/tree, dispatcher/task queue, navigation restore, renderer recomposition/frame performance, retained heap/lifecycle and accessibility/device matrix. Capture baseline before thresholds; record p50/p95/p99, allocations, heap, frame time/jank, cancellation/restore/unload latencies, run count and environment. No threshold or performance claim is invented before baseline data.


## 2026-12-15 Phase 7 — Nested menu directional input and focus transfer

### Source implementation slice

- Extend the existing `ActionSubmenuItem` disclosure row with layout-direction-aware logical forward/reverse key handling. In LTR, Right opens and Left collapses; in RTL, Left opens and Right collapses. Disabled rows and unrelated keys leave event handling to the parent Material/Host input chain.
- Keep expansion ownership in the existing keyed `expandedSubmenus` set inside `ActionDropdownMenu`; no new submenu state machine or Host navigation stack is created.
- Give each submenu branch stable composition identity and parent/child FocusRequester boundaries. On expansion, focus the first eligible visible/interactable child row; when the branch collapses, return focus to its parent disclosure row.
- Child focus target selection skips hidden and disabled actions, respects inherited disabled-group state, and selects an immediate nested submenu disclosure row rather than targeting its uncomposed descendants.

### Boundary / follow-up

- Up/Down traversal remains delegated to Material3 menu focus traversal. Escape/Back and predictive Back arbitration remain Host-owned; outside-click dismissal remains the existing DropdownMenu callback contract.
- This source slice is not device evidence. Test-source work remains gated until source maps/plans are complete and reconciled; Phase 7 remains unaccepted.

 
### Focus-target identity correction

The focus handoff now reuses the incoming parent branch's FocusRequester when the first child target is itself a nested submenu disclosure. That same requester is attached to the nested disclosure row, so the parent branch can focus it and the nested branch can restore to it on collapse. The branch still creates its own requester unconditionally for local hook-order stability.

## 2026-12-15 — Nested submenu focus target coverage correction

A focused source audit found that `ActionDropdownMenu` assigned the child `FocusRequester` only to ordinary `ActionMenuItem` rows. When the first interactable submenu child used `CHECKBOX_MENU_ITEM`, `RADIO_MENU_ITEM`, or `SWITCH_MENU_ITEM`, the focus target was computed but its requester was not attached, so opening the submenu could fail to move focus to that row. The production renderer now passes the same `focusModifier` into all three specialized menu-item renderers. The existing toggle semantics, state ownership, dispatch callback and selection state are unchanged. This closes a concrete renderer-local focus handoff gap; it does not complete menu keyboard traversal, Escape/Back dismissal arbitration, host focus return or Phase 7 acceptance. No test source was added under the source-map-first gate; exact-head CI evidence is still required.


## 2026-12-15 — Compose Context Menu focusGroup CI correction

The exact PR HEAD `9b48116f87fd1e08da0717d3933f16333b62845f` Actions Core Validation run `49436637085` passed isolated Core JVM verification but failed Compose renderer compilation because `ActionContextMenu.kt` imported `focusGroup` from `androidx.compose.ui.focus`. The API belongs to `androidx.compose.foundation`; the production source import is corrected accordingly. This is a compile-only API-package correction; the Context Menu still delegates pointer-coordinate conversion and trigger ownership to its host, and this change does not claim right-click/long-press integration or full keyboard dismissal behavior.

The same exact-head CI wave also exposed independent non-Actions failures: Editor Renderer has a `FoldingState` constructor mismatch; Editor Core/Flow Event validation fails in its own compilation path; APK build fails on unresolved `DocumentCursor` in the document engine. Those are recorded as separate migration/build blockers and are not masked by this Actions fix. No test source was added or modified. A new exact-head validation run is required before claiming the import correction compiles.



## 2026-12-15 — Compose focusGroup import audit correction

A branch-local audit after the Context Menu import fix found two additional incorrect/duplicate imports of `focusGroup`:

- `compose/components/ActionDropdownMenu.kt` imported `androidx.compose.ui.focus.focusGroup` without the Foundation import.
- `compose/components/ActionToolbar.kt` imported both `androidx.compose.foundation.focusGroup` and the invalid `androidx.compose.ui.focus.focusGroup` symbol.

Both invalid UI-focus imports have been removed. The `Modifier.focusGroup()` calls remain and resolve through `androidx.compose.foundation.focusGroup`. `ActionContextMenu.kt` already uses the Foundation package. This correction changes imports only; it does not alter menu focus traversal, focus restoration, pointer-trigger ownership, or host Back handling. The exact current PR head's Actions Core Validation was still running at audit time, so the fix requires a new exact-head workflow result before compile success can be claimed. No test source was added under the source-map-first gate.


## 2026-12-15 implementation delta — Phase 7 foundational button semantics

The active implementation file is `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/components/ActionButton.kt`.

- Both FilledTonal ActionButton and IconButton share a renderer-local semantic mapping based on `ActionDefinition.presentationKind`.
- Checkbox, radio and switch definitions expose their corresponding accessibility roles and state properties; ordinary command/button definitions remain Button semantics even if a snapshot carries a checked bit.
- Busy status uses `ActionState.isBusy`; disabled-reason text is exposed only when the control is not busy and the host has supplied a reason.
- IconButton's 48dp minimum target remains independent from presentation token overrides.

This implementation is limited to accessibility semantics. It does not change Core state, Provider/Handler execution, navigation ownership or haptic policy. Phase 7 remains IN PROGRESS; test-source development remains blocked by the source-map/plan completion gate.


## 2026-12-15 implementation delta — Phase 7 navigation selection feedback

Production files updated:
- `compose/components/ActionNavigationBar.kt`
- `compose/components/ActionNavigationRail.kt`
- `compose/components/ActionNavigationDrawer.kt`
- `compose/components/ActionListItem.kt`

Navigation Bar/Rail/Drawer now emit the shared Compose `SEGMENT_TICK` only for enabled, not-yet-selected destination activation. Repeated activation of the current destination remains silent. The nullable haptic provider preserves silent behavior outside ActionTheme. Destination mutation, navigation dispatch and terminal result feedback remain host-owned.

ActionListItem removes a duplicate import and exposes the selected semantic property for checked non-toggle rows without overriding checkbox/radio/switch role mappings. This is a renderer-level interaction correction only. Phase 7 remains IN PROGRESS; no tests were added or modified.


## 2026-12-15 — Exact-HEAD Compose renderer compile regression correction

The exact PR HEAD `64a29fe70470ff7b1b9ce0250a6d35d4d92ae4fc` Actions Core Validation run `49442192081` failed in `:core:actions:compose:compileDebugKotlin`. The compiler identified a repeated import-package regression: `Modifier.focusGroup()` belongs to `androidx.compose.foundation.focusGroup`, not `androidx.compose.ui.focus.focusGroup`. The current-HEAD source audit found the wrong import in Adaptive Toolbar, Navigation Bar, Navigation Drawer, Navigation Rail and Navigation Tabs, plus a missing Foundation import in Dropdown Menu. This supersedes the earlier branch-local import-cleanup note, which did not describe the exact current source state.

The same compile log found a separate `ActionTheme.kt` overload defect: the implementation overload referenced `progressStyle` and `feedbackColors` without declaring them, and created an Action haptic adapter without providing it through `LocalActionHapticFeedback`. The correction preserves the original three-parameter/trailing-lambda call surface, forwards progress/feedback overrides through the configurable overload, publishes the resolved reduced-motion value, and provides the single remembered haptic adapter to descendants.

These changes repair concrete Compose source compilation and policy propagation defects. They do not claim Phase 7 acceptance or resolve independent Flow Event, Editor Renderer or APK build failures. No test source was changed under the source-map-first gate; exact-HEAD CI must re-run before compilation can be marked verified.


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


## 2026-12-15 Phase 7 — Dialog picker semantics and destructive confirmation consistency

### Production source changes

- `compose/components/ActionDialogPicker.kt`: replace generic row click semantics with single-choice `selectableGroup/selectable(Role.RadioButton)` and multi-choice `toggleable(Role.Checkbox)`; preserve stable option keys and controlled host state. Enforce the maximum-selection boundary by disabling only new selections at capacity while keeping selected entries available for deselection. Suppress repeated single-choice callbacks and haptics; emit SegmentTick or ToggleOn/ToggleOff only for actual selection-set changes.
- `compose/components/ActionDestructiveConfirmationDialog.kt`: replace the local Material circular spinner with the shared Action progress renderer so reduced-motion policy applies; emit Confirm only for an enabled, non-busy confirmation intent, then forward the host callback. The dialog still does not own the destructive task or infer its terminal result.

### Ownership and acceptance boundary

- Option filtering, selected IDs, commit, persistence and domain validation remain host-owned.
- Dialog visibility, busy/error publication, operation lifecycle and terminal Confirm/Reject feedback remain host-owned.
- The component's confirmation haptic represents the user's explicit confirmation intent, not successful completion. Hosts must not emit a duplicate haptic for the same confirmation event.
- No test source was added or modified. This is a production renderer increment, not Phase 7 acceptance; current-head CI and later device/accessibility evidence remain required.


## 2026-12-15 Phase 7 — Segmented control and command palette correctness

- `compose/components/ActionSegmentedControl.kt`: derive the selected ActionId from the exactly-one-checked host snapshot; emit SegmentTick from the published selected-ID transition only. Do not emit from the click callback because dispatch can be rejected or fail. Re-activating the selected segment is a no-op and does not dispatch. This keeps visual selection, accessibility selected state and haptic state aligned with the authoritative host snapshot.
- `compose/components/ActionCommandPalette.kt`: cap the user query at 512 characters before local filtering; keep the existing maximum result bound and immutable-snapshot search. IME Search dispatches the currently keyboard-selected interactable row, identical to Enter semantics; Clear resets both query and keyboard selection.
- Host still owns the resolved snapshot, query persistence policy (if any), selected result navigation, dispatch and operation result. The renderer only owns ephemeral query/keyboard selection while the palette is open.
- No tests were added or modified. This is a Phase 7 production correction, not acceptance.


## 2026-12-15 Phase 7 — Accessible adjustable split-pane divider

- Production file: `core/actions/compose/.../components/ActionSplitPane.kt`.
- The divider keeps a 1dp default visual separator while exposing a 48dp minimum interactive hit region on the active axis. The visual separator is centered inside that region and uses Material 3 OutlineVariant.
- Pointer drag, keyboard and accessibility adjustment share the same bounded ratio interval `minimumPaneFraction..(1-minimumPaneFraction)`. Keyboard supports axis-specific arrows and maps horizontal arrows to logical direction under RTL; KeyUp and unrelated keys are not consumed.
- Semantics expose focusable adjustable-control semantics (without an unsupported Slider role), host-overridable localized content/state descriptions, ProgressBarRangeInfo and setProgress. The host remains authoritative for ratio publication and persistence; the renderer does not keep a second ratio state.
- Drag callback reads the latest ratio, measured axis size, minimum fraction and host callback to avoid stale values during a long gesture.
- This closes a concrete interaction gap, not Phase 7 acceptance. No tests were added or modified; current-head compile and later accessibility/device evidence are still required.
The drag implementation captures the host ratio at gesture start and accumulates all pointer deltas against that baseline, avoiding lost deltas when several pointer events arrive before recomposition. This accumulator is gesture-local bookkeeping, not a second published ratio store.

## Exact-head CI correction — 2026-12-15

Actions Core Validation #1280 on HEAD `202e69af0d1a129671eccac3910a619758f6813f` exposed two production renderer compile errors: Foundation `selectable` expects a zero-argument activation callback (fixed in `ActionDialogPicker.kt`, now passes the inverse of the host-published selected state), and the Compose semantics Role enum in this dependency does not provide `Role.Slider` (removed from `ActionSplitPane.kt`; its focusable node retains `ProgressBarRangeInfo`, state description and `setProgress` adjustment semantics). These corrections are committed on the same PR branch; a fresh exact-head Actions Core validation is required. Flow Event/Editor Core and Renderer failures from that run remain separate unrelated compile/test blockers and are not changed in this Actions batch. No CI pass is claimed.


## Batch — selection-state semantic haptics (2026-12-16)

### Production source slice
- Add `compose/interaction/ActionSelectionHaptics.kt` as a reusable transition observer bound to an identity and host-published selected state.
- Update `ActionChip.kt`, `ActionMenuItem.kt`, `ActionButton.kt`, `ActionListItem.kt`, and `ActionNavigationTabs.kt` to invoke the helper for their appropriate selection contract.
- Initial render and identity baseline are silent; only actual selection state changes produce semantic ToggleOn/ToggleOff or SegmentTick. Clicks themselves do not infer accepted outcomes.

### Validation boundary
- Existing CI evidence at PR head `dfbbe23453c50ec115730866f531ba7544cb0f2c` currently fails in surrounding Editor Runtime / Flow Event / Editor Presentation compilation and dynamic Gson metadata resolution in APK build. No component verification or phase acceptance is claimed for this source batch.
- Test-source work remains deferred until the full source maps and plans are complete.
