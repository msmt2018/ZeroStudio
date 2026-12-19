# Legacy theme source archive

Historical source snapshots for the retired AppCompat/XML theme manager. These files
are outside all Gradle source sets and must never be imported by current UI code.

Archived source snapshots:
- `IThemeManager.kt`
- `IDETheme.kt`
- `ThemeManager.kt`
- `LegacyThemeManagerBridge.kt`
- `LocalDarkMode.kt`

The active Compose Material 3 implementation lives in
`core/common/src/main/java/com/zerostudio/idea/common/compose/theme`. Settings
personalization is the only user-facing appearance configuration entry point.
