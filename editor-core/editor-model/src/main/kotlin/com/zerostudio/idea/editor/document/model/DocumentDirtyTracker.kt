package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Revision-based dirty/savepoint tracker for a single document owner.
 *
 * A save completion records the exact snapshot version that was encoded and written, not the
 * document's version at callback time. Therefore a save of revision N completing after revision
 * N+1 was edited correctly leaves the document dirty. This class is intentionally not thread-safe;
 * the owning Document Model mutation coordinator must serialize calls.
 */
class DocumentDirtyTracker(initialVersion: DocumentVersion) {

  private var currentVersion: DocumentVersion = initialVersion
  private var savedVersion: DocumentVersion? = initialVersion

  val version: DocumentVersion
    get() = currentVersion

  val savepointVersion: DocumentVersion?
    get() = savedVersion

  val isDirty: Boolean
    get() = savedVersion == null || savedVersion != currentVersion

  /**
   * Records a successful document commit. Versions must strictly increase; rejected/conflicted
   * transactions must not call this method.
   */
  fun onCommitted(nextVersion: DocumentVersion) {
    require(nextVersion > currentVersion) {
      "Committed document version must be strictly newer than current version"
    }
    currentVersion = nextVersion
  }

  /**
   * Marks the exact persisted snapshot as the savepoint.
   *
   * A save may finish out of order. An older savepoint may be recorded only if it does not move
   * the savepoint backwards; it never makes a newer current version clean by implication.
   */
  fun onSaveCompleted(persistedVersion: DocumentVersion): SavepointResult {
    require(persistedVersion <= currentVersion) {
      "Persisted version cannot be newer than the current document version"
    }

    val previous = savedVersion
    if (previous != null && persistedVersion < previous) {
      return SavepointResult.IGNORED_STALE_SAVE
    }

    savedVersion = persistedVersion
    return if (persistedVersion == currentVersion) {
      SavepointResult.CURRENT_VERSION_SAVED
    } else {
      SavepointResult.OLDER_VERSION_SAVED_DOCUMENT_STILL_DIRTY
    }
  }

  /**
   * Explicitly invalidates the savepoint when a load/reload has no trustworthy persisted baseline.
   * The owner must coordinate this with the document lifecycle and revision generation.
   */
  fun invalidateSavepoint() {
    savedVersion = null
  }

  /**
   * Reinitializes bookkeeping after an authoritative load/reload replacement.
   * The coordinator must ensure that no prior-generation commit/save callback can enter afterward.
   */
  fun resetAfterReplacement(replacementVersion: DocumentVersion, initiallySaved: Boolean) {
    currentVersion = replacementVersion
    savedVersion = if (initiallySaved) replacementVersion else null
  }

  enum class SavepointResult {
    CURRENT_VERSION_SAVED,
    OLDER_VERSION_SAVED_DOCUMENT_STILL_DIRTY,
    IGNORED_STALE_SAVE,
  }
}
