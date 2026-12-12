# Document Model P1 — Source Map Delta

> Date: 2026-12-12.
> Main status: merged into `main` through PR #616 and PR #618. Audited HEAD: `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`.
> Baseline: `EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md`, section 3 (`document-model`).

## Scope alignment

This increment implements four planned production files in the document-model owner module:

| Source | Main status | Responsibility |
|---|---|---|
| `DocumentRevisionState.kt` | SOURCE | Immutable document revision, generation fencing, dirty projection and external revision. |
| `DocumentDirtyTracker.kt` | SOURCE | Exact-version savepoint tracking, stale asynchronous save rejection and replacement baseline. |
| `DocumentCoordinateBridge.kt` | SOURCE | Version-bound UTF-8 Long byte offsets to Piece Tree UTF-16 Int offsets/ranges. |
| `DocumentTransactionCoordinator.kt` | SOURCE | Expected-version admission, coordinate preflight, atomic Piece Tree commit, revision/dirty advancement and post-commit range calculation. |
| `DocumentDirtyTrackerTest.kt` | TEST SOURCE | Commit/savepoint ordering, late saves, replacement baseline and invalid versions. |
| `DocumentCoordinateBridgeTest.kt` | TEST SOURCE | UTF-8 scalar boundaries, UTF-16 mapping, version mismatch and range mapping. |
| `DocumentTransactionCoordinatorTest.kt` | TEST SOURCE | Atomic edit, stale expectedVersion, scalar-boundary rejection, read-only policy and generation-fenced save completion. |\n| `DocumentSnapshotLeaseRegistry.kt` | SOURCE | Owner-side snapshot acquisition fence and retained lease lifecycle. |\n| `DocumentSnapshotLeaseRegistryTest.kt` | TEST SOURCE | Snapshot validity across owner/storage close, acquisition rejection and close/read races. |

## Ownership rules

- `:document-storage` remains the sole Piece Tree text store. The coordinator invokes its atomic byte-edit operation; it does not duplicate storage or flatten the document.
- Public document offsets remain UTF-8 byte offsets represented by Long. Piece Tree offsets remain UTF-16 Int and are reachable only through the version-bound bridge.
- A transaction is admitted only when its expected version matches both the coordinator revision and current storage version.
- Every edit endpoint is preflighted through the same version-bound sparse coordinate index. UTF-8 scalar interiors and line-terminator interiors are rejected.
- The Piece Tree performs the atomic batch mutation. Only after it returns a newer version do revision and dirty state advance.
- `EditResult.changedRanges` are calculated in post-commit byte coordinates; replacement byte lengths are measured as strict UTF-8.
- Save completions are bound to the generation captured when the save began. A previous lifecycle generation cannot mark a replacement document clean.
- The injected storage is caller-owned and must not be mutated outside the document-model coordinator once this coordinator is installed as the document mutation gateway.

## Deliberate non-goals for this increment

- This does not yet migrate `PieceTreeEditorDocument.kt` out of document-storage; that remains the next owner migration step.
- It does not yet publish Flow Event events. The event adapter is being developed separately in `:editor-core:editor-event` against `:flow-event:flow-event-core`; the next integration step is a post-commit `DocumentChangePublisher` using that adapter.
- It does not add a second page cache, text buffer, event bus, or full-document String.
- It does not claim that these sources are wired into the public `EditorDocument` facade until the owner migration is completed.

## Validation state

Source and test source are present. BUILD and UNIT_TEST are not marked passed until Gradle tasks run successfully against the exact branch head.


## Main merge reconciliation — 2026-12-12

This delta is now a record of code already present on main, not a pending branch proposal. The current inventory is five production sources and five test sources. PR #616 supplied the coordinate/revision bridge foundation; PR #618 added the dirty tracker, transaction coordinator and snapshot lease work.

The implementation boundary remains unchanged: Piece Tree is still owned by document-storage, and `PieceTreeEditorDocument.kt` is still the public owner there. The document-model transaction coordinator and snapshot lease registry are not yet fully wired into the public EditorDocument path. Flow Event publication is also not yet connected to successful document commits.

Validation is still SOURCE / TEST SOURCE only. Do not mark BUILD or UNIT_TEST passed without exact-head Gradle results for document-model and document-storage.
