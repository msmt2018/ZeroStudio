# Terminal Runtime Core

This Android library is the lifecycle and process boundary for ZeroStudio terminal deployment and Linux sessions.

## Process ownership

- `:terminal_deployment` is the one-shot deployment process. It owns download, extraction, installation, verification and environment initialization while a deployment is active.
- `:terminal_sessions` owns PRoot, PTY descriptors, Linux shell processes and interactive sessions while sessions are active.
- The two services communicate through the primitive-value Messenger protocol in `ipc/RuntimeIpcProtocol.kt`. Process-local Kotlin objects and StateFlow instances are never shared across these processes.
- MainActivity and Compose UI must not own process handles, PTY descriptors, native runtime objects, worker pools or deployment coroutine scopes.
- The notification content intent explicitly returns to the existing terminal MainActivity. It does not open a Downloader-specific Activity.

## Persistent Rootfs handoff

Installed Rootfs data lives below the app-private `files/LinuxSystem` directory and outlives both services. `RootfsRegistry` serializes cross-process updates with a file lock and AtomicFile writes. Only verified `INSTALLED` records are returned to the session process. Registry paths must resolve to directories inside the managed LinuxSystem directory.

## Dependency boundary

This module must not depend on `terminal:app`, Compose UI, Activity classes, Downloader screens or MainActivity. Existing terminal engines are migrated through adapters; they are not copied or reimplemented in parallel.

## Deployment coordination contract

`DeploymentCoordinator` is the process-local execution authority intended to be owned by `DeploymentService`. It serializes tasks, persists each state transition and progress update, forwards ordered log events, requires a verified existing Rootfs directory before registry publication, and records cancellation/failure states. The engine, persistent store and registry publication callback are explicit constructor dependencies.

The coordinator is implemented as a reusable runtime component. It is not yet injected into `DeploymentService`; the IPC start/cancel messages still reject requests until the app-owned download/extract/initialize pipeline has been migrated behind a concrete `DeploymentEngine`.

## Current implementation status

- Implemented: deployment state models and synchronized state machine.
- Implemented: separate Android service declarations and process names.
- Implemented: Messenger request/response protocol.
- Implemented: persistent Rootfs metadata registry and installed-state invariants.
- Implemented: durable deployment snapshot storage with cross-process locking and atomic writes.
- Implemented: typed DeploymentEngine request, progress/log event and result contracts.
- Implemented: service-start recovery that marks an active persisted task as interrupted instead of pretending it is still running.
- Implemented: serialized DeploymentCoordinator for durable state/progress updates, logs, verified Rootfs registration callback and cancellation/failure handling.
- Not yet wired: concrete adapter for the existing Rootfs download, extraction, APT initialization and PRoot preparation pipeline; DeploymentService IPC integration; PRoot/PTY process adapter; Rootfs leases; session process-tree cleanup; UI migration.

The runtime must not report deployment or session success until the real engine adapters are connected and their outputs have been verified.
