# Actions Desktop Menu Bar

The desktop menu bar is a presentation surface over the existing Actions Core tree and runtime.
It does not define a second action registry, handler system, or execution lifecycle.

## Contracts

- Each top-level menu is an independent `ActionMenuBarMenuDefinition`.
- The menu's contents are an `ActionTreeDefinition`; action identity, state, visibility,
  enablement, grouping and nested hierarchy stay in Actions Core.
- `ActionMenuBarRegistry` aggregates contributions from feature-owned providers.
- A registration handle removes only the contribution that created it.
- Duplicate menu IDs are rejected. Ordering is deterministic by explicit order and then
  registration sequence.
- Definitions contain no Composable lambdas, Activity references, callbacks or runtime objects.

## Runtime boundary

A rendered menu must be bound to a `ComposeActionHost` using the application's existing
`ActionRuntime`, `ActionTaskOwner` and `ActionContext`. Menu rows dispatch through the host
scope with `ActionSource.MENU`. The menu renderer must not call business handlers directly or
mutate ActionState.

## Menu hierarchy

The menu tree is recursive and has no UI-imposed two- or three-level limit. The desktop cascading
renderer is a separate interaction surface from the existing `ActionMenuTemplateKind.NESTED`
drill-down template. It must keep parent and child popups open while the pointer traverses between
them, support RTL and edge-aware placement, and restore focus when a submenu closes.

## Contribution lifecycle

A feature provider registers its menu when its owning scope becomes active and closes the returned
`ActionMenuBarRegistration` when that scope ends. The registry itself is owned by the screen or
application composition root and is closed by that owner.

## Status

The immutable menu contribution contract and registry are implemented. The menu DSL now builds
canonical `ActionTreeNode` values, including recursive groups and submenus, and the initial DSL
instrumentation tests cover node shape, duplicate identities and revision validation. The
cascading renderer, Action Host integration, editor-app migration, registry lifecycle tests and
complete UI/instrumented test coverage remain pending. No compile or instrumentation result is
claimed until CI verifies the exact branch head.
