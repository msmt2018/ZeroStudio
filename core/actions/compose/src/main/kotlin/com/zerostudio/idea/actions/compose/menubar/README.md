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

A feature provider registers its menu when its owning scope becomes active and closes the returned
`ActionMenuBarRegistration` when that scope ends. The registry itself is owned by the screen or
application composition root and is closed by that owner.

## Status

Implemented: immutable menu contribution model, thread-safe registry, recursive ActionTree DSL,
registry-backed `ActionMenuBarHost`, cascading menu renderer, root/child popup placement,
hover-based submenu activation, Back/Escape path handling, and initial registry/DSL/state/UI
instrumentation tests.

Pending: feature-owned menu provider implementations, all requested auxiliary menu entry
presentation variants (editable text, text/status and custom Compose content), focus restoration
and keyboard-navigation hardening, editor-app migration, and end-to-end CI verification.

No compile or instrumentation result is claimed until CI verifies the exact branch head.
