# Android Agent Recovery Storage

This module provides durable Android storage for Agent runtime checkpoints, tool invocation
ledger records, and recovery leases.

## Public entry point

Create one application-scoped [AgentRecoveryStorage] instance:

```kotlin
val recoveryStorage = AgentRecoveryStorage.open(applicationContext)
val recoveryStore = recoveryStorage.store
```

Inject `recoveryStore` into `DefaultAgentRuntime` through its `recoveryStore` constructor
parameter. Keep the storage owner alive for the process lifetime and close it when that owner is
disposed.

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

The composition root owns both `recoveryStartup` and `recoveryStorage`; close them when that
owner is disposed. Closing the startup gate does not close the runtime or database.

## Durability and concurrency

- Checkpoints use a run ID primary key and a conditional version update.
- Invocation records use the composite key `(runId, invocationId)` and conditional state updates.
- Recovery leases use a run ID primary key. Acquisition inserts a new lease or atomically replaces
  an expired lease; an unexpired lease is never re-entrant, including for the same owner.
- Lease renewal requires the matching owner and an unexpired lease.
- Lease release deletes only the matching owner's lease.
- All operations exposed through `TransactionalAgentRunRecoveryStore` execute in a Room
  `withTransaction` transaction.
- Destructive migration fallback is intentionally not configured. An unknown schema version
  must fail rather than erase recovery history.

The database schema is exported through KSP to the module's `schemas/` directory. Future schema
changes must add and test explicit Room migrations before incrementing the database version.

## Recovery behavior boundary

This module implements persistence only. Recovery policy is owned by Agent Runtime. A tool
invocation persisted as `STARTED` is not replayed automatically because its external side effect
may have completed before process death. Permission is evaluated again when a recoverable run
resumes; approval decisions are not restored from disk.
