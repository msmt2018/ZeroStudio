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
- Buttons: `ActionButton`, `ActionIconButton`
- Lists: `ActionListItem`
- Surfaces: `ActionToolbar`, `ActionSelectionToolbar`, `ActionDropdownMenu`, `ActionContextMenu`, `ActionNavigationRail`, `ActionCommandPalette`, `ActionDialog`, `ActionConfirmationDialog`, `ActionBottomSheet`

All components consume resolved Core snapshots and remain stateless with respect to business behavior. Host-owned presentation state (expanded, selected navigation destination, sheet state, focus and pointer coordinates) is passed or hoisted explicitly.

## Validation

The Actions Core workflow runs JVM Core tests/checks, assembles this Android library and compiles its Android instrumentation test sources. UI behavior still requires emulator instrumentation and accessibility/device-matrix validation before Phase 7 is accepted.
