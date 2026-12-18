# Legacy source quarantine

This directory stores retired theme and night-mode source snapshots outside Gradle's
active Kotlin source sets. Files here are historical references only and must not be
imported or compiled by new code.

## Archived sources

- `themes/IThemeManager.kt` — service-loaded Activity theme contract.
- `themes/IDETheme.kt` — AppCompat/XML theme enum and legacy static palettes.
- `themes/ThemeManager.kt` — AppCompatDelegate and XML theme application.
- `themes/LegacyThemeManagerBridge.kt` — former app-layer compatibility bridge.
- `themes/LocalDarkMode.kt` — Compose LocalDarkMode backed by AppCompat night mode.

The archive deliberately keeps original package declarations and source text so that
history and migration details remain inspectable. The files under this directory are
not part of the Gradle source set.

## Active Compose contract

The only supported theme system for new UI is the Material 3 Compose theme in
`core/common/src/main/java/com/zerostudio/idea/common/compose/theme`:

- `ZeroStudioAppTheme`
- `ZeroStudioTheme`
- `ZeroStudioThemePreferenceStore`
- `ZeroStudioThemeSettings`
- `ZeroStudioVisualTokens`

Settings appearance controls are implemented by the Compose personalization screen.
Onboarding, Settings, About, and other Compose screens must not import
`IThemeManager`, `IDETheme`, `ThemeManager`, `LocalDarkMode`, or call
`AppCompatDelegate.setDefaultNightMode`.

## Compatibility and build policy

The old View-based Activity base class no longer calls the legacy theme manager.
Its XML window theme remains a manifest-level compatibility fallback only; it is not
the source of truth for Compose colors or appearance.

AppCompat remains in the app for locale APIs where required. Locale APIs are not
night-mode APIs and must not be conflated with theme selection.

Before deleting this archive, verify that no source, generated service registration,
manifest entry, or R8 rule references the archived types. Keep this directory out of
Gradle compilation permanently.
