# Terminal Runtime Core

This Android library defines the lifecycle, process and Rootfs ownership contracts for ZeroStudio terminal deployment and Linux sessions.

## Process ownership

- `:terminal_deployment` is the one-shot deployment process. It owns download, extraction, installation, verification and environment initialization while a deployment is active.
- `:terminal_sessions` is the intended process boundary for PRoot, PTY descriptors, Linux shell processes and interactive sessions.
- The runtime services communicate through the primitive-value Messenger protocol in `ipc/RuntimeIpcProtocol.kt`. Process-local Kotlin objects and StateFlow instances must never be shared across processes.
- MainActivity and Compose UI must not own process handles, PTY descriptors, native runtime objects, worker pools or deployment coroutine scopes.
- The notification content intent explicitly returns to the existing terminal MainActivity. It does not open a Downloader-specific Activity.

The deployment service and IPC protocol are connected. The new runtime `TerminalSessionService` remains a boundary scaffold: the existing `terminal:app` `SessionService` still owns the live Termux `TerminalSession` objects and has not yet been migrated to Messenger-based terminal input/output streaming. Do not treat the separate session process migration as complete.

## Persistent Rootfs handoff

Installed Rootfs data uses the existing terminal catalog path `files/LinuxSystem/{rootfsId}`; this is the exact path resolved by `Rootfs.rootfsArtifact()` and consumed by `MkSession`. Deployment scratch files live separately below `files/LinuxSystem/.deployment-workspaces/{rootfsId}`, so archive staging and rollback never occur inside the guest Rootfs. The Workspace adapter resolves its Linux root through the injected `linuxRootProvider`. The installer uses the terminal app's packaged `libproot.so` and `libloader.so` names for distro bootstrap. `RootfsRegistry` serializes catalog updates with a cross-process file lock and `AtomicFile` writes. Only verified `INSTALLED` records are returned to session clients. Registry paths must resolve to directories inside the managed LinuxSystem directory.

## Rootfs lease contract

- Each active Linux session holds a shared lease for its Rootfs from before PTY creation until after `finishIfRunning()` and session cleanup.
- Multiple sessions may share the same Rootfs. In one process they multiplex a single shared OS file lock with a reference count; across processes the kernel coordinates shared locks.
- Deployment holds an exclusive lease across installation, activation and final integrity verification. It cannot replace a Rootfs while a session owns a shared lease.
- Catalog removal requires a nonblocking exclusive lease and fails when a session is using the Rootfs.
- Locks are files below `files/LinuxSystem/.runtime-locks`. The kernel releases them automatically when a process dies, avoiding stale PID/heartbeat records.
- Session shared-lease acquisition and catalog removal are nonblocking so UI-facing session creation/removal cannot wait behind a deployment on the main thread. Deployment lock acquisition runs on IO and is interruptible.

A lease must not be released until all PRoot descendants, PTY descriptors and mount helpers that access the Rootfs have stopped. The existing app SessionService currently releases after its TerminalSession finish call; process-tree verification and the new dedicated session-process migration remain follow-up work.

## Dependency boundary

This module must not depend on `terminal:app`, Compose UI, Activity classes, Downloader screens or MainActivity. Existing terminal engines are migrated through adapters; they are not copied or reimplemented in parallel.

## Deployment coordination contract

`DeploymentCoordinator` is the process-local execution authority owned by `DeploymentService`. It serializes tasks, persists state transitions and progress updates, forwards ordered log events, requires a verified Rootfs directory before registry publication, and records cancellation/failure states. The engine, persistent store and registry publication callback are explicit constructor dependencies.

Messenger start, cancel and status requests are connected to the coordinator. Start requests carry primitive Rootfs metadata and are validated before execution.

## Current implementation status

- Implemented: deployment phase/snapshot/progress/log contracts and synchronized state machine.
- Implemented: separate Android service declarations and process names.
- Implemented: primitive-value Messenger request/response protocol.
- Implemented: persistent Rootfs metadata registry and installed-state invariants.
- Implemented: durable deployment snapshot storage with cross-process locking and atomic writes.
- Implemented: typed DeploymentEngine request, progress/log event and result contracts.
- Implemented: deployment-process restart recovery that marks an interrupted task as failed.
- Implemented: serialized DeploymentCoordinator for durable state/progress updates, logs, verified Rootfs registration and cancellation/failure handling.
- Implemented: adapter from the existing Workspace Rootfs installer, including checksum verification, extraction, initialization, final integrity verification and durable installation path.
- Implemented: exclusive Rootfs deployment leases, shared session leases, local multi-session reference counting, crash-safe kernel lock release and removal exclusion.
- Implemented: shared leases in the existing app SessionService around TerminalSession creation and teardown.
- Pending: migrate live terminal sessions to the dedicated `:terminal_sessions` process and replace local Binder object access with an IPC stream for terminal input, output, resize, signals and exit status.
- Implemented: session termination sends SIGKILL to the PRoot process group and waits for the group to disappear before releasing that session's shared Rootfs lease; notification-driven shutdown uses the same path.
- Pending: explicitly verify PTY master-FD and reader/writer-thread closure before lease release, and track/terminate any mount helpers that escape the PRoot process group.
- Pending: mount the required shared Android storage paths into the guest Rootfs and connect the session launcher to the runtime registry.
- Pending: migrate MainActivity, onboarding and terminal UI to the deployment/session IPC clients and unified log stream.

Do not report session startup or deployment success until the corresponding runtime adapter has started and verified its real process/filesystem resources.
