package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Converts an actual viewport byte range into prefetch demand without treating page boundaries as
 * text boundaries. Every visible page is excluded from speculative demand; the visible range is
 * used only to locate page identities in the immutable index.
 */
class ViewportPageDemandAdapter(
  private val demandFactory: PagePrefetchDemandFactory,
  private val maximumVisiblePages: Int = DocumentPageIndex.DEFAULT_MAX_QUERY_RESULTS,
) {
  init {
    require(maximumVisiblePages in 1 until Int.MAX_VALUE)
  }

  fun createDemand(
    index: DocumentPageIndex,
    visibleRange: TextRange,
    direction: PagePrefetchDemand.Direction,
    generation: Long,
  ): PagePrefetchDemand {
    require(visibleRange.end.byteOffset <= index.documentByteLength) {
      "Visible viewport range exceeds the indexed document"
    }

    if (index.pages.isEmpty()) {
      require(index.documentByteLength == 0L)
      require(visibleRange.isEmpty && visibleRange.start.byteOffset == 0L)
      return demandFactory.create(index, 0L, direction, generation)
    }

    val anchorOffset = visibleRange.start
    val anchor = index.pageAt(anchorOffset)
      ?: if (anchorOffset.byteOffset == index.documentByteLength) index.pages.last()
      else throw IllegalArgumentException("Visible viewport start is outside the page index")

    val visiblePages = if (visibleRange.isEmpty) {
      listOf(anchor)
    } else {
      index.pagesIntersecting(visibleRange, maximumVisiblePages + 1)
    }
    require(visiblePages.isNotEmpty()) { "A non-empty visible range must intersect an indexed page" }
    require(visiblePages.size <= maximumVisiblePages) {
      "Visible viewport intersects more than $maximumVisiblePages pages"
    }
    val visibleIndices = visiblePages.asSequence().map { it.pageIndex }.toHashSet()
    val planned = demandFactory.create(index, anchor.pageIndex, direction, generation)
    val speculative = planned.pageIndices.filterNot(visibleIndices::contains)

    return planned.copy(
      pageIndices = speculative,
      maxPages = maxOf(1, speculative.size),
    )
  }

  companion object {
    /** Creates a byte range from measured viewport bounds without changing their half-open meaning. */
    fun visibleRange(startByteOffset: Long, endByteOffset: Long): TextRange {
      require(startByteOffset >= 0L && endByteOffset >= startByteOffset)
      return TextRange(TextOffset(startByteOffset), TextOffset(endByteOffset))
    }
  }
}
