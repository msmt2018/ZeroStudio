package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.HistoryPosition
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Immutable revision metadata for one logical document owner.
 *
 * [version] is the monotonically increasing committed document revision. [historyPosition] is
 * the opaque identity of the current undo-history state; it is deliberately distinct from the
 * version because undo/redo changes history position while still producing a new document version.
 * [savePointPosition] records the history identity corresponding to the last durable save.
 *
 * This value is coordination state, not a second text/history store. Piece Tree remains the
 * authoritative text store and DocumentHistory remains authoritative for reachable history
 * identities and undo/redo availability.
 */
data class DocumentRevisionState(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val historyPosition: HistoryPosition,
  val generation: Long = 0L,
  val savedVersion: DocumentVersion? = version,
  val savePointPosition: HistoryPosition? = historyPosition,
  val externalRevision: Long = 0L,
  val hasExternalChanges: Boolean = false,
) {
  val isDirty: Boolean
    get() = savePointPosition == null || historyPosition != savePointPosition

  init {
    require(generation >= 0L) { "Generation must be non-negative" }
    require(externalRevision >= 0L) { "External revision must be non-negative" }
    require(savedVersion == null || savedVersion.value <= version.value) {
      "Saved version cannot be newer than the current document version"
    }
  }

  /** Records a successful text commit and its newly assigned history-state identity. */
  fun committed(
    newVersion: DocumentVersion,
    newHistoryPosition: HistoryPosition,
  ): DocumentRevisionState {
    require(newVersion.value > version.value) {
      "A committed document version must increase monotonically"
    }
    require(newHistoryPosition != historyPosition) {
      "A text commit must publish a new history-state identity"
    }
    return copy(
      version = newVersion,
      historyPosition = newHistoryPosition,
      generation = Math.addExact(generation, 1L),
    )
  }

  /**
   * Records a successful undo/redo navigation.
   *
   * Undo/redo must advance the document version even when the resulting history identity is an
   * earlier state. Returning to [savePointPosition] therefore makes the document clean without
   * reusing an old document version.
   */
  fun historyNavigated(
    newVersion: DocumentVersion,
    newHistoryPosition: HistoryPosition,
  ): DocumentRevisionState {
    require(newVersion.value > version.value) {
      "History navigation must publish a newer document version"
    }
    require(newHistoryPosition != historyPosition) {
      "Successful history navigation must change the history-state identity"
    }
    return copy(
      version = newVersion,
      historyPosition = newHistoryPosition,
      generation = Math.addExact(generation, 1L),
    )
  }

  /**
   * Records the exact snapshot version and history identity durably saved by the host.
   *
   * A late completion for an older snapshot cannot move the savepoint backwards. A null
   * [snapshotHistoryPosition] means the saved history state was pruned and is no longer reachable;
   * the document consequently remains dirty until a reachable state is saved.
   */
  fun markSaved(
    snapshotVersion: DocumentVersion,
    snapshotHistoryPosition: HistoryPosition?,
  ): DocumentRevisionState {
    require(snapshotVersion.value <= version.value) {
      "A save result cannot refer to a document version that has not been committed"
    }
    if (savedVersion != null && snapshotVersion.value < savedVersion.value) return this
    if (snapshotVersion == version && snapshotHistoryPosition != historyPosition) {
      require(snapshotHistoryPosition == null) {
        "A current-version save must identify the current history state"
      }
    }
    return copy(
      savedVersion = snapshotVersion,
      savePointPosition = snapshotHistoryPosition,
    )
  }

  /**
   * Publishes a newer source observation. Repeated or out-of-order observations are ignored,
   * making watcher delivery idempotent and preventing stale events from replacing newer state.
   */
  fun observeExternalChange(revision: Long): DocumentRevisionState {
    require(revision >= 0L) { "External revision must be non-negative" }
    if (revision <= externalRevision) return this
    return copy(
      generation = Math.addExact(generation, 1L),
      externalRevision = revision,
      hasExternalChanges = true,
    )
  }

  /**
   * Acknowledges only the currently observed external revision. A delayed acknowledgement for
   * an older observation cannot clear a newer pending external change.
   */
  fun acknowledgeExternalChange(revision: Long): DocumentRevisionState {
    require(revision >= 0L) { "External revision must be non-negative" }
    if (!hasExternalChanges || revision != externalRevision) return this
    return copy(
      generation = Math.addExact(generation, 1L),
      hasExternalChanges = false,
    )
  }

  /**
   * Commits a reload for the exact external revision that was inspected.
   *
   * Reload advances the logical document version rather than resetting it, invalidating all
   * asynchronous results captured before the reload. The newly loaded history identity becomes
   * the savepoint because its content came from the backing source.
   */
  fun reloaded(
    newVersion: DocumentVersion,
    newHistoryPosition: HistoryPosition,
    sourceRevision: Long,
  ): DocumentRevisionState {
    require(hasExternalChanges && sourceRevision == externalRevision) {
      "Reload must match the currently observed external revision"
    }
    require(newVersion.value > version.value) {
      "Reload must advance the logical document version"
    }
    return copy(
      version = newVersion,
      historyPosition = newHistoryPosition,
      generation = Math.addExact(generation, 1L),
      savedVersion = newVersion,
      savePointPosition = newHistoryPosition,
      hasExternalChanges = false,
    )
  }
}
