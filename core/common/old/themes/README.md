# Legacy theme implementation archive

This directory contains the retired View/AppCompat theme implementation for source
history and compatibility reference. It is not part of the active Compose theme
architecture and must not be imported by new Compose screens or settings UI.

## Active Compose theme contract

- Global Material 3 colors, typography, shapes and theme state live in
  `core/common/src/main/java/com/zerostudio/idea/common/compose/theme`.
- Compose screens use `ZeroStudioAppTheme`, `ZeroStudioTheme` and
  `ZeroStudioThemePreferenceStore`.
- The Settings personalization screen owns appearance changes. Legacy theme
  preference rows are redirected to that screen and are not rendered as
  individual controls.
- `IDEApplication` no longer sets AppCompat's global night mode or applies
  `IThemeManager` / `IDETheme` to Compose activities.

## Compatibility boundary

`IThemeManager` and `IDETheme` remain under the `old/themes` source path in
`core/common` because legacy View-based activities still compile against their
API. The app-side `LegacyThemeManagerBridge` is only a minimal service-provider
shim for those old activities. Do not use either API from Compose code.

The archived `ThemeManager.kt` and `LegacyThemeManagerBridge.kt` files here
are reference snapshots only; this directory is not a Kotlin source set.
