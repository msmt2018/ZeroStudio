package com.zerostudio.idea.editor.document.paging

/** Produces a strictly bounded directional page window around the current visible anchor. */
class PagePrefetchPolicy(
  private val maximumPages: Int,
) {
  init { require(maximumPages in 0..MAXIMUM_PREFETCH_PAGES) { "Prefetch page count exceeds the hard request bound" } }

  fun plan(
    anchorPageIndex: Long,
    direction: PagePrefetchDemand.Direction,
    availablePageCount: Long,
  ): List<Long> {
    require(anchorPageIndex >= 0L && availablePageCount >= 0L)
    if (maximumPages == 0 || availablePageCount == 0L || anchorPageIndex >= availablePageCount) {
      return emptyList()
    }
    val result = ArrayList<Long>(minOf(maximumPages, 64))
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
        val rightDistanceAvailable = availablePageCount - 1L - anchorPageIndex
        while (result.size < maximumPages && (distance <= anchorPageIndex || distance <= rightDistanceAvailable)) {
          if (distance <= rightDistanceAvailable) {
            result += Math.addExact(anchorPageIndex, distance)
          }
          if (result.size < maximumPages && distance <= anchorPageIndex) {
            result += anchorPageIndex - distance
          }
          if (result.size < maximumPages &&
            (distance == Long.MAX_VALUE || distance > anchorPageIndex && distance > rightDistanceAvailable)) {
            break
          }
          distance = Math.addExact(distance, 1L)
        }
      }
    }
    return result
  }

  companion object {
    const val MAXIMUM_PREFETCH_PAGES = 4096
  }
}
