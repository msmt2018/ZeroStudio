# Actions Desktop Menu Bar

The desktop menu bar is a presentation surface over the existing Actions Core tree and runtime.
It does not define a second action registry, handler system, or execution lifecycle.

## Contracts

- Each top-level menu is an independent `ActionMenuBarMenuDefinition`.
- Menu contents are canonical `ActionTreeDefinition` values.
- `ActionMenuBarRegistry` aggregates independent feature-owned contributions.
- Registration handles remove only the contribution that created them.
- Ordering is deterministic by explicit order and then registration sequence.
- Definitions contain no Activity references, callbacks, runtime objects or business handlers.
- `ActionMenuBarMenuScope` and `actionMenuBarMenu` provide a recursive DSL over the existing
  ActionTree node model; no parallel action or submenu node hierarchy is introduced.
- Compose-only auxiliary entries provide text, status, editable text fields and custom content
  without adding UI callbacks or Composable values to Actions Core.

## Presentation contract

A host supplies one `ActionMenuBarStyle` profile. Each menu can either replace that profile
through `style`, or sparsely override individual tokens through `styleOverride`. Sparse
overrides inherit every unspecified token from the host profile. This avoids requiring a menu
provider to duplicate the entire theme just to change one width, font, or color.

The style contract includes:

### Divider policy

- Use a horizontal divider only when an explicit `ActionTree` separator marks a meaningful boundary between related groups of menu commands. The renderer never inserts a line between every adjacent menu item.
- Keep popup dividers enabled by default so explicit semantic separators are honored. Set `popupDividerEnabled = false` when spacing, headings or item hierarchy already distinguish the groups.
- Do not add vertical lines between every top-level menu by default. Enable `menuBarDividerEnabled` only when the menu bar contains distinct command domains that need a visible boundary; the line is inserted between menu triggers, not around each trigger.
- Do not use dividers as decoration, row borders, or substitutes for adequate spacing and alignment. Avoid a divider when adjacent content is already visually distinct or when it would fragment a short, cohesive command list.
- Both orientations expose thickness, semantic theme color, and independent spacing/insets. `ActionMenuBarStyleOverride` can override these tokens per menu without replacing the host profile.

Material 3 distinguishes horizontal dividers for items in a column from vertical dividers for items in a row. The implementation uses `HorizontalDivider` and `VerticalDivider` rather than the deprecated `Divider` API.

- Menu trigger title typography, text color, selected/idle container colors, padding, height,
  corner radius and spacing.
- Popup width/minimum/maximum width, maximum height, horizontal/vertical content padding,
  surface/content colors, corner radius and elevation.
- Menu item minimum height, horizontal/vertical padding, primary/secondary typography and colors.
- Group heading typography, color and padding; horizontal popup divider visibility, color, thickness, vertical spacing and horizontal inset.
- Optional vertical separators between top-level menu triggers, including independent color, thickness, horizontal spacing and vertical inset.
- Trigger horizontal padding is reduced from the previous 8 dp default to 6.5 dp, and from 7 dp to 5.5 dp in the compact profile (about 19%–21% narrower).
- Icon size and icon-to-label spacing.

Typography is expressed as Compose `TextStyle`, so providers can configure font family, size,
weight, style, letter spacing, line height, decoration and font features without adding Android
Typeface dependencies to Actions Core. Theme colors remain semantic Compose `Color` values and
can inherit Material 3 theme roles when left null.

The compact Editor App profile uses window-relative popup geometry rather than fixed 200+ dp
sizes. Root and cascading popups default to 40% of the current application window width and
height, with a hard 50% maximum on either dimension. The current window container is measured at
composition time, so rotation, split-screen and freeform resizing recalculate the bounds. Explicit
per-menu dimensions are retained only up to the same 50% boundary. The 48 dp minimum interactive
rows/triggers and 16 dp icons remain unchanged. These percentages are responsive fallback policy,
not claimed HTML prototype measurements. Product-specific values must be measured from the
approved HTML/CSS reference before pixel-parity acceptance.

Long menus scroll inside their popup. Root menus remain anchored below their trigger and are
clamped to the available window; child menus retain independent cascading placement and flip at
the window edge. LTR/RTL positioning is supported.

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
positioning, hover-based submenu activation, keyboard activation and navigation, focus traversal
and restoration, Back/Escape handling, auxiliary text/status/text-field/custom Compose entries,
complete host style profiles and sparse per-menu style inheritance.

The Editor App currently contributes only the View, Run and Help commands that have real
registered handlers in its prototype. File, Edit, Navigate, Code, Build, Git and Tools menus must
be connected to real project/editor/build/Git services before being exposed; empty or fake menu
entries are not accepted as completed integration.

No compile or instrumentation result is claimed until CI verifies the exact branch head.
