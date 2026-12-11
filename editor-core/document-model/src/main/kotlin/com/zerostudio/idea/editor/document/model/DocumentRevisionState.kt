package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Immutable revision metadata for one logical document owner.
 *
 * [version] is the current committed document version. [generation] advances when the owner
 * publishes a new committed revision or accepts/reconciles an external-source observation.
 * [savedVersion] identifies the exact document revision last durably written by the host; it is
 * not inferred from version arithmetic when asynchronous saves complete out of order.
 *
 * This value is coordination state, not a second text/history store. The Piece Tree and
 * DocumentHistory remain authoritative for document content and history-position dirty semantics.
 */
data class DocumentRevisionState(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val generation: Long = 0L,
  val isDirty: Boolean = false,
  val savedVersion: DocumentVersion? = version,
  val externalRevision: Long = 0L,
  val hasExternalChanges: Boolean = false,
) {
  init {
    require(generation >= 0L) { "Generation must be non-negative" }
    require(externalRevision >= 0L) { "External revision must be non-negative" }
    require(savedVersion == null || savedVersion.value <= version.value) {
      "Saved version cannot be newer than the current document version"
    }
  }

  /** Records a successful, strictly newer document commit. */
  fun committed(newVersion: DocumentVersion): DocumentRevisionState {
    require(newVersion.value > version.value) { "A committed document version must increase monotonically" }
    return copy(
      version = newVersion,
      generation = Math.addExact(generation, 1L),
      isDirty = true,
    )
  }

  /**
   * Records the exact snapshot version durably saved by the host.
   *
   * A late completion for an older snapshot must not move the savepoint backwards. It also
   * cannot make a newer in-memory revision clean. Save I/O ordering itself remains the lifecycle
   * controller's responsibility.
   */
  fun markSaved(snapshotVersion: DocumentVersion): DocumentRevisionState {
    require(snapshotVersion.value <= version.value) {
      "A save result cannot refer to a document version that has not been committed"
    }
    if (savedVersion != null && snapshotVersion.value < savedVersion.value) {
      return copy(isDirty = true)
    }
    return copy(
      savedVersion = snapshotVersion,
      isDirty = snapshotVersion != version,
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
   * asynchronous results captured before the reload. The newly loaded revision becomes the
   * savepoint because its content came from the backing source.
   */
  fun reloaded(
    newVersion: DocumentVersion,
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
      generation = Math.addExact(generation, 1L),
      isDirty = false,
      savedVersion = newVersion,
      hasExternalChanges = false,
    )
  }
}
