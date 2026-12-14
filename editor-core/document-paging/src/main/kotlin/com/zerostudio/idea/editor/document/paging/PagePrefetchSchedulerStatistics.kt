package com.zerostudio.idea.editor.document.paging

/** Bounded, immutable diagnostics for the viewport prefetch coordinator. */
data class PagePrefetchSchedulerStatistics(
  val activeDemands: Int,
  val inFlightPageLoads: Int,
  val activePageWaiters: Long,
  val isClosed: Boolean,
) {
  init {
    require(activeDemands >= 0)
    require(inFlightPageLoads >= 0)
    require(activePageWaiters >= 0L)
  }
}
