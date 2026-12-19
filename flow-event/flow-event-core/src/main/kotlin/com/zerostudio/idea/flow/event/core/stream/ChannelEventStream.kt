package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.CancellationException

/**
 * A process-local bounded work queue backed by [Channel].
 *
 * Unlike [SharedEventStream], values are not broadcast: concurrent collectors of [receiveAsFlow]
 * compete for elements, and each element is handed to at most one collector. A successful send
 * means the channel accepted the element, not that a worker completed processing it. There is no
 * acknowledgement, persistence, retry, or crash recovery.
 *
 * The queue uses suspending backpressure exclusively. [trySend] never suspends and reports a
 * failed [ChannelResult] when the queue is full or closed. Capacity zero is a rendezvous channel:
 * a send can proceed only when a receiver is ready.
 *
 * Closing rejects new sends and resumes suspended senders exceptionally. Elements whose send
 * completed before close remain drainable before [receiveAsFlow] completes; elements from
 * suspended sends that did not complete are reported through the undelivered callback. Cancelling
 * instead discards buffered elements and cancels suspended senders/receivers. The undelivered
 * callback may observe elements in an order that is not suitable as a processing-order guarantee.
 * The owner is responsible for closing or cancelling the queue.
 */
public class ChannelEventStream<T>(
  public val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
  onUndeliveredElement: ((T) -> Unit)? = null,
) {
  init {
    require(bufferPolicy.capacity != Channel.UNLIMITED) {
      "unbounded Channel capacity is not supported"
    }
  }

  /** Capacity-oriented constructor for callers that do not need a reusable policy value. */
  public constructor(
    capacity: Int,
    onUndeliveredElement: ((T) -> Unit)? = null,
  ) : this(capacity.toBoundedBufferPolicy(), onUndeliveredElement)

  private val channel: Channel<T> = Channel(
    capacity = bufferPolicy.capacity,
    onBufferOverflow = BufferOverflow.SUSPEND,
    onUndeliveredElement = onUndeliveredElement,
  )

  /** Cold collection boundary over the shared channel; multiple collectors compete for elements. */
  public val flow: Flow<T> = channel.receiveAsFlow()

  /** Sends one element, suspending until capacity or a receiver is available. */
  public suspend fun send(value: T) {
    channel.send(value)
  }

  /** Attempts to enqueue one element without suspension. */
  public fun trySend(value: T): ChannelResult<Unit> = channel.trySend(value)

  /**
   * Closes the send side. Buffered values remain available to receivers.
   *
   * Returns true only for the call that transitions the channel from open to closed.
   */
  public fun close(cause: Throwable? = null): Boolean = channel.close(cause)

  /**
   * Cancels the queue and discards buffered values.
   *
   * Unlike [close], cancellation does not allow buffered work to drain.
   */
  public fun cancel(cause: CancellationException? = null) {
    channel.cancel(cause)
  }

  /** Registers the single close handler supported by the underlying Channel. */
  public fun invokeOnClose(handler: (cause: Throwable?) -> Unit) {
    channel.invokeOnClose(handler)
  }
}

private fun Int.toBoundedBufferPolicy(): BufferPolicy {
  require(this != Channel.UNLIMITED) {
    "unbounded Channel capacity is not supported"
  }
  return BufferPolicy(this)
}
