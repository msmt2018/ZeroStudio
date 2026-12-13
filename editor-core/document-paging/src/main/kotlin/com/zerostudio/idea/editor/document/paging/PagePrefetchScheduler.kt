package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bounded, revision-fenced page prefetch coordinator.
 *
 * Requests for the same document/version/generation/page share one in-flight result. Work is
 * limited by [maxConcurrentLoads]; cancellation of a demand cancels its owned jobs and does not
 * cancel a shared load still referenced by another demand.
 */
class PagePrefetchScheduler(
  private val scope: CoroutineScope,
  maxConcurrentLoads: Int,
) : AutoCloseable {
  init { require(maxConcurrentLoads > 0) }

  private data class Key(
    val documentId: String,
    val version: Long,
    val generation: Long,
    val pageIndex: Long,
  )
  private data class Flight(val completion: CompletableDeferred<Unit>, var references: Int)

  private val semaphore = Semaphore(maxConcurrentLoads)
  private val mutex = Mutex()
  private val flights = mutableMapOf<Key, Flight>()
  private val demandJobs = mutableMapOf<Long, Job>()
  private var closed = false

  suspend fun prefetch(
    demand: PagePrefetchDemand,
    loadPage: suspend (Long) -> Unit,
  ) {
    mutex.withLock {
      check(!closed) { "Prefetch scheduler is closed" }
      demandJobs.remove(demand.generation)?.cancel()
    }
    val job = scope.launch {
      demand.pageIndices.map { pageIndex ->
        async {
          val key = Key(demand.documentId.value, demand.documentVersion.value, demand.generation, pageIndex)
          val flight = mutex.withLock {
            check(!closed) { "Prefetch scheduler is closed" }
            flights[key]?.also { it.references++ } ?: Flight(CompletableDeferred(), 1).also {
              flights[key] = it
              scope.launch {
                try {
                  semaphore.withPermit { loadPage(pageIndex) }
                  it.completion.complete(Unit)
                } catch (failure: Throwable) {
                  it.completion.completeExceptionally(failure)
                } finally {
                  mutex.withLock { if (flights[key] === it && it.references <= 0) flights.remove(key) }
                }
              }
            }
          }
          try {
            flight.completion.await()
          } finally {
            mutex.withLock {
              flight.references--
              if (flight.references <= 0 && flight.completion.isCompleted) flights.remove(key)
            }
          }
        }
      }.awaitAll()
    }
    mutex.withLock {
      check(!closed) { "Prefetch scheduler is closed" }
      demandJobs[demand.generation] = job
    }
    job.invokeOnCompletion {
      scope.launch {
        mutex.withLock { if (demandJobs[demand.generation] === job) demandJobs.remove(demand.generation) }
      }
    }
    job.join()
  }

  suspend fun cancelGeneration(generation: Long) {
    val job = mutex.withLock { demandJobs.remove(generation) }
    job?.cancelAndJoin()
  }

  override fun close() {
    scope.launch {
      val jobs = mutex.withLock {
        closed = true
        demandJobs.values.toList().also { demandJobs.clear() }
      }
      jobs.forEach { it.cancel() }
    }
  }
}
