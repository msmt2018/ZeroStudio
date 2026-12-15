package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** Sparse byte-window index for one immutable document revision. */
class DocumentPageIndex(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val documentByteLength: Long,
  pages: List<DocumentPageDescriptor>,
  maxPages: Int = DEFAULT_MAX_PAGES,
) {
  val pages: List<DocumentPageDescriptor> = Collections.unmodifiableList(ArrayList(pages))

  init {
    require(documentByteLength >= 0L)
    require(maxPages > 0 && this.pages.size <= maxPages)
    var expectedStart = 0L
    this.pages.forEachIndexed { index, page ->
      require(page.documentId == documentId && page.documentVersion == documentVersion)
      require(page.pageIndex == index.toLong()) { "Page indices must be dense and ordered" }
      require(page.byteRange.start.byteOffset == expectedStart) { "Page ranges must be contiguous and non-overlapping" }
      require(page.byteRange.end.byteOffset <= documentByteLength)
      expectedStart = page.byteRange.end.byteOffset
    }
    require(expectedStart == documentByteLength) {
      if (documentByteLength == 0L) this.pages.isEmpty()
      else "Page index must cover the complete document byte extent"
    }
  }

  fun pageAt(offset: TextOffset): DocumentPageDescriptor? {
    if (offset.byteOffset >= documentByteLength || pages.isEmpty()) return null
    var low = 0
    var high = pages.size
    while (low < high) {
      val mid = (low + high) ushr 1
      if (pages[mid].byteRange.end.byteOffset <= offset.byteOffset) low = mid + 1 else high = mid
    }
    return pages.getOrNull(low)?.takeIf { offset.byteOffset >= it.byteRange.start.byteOffset }
  }

  fun pagesIntersecting(range: TextRange, maxResults: Int = DEFAULT_MAX_QUERY_RESULTS): List<DocumentPageDescriptor> {
    require(maxResults > 0)
    if (range.isEmpty || range.start.byteOffset >= documentByteLength || pages.isEmpty()) return emptyList()
    val start = pageAt(range.start) ?: return emptyList()
    val result = ArrayList<DocumentPageDescriptor>(minOf(maxResults, 8))
    var index = start.pageIndex.toInt()
    while (index < pages.size && result.size < maxResults) {
      val page = pages[index++]
      if (page.byteRange.start.byteOffset >= range.end.byteOffset) break
      if (page.byteRange.end.byteOffset > range.start.byteOffset) result += page
    }
    return Collections.unmodifiableList(result)
  }

  companion object {
    const val DEFAULT_MAX_PAGES = 1_000_000
    const val DEFAULT_MAX_QUERY_RESULTS = 4096
  }
}
