# Terminal Application

Standalone Android application module for the ZeroStudio terminal. This module is the migration target for the deprecated `:terminal:app` module and temporarily produces an independently installable APK.

## Module contracts

- `:terminal:runtime` is the sole authority for Rootfs-backed process, PTY, backend authorization and terminal-session lifecycle.
- `:terminal:emulator` and `:terminal:view` provide the existing terminal parser, renderer, input connection, selection and terminal interaction behavior.
- Compose Screen functions are reusable UI entry points. They must not depend on a concrete Activity, Fragment, Service Binder or NavController.
- ViewModels own UI state and coordinate Runtime clients. A host may supply a ViewModel and embed a Screen without inheriting the APK Activity.
- Activities are platform hosts only. They may forward system permission results, window events and lifecycle events that cannot be represented by a Screen; they must not own PTY/session state.
- `:terminal:app` is deprecated, unregistered and must not be reintroduced as a dependency.

## Current implementation

- `TerminalApplicationActivity` is the standalone APK launcher and only creates the ViewModel and Compose content.
- `TerminalApplicationScreen` is an independently composable terminal page with Rootfs selection, explicit Chroot consent, startup/error/exit states and terminal rendering.
- `TerminalApplicationViewModel` loads only verified installed Rootfs records off the main thread and starts sessions through the Runtime-backed terminal client.
- `RuntimeEmbeddedTerminal.kt` bridges Runtime-owned PTY output/input to the existing `TerminalSession`, `TerminalEmulator` and `TerminalView`. It does not launch a local guest process or own Rootfs leases.
- The copied legacy screens, settings, migration and utility sources remain in the module as a feature-parity migration baseline. They are not yet fully migrated: the legacy `TerminalScreen` still references the old Activity/SessionService API and must not be used as the new runtime Screen.

## Required next migration

1. Port all legacy terminal tabs/session actions, toolbar, context menu, virtual keys, copy/paste, terminal preferences and color/background behavior into reusable Screen components.
2. Replace every legacy UI reference to `MainActivity`, `SessionService` and `SessionBinder` with ViewModel state/actions and Runtime APIs.
3. Migrate the complete Settings navigation and persistence surface without losing existing settings keys or defaults.
4. Add tests for Screen state transitions, Rootfs selection, Chroot consent, session attach/detach and ViewModel teardown.
5. Verify standalone APK installation and PRoot/PRORoot/Chroot sessions on device.

Only after feature parity, compilation, tests and device verification pass should this module be converted from Android Application to Android Library. Keep the APK launcher and app-only manifest declarations in a separate host application when that conversion occurs.
