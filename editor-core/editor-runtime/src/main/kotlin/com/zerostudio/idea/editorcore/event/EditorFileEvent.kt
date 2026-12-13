package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.net.URI
import java.util.Collections

/**
 * File/workspace facts delivered through the editor-domain topic.
 *
 * URI strings are opaque resource identifiers (file://, content://, SAF or provider-specific).
 * Events contain metadata only: never file contents, credentials, file descriptors or Contexts.
 */
sealed interface EditorFileEvent : EditorDomainEvent {
  data class ResourceChanged(
    val resourceUri: String,
    val change: Change,
    val isDirectory: Boolean,
    override val documentId: DocumentId? = null,
    override val documentVersion: DocumentVersion? = null,
    val providerRevision: String? = null,
  ) : EditorFileEvent {
    init {
      requireValidResourceUri(resourceUri)
      require(providerRevision == null || providerRevision.length <= MAX_REVISION_LENGTH)
    }
  }

  class OperationCompleted(
    val operationId: String,
    val operation: Operation,
    val outcome: Outcome,
    val sourceUri: String? = null,
    val destinationUri: String? = null,
    affectedUris: List<String> = emptyList(),
    val failureCode: String? = null,
  ) : EditorFileEvent {
    override val documentId: DocumentId? = null
    override val documentVersion: DocumentVersion? = null
    val affectedUris: List<String> = Collections.unmodifiableList(ArrayList(affectedUris))

    init {
      require(operationId.isNotBlank() && operationId.length <= MAX_OPERATION_ID_LENGTH)
      sourceUri?.let(::requireValidResourceUri)
      destinationUri?.let(::requireValidResourceUri)
      require(this.affectedUris.size <= MAX_AFFECTED_URIS)
      require(this.affectedUris.distinct().size == this.affectedUris.size)
      this.affectedUris.forEach(::requireValidResourceUri)
      require(failureCode == null || failureCode.isNotBlank() && failureCode.length <= MAX_FAILURE_CODE_LENGTH)
      require((outcome == Outcome.SUCCEEDED) || failureCode != null) {
        "Failed or cancelled file operations must expose a stable failure code"
      }
    }

    enum class Operation { CREATE, DELETE, MOVE, COPY, RENAME, IMPORT, EXPORT, REFRESH }
    enum class Outcome { SUCCEEDED, FAILED, CANCELLED }
  }

  enum class Change { CREATED, DELETED, MODIFIED, MOVED, RENAMED, METADATA_CHANGED, PERMISSION_CHANGED }

  companion object {
    const val MAX_OPERATION_ID_LENGTH = 128
    const val MAX_AFFECTED_URIS = 256
    const val MAX_REVISION_LENGTH = 256
    const val MAX_FAILURE_CODE_LENGTH = 96

    private fun requireValidResourceUri(value: String) {
      require(value.isNotBlank() && value.length <= 8_192) { "Resource URI is empty or too long" }
      require(runCatching { URI(value).scheme?.isNotBlank() == true }.getOrDefault(false)) {
        "Resource URI must be an absolute URI"
      }
    }
  }
}
