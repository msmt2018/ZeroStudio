package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Immutable revision snapshot for one logical document.
 *
 * The document model is the authoritative owner of revision/dirty bookkeeping. It must not infer
 * revisions from page indexes or storage offsets. [generation] identifies a lifecycle incarnation
 * so asynchronous work from a previous close/reopen cycle cannot be accepted as current.
 */
data class DocumentRevisionState(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val generation: Long,
  val savedVersion: DocumentVersion?,
  val externalRevision: Long,
  val isReadOnly: Boolean,
) {
  init {
    require(generation >= 0L)
    require(externalRevision >= 0L)
    require(savedVersion == null || savedVersion <= version) {
      "Saved version cannot be newer than the current document version"
    }
  }

  /** Dirty state is revision identity, not a byte-by-byte comparison. */
  val isDirty: Boolean
    get() = savedVersion == null || savedVersion != version

  fun accepts(documentId: DocumentId, version: DocumentVersion, generation: Long): Boolean =
    this.documentId == documentId && this.version == version && this.generation == generation

  fun withCommittedVersion(nextVersion: DocumentVersion): DocumentRevisionState {
    require(nextVersion > version) {
      "A committed mutation must advance the document version"
    }
    return copy(version = nextVersion)
  }

  fun withSavedVersion(saved: DocumentVersion): DocumentRevisionState {
    require(saved <= version) {
      "Cannot mark a future version as saved"
    }
    return copy(savedVersion = saved)
  }

  fun withExternalRevision(nextExternalRevision: Long): DocumentRevisionState {
    require(nextExternalRevision > externalRevision) {
      "External revision must advance monotonically"
    }
    return copy(externalRevision = nextExternalRevision)
  }

  companion object {
    fun initial(
      documentId: DocumentId,
      version: DocumentVersion = DocumentVersion(0L),
      generation: Long = 0L,
      isReadOnly: Boolean = false,
      initiallySaved: Boolean = true,
    ): DocumentRevisionState = DocumentRevisionState(
      documentId = documentId,
      version = version,
      generation = generation,
      savedVersion = if (initiallySaved) version else null,
      externalRevision = 0L,
      isReadOnly = isReadOnly,
    )
  }
}
