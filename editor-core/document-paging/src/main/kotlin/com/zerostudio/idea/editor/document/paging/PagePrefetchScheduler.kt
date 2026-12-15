package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Bounded, revision-fenced page prefetch coordinator.
 *
 * Demand jobs are owned by (document, version, generation). Page loads are deduplicated by
 * (document, version, page), allowing a newer viewport generation to retain a load already
 * serving another generation. The final waiter cancels an abandoned load. This scheduler never
 * cancels or closes the caller-owned [CoroutineScope].
 */
class PagePrefetchScheduler(
  private val scope: CoroutineScope,
  maxConcurrentLoads: Int,
) : AutoCloseable {
  init { require(maxConcurrentLoads > 0) }

  private val lock = Any()
  private val semaphore = Semaphore(maxConcurrentLoads)
  private val deduplicator = PageRequestDeduplicator(scope)
  private val demandJobs = LinkedHashMap<PagePrefetchDemandKey, Job>()
  private var closed = false

  /**
   * [loadPage] receives the exact immutable page identity. It must acquire and release its own
   * version-bound snapshot lease inside the callback; it must not borrow a lease owned by the
   * replaceable viewport demand because another generation may continue sharing the load.
   */
  suspend fun prefetch(demand: PagePrefetchDemand, loadPage: suspend (PageRequestKey) -> Unit) {
    val key = PagePrefetchDemandKey(demand.documentId, demand.documentVersion, demand.generation)
    val completion = CompletableDeferred<Unit>()
    val job = synchronized(lock) {
      check(!closed) { "Prefetch scheduler is closed" }
      val created = scope.launch(start = CoroutineStart.LAZY) {
        try {
          coroutineScope {
            demand.pageIndices.map { pageIndex ->
              async {
                val requestKey = PageRequestKey(demand.documentId, demand.documentVersion, pageIndex)
                deduplicator.await(requestKey) {
                  semaphore.withPermit { loadPage(requestKey) }
                }
              }
            }.awaitAll()
          }
          completion.complete(Unit)
        } catch (cancelled: CancellationException) {
          completion.cancel(cancelled)
        } catch (failure: Throwable) {
          completion.completeExceptionally(failure)
        } finally {
          val current = currentCoroutineContext()[Job]
          synchronized(lock) {
            if (demandJobs[key] === current) demandJobs.remove(key)
          }
        }
      }
      val previous = demandJobs.put(key, created)
      previous?.cancel(CancellationException("Viewport demand superseded"))
      created
    }

    job.invokeOnCompletion { cause ->
      if (cause != null && !completion.isCompleted) {
        completion.cancel(
          (cause as? CancellationException)
            ?: CancellationException("Prefetch demand terminated before completion").also {
              it.initCause(cause)
            },
        )
      }
    }
    job.start()
    try {
      completion.await()
    } catch (cancelled: CancellationException) {
      synchronized(lock) {
        if (demandJobs[key] === job) demandJobs.remove(key)
      }
      job.cancel(cancelled)
      throw cancelled
    }
  }

  suspend fun cancelDemand(key: PagePrefetchDemandKey): Boolean {
    val job = synchronized(lock) { demandJobs.remove(key) } ?: return false
    job.cancelAndJoin()
    return true
  }

  /** Cancels one exact document-revision generation without affecting other documents. */
  suspend fun cancelGeneration(
    documentId: DocumentId,
    documentVersion: DocumentVersion,
    generation: Long,
  ): Boolean = cancelDemand(PagePrefetchDemandKey(documentId, documentVersion, generation))

  /**
   * Compatibility operation: cancel every active document demand using this generation.
   * New integrations should use the document/version-scoped overload.
   */
  @Deprecated("Use cancelGeneration(documentId, documentVersion, generation)")
  suspend fun cancelGeneration(generation: Long) {
    require(generation >= 0L)
    val jobs = synchronized(lock) {
      demandJobs.entries
        .filter { it.key.generation == generation }
        .map { it.value }
        .also { selected ->
          demandJobs.entries.removeAll { it.key.generation == generation && it.value in selected }
        }
    }
    jobs.forEach { it.cancel() }
    jobs.forEach { it.join() }
  }

  fun statistics(): PagePrefetchSchedulerStatistics {
    val demandCount = synchronized(lock) { demandJobs.size }
    val requestStats = deduplicator.statistics()
    return PagePrefetchSchedulerStatistics(
      activeDemands = demandCount,
      inFlightPageLoads = requestStats.inFlightRequests,
      activePageWaiters = requestStats.activeWaiters,
      isClosed = synchronized(lock) { closed },
    )
  }

  override fun close() {
    val jobs = synchronized(lock) {
      if (closed) return
      closed = true
      demandJobs.values.toList().also { demandJobs.clear() }
    }
    val cancellation = CancellationException("Prefetch scheduler closed")
    jobs.forEach { it.cancel(cancellation) }
    deduplicator.close()
  }
}
