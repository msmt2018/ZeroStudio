# Environment, Startup and Feature Bootstrap

## Scope and implementation status

This branch establishes the first implementation pass for the startup/environment refactor. The application entry path is now routed through an asynchronous coordinator; environment paths are resolved without creating directories; toolchain capabilities are independently validated and persisted; Terminal, ChatAI, Editor and Gradle initialization are moved toward feature entry points; onboarding package and SDK installs are delegated to WorkManager.

This document distinguishes implemented behavior from follow-up work. A successful source write is not a substitute for an Android build or device validation.

## Runtime layers

```text
IDEApplication
  ├─ process crash handler
  ├─ minimal Environment path snapshot
  ├─ global EventBus compatibility registration
  └─ process settings/connectivity event bridges
       |
       v
SplashActivity
  └─ StartupCoordinator (coroutine / IO)
       ├─ restore Environment capability index
       ├─ validate Java + Android SDK
       ├─ check startup permissions
       └─ route MAIN / ONBOARDING / ENVIRONMENT_REPAIR
             |
             v
EnvironmentManager
  ├─ immutable EnvironmentPaths
  ├─ EnvironmentCapability state map
  ├─ independent validation / invalidation / retry
  ├─ app-private base directory preparation
  └─ optional projects directory preparation
             |
             v
Feature entry points
  ├─ TerminalRuntimeBootstrap
  ├─ RikkaHubRuntime (Koin + QuickJS)
  ├─ Editor initialization (editor color scheme)
  ├─ GradleBuildService (ToolsManager on first tooling-server request)
  ├─ SDK / NDK / CMake / Protoc validation and installation
  └─ LSP integration at language/workspace demand
             |
             v
WorkManager
  ├─ Termux package + JDK bootstrap
  ├─ SDK component download / extraction / patching
  ├─ offline SDK bundle import / extraction / validation
  ├─ progress and output state
  ├─ network constraints and exponential retry
  └─ unique-work cancellation / process-death recovery
```

## Environment path contract

`EnvironmentPaths` is an immutable path snapshot. Construction only resolves path values. It does not create directories, inspect permissions, scan storage or change executable bits.

`Environment.init()` now populates compatibility aliases and Java system properties but no longer creates the base directory tree or repairs executable permissions. The deprecated `initSecondaryDirs()` compatibility entry point performs no filesystem mutation.

`EnvironmentManager.prepareBaseDirectories()` creates only app-private base directories:

- files root
- Termux prefix
- home
- .androidide
- tmp
- bin

Projects storage is optional and separate. Call `ensureProjectsDirectory(directory)` only when a project workflow actually needs the selected external location.

## Capability model

The current independent capabilities are:

| Capability | Validation |
|---|---|
| JAVA | Search supported JDK roots and validate executable `bin/java` |
| ANDROID_SDK | Validate core SDK component directories |
| ANDROID_NDK | Validate an NDK installation root |
| CMAKE | Validate versioned CMake `bin/cmake` |
| PROTOC | Validate executable `protoc` |

Each capability publishes `UNKNOWN`, `CHECKING`, `READY`, `MISSING`, `INVALID`, `PREPARING` or `FAILED`, with timestamp, fingerprint and detail. Capability locks are independent. Persisted READY state is a startup hint only: an explicit verification rechecks the filesystem so removed/replaced installations are detected.

The index is restored and persisted on IO. It is not treated as proof that a capability remains valid.

## Startup routing

Startup validation is performed from Splash through `StartupCoordinator.resolve()`:

1. Restore the capability index on IO.
2. Independently validate required Java and Android SDK capabilities.
3. Route to environment repair if either is missing or invalid.
4. If the environment is ready, check startup permissions.
5. Route to onboarding if permissions are incomplete; otherwise enter MainActivity.

Onboarding no longer invokes synchronous JDK/SDK scans in `onCreate()`, `onResume()` or completion handlers. It only includes the SDK repair slide when Splash explicitly routed to environment repair.

## Feature bootstrap decisions

- **Terminal:** `TerminalRuntimeBootstrap` owns Termux globals, shell manager, socket and environment-file preparation. It is invoked from the Terminal entry activity and runs filesystem work on IO.
- **ChatAI:** `RikkaHubRuntime` starts the Koin graph and loads QuickJS only from ChatAI entry points.
- **Editor:** the editor color scheme is initialized in `BaseEditorActivity`, not Application.
- **Gradle:** `ToolsManager.initIfNeeded()` is invoked when GradleBuildService is asked to start the Tooling API server, not while opening a project in MainActivity. ProjectHandlerActivity no longer performs synchronous project-directory existence checks on UI entry; the Tooling API service remains the authoritative validator. Its Find-in-Project dialog now builds path candidates without probing the filesystem; RecursiveFileSearcher owns background traversal.
- **SDK:** onboarding package bootstrap and component installs use unique WorkManager jobs. Worker progress is observable; cancellation, retry and process-death recovery are delegated to WorkManager.
- **LSP:** the editor-lsp module already contains server-definition storage and an LSP4J session manager, but no application-level call site currently wires it into an editor workspace. Demand-driven host integration and independent per-server readiness/retry state remain follow-up work; do not report LSP bootstrap as implemented.

## Persistent work contract

`EnvironmentBootstrapWorker` performs Termux package bootstrap and selected JDK installation. `EnvironmentInstallWorker` downloads, extracts and patches one SDK component, then validates the resulting capability. Both use connected-network constraints, exponential backoff and unique work names. The onboarding UI observes WorkInfo rather than owning the installation coroutine.

The offline archive installation path now uses `EnvironmentOfflineInstallWorker`. The UI selects a document through `ACTION_OPEN_DOCUMENT`, takes persistable read permission, and enqueues the content URI as WorkManager input. The worker copies the archive into the app environment, prepares Termux prerequisites, executes the existing bundle extraction/package installation flow, validates Java and Android SDK, publishes progress/log data, retries failures, and supports unique-work cancellation. Its temporary archive and extraction cache are cleaned on completion, failure and cancellation. The UI observes WorkInfo and no longer owns the archive copy/extraction coroutine.

## Remaining audit and validation

The following work is intentionally not marked complete:

1. Continue auditing every Activity, Fragment, Application, Manager, Service, ContentProvider and editor action for synchronous `exists()`, `isDirectory`, `listFiles()`, `length()`, `canExecute()`, stream reads/writes, recursive copy/delete and directory creation. ProjectHandlerActivity's project-open and Find-in-Project UI probes have been removed; template/provider/file-tree and other remaining call sites still require review.
2. Convert remaining UI-triggered file operations to repository/feature suspend APIs; keep synchronous interfaces backed only by validated in-memory state where unavoidable.
3. Move the remaining global EventBus initialization only after proving all application-wide subscribers and annotation-index requirements are preserved.
4. Complete LSP capability state, lazy bootstrap and retry behavior.
5. Add unit/instrumentation tests for path-only construction, directory-stage separation, per-capability invalidation, stale-index detection, startup routing, worker retry/cancel/recovery and feature bootstrap single-flight behavior.
7. Run `:core:app:assembleDebug`, unit tests and a cold-start StrictMode/Macrobenchmark pass on a physical Android device.

No claim of a successful build or device test is made until those checks have run.
