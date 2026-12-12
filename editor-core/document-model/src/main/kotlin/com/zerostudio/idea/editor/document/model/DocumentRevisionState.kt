package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Immutable revision snapshot owned by one logical document model.
 *
 * [generation] identifies a lifecycle incarnation. Async save/load/external-change work must
 * present the generation it captured; work from a previous close/reload/reopen cycle is stale.
 * The revision is independent of storage offsets, page indexes and Piece Tree implementation
 * details.
 */
internal data class DocumentRevisionState(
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
    require(savedVersion == null || savedVersion.value <= version.value) {
      "Saved version cannot be newer than the current document version"
    }
  }

  val isDirty: Boolean
    get() = savedVersion == null || savedVersion != version

  fun accepts(documentId: DocumentId, version: DocumentVersion, generation: Long): Boolean =
    this.documentId == documentId && this.version == version && this.generation == generation

  fun withCommittedVersion(nextVersion: DocumentVersion): DocumentRevisionState {
    require(nextVersion.value > version.value) { "A committed mutation must advance the document version" }
    return copy(version = nextVersion)
  }

  fun withSavedVersion(saved: DocumentVersion): DocumentRevisionState {
    require(saved.value <= version.value) { "Cannot mark a future version as saved" }
    require(savedVersion == null || saved.value >= savedVersion.value) {
      "Saved version cannot move backwards"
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
