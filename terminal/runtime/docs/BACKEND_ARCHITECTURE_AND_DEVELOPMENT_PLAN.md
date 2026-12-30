# Terminal Linux Backend Architecture and Development Plan

## Goals

The terminal runtime supports independent Linux execution backends. Backend selection, preparation, launch, monitoring, and teardown are owned by the backend implementation selected for the installed Rootfs. The session service owns only the PTY transport, session state, IPC, and shared Rootfs lease. It must not embed backend-specific command construction.

Supported backend identifiers:

- `proot`: the in-tree `:terminal:proot` executable, loaded through the Android system linker.
- `proroot`: the separately installed PRORoot runtime, with its own executable, validation, environment and lifecycle.
- `chroot`: a privileged Linux rootfs execution backend. It is available only after explicit user consent and successful root-manager authorization.

Android's `sh` or shell is not a selectable Linux backend. A root helper may use the command protocol required by `su -c`; that is a narrowly scoped privileged bootstrap mechanism, not a guest runtime and not a fallback backend.

## Module and package boundaries

All implementations live below `:terminal:runtime` and use separate packages:

- `backend/api`: stable backend IDs, immutable launch request/plan contracts, capability declarations, backend interface, registry and typed failures.
- `backend/proot`: only PRoot binary validation, Android linker invocation, PRoot argument policy, temporary directory and environment.
- `backend/proroot`: only PRORoot installation validation, binary invocation, temporary directory and environment.
- `backend/chroot`: root consent gate, standard-su authorization, root capability checks, mount namespace setup, bind mounts, chroot command construction, and reverse-order teardown.
- `service`: backend-neutral session/PTY lifecycle and IPC. It resolves a backend from the persisted Rootfs backend ID and delegates launch-plan creation.
- `rootfs`: Rootfs catalog, integrity validation, installation, leases and persistent metadata. The metadata backend ID is authoritative; no silent backend fallback is allowed.

Each backend must have independent source files and tests. Backend code must not import another backend implementation. Shared code is restricted to the API contracts and carefully reviewed low-level utilities.

## Backend contract

A backend receives a validated Rootfs ID and canonical Rootfs directory, app-private files directory, native library directory, working directory, environment entries, requested backend arguments and terminal dimensions. It returns a launch plan containing the exact executable, argv (excluding argv[0]), environment and working directory. The service starts the PTY from that plan and does not reinterpret backend arguments.

Backend IDs are persisted values. The installed Rootfs backend ID is the default only; a session may explicitly select another registered backend. Unknown IDs fail closed. Each backend independently validates Rootfs compatibility and never falls back to another backend.

### Bootstrap and interactive shell boundary

Every backend must start its environment-preparation wrapper with a non-login POSIX shell (`/bin/sh -c`, falling back to another available POSIX-compatible shell only when necessary). The wrapper prepares guest variables, working directory and environment snapshots, then executes the requested guest command. It must not source `/etc/profile`, `.profile`, `.bash_profile` or other user login configuration before deployment bootstrap. Interactive login semantics belong to the final guest shell itself (for example, `/bin/bash -l`) and must be applied exactly once. This keeps first-install bootstrap deterministic while preserving normal interactive sessions.

A deployment bootstrap is a one-shot guest command, not a PTY session. It must return the guest command's exact exit code, preserve bounded stdout/stderr diagnostics, enforce a timeout, terminate the backend process on cancellation, close all process streams and release backend temporary resources only after process termination is confirmed.

## PRoot

- Use only the packaged `libproot.so` from the app native library directory.
- Load it through the Android system linker (`linker64` on 64-bit devices, otherwise `linker`).
- Preserve the existing `init-glibc-host.sh` behavior: Rootfs selection, usr-merge repair, runtime library preparation, Android/guest mounts, distribution bootstrap, environment files, guest working directory and interactive shell startup.
- Do not download a second PRoot implementation from terminal:app.
- Validate that the arguments select the registered Rootfs and reject caller-controlled executable paths.
- Use PRoot-specific temporary storage and `--kill-on-exit` semantics.

## PRORoot

- Resolve only the PRORoot installation under the app-private runtime directory.
- Validate its executable, version metadata and architecture independently from PRoot.
- Use its own environment variables and temporary directory.
- Keep PRORoot-specific argument and mount behavior in its package. Do not prepend Android linker or PRoot-only flags unless the PRORoot contract explicitly requires them.
- No automatic fallback to PRoot if PRORoot is missing or invalid.

## Chroot and root-manager compatibility

The app must display a clear explanation before any root request: Chroot grants a root manager the ability to execute a privileged Linux environment, mount guest filesystems and expose selected host devices. The user must explicitly confirm. Only then may the runtime invoke the standard `su -c` authorization protocol.

Compatibility is protocol-based rather than vendor-app-based. Probe known `su` executable locations and use the common `su -c <command>` interface. This covers Magisk, KernelSU, APatch and other managers that expose a compatible su binary. Do not claim support for a manager that does not expose a compatible interface. Do not silently install, patch, or change the device's root configuration.

Before chroot launch:

1. Confirm the explicit consent state for this launch.
2. Request root through `su` and verify the returned effective UID is exactly 0.
3. Verify required commands and kernel facilities.
4. Establish a private mount namespace (or an equivalent verified isolated namespace). If unavailable, refuse to mount; never modify the device's global mount tree as a fallback.
5. Validate the Rootfs path, architecture, executable guest init/shell and required directories.
6. Prepare only the required mounts: proc, sysfs, dev, devpts, and explicitly selected bind mounts. Never mount all host storage by default.
7. Apply restrictive mount flags where supported (for example, nosuid/nodev/noexec where compatible with the specific mount).
8. Execute the guest entry point through `chroot`; do not treat Android's shell as the guest.
9. On controlled exit, cancellation or error, terminate processes still sharing the private mount namespace and unmount in reverse order. A private namespace marker survives forced process/service death; later Chroot startup performs consented root cleanup before any backend or Rootfs replacement is allowed. Keep the in-process Rootfs shared lease until cleanup is confirmed. The guest has root privileges and can potentially create processes in other namespaces; chroot is not a security sandbox.

The root backend must expose capability/preflight results so the UI can explain unsupported devices. A successful `su` prompt alone is not proof that mount namespaces, required filesystems or the guest architecture are usable.

## Shared lifecycle and isolation

- `:terminal:runtime`'s isolated session process owns PTY descriptors, backend process handles, mount namespace handles, output readers and Rootfs shared leases.
- MainActivity and Compose UI own only a Runtime Client and presentation state.
- Deployment and session services remain separate processes.
- Session exit must signal the process group, wait for child/helper termination, close PTY descriptors and reader/waiter threads, run backend teardown, then release the Rootfs lease. Chroot writes a private namespace marker; failed cleanup retains the lease and blocks other backend launches until a later consented Chroot recovery terminates the stale namespace.
- If cleanup cannot be confirmed, retain an explicit failed/orphaned state and do not report resources as released.
- A service restart cannot resurrect an old shell whose process was terminated. Persist metadata and report ORPHANED; create a new session only after explicit user action.
- Output buffering is currently in-memory; persistence of session metadata does not imply terminal scrollback persistence.

## Development phases and acceptance criteria

### Phase 0 — Contract and documentation (implemented)
- Define backend IDs, launch request/plan, capability and error contracts.
- Document backend isolation, root authorization, security model and test matrix.
- Acceptance: no backend imports another backend implementation; unknown backend IDs fail closed.

### Phase 1 — Non-root backends (implementation added; CI pending)
- Implement independent PRoot and PRORoot adapters and separate launcher assets.
- Validate executable paths, Rootfs path, backend-specific environment and per-session temporary storage.
- Add unit tests for valid/invalid paths, wrong Rootfs, missing binaries, unsupported IDs, cleanup and environment validation.
- Acceptance: each backend produces only its own launch plan and never falls back to another backend.

### Phase 2 — Chroot authorization and preflight (implementation added; device matrix pending)
- Implement explicit consent gate and standard-su probe for Magisk, KernelSU, APatch and compatible generic su managers.
- Verify UID 0, supported device ABI, required commands, namespace isolation and filesystem support.
- Add tests with a fake su runner; never require a rooted CI device for unit tests.
- Acceptance: no su process starts without explicit consent; denial, timeout and unsupported su are typed failures.

### Phase 3 — Chroot execution (implementation added; rooted-device validation pending)
- Implement isolated mount namespace, minimal proc/sys/run/tmp/dev/devpts/dev-shm and selected shared mounts, guest shell bootstrap and reverse-order teardown.
- Persist namespace markers, terminate residual namespace processes and recover orphaned namespaces after forced process/service death.
- Acceptance: no host-global mount changes; no Rootfs lease is released while backend cleanup remains unconfirmed.

### Phase 4 — Session service integration (implementation added; CI pending)
- Resolve the backend by RootfsRegistry metadata or an explicit per-session backend override.
- Replace PRoot-only service checks with registry lookup and backend launch-plan delegation.
- Extend IPC with backend catalog and safe launch fields; do not accept arbitrary executable paths or shell commands.
- Run backend startup on a service-owned single worker, allow cancellation during root authorization, and retain the Rootfs lease until backend cleanup is confirmed.
- Block Rootfs replacement and non-Chroot launches while orphaned Chroot namespace markers remain.

### Phase 5 — UI and onboarding (pending)
- Migrate MkSession, TerminalScreen and onboarding from legacy SessionService/TerminalSession ownership to TerminalRuntimeClient.
- Add backend selector based on installed/compatible backend metadata.
- Chroot selection opens ChrootConsentDisclosure before setting rootAccessConfirmed and requesting root.
- Display preflight, authorization, mount, start, running, cleanup and orphan-recovery states.
- Acceptance: Android shell/sh is not shown as an execution backend and no Chroot request reaches the legacy PRoot launcher.

### Phase 6 — Runtime verification
- JVM tests for every backend contract and failure path.
- Android instrumentation for PTY, Binder, process-group cleanup and FD/thread closure.
- Rooted-device matrix for Magisk, KernelSU, APatch and generic standard-su environments.
- Rootfs matrix for Ubuntu/Debian and supported architectures.
- Acceptance: CI reports, rooted-device evidence and mount/process/FD checks are recorded separately. A passing unit test is not evidence of real chroot support.

## Current implementation boundary

The backend API, registry, PRoot and PRORoot launchers, Chroot root authorization/helper, IPC backend catalog, asynchronous service startup, cancellation and cleanup/lease gates are present in this branch. The Rootfs installer accepts all three session backend IDs; its bundled PRoot shell runner remains an installation-only helper.

The archive download, checksum verification and extraction pipeline is shared. Its current Workspace bootstrap adapter still uses the bundled PRoot shell runner as an installation-only host/guest preparation tool; it is not used to launch PRoot sessions when PRORoot or Chroot is selected. Backend-specific initialization parity and a fully backend-neutral native archive/bootstrap executor remain follow-up work.

The app-facing settings selector, MkSession migration, TerminalScreen migration, onboarding migration, and actual root-consent dialog are not yet wired. The legacy terminal path remains active; therefore Chroot is not yet exposed as a selectable UI option. Do not enable it in the legacy Settings enum until the UI is routed through TerminalRuntimeClient.

JVM tests have been added, including generated Chroot helper shell syntax validation. CI compilation, instrumentation, and rooted-device validation are still required before declaring these backends production-ready.

## Security invariants

- Never interpolate untrusted input into a privileged shell command without a dedicated, tested POSIX quoting function; prefer fixed helper arguments and validated canonical paths.
- Never accept arbitrary executable paths over IPC.
- Never use global mount operations as a fallback when namespace isolation fails.
- Never run chroot automatically on app startup.
- Never retain root authority in MainActivity or UI objects.
- Never claim root access, chroot, mount cleanup or backend support without runtime evidence.
