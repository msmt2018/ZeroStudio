package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.StreamEmissionResult

import com.zerostudio.idea.flow.event.core.delivery.OverflowPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Explicitly lossy, bounded competing-consumer stream for sampling/telemetry workloads.
 *
 * Collectors compete for elements. Every element discarded by overflow or cancellation increments
 * [droppedCount] and invokes [onDropped]. Do not use for terminal facts or loss-sensitive events.
 */
public class LossySampledEventStream<T>(
  public val capacity: Int,
  public val overflow: OverflowPolicy,
  private val onDropped: (T) -> Unit,
) {
  private val dropped = AtomicLong(0L)
  private val offerLock = Any()

  init {
    require(capacity > 0) { "Lossy sampled stream capacity must be positive" }
    require(overflow == OverflowPolicy.DROP_OLDEST || overflow == OverflowPolicy.DROP_LATEST) {
      "Lossy sampled stream supports DROP_OLDEST or DROP_LATEST only"
    }
  }

  private val channel = Channel<T>(
    capacity = capacity,
    onBufferOverflow = when (overflow) {
      OverflowPolicy.DROP_OLDEST -> BufferOverflow.DROP_OLDEST
      OverflowPolicy.DROP_LATEST -> BufferOverflow.DROP_LATEST
      else -> error("Validated overflow policy became unsupported")
    },
    onUndeliveredElement = ::recordDropped,
  )

  /** Read-only queue flow; concurrent collectors compete for each element. */
  public val flow: Flow<T> = channel.receiveAsFlow()

  /** Saturating count of elements discarded by overflow or queue cancellation. */
  public val droppedCount: Long
    get() = dropped.get()

  /**
   * Offers an element without suspension.
   *
   * Dropped means at least one element was discarded during this offer. With DROP_OLDEST the
   * newly offered value may still have been accepted; the result reports observed loss.
   */
  public fun tryEmit(value: T): StreamEmissionResult = synchronized(offerLock) {
    val before = dropped.get()
    val result: ChannelResult<Unit> = channel.trySend(value)
    if (result.isFailure) {
      if (result.isClosed) StreamEmissionResult.Closed else StreamEmissionResult.BufferFull
    } else {
      val after = dropped.get()
      if (after != before) StreamEmissionResult.Dropped(after - before)
      else StreamEmissionResult.Accepted(0)
    }
  }

  /** Closes the queue while allowing already accepted values to drain. */
  public fun close(cause: Throwable? = null): Boolean = channel.close(cause)

  /** Cancels the queue; buffered elements are accounted as dropped. */
  public fun cancel(cause: CancellationException? = null) {
    channel.cancel(cause)
  }

  private fun recordDropped(element: T) {
    synchronized(offerLock) {
      dropped.updateAndGet { current -> if (current == Long.MAX_VALUE) current else current + 1L }
      onDropped(element)
    }
  }
}
