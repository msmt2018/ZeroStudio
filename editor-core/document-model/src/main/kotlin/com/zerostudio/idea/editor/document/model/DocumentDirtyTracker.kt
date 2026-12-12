package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Serialized revision/savepoint tracker for one document owner.
 *
 * A successful save records the exact immutable snapshot version written by the save handler,
 * never the current version at callback time. The owning transaction coordinator serializes
 * access and fences callbacks by lifecycle generation.
 */
internal class DocumentDirtyTracker(initialVersion: DocumentVersion, initiallySaved: Boolean = true) {
  private var currentVersion: DocumentVersion = initialVersion
  private var savedVersion: DocumentVersion? = if (initiallySaved) initialVersion else null

  val version: DocumentVersion get() = currentVersion
  val savepointVersion: DocumentVersion? get() = savedVersion
  val isDirty: Boolean get() = savedVersion == null || savedVersion != currentVersion

  fun onCommitted(nextVersion: DocumentVersion) {
    require(nextVersion.value > currentVersion.value) {
      "Committed document version must be strictly newer than current version"
    }
    currentVersion = nextVersion
  }

  fun onSaveCompleted(persistedVersion: DocumentVersion): SavepointResult {
    require(persistedVersion.value <= currentVersion.value) {
      "Persisted version cannot be newer than the current document version"
    }
    val previous = savedVersion
    if (previous != null && persistedVersion.value < previous.value) {
      return SavepointResult.IGNORED_STALE_SAVE
    }
    savedVersion = persistedVersion
    return if (persistedVersion == currentVersion) {
      SavepointResult.CURRENT_VERSION_SAVED
    } else {
      SavepointResult.OLDER_VERSION_SAVED_DOCUMENT_STILL_DIRTY
    }
  }

  fun invalidateSavepoint() {
    savedVersion = null
  }

  /** Called only after the owner has fenced all callbacks from the previous generation. */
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
