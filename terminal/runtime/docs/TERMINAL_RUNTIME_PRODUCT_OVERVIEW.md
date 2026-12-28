# ZeroStudio Independent Terminal Runtime

## Product definition

`:terminal:runtime` is the implementation foundation of ZeroStudio's next-generation independent terminal product. It is not a helper library whose purpose is to extend the legacy `:terminal:app`. Its end state is to own the complete terminal experience and replace the legacy terminal application's unsuitable PTY, session, deployment and Rootfs runtime paths.

The module must be independently usable by ZeroStudio features and Activities without requiring the legacy terminal session service to create, own or execute a Linux session.

## Product outcomes

The runtime provides the complete lifecycle:

1. Discover and describe supported Linux distributions, releases, architectures and Rootfs artifacts.
2. Download Rootfs archives with resumable or safely restartable transfer semantics where supported.
3. Verify archive identity and integrity before extraction.
4. Extract safely into an isolated staging directory.
5. Initialize the guest using a deployment-owned initialization pipeline that does not depend on Android `/system/bin/sh`.
6. Validate the installed guest and atomically publish it into the Rootfs catalog.
7. Create and manage independent Linux sessions against registered Rootfs instances.
8. Provide PTY transport, terminal emulation integration, process supervision, input/output, resize, signals, exit status and cleanup.
9. Select, preflight, launch, monitor and tear down the chosen execution backend.
10. Expose a standalone Compose onboarding experience and regular terminal/session UI.
11. Recover durable deployment and session metadata after Activity, process or device lifecycle changes.
12. Permit controlled backend changes by replacing the Linux session when the selected backend cannot be changed in-place.

## Two first-class terminal entry paths

### Onboarding terminal

The onboarding terminal is the first-run path from an uninstalled Rootfs to a usable Linux shell. It uses the same runtime service, PTY transport, terminal emulator and session contracts as regular sessions, but has a deployment-focused UI and a constrained set of available operations.

The onboarding path owns or observes these states:

- Distribution selection
- Artifact resolution
- Download
- Integrity verification
- Extraction
- Guest initialization
- Installation validation
- Rootfs registration
- Initial session preparation
- Initial Linux shell running
- Failure, cancellation and recovery

Android Host Shell is not a valid onboarding execution mode. Android `sh` must not be used as the guest bootstrap, Rootfs initialization engine, or an implicit fallback when a Linux backend is unavailable. Deployment must use native file operations, archive tooling with explicit contracts, and a deployment-specific guest initialization executor that is not coupled to the selected interactive session backend.

### Regular terminal

After Rootfs installation, any supported Activity or feature can request a new terminal session through the runtime client. The UI can select an installed Rootfs, execution backend, working directory, environment, startup command and terminal profile.

Multiple sessions may use different registered Rootfs installations and different backend implementations, subject to Rootfs lease and device resource constraints. The UI is not required to remain in the onboarding Activity.

## Rootfs and Linux variety

A Rootfs is a registered filesystem installation, not a terminal session and not a backend. A Rootfs record must identify at least:

- Stable Rootfs ID
- Distribution and release
- Architecture and ABI
- Artifact identity and expected integrity metadata
- Canonical managed Rootfs directory
- Installation schema/version
- Initialization profile and completion state
- Available/compatible backend capabilities
- Creation/update metadata

The catalog must support multiple releases and variants of the same distribution. It must not assume one global Ubuntu installation or one active Linux system.

The same verified Rootfs may be used by multiple sessions when the selected backend and filesystem access policy permit shared use. Mutating operations such as replacement, repair, migration or deletion require exclusive ownership and must not race with active sessions.

## Execution backend policy

The initial backend set is:

- **PRoot**: unprivileged userspace execution using the ZeroStudio-packaged PRoot implementation.
- **PRORoot**: a separately implemented unprivileged execution backend with its own binary/runtime validation and lifecycle.
- **Chroot**: privileged execution requiring explicit user consent and a compatible standard `su -c` protocol, effective UID 0 and verified mount namespace isolation.

PRoot and PRORoot are unprivileged userspace backends. Chroot is not a userspace backend and must be presented as a privileged backend. The architecture may add further unprivileged backends through the backend SPI, but must not misclassify Chroot to satisfy a backend count.

Backend choice is per session unless a Rootfs compatibility policy constrains it. A backend must not silently fall back to another backend. Capability checks and preflight results must be shown before launch.

## Backend switching

A running process cannot generally be migrated from one execution model to another while preserving its process tree, syscall behavior, mount namespace and PTY process identity. Therefore the supported baseline is a session replacement transaction that keeps the terminal UI and session identity/context where possible:

1. Capture restorable session metadata (Rootfs ID, working directory, environment profile, terminal size, selected profile and optional startup command).
2. Warn that running processes and in-memory shell state will be terminated.
3. Stop the old session and wait for its process tree and PTY resources to close.
4. Complete backend-specific cleanup and release the old Rootfs lease.
5. Preflight and start the new backend with a new PTY/process.
6. Restore only explicitly restorable context.
7. Reconnect the existing UI surface to the new session.

This is a UI-continuous, process-restarting switch, not a transparent migration of a live Linux process. If cleanup cannot be confirmed, the transaction fails closed and does not launch a conflicting backend.

## Android Host Shell

Android Shell is a separate host execution mode, not a Linux Rootfs backend. It is only available after the Rootfs installation/onboarding boundary, in regular terminal surfaces where host commands are appropriate.

It must be isolated in its own package and capability descriptor. It must not be reachable from onboarding state machines, Rootfs initialization dependencies, Rootfs backend defaults or guest-session fallback logic.

## Independence and replacement boundary

The new runtime owns:

- Deployment orchestration and durable task state
- Download, verification, extraction and initialization
- Rootfs catalog, leases, integrity and lifecycle
- Backend API, implementations and registry
- PTY allocation and native descriptor ownership
- Process supervision and session state
- Dedicated runtime services and IPC
- Session persistence and recovery
- Terminal emulator integration
- Onboarding and regular terminal Compose UI

The legacy `:terminal:app` may temporarily provide migration adapters or reuse audited low-level components, but it must not remain the owner of the new runtime's PTY descriptors, Linux processes, Rootfs deployment, session state or backend selection. Reuse of the terminal emulator's rendering code is acceptable only behind a stable runtime-owned transport boundary.

## Non-goals and safety boundaries

- This is not a virtual machine and does not provide a separate Linux kernel.
- Chroot is not a security sandbox. A guest with device-root privileges can affect the host and may escape a simple chroot boundary.
- A backend switch does not promise preservation of arbitrary running Linux processes.
- Activity lifetime is not session lifetime.
- A registered Rootfs is not automatically safe to execute; integrity, ABI and backend preflight remain required.
- Android Host Shell is not a substitute for Linux initialization or guest execution.

## Completion definition

The product is not complete until a clean installation can, without invoking the legacy terminal session service:

1. Open the new onboarding UI.
2. Download, verify, extract, initialize and register a supported Rootfs.
3. Start a Linux shell through a selected supported backend.
4. Render and interact with the shell through the new PTY/terminal UI path.
5. Stop the session and verify process, descriptor, thread, mount and lease cleanup.
6. Reopen the regular terminal UI and create additional sessions using other installed Rootfs versions.
7. Restart the app/service and correctly recover metadata without falsely claiming that a dead shell process is still running.
8. Pass automated tests and documented real-device validation for each backend and supported Rootfs profile.


## Runtime usage modes: terminal UI is only one client

The runtime is a general-purpose terminal execution platform. Interactive terminal windows are important clients, but they are not the only reason to create a Linux session. A session may be created with or without an attached terminal UI.

### Runtime session modes

- **Interactive terminal session**: a user-facing terminal tab/window with PTY, terminal emulator, input toolbar, resize, signals and reconnect.
- **Onboarding session**: the first interactive Linux session launched from the installation wizard after Rootfs deployment.
- **Headless Rootfs session**: starts a Linux process/session without opening a terminal Activity. Intended for trusted application services, background jobs, build workers and automation. PTY allocation is optional; the default should be no PTY unless the command requires a TTY.
- **Command execution session**: executes a bounded command or command task inside a selected Rootfs, captures stdout/stderr and exit status, supports timeout/cancellation and resource limits, and closes automatically according to its lifecycle policy.
- **Shell provider session**: exposes a managed shell endpoint/API to other ZeroStudio modules such as a future `:terminal:shell`. The provider can offer interactive PTY shells, non-interactive command execution, or both, with explicit capability and permission scopes.
- **Host Shell session**: Android host environment access, available only after onboarding and isolated from Linux Rootfs execution.

All modes use the same Rootfs catalog, backend preflight, process supervision, resource ownership, session registry and cleanup contracts. They differ in their I/O attachment and lifecycle policy, not by creating a parallel process-management stack.

### Headless and service consumers

A caller can request a Rootfs session through the runtime client by specifying Rootfs ID, backend preference, execution profile, command/shell, environment profile, working directory, TTY policy, timeout and lifecycle owner. The runtime returns a stable session/task handle and streams structured state/output events. A caller may attach later to a retained interactive session when policy permits.

Background services must not hold raw PTY descriptors or process handles. They use a client lease/token and typed IPC. The runtime enforces caller authorization, allowed Rootfs IDs, allowed commands/profiles, concurrency limits and cancellation policy. Untrusted arbitrary command execution must not be exposed as an unrestricted exported service.

### `:terminal:shell` integration boundary

A shell module can be a consumer/facade over Runtime APIs rather than another owner of Linux processes. Its public API may expose shell providers, command execution, interactive shell handles, output streams, exit results and cancellation. The runtime remains responsible for backend selection, PTY/process lifecycle, Rootfs leases and cleanup. A shell provider must declare whether it needs a TTY, which Rootfs/backend modes it supports, whether it is interactive, and who owns cancellation.

### Lifecycle policies

A session launch request declares one lifecycle policy:

- **Attached**: tied to an interactive client attachment; detachment may keep it alive for a configured grace period.
- **Service-owned**: retained while a registered application service owns a valid lease.
- **Task**: bounded execution with timeout/cancellation and automatic cleanup after completion.
- **Persistent**: remains managed by the runtime service across UI detach/recreation and can be explicitly reattached or stopped.

Activity destruction alone never determines the lifetime of service-owned, task or persistent sessions. Process death is reconciled using durable metadata; it does not imply that an arbitrary Linux process can be resurrected.
