# Terminal Application

Standalone Android application module for the ZeroStudio terminal.

This module is bootstrapped from the existing `:terminal:app` source inventory so that the standalone APK retains the same terminal resources, emulator integration, virtual-key components, color schemes, preferences, migration utilities and supporting features during migration.

## Migration contract

- Application module path: `:terminal:application`.
- Runtime authority: `:terminal:runtime` owns Rootfs-backed processes, PTY sessions, backend authorization and session lifecycle.
- Terminal rendering/input: `:terminal:emulator` and `:terminal:view`.
- Compose UI target: reusable Screen composables with ViewModel-owned state and callbacks.
- Activity target: thin host for window/system callbacks and lifecycle events that cannot be handled by a Screen.
- Fragment/embedded target: Screens must not require a concrete Activity or Activity-owned session Binder.
- Legacy module: `:terminal:app` is deprecated and must not be added to `settings.gradle.kts` or used as a dependency.

## Migration status

The initial source/resource baseline is mirrored from the deprecated module to preserve feature parity. The current copied legacy session UI is transitional: it still contains Activity/SessionService coupling and is not yet the final Runtime-backed Screen architecture. Subsequent migration steps must replace that ownership with `TerminalRuntimeClient` / `RuntimeShellProvider` and extract screen state/actions before the module is considered complete.

The APK target is temporary. After standalone APK behavior, UI parity, runtime ownership, tests and device validation pass, convert this module to an Android Library and move the application-only host/manifest responsibilities to the intended host application.
