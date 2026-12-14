package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.join

/**
 * Owns the latest viewport prefetch demand for one attached editor session.
 *
 * Submitting a newer generation cancels the previous demand before the new demand is admitted.
 * The controller owns only its demand job; it never closes the shared scheduler or caller scope.
 * Loader snapshot leases remain owned by PagePrefetchCacheCoordinator per page request.
 */
class PagePrefetchDemandController(
  private val scope: CoroutineScope,
  private val execute: suspend (PagePrefetchDemand) -> Unit,
) : AutoCloseable {
  private val monitor = Any()
  private var latestGeneration = -1L
  private var activeJob: Job? = null
  private var closed = false

  /** Replaces the current demand and returns the job that executes the new immutable demand. */
  fun submit(demand: PagePrefetchDemand): Job {
    val next = synchronized(monitor) {
      check(!closed) { "Page prefetch demand controller is closed" }
      require(demand.generation > latestGeneration) {
        "Viewport demand generations must increase monotonically"
      }
      latestGeneration = demand.generation
      val previousJob = activeJob
      val nextJob = scope.launch(start = CoroutineStart.LAZY) {
        previousJob?.join()
        execute(demand)
      }
      activeJob = nextJob
      nextJob
    }
    previous?.cancel(CancellationException("Viewport demand superseded by generation ${nextGeneration(next)}"))
    next.invokeOnCompletion {
      synchronized(monitor) {
        if (activeJob === next) activeJob = null
      }
    }
    next.start()
    return next
  }

  private fun nextGeneration(job: Job): Long = synchronized(monitor) { latestGeneration }

  suspend fun cancel(): Boolean {
    val job = synchronized(monitor) {
      activeJob.also { activeJob = null }
    } ?: return false
    job.cancelAndJoin()
    return true
  }

  override fun close() {
    val job = synchronized(monitor) {
      if (closed) return
      closed = true
      activeJob.also { activeJob = null }
    }
    job?.cancel(CancellationException("Page prefetch demand controller closed"))
  }

  fun activeGeneration(): Long? = synchronized(monitor) {
    activeJob?.let { latestGeneration }
  }
}
