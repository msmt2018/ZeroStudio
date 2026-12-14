package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import kotlinx.coroutines.CancellationException

/**
 * Production bridge from viewport page demand to revision-bound page reads and cache admission.
 *
 * The coordinator does not own the document or caller scope. Every load obtains its own snapshot
 * lease, verifies the requested identity, and closes that lease in a finally block. Cache payloads
 * remain disposable decoded windows; the Piece Tree/document snapshot is still text authority.
 */
class PagePrefetchCacheCoordinator(
  private val pageIndex: DocumentPageIndex,
  private val cache: DocumentPageCache,
  private val scheduler: PagePrefetchScheduler,
  private val reader: DocumentFragmentReader = DocumentFragmentReader(),
  private val maxPageBytes: Int,
  private val loadBudget: PageLoadByteBudget = PageLoadByteBudget(Math.multiplyExact(maxPageBytes.toLong(), 2L)),
) {
  init {
    require(maxPageBytes > 0)
    cache.bind(pageIndex.documentId, pageIndex.documentVersion)
  }

  /**
   * Executes the supplied demand against this exact page index. The snapshot provider must return a
   * fresh closeable lease for the requested document/version, not a lease owned by a viewport job.
   */
  suspend fun prefetch(
    demand: PagePrefetchDemand,
    acquireSnapshot: suspend (PageRequestKey) -> DocumentSnapshot,
  ) {
    require(demand.documentId == pageIndex.documentId) { "Demand belongs to another document" }
    require(demand.documentVersion == pageIndex.documentVersion) { "Demand belongs to another revision" }
    require(demand.pageIndices.all { it < pageIndex.pages.size.toLong() }) {
      "Demand contains a page outside the indexed extent"
    }
    scheduler.prefetch(demand) { request ->
      require(request.documentId == pageIndex.documentId &&
        request.documentVersion == pageIndex.documentVersion) {
        "Page request crossed the coordinator revision fence"
      }
      val cached = cache.acquire(request.pageIndex)
      if (cached != null) {
        cached.close()
      } else {
        val descriptor = pageIndex.pages.getOrNull(request.pageIndex.toInt())
          ?: throw IndexOutOfBoundsException("Unknown page index ${request.pageIndex}")
        require(descriptor.byteRange.length <= maxPageBytes.toLong()) {
          "Page ${request.pageIndex} exceeds the configured bounded read size"
        }
        // Reserve transient decode/read memory before acquiring a snapshot or starting I/O.
        // The reservation is released after cache admission, independently of the resident lease.
        val maximumDecodedHeapBytes = Math.multiplyExact(descriptor.byteRange.length, 2L)
        val reservation = loadBudget.reserve(maximumDecodedHeapBytes)
        try {
          val snapshot = acquireSnapshot(request)
          try {
            if (snapshot.documentId != request.documentId ||
              snapshot.version != request.documentVersion) {
              throw IllegalStateException("Snapshot provider returned a foreign or stale lease")
            }
            val page = reader.readPage(snapshot, descriptor, maxPageBytes)
            when (cache.put(page)) {
              PageCacheAdmission.CACHED -> Unit
              PageCacheAdmission.REJECTED_OVERSIZE ->
                throw IllegalStateException("Page ${request.pageIndex} exceeds the resident cache budget")
              PageCacheAdmission.REJECTED_PINNED_BUDGET ->
                throw IllegalStateException("Page cache admission failed because its budget is pinned or revision mismatched")
            }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } finally {
            snapshot.close()
          }
        } finally {
          reservation.close()
        }
      }
    }
  }

  fun loadBudgetStatistics(): PageLoadByteBudgetStatistics = loadBudget.statistics()

  suspend fun cancelGeneration(generation: Long): Boolean =
    scheduler.cancelGeneration(pageIndex.documentId, pageIndex.documentVersion, generation)
}
