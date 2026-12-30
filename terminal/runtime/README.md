# ZeroStudio Independent Terminal Runtime

`:terminal:runtime` is the foundation of ZeroStudio's next-generation independent terminal product. Its target is to replace the legacy `:terminal:app` terminal execution stack, not merely to provide helper services to it.

The runtime is responsible for the complete Linux terminal lifecycle: distribution and Rootfs artifact resolution, download, integrity verification, safe extraction, guest initialization, Rootfs catalog and leases, execution backends, PTY, process supervision, persistent sessions, IPC, terminal emulator integration, onboarding UI and regular terminal UI.

## Product and architecture documents

- [Product overview](docs/TERMINAL_RUNTIME_PRODUCT_OVERVIEW.md)
- [System architecture](docs/TERMINAL_RUNTIME_ARCHITECTURE.md)
- [Module responsibilities](docs/TERMINAL_RUNTIME_MODULE_RESPONSIBILITIES.md)
- [Development roadmap](docs/TERMINAL_RUNTIME_DEVELOPMENT_ROADMAP.md)
- [Execution backend architecture and plan](docs/BACKEND_ARCHITECTURE_AND_DEVELOPMENT_PLAN.md)

## First-class use cases

### Onboarding

The onboarding terminal downloads, verifies, extracts, initializes and registers a Linux Rootfs, then starts its first interactive Linux session through the runtime-owned PTY/session path. Android `/system/bin/sh` is forbidden as an onboarding backend, guest initializer or hidden fallback.

### Regular terminal

After installation, other Activities and features can request independent sessions through `TerminalRuntimeClient`. Sessions can use different installed distributions, releases, architectures and compatible execution backends. The UI does not own PTY descriptors or Linux processes.

### Post-install Android Host Shell

Android Shell is a separate host mode available only after the Rootfs onboarding boundary. It is not a Linux backend and is not part of deployment or guest initialization.

## Initial execution backends

- **PRoot** — unprivileged userspace Rootfs execution using the ZeroStudio-packaged PRoot runtime.
- **PRORoot** — independent unprivileged backend implementation and lifecycle.
- **Chroot** — privileged backend requiring explicit user consent, a compatible standard `su -c` protocol, effective UID 0 and verified private mount namespace isolation.

PRoot and PRORoot are unprivileged userspace backends. Chroot is privileged; it must not be described as a userspace backend. Backends are selected per session, perform capability/preflight checks and never silently fall back to another backend.

## Process ownership

- The deployment service owns active download, verification, extraction, initialization and Rootfs activation tasks.
- The session service must own PTY descriptors, Linux processes, backend resources, reader/writer jobs and shared Rootfs leases.
- The UI process owns Compose state and a reconnectable runtime client only.
- Cross-process communication uses versioned primitive IPC contracts. Process-local Kotlin objects, StateFlow instances and native handles never cross Binder.

A backend change normally replaces the underlying Linux session while retaining the UI surface. It cannot promise migration of arbitrary running Linux processes or shell memory. A switch is blocked until the previous backend's processes, PTY and resources are confirmed cleaned up.

## Current implementation and migration boundary

The current PR branch contains deployment coordination, Rootfs registry/leases, PRoot/PRORoot/Chroot backend implementations, a dedicated session supervisor, PTY controller, Messenger session IPC and a separate pipe-based command execution path. The session service owns the runtime-created Linux processes, PTY handles, command process leases and their cleanup. The command client exposes start/cancel and receives stdout/stderr/result events without allocating a PTY.

The product migration is still incomplete. The legacy `:terminal:app` UI and `:terminal:shell` consumer have not yet been migrated to these APIs, so the old Termux session stack remains in the application. A sequential Build Session orchestrator now executes ordered build tasks through the command executor, stops on first failure and records task/build states. A Shell Provider facade now opens PTY-backed login shells, forwards input/resize/signals and stops service-owned sessions; it owns no process or PTY descriptors. Independent Compose onboarding/regular terminal UI remains pending. The existing Workspace installer adapter also still uses a bundled PRoot shell runner for installation bootstrap; it must be replaced or constrained behind a verified deployment-owned initializer that does not use Android host shell.

Do not expose unfinished backend choices in the legacy UI. Do not report a feature as complete until its CI, instrumentation and relevant real-device evidence are recorded.

## Core ownership rules

- Deployment is independent of interactive backend selection.
- Rootfs identity is independent of backend and session identity.
- Rootfs replacement/removal requires exclusive ownership; active sessions hold shared leases.
- Cleanup failure is explicit and fail-closed; an ORPHANED session does not release resources it may still own.
- Activity recreation does not terminate runtime-owned sessions.
- The legacy terminal app must not remain a dependency of the final runtime.


## General-purpose runtime consumers

Runtime is a complete execution platform, not only a UI terminal. It supports multiple session I/O/lifecycle profiles through the same Session Supervisor:

- **Interactive PTY** for onboarding and regular terminal windows.
- **Headless Rootfs sessions** for services, build workers and automation without opening an Activity.
- **Command tasks** with stdout/stderr capture, exit status, timeout and cancellation.
- **Build Session** orchestration with ordered tasks, task snapshots, output events and fail-fast behavior.
- **Shell Provider** facade for interactive PTY sessions, input, resize, signal and stop.
- **Detached/service-owned sessions** that can outlive an Activity and be reattached under explicit ownership policy.

These modes share Rootfs selection, backend preflight, process supervision, resource accounting, durable session/task records and cleanup. They must not introduce parallel process or PTY owners. A caller receives scoped IPC capabilities, never raw descriptors or process objects. Background execution remains subject to Android service and notification policies.

A future `:terminal:shell` module should be a higher-level consumer/facade over Runtime Client APIs. It must not reimplement Rootfs management, backend launch, PTY ownership or process cleanup.

## Event and stream integration

Terminal lifecycle notifications use the shared `:flow-event:flow-event-core` contracts through `TerminalRuntimeEventHub`. Each session is an exact `ScopeId` partition; multiple active subscribers receive the same typed event broadcast, and the shared bounded buffer applies producer backpressure. The lifecycle event set currently covers state changes, output replay gaps and process exit.

Flow Event Core is an in-process event system and intentionally has no replay store. Consumers must read the authoritative `TerminalRuntimeClient.sessionStates` snapshot before subscribing when they need an initial state. Releasing a session event scope is allowed only after its publishers and subscriptions have stopped.

PTY output chunks and command stdout/stderr remain dedicated sequence-aware streams. They are not wrapped as generic Flow Events: terminal output is a high-frequency ordered stream and requires explicit byte quotas, sequence cursors, gap detection and reconnect behavior. The existing session output compatibility stream remains separate from the new lifecycle event API.

The compatibility PTY stream is bounded to 16 replay events per session and 64 retained session streams. It broadcasts to all active collectors, copies mutable byte arrays per subscriber, and suspends the dedicated IPC handler when an active consumer exhausts the buffer. If output arrives without consumers and the replay window evicts old chunks, the next subscriber receives an explicit `OutputGap(firstAvailableSequence)` before retained output. Active streams are never evicted to satisfy the retained-stream limit; new stream creation fails closed when all retained slots are actively subscribed. Client shutdown completes existing session stream collectors and rejects new subscriptions.


## Deployment restart recovery

`DeploymentTaskStore` stores the deployment snapshot and the complete replayable `DeploymentRequest` in separate `AtomicFile` records under `files/LinuxSystem/deployment/`. The request record contains the task/rootfs identity, distribution metadata, archive and checksum URLs, expected digest, managed installation path, backend and explicit root-access confirmation. It must never contain credentials or short-lived secrets.

`DeploymentService` returns `START_STICKY` while a replayable task is active. After process recreation it validates that the durable request matches the active snapshot, restores the same task ID and asks `DeploymentCoordinator.resume()` to re-enter the state machine at `PREPARING`. The installation engine then inspects its activation journal, initialized Rootfs markers and archive cache before deciding whether download, checksum verification, extraction, activation or initialization needs to run again. A completed cached archive is retained across extraction/initialization failure and is removed only after the Rootfs activation transaction and final integrity verification commit.

A missing or mismatched request fails closed with `DEPLOYMENT_REQUEST_MISMATCH`; the service must not guess deployment parameters. User cancellation and terminal success/failure clear the replay request. `START_STICKY` alone is not considered recovery: request persistence, task identity validation and engine-level disk recovery are all required.

## Deployment log durability

`DeploymentLogStore` persists structured deployment log events under the application-private `files/LinuxSystem/deployment/` directory. Writes use `AtomicFile` with an OS file lock so service and UI processes cannot race the log file. The store retains the newest 200 events, caps each message at 2,048 characters, records task ID/sequence/timestamp/phase/level, and returns only events belonging to the requested task. `DeploymentService` reads this history into the existing deployment snapshot IPC field, so logs survive service-process recreation. Persistence failures do not abort the Rootfs deployment; they only reduce diagnostic history.


## uProot execution backend

The persisted backend id is \`uproot\`. \`TerminalSessionService\` registers \`UprootBackend\` alongside the existing PRoot, PRORoot and Chroot implementations. Its capabilities are unprivileged execution, interactive PTY sessions and Rootfs bind mounts. Backend discovery continues through \`TerminalRuntimeClient\` descriptors; callers do not maintain a second backend registry.

The uProot CLI argument list travels from \`TerminalSessionStartRequest.arguments\` through Runtime IPC into \`RuntimeSessionRequest.backendArguments\` and finally \`RootfsBackendLaunchRequest.arguments\`. The IPC adapter resolves the backend from the explicit session choice or the selected Rootfs metadata before accepting backend-specific options. The guest command remains a separate field and Runtime appends one command delimiter. Rootfs and guest working-directory selection remain Runtime-owned; duplicate native options are accepted only when they resolve to the already selected values.

\`UprootBackend\` launches the ABI-matched static \`libuproot.so\` directly from Android's extracted \`nativeLibraryDir\` through the existing PTY process factory. It does not call \`System.loadLibrary()\`, create another PTY implementation or download a second runtime binary. The static ELF is checked for executable permissions, ELF class, machine and architecture before launch. The backend passes native CLI options through after validating the complete supported option set, short-option bundles, GPU mode ordering, Rootfs ownership and upstream native array limits.

Android host mappings reuse \`AndroidHostMounts\` and \`RuntimeGuestEnvironmentMounts\`. System partitions and GPU runtime libraries are read-only; storage and app-data mappings preserve the Android app UID's existing access rights. uProot creates its own \`/dev\`, \`/proc\`, \`/sys\` and \`/dev/shm\` namespaces, so Runtime does not bind duplicate host paths over them. Bionic guest system partitions are not over-mounted with the host Android system.

The \`:terminal:uproot\` Android library builds the static executable and every upstream GPU artifact for each packaged Android ABI. The APK contains the Android/Bionic \`libuproot-gpud.so\` sidecar plus glibc, musl and Bionic EGL, Vulkan, MediaCodec and VA-API variants. Runtime selects the guest libc/ABI variant, binds MediaCodec and VA-API libraries into the guest, and lets the uProot native asset resolver locate EGL/Vulkan ICDs in \`nativeLibraryDir\`. The sidecar socket is exposed to guest libraries as \`UPROOT_GPU_SOCK\`; the C-side VFS intercept and child-process cleanup remain owned by the uProot process.

The uProot process is supervised by the existing Runtime session lifecycle. \`--kill-on-exit\` is enabled by default, the GPU sidecar remains a uProot child, and the launch plan's cleanup action removes its per-session temporary directory after process termination. No independent PTY, service, thread pool or process owner is introduced by the backend.
