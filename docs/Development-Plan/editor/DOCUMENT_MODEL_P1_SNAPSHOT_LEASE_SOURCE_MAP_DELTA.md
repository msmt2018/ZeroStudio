# Document Model P1 — Snapshot Lease Registry Delta

> Date: 2026-12-12.
> Branch: `feat/editor-model-p1-revision-state-dirty-tracker`.
> Baseline: `EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md`, section 3.

## Source-map alignment

This increment implements the already-planned `DocumentSnapshotLeaseRegistry.kt` production source and its required lifecycle tests. It does not introduce a second snapshot store or alter the public `DocumentSnapshot` contract.

| Planned source | Branch status | Responsibility |
|---|---|---|
| `DocumentSnapshotLeaseRegistry.kt` | SOURCE | Per-document snapshot admission, owner-close fencing, lease release and in-flight operation-safe close. |
| `DocumentSnapshotLeaseRegistryTest.kt` | TEST SOURCE | Owner close/read continuity, rejection of new leases, idempotent release and close-during-suspend-read race. |

## Lifecycle contract

- The registry is scoped to exactly one `DocumentId`; snapshots from another document are closed and rejected.
- `acquire(snapshotFactory)` linearizes admission and registration under the registry lock. The factory is a synchronous, short snapshot capture only; I/O and decoding are excluded.
- `closeOwner()` prevents all later acquisitions but does not invalidate already-issued snapshots.
- Each lease is independently closeable and closes its backing snapshot exactly once.
- If a lease is closed while a suspend read or coordinate operation is in flight, backing-resource close is deferred until the final active operation exits.
- The registry never closes the mutable storage owner. The owner remains responsible for its own Piece Tree lifecycle; retained immutable snapshots own their captured roots.

## Validation state

The production and test sources are present. Gradle BUILD / UNIT_TEST remain unverified on this branch head. Required verification remains:
- `:editor-core:document-model:compileDebugKotlin`
- `:editor-core:document-model:testDebugUnitTest`
- `:editor-core:document-storage:testDebugUnitTest`
