# Independent Terminal Runtime Development Roadmap

## Delivery principles

- The target is a complete independent terminal product, not an incremental feature extension of the legacy `:terminal:app`.
- Work proceeds in vertical slices that compile and have focused tests.
- Existing code is reused only behind runtime-owned interfaces and only after ownership/lifecycle semantics are verified.
- No milestone is marked complete from source presence alone. Each milestone records code review, CI, instrumentation and device evidence separately.
- Do not expose an unfinished backend or onboarding option in production UI.
- Android Host Shell is excluded from all onboarding and Rootfs deployment paths.

## Phase 1 — Product architecture and module responsibilities

Deliver:
- Product overview, architecture, module responsibility and development roadmap documents.
- Explicit ownership model for UI, deployment process, session process, PTY, backend resources and Rootfs leases.
- Dependency graph and target Gradle module map.
- Replacement boundary from legacy `:terminal:app`.

Acceptance:
- A clean app flow can be described without relying on legacy SessionService or Downloader.
- Deployment and interactive backend execution are independent.
- PRoot/PRORoot are identified as unprivileged userspace backends; Chroot is identified as privileged.
- Android Host Shell is explicitly post-install only.

## Phase 2 — Stable API contracts

Deliver versioned contracts for:

1. Deployment: artifact source, request, task ID, phase, progress, logs, cancellation, result and recovery.
2. Rootfs: stable identity, distro/release/architecture, canonical path, integrity, initialization schema, registry and leases.
3. Backend: ID, execution class, capability, preflight, consent, launch request/plan, process attachment, cleanup and recovery.
4. PTY: allocation, byte streams, resize, signals, exit status, backpressure, reconnect and output gap.
5. Session: launch profile, session ID, state machine, persistence, event stream, close and reconnect.
6. Runtime client: protocol version, request correlation, service connection, subscriptions and reconnect behavior.
7. Terminal emulator adapter: input/output/resize bridge without process ownership.

Acceptance:
- APIs do not expose concrete Workspace, legacy TerminalSession, Activity, raw process object or cross-process native descriptor.
- Schema/version compatibility and validation tests exist.
- All launch requests are safe to receive over IPC.

## Phase 3 — Independent services, persistent session registry and Rootfs deployment

Deliver:
- Dedicated deployment and session processes with explicit dependency composition.
- Versioned durable Session Registry, task registry and event sequence storage.
- Service restart reconciliation and accurate INTERRUPTED/ORPHANED state.
- Cross-process Rootfs shared/exclusive leases.
- Rootfs artifact catalog and secure download/verification/extraction/activation pipeline.
- Native or otherwise explicitly constrained guest initializer that does not use Android host shell.
- Notification and UI reconnection to durable deployment state.

Acceptance:
- No live session ownership remains in legacy SessionService.
- Deployment can continue while onboarding Activity is recreated.
- Process death never leaves a false RUNNING session record.
- A Rootfs is published only after integrity and initialization postconditions pass.
- PTY/process ownership remains entirely in the session process.

## Phase 4 — Complete Rootfs initialization and lifecycle

Deliver:
- Distribution/release-specific initialization profiles.
- Filesystem-only initialization where possible.
- Explicit guest command executor contract where unavoidable.
- ABI, dynamic linker, essential directories, shell, package manager and environment validation.
- Shared storage and device mount policies per backend.
- Repair, upgrade, remove, backup/restore metadata and Rootfs migration lifecycle.
- Install cancellation, rollback and interrupted staging recovery.

Acceptance:
- Each supported distro/release has a reproducible initialization test and postcondition manifest.
- Installation does not require an interactive Linux backend to be selected.
- Android `/system/bin/sh` is absent from the onboarding and deployment execution path.

## Phase 5 — Independent execution backends

Deliver:
- PRoot using only the bundled ZeroStudio runtime.
- PRORoot with independent binary/runtime validation and lifecycle.
- Chroot with explicit consent, compatible standard-su protocol, UID 0 verification, private mount namespace, minimal mounts and orphan recovery.
- Common capability/preflight contract with backend-specific error codes.
- Process supervision and deterministic cleanup for every backend.

Acceptance:
- No silent fallback.
- PRoot and PRORoot work without root.
- Chroot only requests root after explicit consent and refuses unsafe global mount fallback.
- Rootfs lease is retained until process, PTY, helper and mount cleanup is confirmed.
- Real-device evidence exists for every backend claimed as supported.

## Phase 6 — Independent Compose UI and onboarding

Deliver:
- Standalone onboarding navigation and deployment progress/log UI.
- Regular terminal page with terminal emulator, input toolbar and session controls.
- Session tabs/list and multiple independent sessions.
- Rootfs manager for distributions, releases and architectures.
- Backend picker with capability/preflight display and Chroot consent.
- Host Shell entry only after onboarding is complete.
- ViewModels using unidirectional data flow and runtime client snapshots/events.

Acceptance:
- UI never creates legacy TerminalSession or directly allocates PTY.
- Activity recreation does not destroy deployment or Linux sessions.
- Notification deep links return to the correct onboarding/session route.
- First Linux shell and regular sessions use the same runtime contracts.

## Phase 7 — Backend switching and recovery

Deliver:
- Durable switch transaction state machine.
- Capture of explicitly restorable session context.
- Old session stop, process-tree/PTY cleanup, backend cleanup and lease release.
- New backend preflight, lease acquisition, PTY creation and session startup.
- Context restoration and UI reconnection.
- Cancellation, rollback, cleanup-blocked and orphan recovery.
- Chroot namespace marker recovery with renewed user consent where required.

Acceptance:
- UI can remain open while the Linux session is replaced.
- UI communicates that Linux processes restart and arbitrary in-memory state is lost.
- No new backend starts while old cleanup is unconfirmed.
- Repeated switching does not leak descriptors, threads, processes, mounts or Rootfs leases.

## Phase 8 — Validation and legacy retirement

Deliver:
- Unit, contract, property, stress and filesystem safety tests.
- Android instrumentation for service IPC, PTY, descriptors, process cleanup and lifecycle.
- Unrooted physical-device tests for PRoot/PRORoot.
- Rooted physical-device tests for Chroot and compatible root managers.
- Distribution/release/architecture test matrix.
- CI build/test/APK workflows and reproducible validation reports.
- Feature-flagged migration, telemetry/error review and removal of legacy terminal ownership.
- Final removal of obsolete legacy PTY/session/deployment paths after parity is demonstrated.

Acceptance:
- New terminal independently completes clean install to interactive shell.
- Multiple installed Rootfs versions can run in separate sessions.
- Service/app restart recovery is correct and resource leaks are tested.
- Legacy terminal can be disabled and removed without losing supported user workflows.
- No production path calls legacy Downloader or legacy SessionService for new runtime sessions.

## Current baseline and next work

PR #674 is an open Draft pull request on `feat/terminal-runtime-core-module`. The current branch contains early deployment, Rootfs, backend, session state and resource ownership code. It is not yet a complete independent terminal product.

The PR's current integration description still identifies the legacy `:terminal:app` SessionService as owner of live Termux TerminalSession objects. The separate session service is not yet a complete PTY streaming implementation. The onboarding and regular terminal UI have not been fully migrated. The current Workspace-based installer adapter still uses a bundled PRoot shell runner for guest bootstrap; this is not an acceptable final Android-host-shell-free deployment architecture and must be replaced or constrained behind a separately verified initializer contract.

The immediate implementation sequence after this documentation phase is:

1. Audit existing source and freeze versioned public contracts without exposing legacy implementation types.
2. Implement persistent Session Registry and full PTY IPC stream in the dedicated session process.
3. Move all live session ownership out of legacy SessionService.
4. Replace the installation-time Workspace PRoot shell runner with a deployment-owned initializer that meets the no-Android-host-shell rule.
5. Complete distribution-specific Rootfs initialization and validation.
6. Integrate the independent onboarding and regular terminal UI.
7. Add switch transaction/recovery and run the full validation matrix.

## Evidence ledger

Every milestone must record:

- Commit SHA and changed files
- CI workflow/run IDs and exact result
- Unit and instrumentation test counts/results
- Device model, Android version and ABI for physical-device evidence
- Root manager and protocol result for Chroot validation
- Rootfs distribution/release/architecture and artifact digest
- Process/FD/thread/mount/lease cleanup evidence
- Known unsupported cases

A source file existing in the repository is not proof that its feature is operational.


## Cross-cutting capability: interactive and headless sessions

This is not a later optional product add-on. Stable APIs and the session supervisor must be designed from the beginning to support sessions with or without a terminal UI.

The API milestone must include:
- I/O mode: PTY, stdout/stderr pipes, or detached/no-stream execution where explicitly allowed.
- Session purpose: interactive, onboarding, service, build task or shell provider.
- Lifecycle owner: attached client, service lease, bounded task or persistent runtime record.
- Launch profile: Rootfs ID, backend policy, command/shell profile, environment, working directory and terminal dimensions when applicable.
- Resource policy: timeout, output quota, concurrency, CPU/memory limits where enforceable.
- Attach/observe/stop capabilities and authorization scope.

The service milestone must implement all modes on the same Session Supervisor. Do not create a second process runner for build workers or shell APIs.

The UI milestone must provide interactive screens, while non-UI consumers use the typed client/service API. The `:terminal:shell` integration is a consumer-facing facade and must not become a second PTY/backend implementation.

Additional acceptance tests:
- Start a Rootfs command session without launching an Activity.
- Start a headless build command and capture stdout/stderr/exit status.
- Start an interactive PTY session, detach UI, reattach and continue if lifecycle policy permits.
- Let a service-owned session continue after its initiating Activity is destroyed.
- Cancel a task and verify process descendants, PTY/pipes, backend helpers and Rootfs lease are cleaned.
- Deny unauthorized callers and out-of-policy commands.
- Verify Android background execution/foreground-service policy is respected.
