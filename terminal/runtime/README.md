# Terminal Runtime Core

This Android library is the lifecycle and contract boundary for ZeroStudio terminal deployment and Linux sessions.

## Responsibilities

- Own platform-independent deployment state, progress and event contracts.
- Enforce idempotent deployment admission: a second start request observes the active task instead of starting another task.
- Keep byte progress and step progress explicit. Unknown totals produce an unknown percentage rather than a fabricated value.
- Provide the shared contract layer used by the deployment service and terminal-session service in later implementation batches.

## Process and ownership rules

- The deployment service will own download, archive extraction, Rootfs installation, verification and environment initialization in its dedicated process.
- The terminal-session service will own PRoot, PTY descriptors, Linux shell processes and terminal sessions in a separate process.
- Installed Rootfs files and their registry records outlive the deployment service.
- UI components and MainActivity must not own process handles, PTY descriptors, native runtime objects, worker pools or deployment coroutine scopes.
- Cross-process state must use an explicit IPC contract. Kotlin singleton objects and in-process StateFlow instances are not shared between Android processes.

## Dependency boundary

This module must not depend on terminal:app, Compose UI, Activity classes, Downloader screens or MainActivity. Existing terminal engines are migrated into this boundary through adapters; they are not copied or reimplemented in parallel.

## Current implementation

The first slice provides the deployment state model and synchronized state machine. Service processes, durable task recovery, Rootfs registry, process backend adapters and UI migration are subsequent slices.
