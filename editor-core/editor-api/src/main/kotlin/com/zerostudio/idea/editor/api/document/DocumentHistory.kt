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
  val maxSteps: Int = 1_000,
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

/** Opaque identity for a position in the undo history; it is not a document version. */
@JvmInline
value class HistoryPosition(val value: Long) {
  init { require(value >= 0L) }
}

/**
 * Immutable history status captured at one document version.
 *
 * A save point is represented by a history position, not by a monotonically increasing document
 * version. Undoing back to that position clears the dirty state. If history pruning discards the
 * save point, [isAtSavePoint] remains false until another successful save establishes one.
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

  fun commit()

  fun rollback()

  override fun close() = rollback()
}

/**
 * Undo/redo controller owned by one [EditorDocument].
 *
 * Implementations serialize history mutations with document edits. A save point is associated
 * with the exact version written to storage; a save finishing after newer edits must not mark the
 * newer document state as saved.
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
   * @return true when the history still contains the position corresponding to [version].
   *         False means the save completed for an obsolete/pruned history position.
   */
  fun markSaved(version: DocumentVersion): Boolean
}
