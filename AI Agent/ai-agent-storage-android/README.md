# Android Agent Storage

This module provides durable Android storage for Agent run snapshots, event history, recovery
checkpoints, tool invocation ledger records, and recovery leases.

## Durable run history

Create one application-scoped [AgentRunStorage] instance:

```kotlin
val runStorage = AgentRunStorage.open(applicationContext)
val runStore = runStorage.store
```

Inject `runStore` into `DefaultAgentRuntime` through its `store` constructor parameter.
Snapshots and their event history are stored in `zerostudio-agent-runs.db`. Event append and
snapshot sequence advancement are committed atomically in one SQLite transaction. Event
observation emits the stored history in ascending sequence order and then emits only newly
committed events.

## Crash recovery storage

Create one application-scoped [AgentRecoveryStorage] instance:

```kotlin
val recoveryStorage = AgentRecoveryStorage.open(applicationContext)
val recoveryStore = recoveryStorage.store
```

Inject `recoveryStore` into `DefaultAgentRuntime` through its `recoveryStore` constructor
parameter. Checkpoints, invocation ledger records, and leases are stored separately in
`zerostudio-agent-recovery.db`.

The two storage owners are intentionally separate: the run store owns the durable public
`AgentRunSnapshot` and `AgentEventEnvelope` history, while the recovery store owns private
execution checkpoints and side-effect recovery metadata. Both owners should live for the
application process lifetime and be closed by their composition root.

## Startup ordering

Recovery must begin only after the application has registered all persisted Agent tool adapters.
A temporarily incomplete registry can make valid checkpoints appear incompatible because tool
descriptor-version validation is intentionally fail-closed.

The application composition root should own an `AgentRuntimeRecoveryStartup` and invoke it once
after tool registration:

```kotlin
val recoveryStartup = AgentRuntimeRecoveryStartup(runtime::recoverUnfinishedRuns)

// Call from the application startup coroutine after all tool adapters are registered.
val recoveryResults = recoveryStartup.recoverAfterToolRegistration()
```

The startup gate serializes concurrent calls and caches the first completed result. If recovery
throws an exception, the exception is propagated and a later call may retry. Per-run blocked or
lease-conflict results are ordinary results and are not retried automatically.

The composition root owns the runtime, startup gate, and both storage owners. Close them when that
owner is disposed. Closing the startup gate does not close the runtime or databases.

## Durability and concurrency

- Run snapshots use a run ID primary key and compare-and-set updates against the persisted
  sequence.
- Events use the composite key `(runId, sequence)`; duplicate sequence insertion is rejected.
- Event append and snapshot sequence advancement share one Room transaction.
- Unfinished run lookup is indexed by status and creation time.
- Checkpoints use a run ID primary key and a conditional version update.
- Invocation records use the composite key `(runId, invocationId)` and conditional state updates.
- Recovery leases use a run ID primary key. Acquisition inserts a new lease or atomically replaces
  an expired lease; an unexpired lease is never re-entrant, including for the same owner.
- Lease renewal requires the matching owner and an unexpired lease.
- Lease release deletes only the matching owner's lease.
- Recovery operations execute in Room `withTransaction` transactions.
- Destructive migration fallback is intentionally not configured. Unknown schema versions fail
  rather than erase run or recovery history.

Both Room schemas are exported through KSP to the module's `schemas/` directory. Future schema
changes must add and test explicit Room migrations before incrementing either database version.

## Recovery behavior boundary

This module implements persistence only. Recovery policy is owned by Agent Runtime. A tool
invocation persisted as `STARTED` is not replayed automatically because its external side effect
may have completed before process death. Permission is evaluated again when a recoverable run
resumes; approval decisions are not restored from disk.
