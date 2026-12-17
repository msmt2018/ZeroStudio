# document-model implementation status

> Main status: merged; audited at HEAD `170c0cd5bfb203c3b1b6d94b75452a0d60ba0da7`
> Source map: `EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md`, section 3.
> Classification: SOURCE / TEST SOURCE. BUILD / UNIT_TEST are not verified.

## Main branch status\n\nThe P1 sources below are present on `main` after PR #616 and PR #618 merges. Current source inventory is 5 production files and 5 test files. This is not a BUILD/UNIT_TEST pass.\n\n## Production sources

- `DocumentRevisionState.kt`: logical document version, lifecycle generation, dirty projection and external revision.
- `DocumentDirtyTracker.kt`: serialized savepoint updates tied to exact persisted snapshot versions.
- `DocumentCoordinateBridge.kt`: version-bound UTF-8 Long byte offset/range to Piece Tree UTF-16 Int offset/range.
- `DocumentTransactionCoordinator.kt`: expectedVersion check, read-only gate, scalar-boundary preflight, atomic Piece Tree edit batch, revision/dirty advancement and post-commit changed ranges.
- `DocumentSnapshotLeaseRegistry.kt`: per-document snapshot acquisition fence and retained lease lifecycle; rejects new acquisitions after owner close and defers backing snapshot release until active suspend operations finish.

## Test sources

- `DocumentDirtyTrackerTest.kt`: exact savepoint, late/out-of-order save, replacement and invalid version cases.
- `DocumentCoordinateBridgeTest.kt`: Unicode scalar boundary, byte/UTF-16 mapping, stale version and range mapping.
- `DocumentTransactionCoordinatorTest.kt`: atomic edit, post-commit ranges, stale expectedVersion, read-only rejection and lifecycle-generation save fencing.
- `DocumentSnapshotLeaseRegistryTest.kt`: snapshot validity after owner/storage close, new-acquisition rejection, idempotent release and close/read race.

## Wiring status

The transaction coordinator is a production transaction component but is not yet installed as the public `EditorDocument` owner. The current `PieceTreeEditorDocument.kt` in document-storage remains the active owner until its planned migration is completed. Storage must not be mutated outside the coordinator after it becomes the owner mutation gateway.

The snapshot lease registry is implemented as an owner-side lifecycle primitive. The eventual `PieceTreeEditorDocument` migration must route every public `snapshot()` acquisition through this registry and call `closeOwner()` before releasing mutable storage. Existing snapshots must not be invalidated by owner close.

Post-commit Flow Event publication is not yet wired. The planned `DocumentChangePublisher` will publish only committed `EditResult` values through `:editor-core:editor-event` and `:flow-event:flow-event-core` after the transaction lock is released.

## Source-map delta

See `docs/Development-Plan/editor/DOCUMENT_MODEL_P1_SNAPSHOT_LEASE_SOURCE_MAP_DELTA.md` for the lifecycle contract and exact planned-file alignment.

## Validation

No Gradle build or unit-test run has been completed on this exact branch head. Required tasks:

- `:editor-core:document-model:compileDebugKotlin`
- `:editor-core:document-model:testDebugUnitTest`
- `:editor-core:document-storage:testDebugUnitTest`

Do not mark BUILD or UNIT_TEST as passed without exact-head CI evidence.


## Main integration audit — 2026-12-12

- `DocumentTransactionCoordinator` is present but is not yet installed as the public `EditorDocument` owner/mutation gateway.
- `PieceTreeEditorDocument.kt` remains in `:editor-core:document-storage`; migration to document-model is still required.
- `DocumentSnapshotLeaseRegistry` is present, but all public snapshot acquisition paths still need to be routed through it.
- Post-commit Flow Event publication remains unwired; add a publisher after successful commit and after releasing the transaction lock.
- Targeted compile/unit-test status remains UNVERIFIED on the audited main HEAD. Full APK workflow failed earlier in `:editor-core:sora-editor`, which is not proof of a document-model-specific failure.


## Committed transaction event publication — 2026-12-15

`PieceTreeEditorDocument` now implements `EditorDocument.addCommittedTransactionListener`. Successful edit commits publish the immutable transaction identity, origin, base-revision edits and post-commit changed ranges after storage commit and outside the mutation lock. Undo/redo publish explicit full-replacement records because the storage history operation currently does not expose a bounded inverse edit list. Listener failures remain isolated from committed storage state. Flow Event runtime mapping, generation ownership and recovery wiring remain follow-up production work.
