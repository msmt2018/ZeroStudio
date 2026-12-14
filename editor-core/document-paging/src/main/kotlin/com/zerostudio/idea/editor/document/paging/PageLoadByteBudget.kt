package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException

/**
 * FIFO weighted admission controller for transient page-load memory.
 *
 * This budget is independent of resident cache capacity: a page consumes a reservation while its
 * snapshot read and cache admission are in progress, then consumes resident cache bytes only after
 * admission. Requests larger than the whole budget fail immediately. Queued reservations are
 * cancellation-safe, and strict FIFO admission prevents small background pages from starving an
 * earlier visible-page request.
 */
class PageLoadByteBudget(
  val maximumBytes: Long,
  val maximumQueuedRequests: Int = DEFAULT_MAX_QUEUED_REQUESTS,
) : AutoCloseable {
  private class Waiter(val bytes: Long) {
    val result = CompletableDeferred<PageLoadReservation>()
    var reservation: PageLoadReservation? = null
  }

  private val monitor = Any()
  private val waiters = ArrayDeque<Waiter>()
  private var reservedBytes = 0L
  private var closed = false

  init {
    require(maximumBytes > 0L)
    require(maximumQueuedRequests > 0)
  }

  val availableBytes: Long
    get() = synchronized(monitor) { maximumBytes - reservedBytes }

  suspend fun reserve(bytes: Long): PageLoadReservation {
    require(bytes > 0L)
    require(bytes <= maximumBytes) {
      "Page load requires $bytes bytes but the in-flight budget is $maximumBytes"
    }

    val waiter = Waiter(bytes)
    synchronized(monitor) {
      check(!closed) { "Page-load byte budget is closed" }
      if (waiters.isEmpty() && fits(bytes)) {
        return reserveLocked(bytes)
      }
      check(waiters.size < maximumQueuedRequests) {
        "Page-load byte reservation queue is full ($maximumQueuedRequests)"
      }
      waiters.addLast(waiter)
    }

    return try {
      waiter.result.await()
    } catch (cancelled: CancellationException) {
      synchronized(monitor) {
        waiters.remove(waiter)
        waiter.reservation?.close()
        pumpLocked()
      }
      throw cancelled
    }
  }

  fun statistics(): PageLoadByteBudgetStatistics = synchronized(monitor) {
    PageLoadByteBudgetStatistics(
      maximumBytes = maximumBytes,
      reservedBytes = reservedBytes,
      queuedRequests = waiters.size,
      maximumQueuedRequests = maximumQueuedRequests,
      isClosed = closed,
    )
  }

  override fun close() {
    val pending = synchronized(monitor) {
      if (closed) return
      closed = true
      waiters.toList().also { waiters.clear() }
    }
    pending.forEach {
      it.result.completeExceptionally(IllegalStateException("Page-load byte budget is closed"))
    }
  }

  private fun fits(bytes: Long): Boolean =
    bytes <= maximumBytes - reservedBytes

  private fun reserveLocked(bytes: Long): PageLoadReservation {
    reservedBytes = Math.addExact(reservedBytes, bytes)
    return PageLoadReservation(bytes, ::release)
  }

  private fun release(bytes: Long) {
    synchronized(monitor) {
      check(reservedBytes >= bytes) { "Page-load reservation accounting underflow" }
      reservedBytes -= bytes
      pumpLocked()
    }
  }

  private fun pumpLocked() {
    while (!closed && waiters.isNotEmpty()) {
      val next = waiters.first()
      if (!fits(next.bytes)) return
      waiters.removeFirst()
      val reservation = reserveLocked(next.bytes)
      next.reservation = reservation
      if (!next.result.complete(reservation)) {
        reservation.close()
      }
    }
  }


  companion object {
    const val DEFAULT_MAX_QUEUED_REQUESTS = 1024
  }
}

/** Immutable diagnostics for transient page-load working memory. */
data class PageLoadByteBudgetStatistics(
  val maximumBytes: Long,
  val reservedBytes: Long,
  val queuedRequests: Int,
  val maximumQueuedRequests: Int,
  val isClosed: Boolean,
) {
  init {
    require(maximumBytes > 0L)
    require(reservedBytes in 0L..maximumBytes)
    require(queuedRequests in 0..maximumQueuedRequests)
    require(maximumQueuedRequests > 0)
  }

  companion object {
    const val DEFAULT_MAX_QUEUED_REQUESTS = 1024
  }
}
