package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/** Identity of a replaceable viewport demand; unlike a page request, this includes generation. */
data class PagePrefetchDemandKey(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val generation: Long,
) {
  init { require(generation >= 0L) { "Generation cannot be negative" } }
}
