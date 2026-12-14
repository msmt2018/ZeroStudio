package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/** Immutable page identity in canonical UTF-8 byte coordinates; page payload is not text authority. */
data class DocumentPageDescriptor(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val pageIndex: Long,
  val byteRange: TextRange,
  val firstLogicalLine: Long? = null,
  val lastLogicalLineExclusive: Long? = null,
  val beginsAtLogicalLineBoundary: Boolean = false,
  val endsAtLogicalLineBoundary: Boolean = false,
) {
  init {
    require(pageIndex >= 0L)
    require(!byteRange.isEmpty) { "A materialized page descriptor must cover at least one byte" }
    require(firstLogicalLine == null || firstLogicalLine >= 0L)
    require(lastLogicalLineExclusive == null || lastLogicalLineExclusive >= 0L)
    require(firstLogicalLine == null || lastLogicalLineExclusive == null || lastLogicalLineExclusive >= firstLogicalLine)
  }
}
