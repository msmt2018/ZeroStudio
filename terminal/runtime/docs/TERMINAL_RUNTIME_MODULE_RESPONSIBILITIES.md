# Terminal Runtime Module Responsibilities

## Purpose

This document defines the logical and Gradle module boundaries for the independent ZeroStudio terminal product. The package tree may be introduced incrementally, but ownership and dependency rules are normative.

## Target Gradle module map

The following is the target decomposition. Do not create every module as an empty shell; introduce each module when its API/implementation boundary is ready and migrate source with compiling dependency edges.

| Module | Responsibility | Must not own |
|---|---|---|
| `:terminal:runtime` | Product facade, module composition and compatibility entry point during migration | UI-owned process/PTY resources |
| `:terminal:runtime:api` | Stable public models and client-facing interfaces | Android service implementation, backend binaries |
| `:terminal:runtime:ipc` | Versioned IPC message schema, validation and stream protocol | Process-local objects/native handles |
| `:terminal:runtime:client` | Typed client, connection/reconnect, request correlation, stream collection | Linux processes, PTY descriptors |
| `:terminal:runtime:service` | Android services, foreground lifecycle, dependency composition and IPC dispatch | Compose screens |
| `:terminal:runtime:deployment-api` | Deployment request/snapshot/progress/task/event contracts | Download implementation |
| `:terminal:runtime:deployment` | Artifact resolution, download, verification, safe extraction, initialization orchestration and activation | Interactive PTY/backend process |
| `:terminal:runtime:rootfs-api` | Rootfs identity, metadata, registry and lease contracts | Distro-specific shell scripts |
| `:terminal:runtime:rootfs` | Catalog persistence, canonical path validation, integrity, leases, staging/activation and lifecycle | Terminal UI |
| `:terminal:runtime:backend-api` | Backend descriptors, capabilities, preflight, launch/cleanup/recovery contracts | Specific backend implementation |
| `:terminal:runtime:backend-proot` | PRoot-specific launch, environment, mounts, temp resources and teardown | PRORoot/Chroot implementation |
| `:terminal:runtime:backend-proroot` | PRORoot-specific runtime, launch, environment and teardown | PRoot/Chroot implementation |
| `:terminal:runtime:backend-chroot` | Root consent, su protocol, namespace, mount/chroot and recovery | Unprivileged backend implementation |
| `:terminal:runtime:pty-api` | PTY session, I/O, resize, signal and lifecycle contracts | UI or distribution setup |
| `:terminal:runtime:pty-android` | Android/JNI PTY allocation and descriptor operations | Backend policy and UI |
| `:terminal:runtime:process` | Process supervision, process-group handling, waiters and cleanup primitives | Rootfs catalog policy |
| `:terminal:runtime:session-api` | Session models, launch profiles, snapshots and state transitions | Android service/Compose |
| `:terminal:runtime:session` | Session supervisor, session registry, session lifecycle and backend switch transactions | UI navigation |
| `:terminal:runtime:storage` | Durable metadata, schema migrations, atomic records and cross-process locks | Runtime business policy |
| `:terminal:runtime:emulator` | Terminal emulator adapter and terminal I/O translation | Linux process ownership |
| `:terminal:runtime:ui` | Compose routes, screens, ViewModels and UI state projection | Direct PTY/native access |
| `:terminal:runtime:ui-onboarding` | First-run distribution/deployment flow and initial terminal handoff | Android host shell |
| `:terminal:runtime:ui-terminal` | Regular terminal, tabs, session manager and toolbar | Deployment internals |
| `:terminal:runtime:ui-rootfs` | Installed Rootfs catalog and management screens | Session process ownership |
| `:terminal:runtime:ui-backend` | Backend selection, capability/preflight presentation and Chroot consent | Root authorization itself |
| `:terminal:runtime:host-shell` | Post-install Android Host Shell mode | Rootfs onboarding/bootstrap |
| `:terminal:runtime:testkit` | Fake backend/PTY/root runner, filesystem fixtures and lifecycle test helpers | Production runtime state |

## Existing module migration

The current branch has a single Android library at `:terminal:runtime` with packages for backend API/implementations, deployment, Rootfs, process resources, client, IPC and services. The first migration milestone should keep this compiling module as a composition boundary while stabilizing APIs. Split modules only when dependency edges are demonstrated by code and tests.

The current runtime module depends on `:terminal:emulator` and `:core:chatai:workspace`. These dependencies must be audited:

- Terminal emulator rendering can be reused through an adapter; the runtime must own PTY/session lifecycle.
- Workspace Rootfs download/bootstrap can be reused temporarily behind a deployment adapter, but the runtime's stable deployment API must not expose Workspace implementation types.
- The Workspace PRoot shell runner is not an acceptable permanent deployment executor and must not make Android host shell a hidden onboarding dependency.
- The final runtime must not depend on `:terminal:app`.

## Responsibility rules

### API modules

- Kotlin/JVM where possible; Android-specific types belong only in Android adapters.
- Immutable validated models.
- Stable IDs and explicit schema versions.
- No concrete backend or Activity dependencies.
- Errors are typed and machine-readable.

### Implementation modules

- One owner for each resource.
- Explicit dispatcher/executor ownership.
- Cancellation-safe startup and cleanup.
- No swallowed cancellation exceptions.
- Cleanup results distinguish complete, partial, blocked and orphaned.
- Cross-process state uses durable storage and IPC, not shared in-memory objects.

### UI modules

- Compose Material 3 and unidirectional data flow.
- UI observes state; it does not own Linux resources.
- Loading, empty, error and success states are explicit.
- Onboarding and regular terminal may share emulator components but have separate navigation and workflow state.
- Backend selection displays execution class and required permissions before launch.

### Native PTY module

- RAII for native resources.
- JNI local references and exceptions handled on all paths.
- Thread attach/detach is scoped and correct.
- File descriptors close exactly once.
- Reader/writer shutdown is bounded and testable.
- No native process/FD handle crosses Binder.

## Module creation sequence

1. Stabilize contracts inside the current module and add API compatibility tests.
2. Extract `api`, `ipc`, `deployment-api`, `rootfs-api`, `backend-api`, `pty-api` and `session-api` as pure Kotlin modules.
3. Extract storage, process, PTY Android adapter and backend implementations.
4. Extract deployment and session service composition.
5. Extract emulator adapter and UI modules.
6. Extract onboarding, regular terminal, Rootfs manager and backend picker screens.
7. Isolate Android Host Shell behind a post-install-only feature boundary.
8. Remove legacy terminal runtime ownership and then remove temporary compatibility adapters.

A module is considered complete only when it has production source, tests, documented API and an enforced dependency boundary. Empty Gradle modules do not count as delivered functionality.


## Additional runtime API surfaces for headless and service consumers

The module map must cover all execution modes, not just Compose terminal UI.

| Module | Additional responsibility |
|---|---|
| `:terminal:runtime:execution-api` | Typed headless command/task requests, stdout/stderr events, exit results, timeout and cancellation contracts |
| `:terminal:runtime:execution` | Command/task orchestration on the common session supervisor; no independent process owner |
| `:terminal:runtime:shell-api` | Stable shell-provider abstractions for other modules; interactive and non-interactive shell contracts |
| `:terminal:runtime:shell-provider` | Adapters exposing approved Rootfs/backend profiles to shell consumers |
| `:terminal:runtime:service-client` | Service-consumer client, scoped capabilities, lease renewal and reconnect |
| `:terminal:runtime:policy` | Caller authorization, command/profile allowlists, concurrency, quotas and lifecycle policy |

A future `:terminal:shell` feature/module is a consumer or higher-level facade over these APIs. It must not duplicate PTY, process supervision, Rootfs lease or backend code. The runtime must also remain usable without that module.

### Runtime consumers

- Compose onboarding UI
- Regular terminal UI and multi-tab session manager
- Other Android Activities
- Application services and background build workers
- Build systems and project automation
- A future `:terminal:shell` API/facade
- Trusted internal tools that need bounded Rootfs command execution

Consumer-specific UI and orchestration belong to the consumer. Linux process execution, PTY, backend, Rootfs and cleanup ownership remain in Runtime.
