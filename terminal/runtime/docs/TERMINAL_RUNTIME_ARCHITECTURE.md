# Independent Terminal Runtime Architecture

## 1. Architectural rules

1. Runtime services, not Activities, own deployment and Linux process lifetimes.
2. PTY descriptors, native handles, process handles, reader/writer jobs and backend resources have exactly one owning session-service process.
3. Compose UI communicates through a client/IPC boundary and never receives raw PTY file descriptors or process objects.
4. Deployment is independent of interactive execution backend selection.
5. Rootfs catalog identity and filesystem paths are canonical and validated at every process boundary.
6. Backend implementations are isolated; no implicit backend fallback is permitted.
7. Android Host Shell is not in the onboarding/deployment dependency graph.
8. Every resource has an explicit owner and deterministic cleanup order.
9. Persisted metadata describes recoverable intent and last-known state; it must not claim a process survived a service/process death unless verified.
10. A failed cleanup retains an ORPHANED/blocked state and any required Rootfs lease or recovery marker.

## 2. High-level system

```text
                   Onboarding UI              Terminal UI
                        |                         |
                        +-----------+-------------+
                                    |
                           TerminalRuntimeClient
                                    |
                              Runtime IPC
                   +----------------+----------------+
                   |                                 |
            Deployment Service                Session Service
                   |                                 |
          Deployment Coordinator             Session Registry
                   |                                 |
       +-----------+-----------+             Session Supervisor
       |           |           |                     |
    Download    Verify      Extract                 PTY Host
       |           |           |                     |
       +-----------+-----------+                     |
                   |                           Backend Registry
             Initialization                          |
                   |                    +------------+------------+
             Rootfs Registry             |            |            |
                   |                    PRoot       PRORoot       Chroot
                   |                    |            |            |
                   +--------------------+------------+------------+
                                        |
                                  Installed Rootfs
                                        |
                              Terminal Emulator Adapter

                         Android Host Shell
                      (post-install host mode only)
```

## 3. Process and ownership model

### UI process

Owns Compose state, navigation, user consent presentation, view models and a reconnectable Runtime Client. It must not own Linux process trees, PTY descriptors, backend temporary directories, root authorization sessions or deployment worker pools.

### Deployment process

A dedicated process owns active download/extraction/initialization jobs, durable deployment task transitions, cancellation, progress/log sequencing and exclusive Rootfs leases. It can outlive the onboarding Activity. A notification deep link returns to the onboarding route and restores the durable task snapshot; it must not open a legacy Downloader screen.

### Session process

A dedicated process owns all active Linux sessions, PTY master descriptors, reader/writer loops, terminal resize operations, process waiters, backend plans, namespace handles/markers and shared Rootfs leases. The process exposes only primitive/parcelable-safe IPC messages and bounded output streaming. No process-local Kotlin objects, callbacks, StateFlow instances or native handles cross Binder.

The session process may host multiple independent sessions. Each session has its own state machine, PTY, process group, backend resources, output sequence and Rootfs lease.

### Recovery

Persistent metadata is stored separately from process-local handles. On service restart, each persisted RUNNING session must be reconciled against verifiable process/namespace ownership. If the original process cannot be proven alive and reconnectable, mark the record ORPHANED or INTERRUPTED; do not fabricate a live PTY. Chroot namespace markers are a special cleanup anchor and require consented root recovery.

## 4. Deployment pipeline

Deployment is a backend-neutral pipeline:

```text
Resolve Artifact
  -> Acquire Exclusive Rootfs Lease
  -> Download to Staging
  -> Verify Artifact Identity + SHA-256
  -> Safe Archive Inspection
  -> Extract to Staging Rootfs
  -> Initialize Guest
  -> Verify Required Files + ABI + Metadata
  -> Atomic Catalog Activation
  -> Release Exclusive Lease
```

Download, verification, archive path validation, extraction and catalog publication must not invoke Android `/system/bin/sh`. Extraction must reject path traversal, unsafe links, device-node abuse and archive entries escaping the staging root. Installation writes to a staging directory and only publishes after all verification succeeds. Cancellation and process death must leave either the previous installed Rootfs or a recoverable staging record, never a partially registered guest.

Guest initialization is a dedicated contract. It may perform filesystem mutations directly and may invoke a narrowly defined guest initialization executor only when required. The executor must not be silently borrowed from the selected interactive backend. It must not use Android host shell as a generic command runner. The initialization profile must declare required operations, expected files and postconditions.

## 5. Rootfs model and leases

Rootfs identity is independent of session identity and backend identity. One Rootfs can support multiple sessions if its metadata and backend capabilities allow it.

Lease modes:

- Shared: session execution and other explicitly read-compatible operations.
- Exclusive: install, replace, repair, migration, catalog removal and other mutations.

Lease acquisition must be cross-process safe. Lease ownership must be released only after PTY descriptors, process descendants, backend helpers and mounts are closed. Chroot cleanup failure retains a persistent namespace marker and blocks unsafe Rootfs mutation or conflicting launches.

The Rootfs registry stores stable IDs, distro/release/architecture, canonical path, artifact checksum/source identity, initialization schema, installation status and compatible backend metadata. User-controlled IDs and paths are validated and canonicalized.

## 6. Backend architecture

### Stable SPI

The backend SPI describes:

- Backend ID and display metadata
- Execution class (unprivileged userspace, privileged, host)
- Capabilities and unsupported features
- Device/rootfs preflight
- User consent requirements
- Launch request and immutable launch plan
- Process attachment and exit observation
- Resize/signal support where backend-specific
- Cleanup handle and cleanup result
- Recovery metadata and orphan detection

The API module must not import implementation modules. Backend implementations may depend on API and approved low-level runtime primitives, but not on each other.

### Initial implementations

- PRoot: use only the packaged ZeroStudio PRoot binary/library and loader; no duplicate download path.
- PRORoot: independent runtime location, validation, arguments, environment and teardown.
- Chroot: explicit consent, standard-su authorization, UID 0 verification, ABI and command preflight, private mount namespace, minimal mounts, reverse teardown and orphan recovery.
- Android Host Shell: separate post-install host-mode adapter; never returned as an onboarding Linux backend.

### Backend switch transaction

A switch is coordinated by Session Supervisor and represented as a durable transaction:

```text
REQUESTED
 -> VALIDATING_TARGET
 -> CAPTURING_CONTEXT
 -> STOPPING_OLD_SESSION
 -> CLEANING_OLD_BACKEND
 -> RELEASING_OLD_LEASE
 -> ACQUIRING_NEW_LEASE
 -> PREPARING_NEW_BACKEND
 -> STARTING_NEW_SESSION
 -> RESTORING_CONTEXT
 -> COMMITTED
```

Failure states include CANCELLED, ROLLED_BACK, CLEANUP_BLOCKED and ORPHANED. The old backend is not considered stopped until its process tree, PTY, helper processes and backend-specific resources are verified closed. If cleanup is uncertain, the new backend must not start against a conflicting Rootfs.

The UI may remain mounted while the underlying session is replaced. The runtime must explicitly communicate that the Linux process restarts and arbitrary in-memory process state is lost.

## 7. PTY and terminal I/O

The session service owns the PTY master and all native descriptor operations. A session I/O contract includes:

- Attach/detach client
- Input bytes
- Output chunks with monotonically increasing sequence numbers
- Resize (columns/rows and pixel dimensions if supported)
- Signal/control events
- Process exit and error events
- Backpressure and bounded buffering
- Replay/resync or explicit output-gap reporting
- Client reconnect and session ownership validation

Output delivery must not block the PTY reader. Slow clients are handled by bounded queues and gap signaling. Closing a session closes the master descriptor, cancels reader/writer jobs, waits for process termination and only then proceeds to backend cleanup and lease release.

The terminal emulator is integrated through an adapter that converts emulator input/output/resize callbacks into the runtime client protocol. It does not own the Linux process.

## 8. Session state and persistence

A session record includes stable session ID, Rootfs ID, backend ID, execution class, launch profile reference, created/updated timestamps, last-known phase, process identity metadata, terminal dimensions, working directory/environment profile reference, output sequence checkpoint and recovery status.

Sensitive environment values and arbitrary command content should not be persisted by default. Persist references to named profiles or user-approved restoration settings instead.

Persisted state machine transitions are validated and versioned. A RUNNING record after process death is reconciled to INTERRUPTED/ORPHANED unless process identity and IPC attachment are verifiably restored.

## 9. UI composition

The runtime UI is split into independent routes/components:

- Onboarding route: distro/version selection, deployment progress/logs, cancel/retry/recovery and first shell.
- Terminal route: terminal emulator, tab/session switcher, status, input toolbar and session controls.
- Session manager: create/stop/reconnect/close and Rootfs association.
- Backend selector: backend capability, preflight and consent disclosure.
- Rootfs manager: installed distro/version/architecture, integrity state, storage and removal.
- Host Shell route: post-install only, visually distinct from Linux guest sessions.

UI state is a projection of IPC snapshots and streams. Navigation and Activity recreation must not recreate or destroy runtime-owned sessions.

## 10. Dependency direction

```text
runtime-ui -> runtime-client -> runtime-ipc-contracts
runtime-service -> session-api + deployment-api + rootfs-api
session-impl -> pty-api + backend-api + rootfs-api + process-api
backend-proot/proroot/chroot -> backend-api + approved low-level APIs
deployment-impl -> deployment-api + rootfs-api + archive/download APIs
rootfs-impl -> rootfs-api + storage/locking APIs
terminal-emulator-adapter -> runtime-client + terminal-emulator
android-host-shell -> host-shell-api (post-install feature only)
```

No dependency from runtime core to `:terminal:app`. During migration, adapters may depend on existing low-level components, but the dependency direction must be inverted before legacy terminal ownership is removed.

## 11. Observability and validation

Every deployment/session/backend operation emits structured events with stable operation/session IDs, phase, timestamp, severity and typed error code. Logs must not expose credentials, root-manager tokens or sensitive environment values.

Validation layers:

- Pure JVM contract/state-machine tests
- Filesystem and archive safety tests
- Android service/IPC and process lifecycle instrumentation
- PTY descriptor and stream stress tests
- Backend-specific fake-runner tests
- Unrooted device tests for PRoot and PRORoot
- Rooted device tests for Chroot across compatible standard-su managers
- Rootfs distribution/release/architecture matrix
- Activity/process death and service restart recovery tests
- Long-running multi-session resource and leak tests

A green JVM test suite does not prove a backend works on a real device. CI, emulator and physical-device evidence must be recorded separately.


## 12. Runtime as a general execution service

The runtime is not limited to visible terminal windows. Its session supervisor supports interactive and headless execution through one lifecycle implementation.

### Session I/O profiles

- **PTY interactive**: allocate a PTY, attach the terminal emulator, stream bytes, resize and signal.
- **PTY service**: allocate a PTY for a service or shell-provider client without rendering a terminal UI.
- **Pipes/non-TTY**: capture stdout and stderr separately for command/build tasks; no PTY is allocated unless requested.
- **Detached**: keep a service-owned or persistent session alive without a currently attached UI/client, subject to policy and notification/background execution requirements.

PTY and pipe modes share process supervision, backend launch, Rootfs leases, event sequencing, cancellation and cleanup. They must not fork separate backend implementations.

### Session ownership and caller API

A session request identifies caller/client, Rootfs ID, backend selection policy, execution profile, command or shell profile, working directory, environment profile, I/O mode, timeout, resource limits and lifecycle policy. The runtime validates the request and returns a stable session ID plus a scoped attach/observe/stop capability. Raw process handles and file descriptors never leave the service process.

Service consumers subscribe to structured events and output streams over IPC. They can detach and reattach when authorized. Caller death is handled according to the declared lifecycle policy rather than an implicit Activity callback.

### Command/task execution

A command task is a managed non-interactive session with:
- explicit executable/argv or approved shell profile;
- bounded environment and working directory;
- stdout/stderr streams with sequence numbers;
- timeout, cancellation and exit status;
- output quotas/backpressure;
- Rootfs lease and backend cleanup;
- optional artifact/log retention policy.

A build worker may request a long-running headless session, but it must use the same supervisor and resource accounting. Build cancellation stops the process tree and waits for backend cleanup before releasing the Rootfs lease.

### Shell provider facade

A future `:terminal:shell` module should consume the stable Runtime Client API. It may adapt runtime sessions into higher-level shell abstractions (interactive shell, execute command, stream output, cancellation, shell capability discovery), but must not create its own PTY/process owner or duplicate backend implementations.

### Runtime client capability surface

The client should expose separate capabilities for:
- catalog/distribution discovery and Rootfs management;
- deployment task creation/observation/cancellation;
- interactive session creation/attach/detach/input/resize/signal;
- headless command/task creation/observe/output/cancel;
- service-owned session lease renewal/release;
- backend discovery/preflight/switch;
- shell-provider integration.

Every operation is authorized and scoped. IPC protocol versioning, caller identity checks, bounded payloads and output flow control are mandatory.

### Lifecycle and background execution

Android background execution limits still apply. The runtime must use appropriate foreground-service types/notifications where required, respect user-visible work requirements and stop work when its owner policy expires. Persistent means managed/recoverable, not permission to bypass Android process/background restrictions.
