# editor-model

Production document revision and savepoint bookkeeping primitives for the Editor Core document owner. The module consumes canonical `editor-api` identities and versions and does not create a second text store.

## Implemented sources

- `DocumentRevisionState.kt`: immutable per-document revision snapshot, lifecycle generation guard, dirty projection and monotonic external revision.
- `DocumentDirtyTracker.kt`: serialized revision/savepoint bookkeeping that records the exact version persisted by an asynchronous save and rejects stale out-of-order completions.

## Ownership and integration boundaries

These primitives are intended to be owned by the forthcoming document-model transaction coordinator. They are not yet wired to `PieceTreeEditorDocument`, `EditorDocument.apply`, save handlers or session StateFlow. The coordinator must serialize calls and fence callbacks by document generation across reload/close/reopen. They do not own text, snapshots, transactions or I/O.

## Validation

`DocumentDirtyTrackerTest.kt` covers commit-to-dirty behavior, exact-version save completion, late/out-of-order saves and replacement baselines. Test execution/build status is reported separately; test source alone is not evidence of passing validation.
