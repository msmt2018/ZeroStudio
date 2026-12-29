# Deprecated: terminal:app

This module is retired as an application/UI implementation source. It is intentionally not registered in `settings.gradle.kts` and must not be added to any module's Gradle dependencies.

The replacement implementation is `:terminal:application`. Its source baseline is maintained independently there while the Activity-bound legacy session UI is migrated to reusable Compose Screens and `:terminal:runtime` becomes the sole owner of Rootfs-backed process and PTY lifecycle.

Do not add new features here. Do not restore this module to the Gradle project graph. Keep the directory temporarily as a migration reference until feature parity and standalone APK validation are complete.
