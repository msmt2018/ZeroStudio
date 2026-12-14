package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Identity of one immutable page payload request.
 *
 * Engine generation is deliberately excluded: two viewport generations may safely share the
 * same load when document identity, committed version and page index are identical. Generation
 * remains part of demand ownership and cancellation, not document-content identity.
 */
data class PageRequestKey(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val pageIndex: Long,
) {
  init { require(pageIndex >= 0L) { "Page index cannot be negative" } }
}
