# Terminal Application

Standalone Android application module for the ZeroStudio terminal. It is the migration target for deprecated `:terminal:app` and temporarily produces an independently installable APK.

## Architecture contracts

- `:terminal:runtime` is the sole authority for Rootfs-backed processes, PTY sessions, backend authorization and session lifecycle.
- `:terminal:emulator` and `:terminal:view` provide terminal parsing, rendering, input connection, selection and terminal interaction.
- Compose Screen functions are reusable entry points. They must not depend on a concrete Activity, Fragment, Service Binder or NavController.
- ViewModels own UI state and coordinate Runtime clients. Hosts may supply a ViewModel and embed a Screen.
- Activities are platform hosts only. They may forward system permission results, window events and lifecycle events that cannot be represented by a Screen; they must not own PTY/session state.
- `:terminal:app` is deprecated, unregistered and must not be reintroduced as a dependency.

## Current Runtime-backed UI

- `TerminalApplicationActivity` is the APK launcher and creates the ViewModel plus reusable navigation root.
- `TerminalApplicationRootScreen` provides reusable terminal/settings navigation; the Activity does not own the NavController.
- `RootfsDeploymentScreen` and `RootfsDeploymentViewModel` load the bundled `RootfsCatalog`, select compatible source/release/archive/backend entries, start and observe `TerminalDeploymentClient` tasks, support cancellation and recover persisted deployment status.
- The deployment notification target is selected through application manifest metadata, so the standalone APK returns to `TerminalApplicationActivity` instead of the IDE onboarding Activity.
- `TerminalApplicationScreen` owns no Android lifecycle component. It exposes Rootfs selection, classic drawer + TopAppBar and the original tab-bar layout modes, create/select/close/rename session actions, Chroot consent, status/error states and the embedded terminal. Toolbar visibility follows the portrait and landscape settings.
- `TerminalApplicationViewModel` loads verified Rootfs records on IO and manages a separate Runtime-backed client for each terminal session. Session state is held in a StateFlow; closing a tab closes its Runtime client, and ViewModel teardown closes all remaining clients.
- `RuntimeEmbeddedTerminal.kt` bridges Runtime-owned PTY input/output into the existing `TerminalSession`, `TerminalEmulator` and `TerminalView`. It does not launch a local guest process or own Rootfs leases.
- The existing `VirtualKeysView` is mounted from the Screen and writes directly to the selected emulator session; its text/background colors use Material 3 color roles.
- The deployment service is bound only while recovering or observing task state; status-only binding does not promote a foreground service. The client disconnects after terminal task state to avoid retaining the deployment process.
- Settings is a reusable Compose Screen backed by `TerminalSettingsViewModel` and `TerminalSettingsRepository`. Terminal startup/backend/session preferences, appearance, font/background metadata, wallpaper transparency, layout, input mode, virtual keys, bell/vibration and shortcut enablement are exposed through StateFlow. Shortcut binding serialization remains behind ViewModel methods and the existing preference compatibility layer. The Activity attaches the application context before preference initialization.

## Migration work still required

The legacy source inventory remains as a temporary parity reference. In particular, the old `TerminalScreen.kt`, `TerminalBackEnd.kt`, `MainActivity.kt` and `SessionService` sources still exist and must be audited/removed from the active application source set after all required behavior has been ported.

Remaining feature parity includes the original session context menus, appearance side effects, terminal selection/copy/paste behavior, audio/bell integration, update/diagnostic flows, and verification of every settings default and live effect. The settings repository still uses the existing preference key compatibility surface; the next migration step is to move terminal rendering side effects (font, wallpaper, status/title bars, virtual-key visibility and theme application) behind explicit ViewModel effects instead of screen-level legacy globals.

## APK to Library conversion gate

Convert this module from Android Application to Android Library only after:

1. All legacy UI and settings features have been migrated with equivalent behavior.
2. No active application source references the legacy Activity, SessionService or SessionBinder.
3. APK compilation and unit/instrumentation tests pass.
4. PRoot, PRORoot and Chroot sessions, keyboard input, multi-session lifecycle and configuration changes are verified on device.
5. App-only launcher/manifest declarations are moved to the intended host application.


## Settings migration status

The standalone Settings UI now routes preference changes through `TerminalSettingsViewModel` and `TerminalSettingsRepository`. The Activity handles status-bar visibility effects (including the landscape preference and the Settings-page visibility override). The terminal Screen consumes persisted font size, custom font, custom background, wallpaper opacity, virtual-key visibility, and background text-contrast preferences. Custom background decoding is performed on the IO dispatcher and downsampled to a bounded pixel budget.

The repository currently preserves the existing preference key namespace through the legacy `Settings` storage facade. Classic drawer/toolbar and tab-bar layout selection are now rendered from persisted settings, including landscape toolbar visibility. Migration of remaining global preference storage, shortcut-binding persistence tests, visual regression coverage, and device verification remain outstanding. This is not yet complete Settings parity.

## Standalone APK build

Build the independently installable debug APK from the repository root:

```bash
./gradlew :terminal:application:assembleDebug
```

The APK is produced under `terminal/application/build/outputs/apk/debug/`.

The `Terminal application APK verification` workflow runs on pushes to `feat/terminal-runtime-core-module` and relevant pull-request changes. It compiles the application and unit-test Kotlin sources, assembles the debug APK, runs `:terminal:application:testDebugUnitTest`, and uploads the APK plus reports as `terminal-application-debug-apk`.

## Runtime process and idle-service contract

- `TerminalSessionService` owns Runtime process and PTY sessions through `RuntimeSessionSupervisor`; it does not duplicate the process/session registry.
- A session client can disconnect while a service-owned guest continues running. The service remains foreground while the supervisor still owns a PTY/command process or deferred cleanup.
- When the final Binder client disconnects, the service waits for `RuntimeSessionSupervisor.hasActiveProcesses()` to become false. It then removes its foreground notification and stops itself.
- Terminal session teardown closes the emulator's local I/O workers, stops the Runtime process, and allows the supervisor to release the Rootfs shared lease only after process/backend cleanup is confirmed.
- Rootfs deployment remains a separate service and process. It holds an exclusive Rootfs lease through download, checksum verification, extraction, bootstrap, final layout verification and registry activation.

