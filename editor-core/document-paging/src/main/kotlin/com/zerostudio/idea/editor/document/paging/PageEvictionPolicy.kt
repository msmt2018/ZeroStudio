package com.zerostudio.idea.editor.document.paging

/** Selects a resident cache entry to evict; pinned pages are never candidates. */
fun interface PageEvictionPolicy {
  fun selectCandidate(entries: List<PageEvictionCandidate>): Long?
}

data class PageEvictionCandidate(
  val pageIndex: Long,
  val lastAccessSequence: Long,
  val residentBytes: Long,
  val pinCount: Int,
) {
  init { require(pageIndex >= 0L && lastAccessSequence >= 0L && residentBytes >= 0L && pinCount >= 0) }
}

/** Deterministic least-recently-used policy over unpinned pages. */
object LeastRecentlyUsedPageEviction : PageEvictionPolicy {
  override fun selectCandidate(entries: List<PageEvictionCandidate>): Long? =
    entries.asSequence().filter { it.pinCount == 0 }
      .minWithOrNull(compareBy<PageEvictionCandidate> { it.lastAccessSequence }.thenBy { it.pageIndex })
      ?.pageIndex
}
