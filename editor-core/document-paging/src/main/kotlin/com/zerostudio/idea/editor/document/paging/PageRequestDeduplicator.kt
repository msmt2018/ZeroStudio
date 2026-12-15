package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Shares one in-flight page load between all callers for the same immutable page identity.
 *
 * Each waiter owns one reference. Cancelling a waiter releases only that reference; the loader
 * is cancelled when the final waiter leaves. Completed and failed flights are removed so a later
 * request can retry. The registry never owns the supplied [CoroutineScope].
 */
class PageRequestDeduplicator(private val scope: CoroutineScope) : AutoCloseable {
  private class Flight {
    val completion = CompletableDeferred<Unit>()
    var references: Int = 0
    var job: Job? = null
  }

  private val lock = Any()
  private val flights = LinkedHashMap<PageRequestKey, Flight>()
  private var closed = false

  suspend fun await(key: PageRequestKey, load: suspend () -> Unit) {
    val flight = synchronized(lock) {
      check(!closed) { "Page request deduplicator is closed" }
      flights[key]?.also { it.references++ } ?: Flight().also { created ->
        created.references = 1
        flights[key] = created
        val job = scope.launch(start = CoroutineStart.LAZY) {
          try {
            load()
            created.completion.complete(Unit)
          } catch (cancelled: CancellationException) {
            created.completion.cancel(cancelled)
          } catch (failure: Throwable) {
            created.completion.completeExceptionally(failure)
          } finally {
            synchronized(lock) {
              if (created.references == 0 && flights[key] === created) flights.remove(key)
            }
          }
        }
        created.job = job
        job.invokeOnCompletion { cause ->
          if (cause != null && !created.completion.isCompleted) {
            created.completion.cancel(cancellationFor(cause))
          }
        }
      }
    }

    flight.job?.start()
    try {
      flight.completion.await()
    } finally {
      synchronized(lock) {
        check(flight.references > 0) { "Page request waiter reference underflow" }
        flight.references--
        if (flight.references == 0) {
          if (flights[key] === flight) flights.remove(key)
          if (!flight.completion.isCompleted) {
            flight.job?.cancel(CancellationException("Page request has no remaining waiters"))
          }
        }
      }
    }
  }

  fun statistics(): PageRequestDeduplicatorStatistics = synchronized(lock) {
    PageRequestDeduplicatorStatistics(
      inFlightRequests = flights.size,
      activeWaiters = flights.values.sumOf { it.references.toLong() },
      isClosed = closed,
    )
  }

  override fun close() {
    val active = synchronized(lock) {
      if (closed) return
      closed = true
      flights.values.toList().also { flights.clear() }
    }
    val cancellation = CancellationException("Page request deduplicator closed")
    active.forEach { flight ->
      flight.completion.cancel(cancellation)
      flight.job?.cancel(cancellation)
    }
  }

  private fun cancellationFor(cause: Throwable): CancellationException =
    (cause as? CancellationException)
      ?: CancellationException("Page request loader terminated before completing").also {
        it.initCause(cause)
      }
}

/** Point-in-time request-registry diagnostics. */
data class PageRequestDeduplicatorStatistics(
  val inFlightRequests: Int,
  val activeWaiters: Long,
  val isClosed: Boolean,
) {
  init {
    require(inFlightRequests >= 0)
    require(activeWaiters >= 0L)
  }
}
