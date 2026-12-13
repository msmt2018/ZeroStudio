package com.zerostudio.idea.editor.document.paging

/** Produces a strictly bounded directional page window around the current visible anchor. */
class PagePrefetchPolicy(
  private val maximumPages: Int,
) {
  init { require(maximumPages >= 0) }

  fun plan(
    anchorPageIndex: Long,
    direction: PagePrefetchDemand.Direction,
    availablePageCount: Long,
  ): List<Long> {
    require(anchorPageIndex >= 0L && availablePageCount >= 0L)
    if (maximumPages == 0 || availablePageCount == 0L || anchorPageIndex >= availablePageCount) {
      return emptyList()
    }
    val result = ArrayList<Long>(maximumPages)
    when (direction) {
      PagePrefetchDemand.Direction.FORWARD -> {
        var next = anchorPageIndex
        while (result.size < maximumPages && next < availablePageCount - 1L) {
          next = Math.addExact(next, 1L)
          result += next
        }
      }
      PagePrefetchDemand.Direction.BACKWARD -> {
        var next = anchorPageIndex
        while (result.size < maximumPages && next > 0L) {
          next--
          result += next
        }
      }
      PagePrefetchDemand.Direction.NONE -> {
        var distance = 1L
        while (result.size < maximumPages &&
          (anchorPageIndex - distance >= 0L || anchorPageIndex + distance < availablePageCount)) {
          if (anchorPageIndex + distance < availablePageCount) result += anchorPageIndex + distance
          if (result.size < maximumPages && anchorPageIndex - distance >= 0L) result += anchorPageIndex - distance
          distance = Math.addExact(distance, 1L)
        }
      }
    }
    return result
  }
}
