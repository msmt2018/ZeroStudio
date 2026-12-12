package com.zerostudio.idea.editor.paged.engine

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Observable lifecycle states of one paged-document engine instance.
 *
 * The engine state describes coordination only. It never stores document text; text is exposed
 * through version-bound fragment leases owned by the paging layer.
 */
sealed interface PagedDocumentEngineState {
  val generation: Long

  data class Detached(
    override val generation: Long,
  ) : PagedDocumentEngineState

  data class Attaching(
    val documentId: DocumentId,
    override val generation: Long,
  ) : PagedDocumentEngineState

  data class Ready(
    val documentId: DocumentId,
    val version: DocumentVersion,
    val byteLength: Long,
    val lineCount: Long,
    val visibleRange: TextRange? = null,
    val visibleRangeComplete: Boolean? = null,
    override val generation: Long,
  ) : PagedDocumentEngineState

  data class Loading(
    val documentId: DocumentId,
    val version: DocumentVersion,
    val requestedRange: TextRange,
    val byteLength: Long,
    val lineCount: Long,
    val previousVisibleRange: TextRange?,
    override val generation: Long,
  ) : PagedDocumentEngineState

  data class Stale(
    val documentId: DocumentId,
    val previousVersion: DocumentVersion,
    val currentVersion: DocumentVersion,
    val invalidatedRange: TextRange?,
    override val generation: Long,
  ) : PagedDocumentEngineState

  data class Failed(
    val documentId: DocumentId?,
    val operation: Operation,
    val reason: String,
    override val generation: Long,
  ) : PagedDocumentEngineState {
    init {
      require(reason.isNotBlank())
    }
  }

  data class Closed(
    override val generation: Long,
  ) : PagedDocumentEngineState

  enum class Operation {
    ATTACH,
    READ_WINDOW,
    PREFETCH,
    INVALIDATE,
    DETACH,
  }
}
