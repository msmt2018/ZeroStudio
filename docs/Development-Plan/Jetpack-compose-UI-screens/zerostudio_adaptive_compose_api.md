# ZeroStudio Adaptive Compose API

Shared adaptive layout APIs live in:

`core/common/src/main/java/com/zerostudio/idea/common/compose/adaptive`

The APIs are intended to be reused by Settings, About, Onboarding and future
editor/tooling screens. They use Material 3 adaptive window classes and AndroidX
WindowManager fold features; application screens should not duplicate window
size or hinge detection logic.

## Public API

| API | Purpose |
|---|---|
| `rememberZeroStudioWindowClass()` | Returns Compact, Medium or Expanded width class. |
| `rememberZeroStudioFoldableInfo()` | Observes separating fold features, orientation, posture and hinge bounds. |
| `ZeroStudioAdaptiveContent` | Selects compact, medium or expanded content. |
| `ZeroStudioTwoPaneLayout` | Standard master/detail layout for tablets and expanded windows. |
| `ZeroStudioFoldAwareTwoPaneLayout` | Places master/detail panes on opposite sides of a vertical hinge or above/below a horizontal hinge. |
| `ZeroStudioAdaptiveNavigationScaffold` | Uses bottom navigation on compact windows, a navigation rail on medium windows, a permanent drawer on expanded windows, and hinge-aware navigation on foldables. |
| `ZeroStudioContentWidth` | Centers readable content and constrains its maximum width on large displays. |

## Master/detail example

```kotlin
ZeroStudioFoldAwareTwoPaneLayout(
  masterWidth = 360.dp,
  master = {
    SettingsNavigationPane()
  },
  detail = {
    SettingsDetailPane()
  }
)
```

On an ordinary expanded window this falls back to a conventional horizontal
master/detail layout. On a separating vertical fold it creates left and right
panes with a hinge gutter. On a horizontal fold it creates upper and lower
panes, suitable for tabletop posture.

## Adaptive navigation example

```kotlin
ZeroStudioAdaptiveNavigationScaffold(
  title = title,
  items = navigationItems,
  selectedKey = selectedKey,
  onSelected = onSelect,
  navigationHeader = { SettingsNavigationHeader() }
) { contentPadding ->
  SettingsContent(
    modifier = Modifier.padding(contentPadding)
  )
}
```

## Implementation rules

- Keep window class and fold posture detection in `core/common`.
- Prefer `ZeroStudioAdaptiveNavigationScaffold` for app-level navigation.
- Prefer `ZeroStudioFoldAwareTwoPaneLayout` for master/detail surfaces such as
  About and Personalization.
- Use `ZeroStudioContentWidth` for sequential or reading-oriented screens that
  should remain centered instead of stretching across a tablet.
- Do not position content using hard-coded screen pixel widths. Use the shared
  APIs and window/hinge information.
- Keep screen-specific content and interactions in the app module; keep
  reusable layout policy and Material 3 theme primitives in `core/common`.
