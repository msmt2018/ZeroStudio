package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Resource limits and coalescing rules for a document's undo/redo history.
 *
 * Payload bytes account for copied edit text. Retained storage bytes account for Piece Tree
 * slices or other storage references kept alive by history entries; the two budgets are
 * intentionally separate.
 */
data class DocumentHistoryPolicy(
  val maxSteps: Int = Int.MAX_VALUE,
  val maxPayloadBytes: Long = 8L * 1024L * 1024L,
  val maxRetainedStorageBytes: Long = 128L * 1024L * 1024L,
  val mergeDelayMillis: Long = 500L,
  val maxMergeEditBytes: Long = 32L * 1024L,
) {
  init {
    require(maxSteps > 0)
    require(maxPayloadBytes >= 0L)
    require(maxRetainedStorageBytes >= 0L)
    require(mergeDelayMillis >= 0L)
    require(maxMergeEditBytes >= 0L)
  }
}

/**
 * Opaque identity for a reachable state in the history graph.
 *
 * This is deliberately not a document version and not a public array index. Implementations
 * should keep a compact entry list plus an integer cursor for O(1) undo/redo navigation, while
 * assigning a never-reused identity to each committed history state. The identity lets save
 * points survive cursor movement without exposing the storage layout of the history stack.
 */
@JvmInline
value class HistoryPosition(val value: Long) {
  init { require(value >= 0L) }
}

/**
 * Immutable history status captured at one document version.
 *
 * [currentPosition] is the identity of the state at the internal history cursor. The cursor may
 * move backward and forward while the document version remains monotonically increasing.
 * [savePointPosition] identifies the exact history state whose contents were last saved.
 *
 * A new edit after undo truncates the redo suffix and creates a new position identity. Position
 * identities must never be reused, even when the internal cursor index is reused. If pruning
 * removes the saved state from the reachable history, savePointPosition becomes null and the
 * document remains dirty until another successful save establishes a reachable save point.
 */
data class DocumentHistoryState(
  val documentVersion: DocumentVersion,
  val currentPosition: HistoryPosition,
  val savePointPosition: HistoryPosition?,
  val undoStepCount: Int,
  val redoStepCount: Int,
  val retainedPayloadBytes: Long,
  val retainedStorageBytes: Long,
) {
  init {
    require(undoStepCount >= 0)
    require(redoStepCount >= 0)
    require(retainedPayloadBytes >= 0L)
    require(retainedStorageBytes >= 0L)
  }

  val canUndo: Boolean get() = undoStepCount > 0
  val canRedo: Boolean get() = redoStepCount > 0
  val isAtSavePoint: Boolean
    get() = savePointPosition != null && currentPosition == savePointPosition
  val isDirty: Boolean get() = !isAtSavePoint
}

/**
 * One logical edit group. Commit makes all edits in the group one undo step.
 *
 * Closing an unfinished group rolls it back. Implementations must make commit, rollback and close
 * idempotent, and must reject edits submitted through a group after it has completed.
 */
interface DocumentEditGroup : AutoCloseable {
  val label: String

  /**
   * Adds an edit expressed against the group's base document version. Group edits are staged and
   * become visible atomically when commit succeeds; all ranges therefore share one coordinate
   * space and overlapping ranges are rejected before storage mutation.
   */
  fun add(transaction: EditTransaction)

  fun commit()

  fun rollback()

  override fun close() = rollback()
}

/**
 * Undo/redo controller owned by one [EditorDocument].
 *
 * Production implementations should use an indexed history stack: an append-only identity source,
 * a cursor into the retained entry array, and reversible edit records. Undo applies the inverse
 * record immediately before the cursor and moves the cursor backward; redo applies the forward
 * record at the cursor and moves it forward. A new edit truncates the redo suffix before append.
 *
 * Large removed text must be retained through storage-owned immutable slices/anchors rather than
 * copied into a String. Pruning must release slice references and update the cursor/save point
 * atomically with the document mutation. Coalescing is permitted only for compatible adjacent
 * edits with matching origin, selection continuity, and time/size policy.
 *
 * Save points are state identities, not document version numbers or cursor array indices. A save
 * operation captures the version it serializes; when it completes, markSaved associates that exact
 * version with its corresponding history position. If newer edits have occurred, the current
 * position remains different and therefore dirty. Undoing back to the saved identity becomes
 * clean; redoing away from it becomes dirty again.
 */
interface DocumentHistory {
  val policy: DocumentHistoryPolicy
  val state: DocumentHistoryState

  /** Atomically changes resource limits; oldest history entries may be pruned. */
  fun updatePolicy(policy: DocumentHistoryPolicy)

  /** Begins a compound edit. The returned group must be committed or rolled back. */
  fun beginGroup(label: String): DocumentEditGroup

  suspend fun undo(): HistoryOperationResult
  suspend fun redo(): HistoryOperationResult

  /**
   * Marks the exact document version as saved.
   *
   * The implementation must resolve [version] to the history position captured by that version,
   * not to the current cursor at completion time.
   *
   * @return true when the history still contains the position corresponding to [version].
   *         False means the save completed for an obsolete/pruned history position.
   */
  fun markSaved(version: DocumentVersion): Boolean
}
