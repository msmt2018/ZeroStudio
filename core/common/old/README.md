# Legacy theme and night-mode sources

This directory is a temporary quarantine area for the pre-Material-3 theme system.

## Archived legacy source locations

- `src/main/java/com/zerostudio/idea/old/themes/IDETheme.kt`
- `src/main/java/com/zerostudio/idea/old/themes/IThemeManager.kt`
- `old/themes/ThemeManager.kt` (archived outside the Android source set)
- `src/main/java/com/zerostudio/idea/old/theme/LocalDarkMode.kt`

The Kotlin package declarations are intentionally retained during the compatibility period. This keeps existing call sites source-compatible while making the legacy source locations easy to identify and remove as a single migration unit.

## Temporary compatibility bridge

`core/app/src/main/java/com/zerostudio/idea/ui/themes/LegacyThemeManagerBridge.kt` remains active temporarily. It is the app-layer implementation of the archived `IThemeManager` contract.

The implementation cannot be compiled inside `core/common`: it depends on `utilities:preferences`, which itself depends on `core:common`, and moving the implementation into common would create a Gradle project dependency cycle. It also owns the app-side AutoService registration. Do not delete this bridge until all callers have been migrated to the Material 3 Compose theme state/store.

## AppCompat night mode

AppCompat night-mode calls still exist in application startup and preference compatibility code. They are not moved blindly into this folder because application locale handling and remaining legacy settings callers still depend on AppCompat. The final Compose migration must replace those call sites with the common Material 3 theme preference store, then remove AppCompat night-mode mutation and this compatibility bridge together.

## Removal gate

Delete this directory and `LegacyThemeManagerBridge.kt` only after:

1. No production source imports `com.zerostudio.idea.ui.themes.IThemeManager` or `IDETheme`.
2. No activity calls `IThemeManager.applyTheme`.
3. App startup no longer calls `AppCompatDelegate.setDefaultNightMode`.
4. No production source depends on `LocalDarkMode` / `ProvideDarkMode`.
5. The Material 3 theme store handles system/light/dark mode and dynamic color.
6. Build, startup, activity recreation, editor previews, and night-mode tests pass.

This archive is not a new theme API. New code must use the Compose Material 3 theme APIs in `core/common`.
