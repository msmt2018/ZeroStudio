# document-model

Production owner-side implementation for document identity/revision, UTF-8 byte coordinate bridging, atomic transactions, dirty/savepoint tracking and document lifecycle orchestration.

## Implemented runtime sources

- `DocumentRevisionState.kt`: immutable logical document revision with lifecycle generation, saved version and external revision.
- `DocumentDirtyTracker.kt`: exact persisted-snapshot savepoint tracking with stale/out-of-order completion handling.
- `DocumentCoordinateBridge.kt`: version-bound UTF-8 Long ↔ Piece Tree UTF-16 Int mapping; rejects stale versions and invalid scalar/line-terminator boundaries.
- `DocumentTransactionCoordinator.kt`: expected-version admission, edit preflight, atomic Piece Tree batch commit, revision/dirty advancement and post-commit changed-range calculation.
- `DocumentSnapshotLeaseRegistry.kt`: per-document snapshot admission and lease lifetime; owner close rejects new snapshots while existing leases remain readable, and in-flight suspend operations complete before backing snapshot release.

## Ownership boundaries

- Public contracts remain in `:editor-core:editor-api`.
- `:editor-core:document-storage` remains the sole Piece Tree text store and performs the atomic mutation.
- The coordinator serializes document-model state and must be the only mutation gateway for its injected storage once wired as the document owner.
- The injected storage remains caller-owned in this increment; the coordinator does not close it.
- The snapshot lease registry owns only acquired immutable snapshot handles. It never owns or closes the mutable storage owner.
- Committed events are published after the transaction lock is released. Flow Event integration is supplied by `:editor-core:editor-event`, not by a second bus here.
- No full-document String, second buffer, duplicate page cache or UI dependency is introduced.

## Remaining planned work

- Migrate `PieceTreeEditorDocument.kt` from `:document-storage` so this module becomes the concrete `EditorDocument` owner.
- Add post-commit `DocumentChangePublisher` integration with the editor-event adapter and Flow Event core.
- Implement the document model factory and multi-document transaction coordinator according to the source map.

## Validation

Run `./gradlew :editor-core:document-model:compileDebugKotlin :editor-core:document-model:testDebugUnitTest`. Documentation of these tasks is not evidence that they passed; see `IMPLEMENTATION_STATUS.md` for exact-head verification state.
