# Actions Desktop Menu Bar

The desktop menu bar is a presentation surface over the existing Actions Core tree and runtime.
It does not define a second action registry, handler system, or execution lifecycle.

## Contracts

- Each top-level menu is an independent `ActionMenuBarMenuDefinition`.
- Menu contents are canonical `ActionTreeDefinition` values.
- `ActionMenuBarRegistry` aggregates independent feature-owned contributions.
- Registration handles remove only the contribution that created them.
- Ordering is deterministic by explicit order and then registration sequence.
- Definitions contain no Composable lambdas, Activity references, callbacks or runtime objects.
- `ActionMenuBarMenuScope` and `actionMenuBarMenu` provide a recursive DSL over the existing
  ActionTree node model; no parallel action or submenu node hierarchy is introduced.
- Compose-only auxiliary entries provide text, status, editable text fields and custom content
  without adding UI callbacks or Composable values to Actions Core.

## Presentation contract

Each menu can override `ActionMenuBarStyle`; otherwise the host-level style is inherited.
The style controls trigger spacing, minimum height, typography and colors, popup width bounds,
maximum height, corner radius, elevation, content padding, item sizing and icon metrics. Null
colors and text styles inherit from Material 3. The compact Editor App profile uses a fixed
292 dp popup width (248–320 dp bounds), a 440 dp maximum height, 48 dp menu rows and a 30 dp
trigger height. Long menus scroll inside the popup instead of expanding beyond the available
viewport. Root menus remain anchored below their trigger and are clamped to the available window;
child menus retain independent cascading placement and flip at the window edge.

These values are defaults, not global hard-coded component constants: a host can provide a
different profile and an individual menu can override it without changing other menu providers.

## Runtime boundary

`ActionMenuBarHost` observes the registry and creates one existing `ComposeActionHost` binding
per registered menu tree. Resolved snapshots feed the renderer and selected actions are dispatched
through the host scope with `ActionSource.MENU`. The host component does not own or close the
application's `ActionRuntime` or `ActionTaskOwner`, and it never calls business handlers directly.

## Cascading behavior

`ActionMenuBar` uses independently anchored root and child Popups. Parent popups remain mounted
while child popups are open. The interaction state tracks a recursive submenu path, sibling hover
replaces only the active descendant branch, Back/Escape closes the deepest branch first, and child
placement flips to the opposite side when the preferred side does not fit. Root popup placement is
below its menu-bar trigger and clamped to the window. Placement respects LTR/RTL.

The existing `ActionMenuTemplateKind.NESTED` remains a drill-down template and is not reused as
the desktop cascade implementation.

## Contribution lifecycle

Each feature implements its own `ActionMenuBarMenuProvider` and mounts
`RegisterActionMenuBarProvider` in its owning composition scope. The returned registration handle
is closed automatically when that scope ends. This avoids central menu registration in an Activity.

## Status

Implemented: immutable menu contribution model, thread-safe registry, recursive ActionTree DSL,
feature-owned provider lifecycle contract, registry-backed `ActionMenuBarHost`, action dispatch
through `ComposeActionHost`, cascading menu renderer, root/child popup placement, RTL-aware
positioning, hover-based submenu activation, root-menu keyboard activation and horizontal navigation, Up/Down focus traversal in root and child
popups, child submenu keyboard activation and reverse navigation, automatic focus entry into opened root/child popups, focus restoration to closed submenu/root triggers,
Back/Escape path handling, and text/status/text-field/custom Compose auxiliary entries. The Editor
Edit menu is the first feature-owned contribution and reuses canonical Editor Action IDs. The
existing history, selection and clipboard handlers now declare dropdown-menu surface support.
Registry, DSL, state, popup-position, provider, root/child vertical focus traversal and initial UI instrumentation tests are present.

Pending: File/View/Navigate/Code/Build/Run/Git/Tools feature providers, editor-app migration, and
end-to-end CI verification. The current Editor app
prototype hosts Sora directly and does not yet expose an EditorSession to the existing
EditorActionRuntime; migration must wait for that live session binding rather than fabricate a
parallel editor state or runtime.

No compile or instrumentation result is claimed until CI verifies the exact branch head.
