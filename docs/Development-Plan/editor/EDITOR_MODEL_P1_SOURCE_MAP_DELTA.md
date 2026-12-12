# Editor Model P1 Source Map Delta

> Date: 2026-12-12. Source map section 3 (`document-model`) addendum for branch `feat/editor-model-p1-revision-state-dirty-tracker`.

## Alignment

The main source map lists `DocumentRevisionState.kt` and `DocumentDirtyTracker.kt` as NEW target production files. This increment implements those exact items without adding unrelated runtime scaffolding.

| Planned file | Branch status | Responsibility |
|---|---|---|
| `editor-core/editor-model/src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentRevisionState.kt` | SOURCE | Immutable revision identity, generation fencing, saved revision projection, dirty state and monotonic external revision. |
| `editor-core/editor-model/src/main/kotlin/com/zerostudio/idea/editor/document/model/DocumentDirtyTracker.kt` | SOURCE | Serialized revision bookkeeping and savepoint updates based on exact persisted snapshot versions. |
| `editor-core/editor-model/src/test/kotlin/com/zerostudio/idea/editor/document/model/DocumentDirtyTrackerTest.kt` | TEST SOURCE | Savepoint and dirty-state ordering invariants. |

No duplicate document owner, text buffer, transaction coordinator or snapshot registry is introduced. `PieceTreeEditorDocument.kt` migration and transaction coordination remain next planned tasks, and this increment is not marked WIRED. Build/test status is not asserted absent exact-head CI evidence.
