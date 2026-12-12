# document-model implementation status

> Branch: `feat/editor-model-p1-revision-state-dirty-tracker`
> Source map: `EDITOR_CORE_COMPREHENSIVE_SOURCE_FILE_MAP.md`, section 3.
> Classification: SOURCE / TEST SOURCE. BUILD / UNIT_TEST are not verified.

## Production sources

- `DocumentRevisionState.kt`: logical document version, lifecycle generation, dirty projection and external revision.
- `DocumentDirtyTracker.kt`: serialized savepoint updates tied to exact persisted snapshot versions.
- `DocumentCoordinateBridge.kt`: version-bound UTF-8 Long byte offset/range to Piece Tree UTF-16 Int offset/range.
- `DocumentTransactionCoordinator.kt`: expectedVersion check, read-only gate, scalar-boundary preflight, atomic Piece Tree edit batch, revision/dirty advancement and post-commit changed ranges.

## Test sources

- `DocumentDirtyTrackerTest.kt`: exact savepoint, late/out-of-order save, replacement and invalid version cases.
- `DocumentCoordinateBridgeTest.kt`: Unicode scalar boundary, byte/UTF-16 mapping, stale version and range mapping.
- `DocumentTransactionCoordinatorTest.kt`: atomic edit, post-commit ranges, stale expectedVersion, read-only rejection and lifecycle-generation save fencing.

## Wiring status

The coordinator is a production transaction component but is not yet installed as the public `EditorDocument` owner. The current `PieceTreeEditorDocument.kt` in document-storage remains the active owner until its planned migration is completed. Storage must not be mutated outside this coordinator after it becomes the owner mutation gateway.

Post-commit Flow Event publication is not yet wired. The next planned source is `DocumentChangePublisher.kt`, which will publish only committed `EditResult` values through `:editor-core:editor-event` and `:flow-event:flow-event-core` after the transaction lock is released.

## Validation

No Gradle build or unit-test run has been completed on this exact branch head. Required tasks:

- `:editor-core:document-model:compileDebugKotlin`
- `:editor-core:document-model:testDebugUnitTest`
- `:editor-core:document-storage:testDebugUnitTest`

Do not mark BUILD or UNIT_TEST as passed without exact-head CI evidence.
