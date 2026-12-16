# Actions Compose Renderer

`:core:actions:compose` is the Android/Jetpack Compose Material 3 presentation module for the unified Action system.

## Dependency direction

- `:core:actions:core` owns Action identity, definitions, state, resolved trees, execution, tasks, typed results and navigation contracts.
- `:core:actions:compose` depends on Core and Material 3. Core must never depend on this module.
- `:core:actions` exposes the Compose renderer through its API dependency while legacy callers are migrated.
- Feature modules provide immutable Action snapshots and invoke callbacks; renderer code does not retain business handlers or Activity/Fragment/View instances.

## Runtime ownership

Create `ActionTaskOwner` at a stable Application, Project, Editor Session or navigation-host lifetime. Supply it to `ActionInvoker` and close it when that owner ends. Do not create a task owner for a menu, toolbar, dialog or bottom sheet composition.

`ActionInvoker` receives a domain `ActionContext` supplier, typed parameter factory and explicit execution/concurrency policy resolvers. The renderer does not silently choose a host lifecycle or retain an Android UI object.

## Icons

Implement `ActionIconContent` in the host application. Resolve Core `ActionIcon.Resource`, `Vector`, `IconFont` and `Provider` keys using the host's resource and extension registries. Core stores stable keys only; it does not store Painter, ImageVector, Drawable or Composable lambdas.

## Current component surface

- Theme: `ActionTheme`
- Task feedback: `ActionTaskAggregateSummary` (INLINE/COMPACT/BANNER/CARD/OUTLINED_CARD, LINEAR/CIRCULAR/RING/DOTS, status-count breakdown and determinate/indeterminate aggregate progress), `TaskProgressPanel`, `ActionTaskQueueMenu`
- Message feedback: `ActionMessageCard` and `ActionNotificationCenter` (STACKED/COMPACT/BANNER/INLINE, unread count, host-controlled expansion, per-entry dismiss/action intents)
- Buttons: `ActionButton`, `ActionIconButton`
- Lists and menu rows: `ActionListItem`, `ActionMenuItem`, `ActionCheckboxMenuItem`, `ActionRadioMenuItem`, `ActionSwitchMenuItem`
- Selection controls: `ActionSegmentedControl`, `ActionChip`
- Surfaces: `ActionToolbar`, `ActionSelectionToolbar`, `ActionOverflowMenu`, `ActionDropdownMenu`, `ActionContextMenu`, `ActionNavigationBar`, `ActionNavigationRail`, `ActionNavigationDrawer`, `ActionCommandPalette`, `ActionDialog`, `ActionConfirmationDialog`, `ActionBottomSheet`

All components consume resolved Core snapshots and remain stateless with respect to business behavior. Host-owned presentation state (expanded, selected navigation destination, DrawerState, sheet state, focus and pointer coordinates) is passed or hoisted explicitly. ActionNavigationDrawer supports modal, dismissible and permanent Material 3 layouts; the host selects the mode from its window-size policy and decides whether to close the drawer after navigation.

## Message and notification feedback

- `ActionMessageCard` renders one immutable domain `ActionMessage` with severity-aware Material 3 feedback colors and INLINE/COMPACT/BANNER/CARD treatments.
- `ActionNotificationCenter` renders a host-ordered collection of stable notification entries. It supports STACKED/COMPACT/BANNER/INLINE density, unread-count projection, bounded collapsed presentation, a height-limited virtualized list and host-controlled expand/collapse.
- Dismissal is an ID-based host intent. Per-entry actions are supplied through a Composable slot. The renderer never marks entries read, removes them, sorts them, starts timers, persists them or subscribes to notification streams.
- The host must provide unique stable IDs and an immutable ordering policy. If the list exceeds the visible limit, it must provide the expansion callback; the renderer never silently truncates without an accessible way to reveal the remaining entries.
- `NotificationCenterTemplate` is the canonical `view.message.center` entry point. User-facing labels and localized empty/show-more/show-less copy are supplied by the host.

## Menu templates

The template entry points live under `com.zerostudio.idea.actions.compose.templates.menu`:

- `StandardDropdownMenu`: standard anchored dropdown.
- `GroupedMenu`: grouped sections, headers and normalized separators.
- `CheckboxMenu`: multi-select dropdown with host-owned checked state, optional tri-state Select All, and no automatic dismissal after an item action.
- `RadioMenu`: single-choice dropdown with required `ActionGroupId` boundaries and exactly one checked action per group; independent groups may be selected separately.
- `NestedMenu`: bounded drill-down menu (maximum depth 1–8) with stable NodeId navigation, a Back row, Compose BackHandler and Escape/Back/Backspace support; the host retains action dispatch and dynamic pagination.
- `IconTextMenu`: icon/title menu rows with priority-ordered Core shortcut metadata, platform-specific modifier labels (Android/Windows/Linux/Apple), and shortcut text included in accessibility descriptions. It displays the primary shortcut only; all alternatives remain available on `ActionDefinition.shortcuts`.
- `ContextMenuTemplate`: canonical Editor, File Tree and Tab context-menu variants. Every variant requires `CONTEXT_MENU`; File Tree and Tab additionally require their target surface, so actions cannot leak between unrelated targets. The host owns pointer detection, coordinate conversion, target snapshots and lifecycle.
- `ActionMenuTemplate`: shared dropdown template engine keyed by the canonical template IDs in `MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md`.

Checkbox and radio actions must declare the matching `ActionPresentationKind`. A template rejects visible actions on its target surface that violate its presentation contract. The renderer filters actions by the requested `ActionSurface` and any additional required target surfaces, normalizes hidden/empty tree branches and redundant separators, and caches the normalized projection by immutable snapshot revisions. Selection mutations, dynamic-page loading and Action dispatch remain host responsibilities; templates do not write Action state.

Core shortcut bindings use immutable `Shortcut` sequences and explicit hierarchical `ShortcutScope` ownership. `ShortcutRegistry` rejects overlapping key sequences atomically, exposes immutable snapshots and resolves bindings against the active scope; platform key-event capture and dispatch remain Host responsibilities.

`RadioMenu` validates the complete host-projected selection invariant before rendering. `NestedMenu` supplies a dedicated bounded drill-down navigation surface with Back/Escape behavior; its route state resets on tree/context/registry revisions. Core shortcut definitions are immutable, platform-neutral key sequences with hierarchical scopes; `IconTextMenu` formats the highest-priority alternative without taking ownership of shortcut dispatch or conflict resolution.

## Validation

The Actions Core workflow runs JVM Core tests/checks, assembles this Android library and compiles its Android instrumentation test sources. UI behavior still requires emulator instrumentation and accessibility/device-matrix validation before Phase 7 is accepted.


## Action-aware selection controls

- `ActionSwitchMenuItem` is a boolean menu row. It reads `ActionState.checked`, exposes Switch role/toggleable semantics and dispatches through the same host callback as other menu rows. It never mutates the switch value locally.
- `ActionSegmentedControl` renders a single `ActionGroupId` using Material 3 `SingleChoiceSegmentedButtonRow`. It rejects mixed groups, duplicate action/node IDs, and any visible set that does not contain exactly one checked option.
- `ActionChip` renders a Material 3 `FilterChip` from immutable resolved state. It supports checked, disabled, loading, badge and host-resolved icon presentation. Indeterminate state is rejected because FilterChip has binary selection semantics.
- `ActionToolbar` routes CHIP nodes to `ActionChip`. A segmented group must be passed as a whole to `ActionSegmentedControl`; callers must not flatten one single-choice group into independent toolbar buttons.
- The host remains authoritative for selection mutation, task ownership, Action dispatch and snapshot replacement.


Segmented-control validation is intentionally strict: at least two visible options, one shared non-null `ActionGroupId`, unique ActionId/NodeId values, no indeterminate values and exactly one checked option. The component is passed the entire group; callers must not split a single-choice group into independent toolbar actions.


## Nested dropdown menu template

The canonical `ActionMenuTemplateKind.NESTED` entry routes to the dedicated `NestedMenu` drill-down renderer rather than inline-expanding submenu rows inside the parent dropdown. It exposes `maximumDepth` (1–8; default 5), preserves stable `ActionNodeId` navigation paths across a level, resets path state when tree/context/registry revisions change, and provides Back row plus Android Back/Escape/Backspace handling. Leaf rows use the shared `ActionMenuItem` renderer so checked/switch/radio semantics, destructive styling, shortcut labels, badge/loading, icons and disabled reasons remain consistent. Action invocation and dynamic-page requests are forwarded to the host; the menu does not mutate ActionState.


## Adaptive Toolbar overflow

`ActionAdaptiveToolbar` combines the primary `ActionToolbar` with the controlled `ActionOverflowMenu`.
The host supplies each action's complete rendered width through `actionWidth`; this avoids intrinsic
measurement guesses and makes allocation deterministic. Only actions whose definitions declare both
`TOOLBAR` and `OVERFLOW_MENU` are eligible to move. Actions without overflow support remain in the
primary surface, even when that requires horizontal scrolling.

The pure `ActionToolbarLayoutPlanner` reserves the overflow trigger before admitting optional items,
uses descending host-defined priority with source-order tie breaking, rejects duplicate node IDs and
guards integer width overflow. The toolbar retains the original tree/context/registry revisions when
creating presentation-only filtered snapshots. Overflow expansion, action dispatch and dynamic-group
loading remain host-owned. Width callbacks must report the full horizontal footprint, including item
padding; they must not estimate from a title alone.


## Action message, status and progress feedback

- `ActionFeedbackStatus` is renderer vocabulary derived from Action messages or task snapshots; it does not replace Core execution state.
- `ActionFeedbackColors` maps success, warning/partial success, error, information/running and neutral states. Defaults are theme-aware; hosts can override each semantic color.
- `ActionStatusIndicator` supports DOT, BADGE and INLINE. `ActionMessageCard` supports INLINE, COMPACT, BANNER and CARD with host-owned action/dismiss slots.
- `ActionProgressIndicator` supports LINEAR, CIRCULAR, RING and DOTS. Null progress is indeterminate; finite 0..1 is determinate. Circular/ring variants can show a center percentage. DOTS is a compact minimal treatment. All variants retain progress accessibility semantics and support explicit indicator/track colors.
- `ActionTheme` supplies a default menu progress style and optional feedback palette. Action menu items now render ActionState.loading/progress/progressText. LINEAR is placed under the title; other styles use a compact trailing indicator.
- `TaskProgressPanel` reuses the same status/progress renderers and exposes progress style/palette configuration.
- `ActionMessageTemplate` and `ActionStatusTemplate` are reusable state templates. They never own execution, cancellation, retry or persistence.


## Quick Actions surface and template

- `ActionQuickActions` renders the canonical `QUICK_ACTIONS` surface from an immutable `ActionTreeSnapshot`; it does not persist usage history, pin state or ranking.
- The host supplies `ActionQuickActionRanking` with stable node identities for pinned, recent, frequent and suggested buckets. Bucket order is retained; cross-bucket duplicates are assigned to the first bucket in Pinned → Recent → Frequent → Suggested order.
- Stale IDs, hidden actions and actions that do not explicitly target `ActionSurface.QUICK_ACTIONS` are ignored. Disabled ancestor groups/submenus disable their descendants.
- The host owns localized section/empty-state labels, persistence, ranking policy and dispatch. `QuickActionsTemplate` only composes the reusable surface and optional header/footer/empty slots.
- Each section is bounded to 1–20 entries (default 5) to keep the panel predictable and avoid unbounded composition. The component uses the shared `ActionListItem` renderer, including checked/loading/progress/badge semantics.
- At the multi-action-menu batch, the catalog contains 40 templates: 21 implemented / 19 planned. Catalog status means implementation and instrumentation source paths exist; it does not mean CI_VERIFIED or device execution.


## Navigation tabs and destination overflow

`ActionNavigationTabs` and `NavigationTabsTemplate` provide fixed and horizontally scrollable Material 3 primary tabs from the resolved `NAVIGATION` Action surface. The renderer requires exactly one checked visible destination when the navigation projection is non-empty; selected state is never duplicated in local UI state. The host owns destination identity, navigation/back-stack changes and restoration.

Set `maximumVisibleTabs` to a bounded value (1–50) to move the remaining destinations into a dropdown overflow menu. The currently selected destination is retained in the tab row even when its original position is beyond the visible limit. Overflow rows preserve tree order, badge state, enabled state and disabled-ancestor propagation. The host receives the original resolved Action node when a destination is chosen.

Use `FIXED` when the destination set is intentionally compact and `SCROLLABLE` when the tab row should retain all configured visible destinations. The overflow menu is a presentation affordance only; it does not register destinations or create a second navigation stack. The `menu.navigation.tabs` template is the canonical wrapper for this component.


## Content-state templates: empty, loading, error, permission, offline and read-only

`ActionContentStatePanel` is the shared renderer for semantic content states. The `ActionEmptyStateTemplate`, `ActionLoadingStateTemplate`, `ActionErrorStateTemplate`, `ActionPermissionStateTemplate`, `ActionOfflineStateTemplate` and `ActionReadOnlyStateTemplate` wrappers define the state-specific public API while sharing the same layout, state badge, progress treatment and action slots.

- Container styles: `INLINE`, `CARD`, `OUTLINED_CARD`.
- Loading progress: indeterminate or finite 0..1 progress, with `LINEAR`, `CIRCULAR`, `RING` and `DOTS` renderers.
- Status feedback uses the shared semantic palette. Hosts can override success, warning, error, info and neutral colors and can provide a localized `stateLabel`.
- Primary/secondary labels and callbacks are an atomic pair. A button cannot be rendered without its host callback.
- Retry, permission request and edit-access request are intents only. The host owns permission APIs, network checks, retry policy, persistence and access-control decisions; the renderer never performs these side effects.
- Optional leading/details/action slots allow host-specific illustrations, diagnostic details and secondary controls without coupling the shared component to an icon or business layer.

The canonical template catalog entries are `view.empty.error`, `view.state.permission`, `view.state.offline` and `view.state.read-only`. The first covers EMPTY/LOADING/ERROR variants; the remaining entries give access/connectivity states explicit discoverable template identities.


## Floating selection toolbar template

`FloatingSelectionToolbarTemplate` composes the existing `ActionSelectionToolbar` above host content in a Material 3 elevated Surface. The host controls visibility, alignment and offset using its selection geometry and window collision policy; the template does not infer pointer coordinates or mutate selection state. It filters actions through the dedicated `SELECTION_TOOLBAR` surface and returns the original resolved Action node to the host callback. The base content remains composed while the selection toolbar is hidden.


## Reusable Action badge, progress, status and submenu rows

- `ActionSubmenuItem` is the shared Material 3 submenu navigation row. It exposes only an open intent; the owning menu retains submenu path, keyboard Back handling, popup placement and dismissal policy. Both `ActionDropdownMenu` and `NestedMenu` delegate submenu-row rendering to this component; maximum-depth restrictions are exposed as disabled-state semantics.
- `ActionBadge` supports text labels, bounded numeric counts (for example `99+`) and accessible dot-only badges. Optional `ActionFeedbackStatus` selects the shared success/warning/error/info/neutral palette; the full count remains available to accessibility even when the visible value is capped.
- `ActionProgressItem` is a long-running Action row. It requires a resolved loading or progress state and supports LINEAR, DOTS, CIRCULAR and RING presentation. The host publishes progress/completion snapshots and owns cancellation; an optional localized cancel callback is shown only during loading. The row never infers success from 100%.
- `ActionStatusItem` presents an explicit host-supplied feedback status beside an Action title and supporting text. It supports DOT/BADGE/INLINE status indicators and optional read-only presentation; it does not create a second task lifecycle or derive status from progress.
- All four components consume resolved immutable Action data or explicit presentation values. They do not retain handlers, modify ActionState or bypass the host dispatch boundary.


## Multi-action command menu

`MultiActionMenu` is the canonical `menu.multi.action` template for workflows that invoke multiple independent commands from one menu session. It reuses the shared ActionDropdownMenu renderer, preserves tree order/group/submenu/dynamic-page behavior and filters by the dropdown surface. `KEEP_OPEN` is the default dispatch policy; `DISMISS_AFTER_ACTION` is available when the host wants conventional one-shot behavior. Each selection is dispatched exactly once to the host. This is not a batch transaction or implicit multi-select operation: sequencing, partial failure, task ownership and state publication remain explicit host/Core responsibilities.


## Command palette template

`CommandPaletteTemplate` is the canonical `menu.command.palette` entry point. It delegates tree projection, search, focus acquisition and command dispatch to `ActionCommandPalette`; it does not own command execution, task lifecycle, shortcut registration or navigation.

- Hosts provide localized search, clear and empty-result labels. Header and footer slots allow application-specific context without coupling the shared component to feature UI.
- Results are bounded to 1–5,000 entries (default 200); search matches title, subtitle, description and keywords against the immutable resolved snapshot.
- Action eligibility and checked/loading/progress/badge state remain projections of the resolved tree. The host receives the original resolved Action node and remains responsible for invoking the unified dispatcher.
- Search is scoped to actions that explicitly target `COMMAND_PALETTE` and opt into command-palette presentation. Results retain their resolved Group/Submenu ancestry and render stable section headings.
- Up/Down navigation skips disabled actions and wraps through interactable results; Enter dispatches only the selected interactable action and Escape dismisses. Keyboard selection scrolls the corresponding row into view.
- Hosts can supply a shortcut-label resolver; shortcuts are rendered as trailing metadata without suppressing the built-in loading indicator.
- The canonical catalog now contains 47 templates: 32 implemented with source/test paths and 15 planned. Navigation Drawer and Navigation Rail now have dedicated canonical template entry points and a shared navigation-surface instrumentation suite. This is source registration only; CI and device verification remain separate gates.


## Action panel template

`ActionPanelTemplate` is the canonical `view.action.panel` entry point. It composes a Material 3 panel surface with a semantic title/subtitle header, optional host-provided header content, an optional resolved Action toolbar, a body slot and an optional footer slot.

- The panel's expanded state is controlled by the host. A collapsed panel retains its header and toolbar while removing body/footer composition.
- Header actions are projected only from the supplied immutable snapshot and only when their definitions support `TOOLBAR`; dispatch returns the original resolved Action node.
- Close and expand/collapse are explicit host callbacks. The panel does not own navigation, task execution, persistence or Action state.
- Snapshot and dispatch callback must be supplied together. Localized labels for expand, collapse and close are host parameters.
- Container/content colors, shape, tonal elevation and body padding can be overridden without bypassing MaterialTheme defaults.

The template and its instrumentation source are registered in the canonical component/template catalogs. Source registration is not CI or device verification.


## Settings category and detail templates

The canonical `view.settings.category` entry is implemented by `ActionSettingsCategory` and `SettingsCategoryTemplate`. It provides host-selected category identity, a two-pane category navigation mode and a single-pane horizontal category selector, supporting text/badges, disabled categories, and a keyed LazyColumn settings list. Empty category content has an explicit host-localizable message.

The canonical `view.settings.detail` entry is implemented by `ActionSettingsDetail` and `SettingsDetailTemplate`. It renders keyed virtualized grouped sections, explanatory text, status labels, validation messages, and header/footer slots. Concrete Switch/Checkbox/Slider/TextField/selector controls are supplied through typed Composable slots; value ownership, persistence, validation state and preference mutation remain host-owned. Both renderers validate unique identities and selected category/configuration at public boundaries. Instrumentation covers category dispatch, single/two-pane layouts, disabled navigation, grouped detail content, validation and empty states.

Catalog count: 46 total (27 implemented / 19 planned). Registration indicates source/test presence only; it is not CI or device verification.


### Properties Inspector template

`view.inspector.properties` is implemented with a virtualized, stable-keyed Material 3 inspector. Host-supplied property projections provide localized labels/values, status and validation copy, and optional editor composable slots. The renderer does not own property persistence, mutation, schema conversion or validation; read-only rows reject activation callbacks and editor slots receive the effective enabled policy.


### Properties Inspector component

The reusable `action.properties-inspector` component is indexed in the component catalog. Its implementation and instrumentation source are registered; catalog status indicates test source present, not that CI or device execution has passed.


### Filter Panel template

`view.filter.panel` provides a controlled Material 3 query field, selectable filter facets, optional advanced-filter slot, result-count label, and explicit Apply/Reset callbacks. The host owns query draft/commit semantics, criteria persistence and result computation. Facet IDs are unique and disabled facets do not emit selection intents.

## Search Results template

The canonical `view.search.results` template is implemented by `ActionSearchResults` and `SearchResultsTemplate`.

- Query text and monotonically increasing query revision are host-controlled. Debounce, query execution, stale-response rejection, cancellation and result production are not performed in composition.
- Results are grouped by stable group IDs and stable result IDs, rendered through a virtualized `LazyColumn`, and bounded by a configurable maximum of 1–5,000 visible entries (default 500).
- The host receives result-selection callbacks. Disabled results are non-interactive; the renderer never dispatches an Action Handler directly.
- Initial, empty, searching, error and result states are distinct. Searching requires an explicit host cancellation callback; An error can be rendered without a retry affordance; retry is shown only when its host callback is supplied..
- Progress presentation reuses the shared LINEAR / CIRCULAR / RING / DOTS vocabulary. Pagination is host-owned and requires an explicit callback; loading-more state disables repeat requests.
- Localized labels, result count, header/footer, empty content, retry, cancellation and pagination remain host inputs.

The template is registered in the canonical Component and Template catalogs with its instrumentation source path. Catalog registration records source/test presence only; CI and device validation remain separate acceptance gates.


## Selection Manager template

The canonical `view.selection.manager` template provides grouped, virtualized multi-selection with a host-published selected-ID set. It supports select-visible, invert-visible and clear-selection operations, a configurable selection limit, selected-count presentation, and an optional host Action slot for batch commands.

Bulk select/invert operations affect only the currently projected selectable rows and preserve selected IDs outside the projection. Clear selection intentionally clears the complete host selection. Disabled and non-selectable rows remain visible but cannot emit selection changes. The renderer never executes a batch operation, owns selection state or invokes Action handlers; the host receives immutable selection snapshots and supplies any batch Action toolbar through the `selectionActions` slot.

The canonical catalog now contains 47 templates: 32 implemented with source/test paths and 15 planned. Registration is source/test evidence only; CI and device verification remain separate gates.


## Command Details template

The canonical `view.command.details` template is implemented by `ActionCommandDetails` and `CommandDetailsTemplate`.

- Presents host-localized command title/description and grouped, stable-keyed detail rows in a bounded virtualized list. A dedicated `parametersContent(enabled)` slot accepts host-owned typed Material3 input controls and receives an explicit enabled policy (disabled by default while queued/running); `emptyContent`, `loadingContent` and `errorContent` override the corresponding state presentation.
- Detail sections and item IDs are validated; item lists are defensively copied. Sensitive values are redacted by default and can be revealed only through an explicit host-controlled parameter.
- The host supplies an immutable `ActionCommandExecutionPresentation` containing status, optional determinate progress, progress copy and explicit run/cancel capabilities. Run is disabled by default and must be opted into with a host callback. Progress is valid only for RUNNING; QUEUED/RUNNING cannot be run again; cancellation is valid only for QUEUED/RUNNING.
- Run and Cancel buttons are rendered only when callbacks are supplied, and enabled only when the corresponding host capability is true. A capability cannot be advertised without its callback.
- RUNNING reuses the shared LINEAR / CIRCULAR / RING / DOTS progress renderer and semantic feedback palette. 100% never implies success; the explicit host status remains authoritative.
- Parameter resolution, validation, execution, cancellation, task ownership, state publication and persistence remain outside the renderer. Header, parameter, details, empty, loading, error and footer slots are presentation-only.
- Instrumentation source covers grouped details, run/cancel intent boundaries, progress/status, redaction and invalid projection contracts. Catalog status is TEST_SOURCE_PRESENT, not CI_VERIFIED.
- Canonical template catalog: 47 total, 32 implemented / 15 planned.

## Standard Form template

The canonical view.form.standard entry is implemented by ActionForm and StandardForm. The renderer accepts stable-ID sections and fields, host-provided Material 3 input slots, required/supporting/validation copy, explicit form validity/enabled state, submit/cancel intents and a host-published submission state. During an active submission it reuses the shared LINEAR/CIRCULAR/RING/DOTS progress renderer and exposes cancellation only when the host supplies a cancellation callback. A full progress fraction does not imply success.

The host owns field values, validation computation, IME/focus policy, submission jobs, cancellation, persistence and the final result state. The form renderer does not create a second state store or execute work. Field and section IDs are validated globally, field slots receive the effective enabled policy, and lazy keys are stable.

Current canonical catalog accounting: 47 templates total, 33 implemented / 14 planned. TEST_SOURCE_PRESENT is source/test registration only; exact-head CI, device, accessibility and visual verification remain separate gates.

## Destructive confirmation template

The canonical `view.confirmation.destructive` template uses `ActionDestructiveConfirmationDialog`. It provides an explicit risk summary, optional exact-phrase challenge, safe initial focus on Cancel, host-owned confirm/dismiss intents, host-published busy/error state and optional details/footer slots. A mismatched phrase disables confirmation. While busy, confirm/cancel and Back/outside dismissal are blocked to prevent duplicate or ambiguous destructive requests.

The component does not execute deletion, overwrite, reset or other destructive work. The host owns authorization, target revalidation, idempotency, execution, cancellation policy, final state publication and dialog visibility. The canonical catalog now contains 47 templates: 34 implemented and 13 planned; the implemented status indicates registered source/test paths, not CI/device acceptance.

## Additional canonical surfaces

The canonical template catalog now includes the full set of 40 menu/view templates. The final six source families are:

- `ToolWindowTemplate` / `ActionToolWindow`: embedded tool-window pane with host-controlled docking-related presentation controls.
- `SideInspectorTemplate` / `ActionSideInspector`: side inspector shell for property/detail content.
- `BottomSheetActionsTemplate` / `ActionBottomSheetActions`: Material3 modal sheet with a resolved Action toolbar.
- `DialogPickerTemplate` / `ActionDialogPicker`: controlled searchable single- and multi-select dialog.
- `SplitPaneTemplate` / `ActionSplitPane`: horizontal/vertical split layout with accessible draggable divider.
- `RecentItemsTemplate` / `ActionRecentItems`: grouped recent/pinned items with explicit host callbacks.

These renderers are projections and intent emitters. Hosts own navigation, docking, selection persistence, ordering, task lifecycle, cancellation and final operation results. The catalog reports `TEST_SOURCE_PRESENT` when instrumentation source is registered; this is not a claim that CI or device tests have passed.

## Task queue menu and aggregate progress

The canonical `menu.task.queue` template is implemented by `TaskQueueMenuTemplate` and `ActionTaskQueueMenu`. It renders a host-controlled Material 3 dropdown with a bounded, stable task projection, aggregate status counts, a shared progress indicator, per-task status/progress, explicit open/cancel intents and an optional clear-terminal-history intent.

- The host supplies immutable `ActionTaskSnapshot` values and owns expansion, task navigation, cancellation and history cleanup. The menu never creates tasks, holds an `ActionTaskOwner`, or invokes an Action handler.
- `ActionTaskAggregate` computes deterministic work-completion progress. Queued work contributes zero; running work contributes its published fraction; terminal work contributes one. If any running task has unknown progress, aggregate progress is indeterminate.
- Failed, partially successful and cancelled tasks remain distinct status counts. A failed task contributes completed work to the aggregate fraction but does not turn the queue into a success state.
- The menu bounds visible rows to 1–100 (default 20), rejects duplicate task IDs and requires explicit callbacks for opening tasks. Cancellation is shown only for queued/running tasks and only when the host provides a callback.
- Progress style can be LINEAR, CIRCULAR, RING or DOTS. Status colors use the shared semantic palette and accept host overrides.

Catalog registration records source and instrumentation paths; it is not CI or device verification.


## Exact-head compile correction follow-up (PR #632)

- The Actions Core Validation run for head `b72dfb21f460952657ada3a66f0728d3d74de21a` reported Compose renderer compile failures in `ActionFeedbackGlyph` (Canvas `drawArc` argument binding) and `ActionTaskQueueMenu` (missing import for the Core `ActionTaskAggregate` model).
- Corrected the drawArc invocation using explicit named parameters and added the required aggregate model import. Instrumentation sources now include coverage for the running glyph and the distinction between 100% work completion and failure outcome.
- The correction is source-level; rerun exact-head CI is required before claiming compilation or test success.


## Exact-head Actions Core Validation follow-up — Kotlin test source syntax

- Run `49156358833` on head `9a454ce85138315110a0a8a512bb6112c1986c6c`: isolated Actions Core JVM verification succeeded; Compose renderer + instrumentation Kotlin compilation failed at `ActionFeedbackMenuItemTest.kt:52` because one test body contained literal `\\n` escape sequences instead of line breaks.
- Rewrote that test as ordinary formatted Kotlin while preserving its semantics assertion for host-published ERROR state (`Failed`) and action title.
- This source correction is committed on the same PR branch. A new exact-head workflow result is required; this record does not claim compilation/test success. Phase 7 remains unaccepted; migration and legacy retirement remain frozen.


## Interaction feedback

See [Interaction Design System](../INTERACTION_DESIGN_SYSTEM.md) for the normative Material 3 visual-state, motion, accessibility, touch-target and semantic haptic contract.

The Compose-only `interaction/ActionHapticFeedback.kt` is the single semantic haptic implementation. `ActionTheme` injects `ActionHapticPolicy` through `ActionHapticProvider` / `LocalActionHapticPolicy` and exposes the same adapter through `LocalActionHapticFeedback`; components must not create a second feedback adapter. `ActionHapticEvent` is the sole semantic event vocabulary, and frequent selection ticks share one monotonic-clock rate limiter (40ms by default). Its `performResult(ActionResult)` helper maps terminal success/failure from the host's single result observer; it deliberately ignores Deferred, Cancelled, navigation and input requests. It intentionally does not vibrate on every Action click. Emit asynchronous Confirm/Reject feedback only from the host's single authoritative result observer; do not duplicate Material/Foundation toggle feedback. Current initial 48dp target enforcement covers ActionButton, ActionIconButton, ActionListItem and ActionChip. `interaction/ActionMotion.kt` supplies shared motion tokens and a restrained pressed-scale modifier used by ActionButton/IconButton. Other controls remain subject to the documented integration and verification gates.

## 2026-12-15 — Compose Context Menu focusGroup CI correction

The exact PR HEAD `9b48116f87fd1e08da0717d3933f16333b62845f` Actions Core Validation run `49436637085` passed isolated Core JVM verification but failed Compose renderer compilation because `ActionContextMenu.kt` imported `focusGroup` from `androidx.compose.ui.focus`. The API belongs to `androidx.compose.foundation`; the production source import is corrected accordingly. This is a compile-only API-package correction; the Context Menu still delegates pointer-coordinate conversion and trigger ownership to its host, and this change does not claim right-click/long-press integration or full keyboard dismissal behavior.

The same exact-head CI wave also exposed independent non-Actions failures: Editor Renderer has a `FoldingState` constructor mismatch; Editor Core/Flow Event validation fails in its own compilation path; APK build fails on unresolved `DocumentCursor` in the document engine. Those are recorded as separate migration/build blockers and are not masked by this Actions fix. No test source was added or modified. A new exact-head validation run is required before claiming the import correction compiles.



## 2026-12-15 — Compose focusGroup import audit correction

A branch-local audit after the Context Menu import fix found two additional incorrect/duplicate imports of `focusGroup`:

- `compose/components/ActionDropdownMenu.kt` imported `androidx.compose.ui.focus.focusGroup` without the Foundation import.
- `compose/components/ActionToolbar.kt` imported both `androidx.compose.foundation.focusGroup` and the invalid `androidx.compose.ui.focus.focusGroup` symbol.

Both invalid UI-focus imports have been removed. The `Modifier.focusGroup()` calls remain and resolve through `androidx.compose.foundation.focusGroup`. `ActionContextMenu.kt` already uses the Foundation package. This correction changes imports only; it does not alter menu focus traversal, focus restoration, pointer-trigger ownership, or host Back handling. The exact current PR head's Actions Core Validation was still running at audit time, so the fix requires a new exact-head workflow result before compile success can be claimed. No test source was added under the source-map-first gate.


## Foundational button accessibility semantics

`ActionButton` and `ActionIconButton` derive accessibility roles from `ActionDefinition.presentationKind`. Checkbox, radio and switch definitions expose the corresponding toggle state; ordinary command actions remain Button semantics regardless of unrelated checked bits in a state snapshot. Busy progress and host-published disabled reasons are surfaced as state descriptions. Icon-only controls retain a minimum 48dp touch target. These semantics do not own or mutate Action state and do not dispatch handlers.


## Dialog selection and destructive confirmation

`ActionDialogPicker` is a controlled Material 3 picker. Single-selection options expose RadioButton selection semantics; multiple-selection options expose Checkbox toggle semantics. The component preserves stable option IDs, supports keyboard activation, disables only additional selections when the configured maximum is reached, and allows selected options to be removed. It emits selection callbacks and semantic haptics only when the selected-ID set actually changes. Query, selected IDs, commit and persistence remain host-owned.

`ActionDestructiveConfirmationDialog` uses the shared Action progress renderer for its compact busy state, inheriting the theme's reduced-motion behavior. A valid explicit confirmation emits Confirm once before the host callback; this is confirmation intent, not operation success. The host owns the destructive task and its terminal result feedback.


### Segmented control and command palette behavior

`ActionSegmentedControl` is controlled by the resolved ActionTree snapshot. Exactly one visible option must be checked. It does not dispatch when the selected option is activated again; SegmentTick is emitted only after the host publishes a different selected ActionId. The renderer never optimistically changes selection.

`ActionCommandPalette` caps query input at 512 characters, bounds result count, and searches only the immutable resolved snapshot. Arrow navigation, Enter and IME Search use the same keyboard-selected interactable result. Clearing the query resets keyboard selection. Dispatch and result handling remain host-owned.


### Split-pane divider interaction

`ActionSplitPane` keeps its divider ratio host-controlled. The divider has a thin visual separator and a 48dp interactive hit region, supports pointer drag, keyboard arrow adjustment and accessibility set-progress, and exposes adjustable progress semantics. Horizontal keyboard direction follows layout direction (LTR/RTL); vertical uses Up/Down. All input paths clamp to the configured minimum pane fraction. Supply localized `dividerContentDescription` and `dividerStateDescription` when using the component in a localized surface.
During pointer drag, deltas accumulate from the ratio captured at gesture start so rapid events between recompositions are not dropped. This is transient gesture bookkeeping; the ratio remains host-controlled.

### Exact-head compile correction (2026-12-15)

The Actions Core Validation #1280 compile exposed an invalid one-parameter Foundation `selectable` callback in `ActionDialogPicker` and an unsupported Compose `Role.Slider` reference in `ActionSplitPane`. Both are corrected in production source. Split-pane divider remains focusable and adjustable through progress range/state and semantic set-progress actions, without assigning a role not supported by this Compose version. Fresh exact-head CI remains pending; no pass is asserted.


## Shared Action tree projection

`compose/tree/ActionTreeProjection.kt` is the shared Compose projection layer for resolved Action trees. `projectActionTree` applies visibility and `ActionSurface` / required-surface filtering, prunes empty groups and submenus, preserves dynamic continuations, and normalizes separators. `flattenActionTree` provides single-level surfaces with inherited ancestor-enabled state and optional group separators. Dropdown/Nested menus and toolbar/navigation surfaces must reuse these projections rather than defining local recursive collectors or normalizers. The projection is immutable: it preserves source Action nodes and never mutates Core state.


## Runnable Showcase and adaptive navigation

- `catalog/ActionShowcaseScreen.kt` exposes `ActionShowcaseScreen` as a standalone Compose harness. It provides searchable Material component metadata, category navigation, live previews for Actions/Menus/Navigation/Selection/Inputs/Communication/Containment/Theme/Interaction, and expandable interactive template previews. Embed it from a sample Activity, Preview host or instrumentation test; it is not coupled to the production app navigation graph.
- `components/ActionAdaptiveNavigationSuite.kt` wraps Material 3 `NavigationSuiteScaffold` and projects the host-published Action navigation snapshot through the shared remembered tree projection. Selection, destinations and back-stack remain host-owned.
- The module explicitly depends on `androidx.compose.material3:material3-adaptive-navigation-suite:1.4.0` through the Version Catalog. `MaterialComponentCatalog` marks the entry implemented only when that separately versioned dependency is supplied; the UI test source is registered as `TEST_SOURCE_PRESENT`, not `CI_VERIFIED`.


### Icon dependency policy

The Compose renderer does not currently reference `androidx.compose.material:material-icons-core` or `material-icons-extended`. Those dependencies are intentionally not added merely to support fallback glyphs. Generic Action renderers accept host-provided `ActionIconContent`; lightweight text/glyph fallbacks remain non-authoritative presentation. Product surfaces should provide vector/image icons through the host when glyph coverage, font fallback or platform consistency matters. Add the icon artifacts only alongside actual `Icons.*` API usage, and prefer `material-icons-core` unless an extended icon is required.

## IDE Command Palette

`components/ActionCommandPalette.kt` renders the resolved `ActionTreeSnapshot` as a modal, searchable IDE command surface. It filters to visible actions that opt into `supportsCommandPalette` and `ActionSurface.COMMAND_PALETTE`, derives hierarchical category paths from Group/Submenu nodes, and displays the primary shortcut using `ActionBadge`. Matching title characters are highlighted; Arrow Up/Down moves the active row, Enter dispatches the selected interactable action, and Escape dismisses the palette. Category and shortcut-scope chips are derived from the current immutable search documents.

Search and ranking are implemented in Core, not in Compose. The palette accepts an `ActionHistory`, optional `ActionSearchEngine`, optional `ActionPinyinInitialsProvider`, and `historyRevision`; increment the revision when the persistent history snapshot changes. The palette emits a resolved Action node only. The Host remains responsible for invocation, recording successful execution history, and context/lifecycle ownership.

For Ctrl+Shift+P, register `ActionCommandPaletteShortcut.register(shortcutRegistry)` and attach `Modifier.actionCommandPaletteShortcut(registrySnapshot, activeScope, onOpen)` to the keyboard focus host. Registration uses the existing conflict-safe shortcut registry and does not replace an existing binding. See [Command Palette and Search](../COMMAND_PALETTE_AND_SEARCH.md) for the scoring model, pinyin integration and host wiring contract.
