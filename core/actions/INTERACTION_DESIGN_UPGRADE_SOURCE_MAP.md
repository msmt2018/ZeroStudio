# Interaction Design Upgrade — Source File Map

> Baseline: `main` at `0ad73999b72cc0daddccd6ad1e3c84c434491bf8` (2026-12-13).
> Scope is source mapping and implementation planning only. No test source is added in this planning pass.
> `INTERACTION_DESIGN_SYSTEM.md` is the normative interaction contract.

## 1. Existing production source inventory

### Compose renderer — existing files to audit and upgrade, not rewrite wholesale

| Existing path | Responsibility | Upgrade work |
|---|---|---|
| `core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/theme/ActionTheme.kt` | MaterialTheme/token bridge and reduced-motion local | Resolve system animation policy + host override; expose shared haptic policy without making theme own business behavior |
| `.../components/ActionButton.kt` | ActionButton / ActionIconButton | Press/focus/hover/loading semantics, minimum target, exactly-once haptic transitions, no duplicate indication |
| `.../components/ActionListItem.kt` | Material3 action row | Nested click separation, selected/disabled semantics, 48dp target, progress/badge state and supporting text |
| `.../components/ActionToolbar.kt` | Tree-to-toolbar projection | Density-aware overflow, keyboard focus order, responsive width and action priority |
| `.../components/ActionDropdownMenu.kt` | Anchored menu | Focus entry/return, keyboard navigation, dismissal and edge/window placement |
| `.../components/ActionContextMenu.kt` | Context menu | Pointer/selection target semantics, right-click and long-press coordination |
| `.../components/ActionSelectionToolbar.kt` / `DispatchedActionSelectionToolbar.kt` | Selection surface and dispatch bridge | Editor selection lifecycle, duplicate dispatch prevention, accessibility and keyboard path |
| `.../components/ActionNavigationBar.kt`, `ActionNavigationRail.kt`, `ActionNavigationDrawer.kt` | Navigation renderers | Responsive mode supplied by host, selection semantics, focus and Back integration |
| `.../components/ActionBottomSheet.kt`, `ActionDialog.kt` | Modal surfaces | Hoisted state, restore/dismiss contract, predictive Back, focus restoration |
| `.../components/ActionCommandPalette.kt` | Searchable action surface | IME, keyboard focus, query/result accessibility, empty/error/loading state |
| `.../components/ActionProgressIndicator.kt`, `ActionTooltip.kt` | Progress and tooltip | Progress semantics, tooltip trigger/focus rules and reduced motion |
| `.../keyboard/ActionShortcutHandler.kt`, `ActionShortcutInvoker.kt`, `AndroidShortcutKeyMapper.kt` | Shortcut capture and mapping | Focus-host lifecycle, Escape/Back precedence, action dispatch bridge and key-repeat handling |
| `.../catalog/ActionComponentCatalog.kt`, `ActionTemplateCatalog.kt`, `ActionTemplateDefinition.kt`, `MaterialComponentCatalog.kt`, `MaterialComponentVersion.kt` | Component/template metadata | Reconcile every catalog entry with real implementation, artifact/version and validation status |
| `.../templates/menu/*.kt` | Standard, grouped, checkbox, radio, nested, icon-text and context templates | Enforce common state, focus, keyboard, haptic and accessibility contracts |
| `.../templates/panels/TaskProgressPanel.kt` | Task progress surface | Pending/success/error/cancelled lifecycle and accessible progress |

### Framework-neutral Core — existing token contracts

| Existing path | Responsibility | Upgrade work |
|---|---|---|
| `core/actions/core/src/main/kotlin/com/zerostudio/idea/actions/core/presentation/ActionPresentationTokens.kt` | Color/layout/typography/shape/motion tokens | Reuse and close real-consumer gaps; do not duplicate motion tokens in Compose |
| `.../presentation/ActionPresentationResolver.kt` | Token precedence and resolution | Confirm every exposed field has a renderer consumer |
| `.../model/ActionDefinition.kt`, `.../state/ActionState.kt` | Immutable definition and resolved state | Ensure interaction metadata remains semantic and UI-neutral |
| `.../tree/ActionTreeSnapshot.kt` | Resolved immutable presentation input | Ensure renderer receives all state needed without evaluating handlers |

## 2. Planned production source map

The following are planned paths, not existing files. Create only after the relevant design and dependency review.

### 2.1 Shared Compose interaction policy

```text
core/actions/compose/src/main/kotlin/com/zerostudio/idea/actions/compose/
├── haptics/
│   ├── ActionHapticType.kt
│   ├── ActionHapticPolicy.kt
│   ├── ActionHapticDefaults.kt
│   ├── ActionHapticSettings.kt
│   ├── ActionHapticFeedback.kt
│   └── ActionHapticController.kt        # only if a real shared rate-limit/state owner is needed
├── interaction/
│   ├── ActionInteractionSource.kt       # shared interaction-source policy; avoid wrapping every Material API
│   ├── ActionInteractionSemantics.kt    # reusable semantic helpers, not a parallel semantics framework
│   ├── ActionFocusPolicy.kt             # focus entry/return and traversal contract
│   ├── ActionGesturePolicy.kt           # semantic threshold/end/cancel mapping
│   └── ActionMotionPolicy.kt            # system scale + host override resolver
└── theme/
    └── ActionTheme.kt                   # existing file; upgrade in place
```

### 2.2 Component upgrades

Upgrade the existing component files in place. Add a new component file only when the Material3 catalog confirms a distinct component/API is required.

Planned additional component paths, subject to catalog verification:
- `components/ActionFloatingActionButton.kt`
- `components/ActionSegmentedButton.kt`
- `components/ActionBadge.kt`
- `components/ActionSnackbar.kt`
- `components/ActionCard.kt`
- `components/ActionCarousel.kt`
- `components/ActionTopAppBar.kt`
- `components/ActionScaffold.kt`
- `components/ActionDivider.kt`
- `components/ActionSurface.kt`

These must be actual Action renderers consuming Core definitions/state/tokens. They are not wrappers that merely rename Material3 components.

### 2.3 Documentation and integration files

- `core/actions/INTERACTION_DESIGN_SYSTEM.md` — normative interaction contract.
- `core/actions/INTERACTION_DESIGN_UPGRADE_SOURCE_MAP.md` — this map.
- `core/actions/README.md` — link and scope.
- `core/actions/UNIFIED_ACTION_SYSTEM_SOURCE_MAP.md` — cross-phase source map and status.
- `core/actions/UNIFIED_ACTION_SYSTEM_ROADMAP.md` — phase status and acceptance gates.

## 3. Implementation order and dependency edges

1. Audit every current Compose component and catalog entry against the design contract; classify existing behavior as compliant, partial, missing or contradictory.
2. Close the shared interaction-policy boundary: haptic semantics/settings, motion/reduced-motion resolution, focus and gesture policy.
3. Upgrade foundational controls: ActionButton, ActionIconButton, ActionListItem.
4. Upgrade menus and templates: dropdown, context, selection, grouped, checkbox, radio, nested and icon-text.
5. Upgrade navigation and modal surfaces: bar, rail, drawer, dialog and bottom sheet.
6. Upgrade command palette, progress, tooltip and task panels.
7. Add only catalog-backed missing Material3 component families.
8. Reconcile ActionComponentCatalog and ActionTemplateCatalog so planned metadata is never reported as an implementation.
9. Update source maps and roadmap statuses.

No test-source authoring is part of this planning stage. The later test plan must map each production file to unit, Compose instrumentation, accessibility and device-matrix evidence.

## 4. File-level acceptance requirements

- Every component has a state matrix and a defined owner for mutable UI state.
- Every haptic call is routed through one policy and is guarded against duplicate transitions.
- Every animation uses shared Motion tokens and reduced-motion resolution.
- Every icon-only control has semantic label and at least 48dp touch target.
- No component dispatches an Action more than once for one accepted user gesture.
- Loading does not change control geometry.
- Focus can enter and return from menus/dialogs/sheets.
- RTL, font scale, IME and window-size behavior are explicit.
- No Core source imports Compose/Android UI; no Renderer stores Activity/Fragment/View or Handler instances.


## 5. 2026-12-14 production implementation status

The first production slice is now present on `main`; this is an implementation update, not a Phase 7 acceptance claim.

Implemented source files:

- `compose/haptics/ActionHapticType.kt` — semantic event vocabulary.
- `compose/haptics/ActionHapticSettings.kt` — host/user settings with defensive event-set copying.
- `compose/haptics/ActionHapticPolicy.kt` — centralized event eligibility.
- `compose/haptics/ActionHapticDefaults.kt` — Compose platform haptic mapping.
- `compose/haptics/ActionHapticFeedback.kt` — platform adapter and rate-limited frequent ticks.
- `compose/interaction/ActionMotionPolicy.kt` — host/system motion resolution and Android animator-setting observation.
- `compose/theme/ActionTheme.kt` — provides the policies through CompositionLocal while retaining the original three-parameter source signature.
- `compose/components/ActionNavigationBar.kt` — emits SegmentTick only for a new enabled navigation selection, not for reselecting the checked item.

The policy infrastructure is intentionally not treated as complete component adoption. Remaining consumers must be wired by semantic event: confirmed operation result, rejected result, toggle transition, long press, context menu, gesture threshold/end and discrete slider ticks. Do not add blanket click haptics.

No test source was added in this implementation slice. Android/Compose compilation and workflow validation remain pending; the existence of these files is not validation evidence.


## 6. Incremental renderer adoption and workflow correction (2026-12-14)

The shared haptic/motion policy slice has now begun adoption by existing renderer files. The following in-place upgrades are committed to `main`:

- `components/ActionNavigationBar.kt`: render optional Action badge with Material3 `BadgedBox` in the icon slot. The Material3 `NavigationBarItem` artifact used by this repository does not expose a `badge` parameter; the previous direct parameter caused the Actions Core Validation renderer compile to fail. The implementation is corrected without changing the navigation host ownership contract.
- `components/ActionButton.kt`: both button variants enforce at least 48dp minimum width and height; expose explicit Button role and checked/indeterminate state descriptions.
- `components/ActionListItem.kt`: enforce at least 48dp minimum primary row height and expose checked/partially-checked state descriptions.
- `components/ActionToolbar.kt`: establish a focus group for stable keyboard/D-pad traversal across the horizontally scrollable toolbar.
- `components/ActionDropdownMenu.kt`: expose checkbox/radio semantic state alongside disabled/ancestor-disabled reasons.

These changes are production component adoption, not completion of the full Interaction Design System. Remaining work includes focused state lifecycle and return-focus behavior for menus/dialogs/sheets, pointer/right-click and long-press coordination, adaptive toolbar overflow priority, motion token propagation through actual animated surfaces, and host-integrated success/error haptic events.

Validation status at this documentation update: the previous Actions Core Validation run failed at `ActionNavigationBar.kt:75` because the Material3 `NavigationBarItem` had no `badge` parameter; the fix is committed. A new validation run for the updated HEAD must complete before this slice can be reported as compile-verified. No new test source was added in this pass.


## 7. Navigation, modal and command-palette adoption — 2026-12-14

The next renderer adoption slice is committed on `main`:

- `components/ActionDropdownMenu.kt`: corrected the non-null `SemanticsPropertyReceiver.stateDescription` assignment. Empty semantic descriptions are now omitted rather than assigning null, which was the concrete Kotlin compiler failure in Actions Core Validation #1205.
- `components/ActionNavigationRail.kt`: emits SegmentTick only when an enabled, not-yet-selected navigation item is selected; repeated selection is a no-op.
- `components/ActionNavigationDrawer.kt`: aligns drawer selection with the same transition-only haptic rule and exposes selected/unavailable state descriptions. Ancestor-disabled state remains enforced.
- `components/ActionCommandPalette.kt`: configures the IME Search action to dispatch the first currently interactable result and dismiss; when no enabled result exists, Search is a no-op.
- `components/ActionDialog.kt`: emits Confirm feedback at the explicit confirmation callback boundary, not when the dialog is displayed.

The renderer remains host-driven: these components do not create a navigation stack, mutate ActionState, or take ownership of domain task lifetimes. Focus return, predictive Back, dialog/sheet lifecycle restoration, adaptive layout policy, and real-device accessibility verification remain open work. No test source was added in this slice.


## 2026-12-15 renderer interaction adoption status

The current interaction implementation also includes the following production call-site changes (in addition to the earlier shared haptic/motion policy and foundational controls):

- `components/ActionDropdownMenu.kt`: non-blank semantic state descriptions are assigned without passing nullable values into Compose semantics.
- `components/ActionNavigationRail.kt` and `ActionNavigationDrawer.kt`: selection feedback is emitted only for enabled transitions to a different destination.
- `components/ActionCommandPalette.kt`: IME Search dispatches the first enabled/interactable result and dismisses only after dispatch.
- `components/ActionDialog.kt`: confirmation feedback occurs at the explicit confirm callback boundary.

These are incremental adoption records. The remaining renderer source audit, catalog reconciliation, focus restoration, predictive Back, adaptive window behavior, accessibility and device acceptance remain open.


## 2026-12-15 source-map alignment — interaction adoption follow-through

This addendum aligns the next source-first work slice with the current renderer adoption notes. The shared semantic haptic/motion infrastructure exists, but it is not a blanket-complete policy rollout.

### Production files to continue auditing and upgrading

- `compose/components/ActionButton.kt`: checked semantics currently are applied to ordinary buttons; audit semantic correctness against action kind and ensure toggle semantics are only exposed for genuinely toggleable definitions. IconButton's min target must be normalized to 48dp independently of token overrides.
- `compose/components/ActionListItem.kt`: verify main-row/trailing-action hit-region separation, role and selected/disabled semantics, and font-scale-safe sizing.
- `compose/components/ActionToolbar.kt`: add explicit adaptive overflow priority and preserve deterministic keyboard/D-pad traversal across compact, landscape, tablet, foldable and split-screen windows.
- `compose/components/ActionDropdownMenu.kt`, `ActionContextMenu.kt`, `ActionSelectionToolbar.kt`: coordinate focus entry/return, Escape/Back, right-click/long-press, editor selection lifecycle, and exactly-once invocation.
- `ActionNavigationBar.kt`, `ActionNavigationRail.kt`, `ActionNavigationDrawer.kt`: host-supplied adaptive mode, focus restoration, Back handling, and navigation transition-only semantics/haptics.
- `ActionDialog.kt`, `ActionBottomSheet.kt`: host-owned state restoration, predictive Back, focus return and operation-confirmation boundary.
- `ActionCommandPalette.kt`: keyboard/IME interaction, empty/loading/error results, bounded visible results and context changes.
- `ActionProgressIndicator.kt`, `ActionTooltip.kt`, `templates/panels/TaskProgressPanel.kt`: semantic progress lifecycle and reduced-motion behavior.
- `keyboard/ActionShortcutHandler.kt`, `ActionShortcutInvoker.kt`, `AndroidShortcutKeyMapper.kt`: focused-host lifetime, key-repeat, Escape/Back precedence, and routing through host-owned invoker.
- `catalog/ActionComponentCatalog.kt`, `ActionTemplateCatalog.kt`, `MaterialComponentCatalog.kt`: implementation-vs-planned status must match actual production source; no metadata-only claims.

### Shared policy follow-through

- Existing `haptics/*` and `interaction/ActionMotionPolicy.kt` remain the common policy boundary.
- Planned next policy files: `interaction/ActionFocusPolicy.kt`, `ActionGesturePolicy.kt`, `ActionInteractionSemantics.kt`; create only as real consumers are ready, avoiding a parallel semantics framework.
- Required consumers: toggle transition, accepted/rejected operation result, context-menu opening, long-press threshold, gesture end/cancel, discrete slider tick. No generic click haptic and no pointer-frame feedback.
- Test-source work remains gated until the requested source maps and phase plans are completed and reconciled.


## 2026-12-15 — Nested menu directional keyboard and focus handoff

### Production implementation map

- `compose/components/ActionSubmenuItem.kt`: handles logical forward/reverse directional key presses for submenu disclosure. The logical direction follows the active Compose layout direction (Right/Left in LTR, Left/Right in RTL); unrelated keys and disabled rows are not consumed.
- `compose/components/ActionDropdownMenu.kt`: assigns stable composition identity to submenu branches, locates the first currently interactable child target without changing Action state, transfers focus into the child branch after expansion, and restores focus to the owning submenu row after collapse. Child target discovery respects hidden, disabled and ancestor-disabled actions; it treats a nested submenu row as the next focusable target rather than focusing content that is still collapsed.

This remains a renderer-local focus handoff. It does not install a second Back stack or claim Host-level Escape/Back/predictive Back arbitration. No test source was added under the current source-map-first gate.

 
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


## 2026-12-15 — Foundational button semantic contract correction

### Audited production source
- `compose/components/ActionButton.kt` is the shared implementation for FilledTonal ActionButton and IconButton.
- `ActionDefinition.presentationKind` is the authoritative presentation discriminator; `ActionState.checked/indeterminate` is state data and must not by itself make a command button a toggle.
- `ActionState.isBusy` is the common pending/progress predicate.

### Production implementation
- Both button renderers now use one renderer-local semantics modifier.
- `CHECKBOX_MENU_ITEM` exposes Checkbox role and Off/On/Indeterminate state.
- `RADIO_MENU_ITEM` exposes RadioButton role and selected state.
- `SWITCH_MENU_ITEM` exposes Switch role and Off/On state.
- All other presentation kinds expose Button role, so incidental checked bits do not create false toggle semantics.
- Busy progress text takes precedence over disabled-reason text; disabled controls expose the published disabled reason when present.
- IconButton continues to enforce its independent 48dp minimum target; this is not delegated to presentation-token overrides.

### Remaining scope
This closes only the semantic-role/state mismatch in the two foundational button renderers. It does not add toggle haptics, change action dispatch, infer success/error, or complete font-scale, hover/focus, RTL and device acceptance. Test-source work remains gated until all source maps and plans are complete and reconciled.


## 2026-12-15 — Navigation selection feedback and list-item semantics audit

### Audited production files
- `components/ActionNavigationBar.kt`
- `components/ActionNavigationRail.kt`
- `components/ActionNavigationDrawer.kt`
- `components/ActionListItem.kt`

### Production corrections
- Navigation Bar, Rail and Drawer now consume the existing nullable `LocalActionHapticFeedback` provider and emit `SEGMENT_TICK` only when an enabled destination transitions from unselected to an activation request.
- Re-selecting the already selected destination remains a no-op and emits no haptic.
- Missing ActionTheme/provider remains a silent no-op; navigation ownership and destination-state publication remain host responsibilities.
- ActionListItem removes a duplicate semantics import and exposes `selected` for checked non-toggle button/list presentations, while checkbox/radio/switch roles retain their dedicated semantics.
- No business result haptics were added to click callbacks; asynchronous Confirm/Reject remains owned by the authoritative terminal-result observer.

### Remaining scope
This is a focused navigation/list semantics correction, not completion of the interaction audit. Hover/focus visuals, dynamic type, RTL, keyboard/D-pad traversal, navigation mode adaptation, predictive Back and device acceptance remain open. Test source remains frozen pending completion and reconciliation of all source maps/plans.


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


## 2026-12-15 — Dialog picker selection semantics and destructive confirmation feedback

Production paths:
- `compose/components/ActionDialogPicker.kt`
- `compose/components/ActionDestructiveConfirmationDialog.kt`

The controlled picker now uses Foundation `selectableGroup` + `selectable(Role.RadioButton)` for single selection and `toggleable(Role.Checkbox)` for multiple selection. The row's selection state is therefore exposed as the correct accessibility role/state and participates in keyboard activation, rather than presenting every option as a generic clickable row. The maximum-selection rule disables only additional unselected options; selected options remain operable so they can be deselected. Re-activating the current single-selection option is a no-op: it does not call the host or emit feedback. A real single-selection change emits one `SEGMENT_TICK`; multiple selection emits `TOGGLE_ON` / `TOGGLE_OFF` only when the set changes. The selected-ID set and commit remain host-owned.

The destructive confirmation dialog now routes its local indeterminate busy indicator through the shared `ActionProgressIndicator` using the compact circular presentation, so the system reduced-motion policy is applied consistently. A valid confirm intent emits one semantic `CONFIRM` before forwarding the host callback; disabled/busy confirmation remains blocked. This does not report operation success: terminal operation feedback remains the host's authoritative result-observer responsibility.

This increment does not add test source or claim Phase 7 acceptance. Exact-head Actions Core Validation is still required for the latest commit.


## 2026-12-15 — Segmented selection and command palette input audit

Production paths:
- `compose/components/ActionSegmentedControl.kt`
- `compose/components/ActionCommandPalette.kt`

The segmented control now treats the host-published checked ActionId as the authoritative selected value. It emits `SEGMENT_TICK` only after that selected identity changes, not at pointer dispatch time; this avoids feedback for rejected/no-op actions and prevents the renderer from claiming a state transition before the host publishes it. Clicking the already-selected segment is a no-op and does not dispatch a redundant action. The control remains stateless with respect to selection.

The command palette bounds query input to 512 characters before local filtering, preventing unbounded paste/input from turning a bounded result surface into an unbounded search workload. IME Search now dispatches the currently keyboard-selected interactable result, matching Enter behavior, instead of silently dispatching the first interactable result. Clearing the query also resets the keyboard selection index. Query normalization and filtering remain deterministic over the immutable resolved snapshot.

No test source was added or modified. Phase 7 remains open pending exact-head CI and later accessibility/device evidence.


## 2026-12-15 — Split-pane divider interaction and accessibility

Production path: `compose/components/ActionSplitPane.kt`.

The divider is now a keyboard-focusable adjustable control, not only a pointer draggable strip. Its visual rule remains a thin Material 3 OutlineVariant separator, while the interactive hit region is at least 48dp on the active axis. Horizontal movement respects LTR/RTL logical direction; vertical movement uses Up/Down. Only KeyDown is consumed for recognized axis keys. The semantic node exposes focusable adjustable-control semantics (without an unsupported Slider role), a host-overridable content description and state description, the current bounded range, and the adjustable set-progress action for assistive technology. Pointer drag and semantic/keyboard adjustment all clamp to the same minimum-pane interval.

The current ratio, axis size, minimum fraction and callback are read through updated state in the drag callback, preventing a long-running gesture from applying deltas against stale composition captures. The host remains the source of truth for the ratio and persistence. No test source was added or modified; exact-head compile and accessibility/device verification remain required.
The drag path additionally accumulates pointer deltas from the ratio captured at drag start, so multiple deltas delivered before a host recomposition are not lost by repeatedly applying them to a stale ratio. The accumulator is transient gesture bookkeeping only; the host remains the published state owner.

## Exact-head CI correction — 2026-12-15

Actions Core Validation #1280 on HEAD `202e69af0d1a129671eccac3910a619758f6813f` exposed two production renderer compile errors: Foundation `selectable` expects a zero-argument activation callback (fixed in `ActionDialogPicker.kt`, now passes the inverse of the host-published selected state), and the Compose semantics Role enum in this dependency does not provide `Role.Slider` (removed from `ActionSplitPane.kt`; its focusable node retains `ProgressBarRangeInfo`, state description and `setProgress` adjustment semantics). These corrections are committed on the same PR branch; a fresh exact-head Actions Core validation is required. Flow Event/Editor Core and Renderer failures from that run remain separate unrelated compile/test blockers and are not changed in this Actions batch. No CI pass is claimed.


## 2026-12-15 — Current interaction source-map reconciliation (PR #632)

本节以 PR #632 当前基线 `c704a7874b300f24a29d6025a108ff369f97bd3` 的 Git Tree 与精确 HEAD workflow 为准；前文 2026-12-13 的 main baseline 只保留为历史审计背景，不再作为当前实现状态。

### 已存在且已完成首轮生产升级的文件

| 生产文件 | 当前可确认的行为 | 仍未覆盖的验收面 |
|---|---|---|
| `compose/interaction/ActionHapticFeedback.kt` | Compose-only policy/provider、语义事件映射、终态结果映射、频繁 tick 限频 | 真实 Host 唯一终态观察者接线、设备能力差异与设备验证 |
| `compose/interaction/ActionMotion.kt` | 共享按压 Motion token；Reduced Motion 禁止自定义 pressed scale 动画 | 所有 Material3 内建动画的系统偏好覆盖能力 |
| `compose/theme/ActionTheme.kt` | 主题 token、Reduced Motion 与 haptic provider 下发 | Light/Dark/Dynamic/自定义主题矩阵及窗口级验证 |
| `components/ActionButton.kt` | Button/Toggle presentation kind 语义区分、48dp 触控目标、忙碌状态 | TalkBack/键盘/鼠标/字体缩放的设备验收 |
| `components/ActionListItem.kt`、`ActionChip.kt`、`ActionProgressIndicator.kt` | 共用进度 renderer；Reduced Motion 下不确定进度不伪装成完成态 | 所有列表密度、窄屏与真实无障碍服务验证 |
| `components/ActionNavigationBar.kt`、`ActionNavigationRail.kt`、`ActionNavigationDrawer.kt`、`ActionNavigationTabs.kt` | 已选目标重复激活不重复派发；启用项状态变化才发 SegmentTick | Host 路由、Back/predictive Back、键盘/D-pad 焦点循环与自适应模式 |
| `components/ActionDropdownMenu.kt`、`ActionContextMenu.kt` | 菜单焦点组、嵌套菜单焦点请求器与 toggle item 焦点目标 | 级联弹窗定位、Escape/Back 仲裁、Host focus return 和右键/长按真实触发链 |
| `components/ActionDialogPicker.kt`、`ActionDestructiveConfirmationDialog.kt` | Radio/Checkbox 选择语义、最大选择边界、共享忙碌进度与确认意图反馈 | Dialog owner/lifecycle、终态结果回流与 TalkBack/键盘验收 |
| `components/ActionSegmentedControl.kt`、`ActionCommandPalette.kt` | 由 Host 发布的选中状态驱动触觉；查询长度 512 字符上限；IME Search 使用键盘选中项 | 本地化搜索策略、输入法/硬件键盘/D-pad 完整路径 |
| `components/ActionSplitPane.kt`、`ActionToolbar.kt`、`ActionToolbarLayoutPlanner.kt`、`ActionAdaptiveToolbar.kt` | 分隔条可键盘/语义调整；工具栏过滤与分配使用有界算术 | 多窗口连续 resize、真实窗口尺寸/字体/RTL/触控设备验收 |

### 场景审查必须覆盖的交互组合

- 输入方式：触摸、鼠标左/右键、长按、硬件键盘、D-pad、IME、TalkBack/Switch Access。
- 运行状态：Idle、Pending、Determinate/Indeterminate Progress、Success、Error、Partial、Cancelled、Disabled、Unavailable、Stale。
- 生命周期：重组、配置变更、窗口失焦/恢复、Dialog/Sheet 关闭、Host detach、进程恢复。
- 设备/布局：RTL、fontScale、Light/Dark/Dynamic Color、高对比、窄屏、横屏、平板、折叠屏、多窗口。
- 竞争与重复：快速双击、重复选中、两个 Host 同时呈现、ActionTree revision 改变、Provider unload、任务在关闭窗口后继续或取消。

上述为生产源码审查清单，不是新增测试源码授权。精确 HEAD #49503910179 的 Compose production compile 步骤已成功执行，但 Actions Core job 最终因 Editor Runtime 其他模块的 Kotlin 编译错误失败；因此此表中的“已存在行为”不等于 Phase 7 CI_VERIFIED，更不等于设备验收。


## Implementation follow-up — host-published selection haptics

- Added `compose/interaction/ActionSelectionHaptics.kt` as a single Compose-side transition observer for selection surfaces. It is intentionally silent on first composition, only emits after an authoritative selected value changes, and maps toggle and discrete destination semantics separately.
- Wired the observer into ActionChip, ActionMenuItem, ActionButton, ActionListItem and ActionNavigationTabs. No click callback itself is treated as success; no pointer-move or progress-frame feedback is introduced.
- Source migration remains in progress. Existing split haptic policy namespaces and outcome feedback ownership are still to be reconciled in a subsequent production batch.
