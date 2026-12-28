# Android Agent Recovery Storage

This module provides durable Android storage for Agent runtime checkpoints, tool invocation
ledger records, and recovery leases.

## Public entry point

Create one application-scoped [AgentRecoveryStorage] instance:

```kotlin
val recoveryStorage = AgentRecoveryStorage.open(applicationContext)
val recoveryStore = recoveryStorage.store
```

Pass `recoveryStore` to `DefaultAgentRuntime` as its `recoveryStore` dependency. Keep the
storage owner alive for the process lifetime and close it when that owner is disposed.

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

This module implements persistence only. Application startup must explicitly call
`DefaultAgentRuntime.recoverUnfinishedRuns()` after the runtime and its tool registry are ready.
Recovery remains conservative: a tool invocation persisted as `STARTED` is not replayed
automatically because its external side effect may have completed before process death.
