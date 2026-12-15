package com.zerostudio.idea.editor.document.paging

/**
 * Converts viewport page identity and scroll direction into a bounded, revision-fenced demand.
 *
 * The factory is deliberately pure: it does not start work, touch cache residency, or infer page
 * boundaries. The supplied [DocumentPageIndex] is the authoritative page extent for one revision.
 */
class PagePrefetchDemandFactory(
  private val policy: PagePrefetchPolicy,
) {
  fun create(
    index: DocumentPageIndex,
    anchorPageIndex: Long,
    direction: PagePrefetchDemand.Direction,
    generation: Long,
  ): PagePrefetchDemand {
    require(generation >= 0L)
    require(anchorPageIndex >= 0L)
    require(index.pages.isEmpty() || anchorPageIndex < index.pages.size.toLong()) {
      "Anchor page is outside the indexed document extent"
    }
    require(index.pages.isNotEmpty() || anchorPageIndex == 0L) {
      "An empty document only accepts page anchor zero"
    }
    val planned = PagePrefetchDemand.orderByPriority(
      policy.plan(anchorPageIndex, direction, index.pages.size.toLong()),
      direction,
    )
    return PagePrefetchDemand(
      documentId = index.documentId,
      documentVersion = index.documentVersion,
      generation = generation,
      anchorPageIndex = anchorPageIndex,
      pageIndices = planned,
      direction = direction,
      maxPages = maxOf(1, planned.size),
    )
  }
}
