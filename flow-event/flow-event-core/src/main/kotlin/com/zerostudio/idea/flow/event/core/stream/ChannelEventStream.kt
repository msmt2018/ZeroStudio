package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.api.EventStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Bounded work queue. Multiple collectors compete for elements; each element is received by at
 * most one collector. This is not broadcast and is not durable.
 */
public class ChannelEventStream<T>(
  capacity: Int = 64,
  onUndeliveredElement: ((T) -> Unit)? = null,
) : EventStream<T>, AutoCloseable {
  private val channel = Channel(
    capacity = capacity.also {
      require(it >= 0) { "capacity must be non-negative" }
      require(it != Channel.UNLIMITED) { "unbounded Channel capacity is not supported" }
    },
    onBufferOverflow = BufferOverflow.SUSPEND,
    onUndeliveredElement = onUndeliveredElement,
  )

  /** Competing consumers share this receive queue. */
  override val flow = channel.receiveAsFlow()

  public suspend fun send(value: T) {
    channel.send(value)
  }

  public fun trySend(value: T): ChannelResult<Unit> = channel.trySend(value)

  /** Closes the queue; buffered elements remain available to receivers. */
  public fun close(cause: Throwable? = null): Boolean = channel.close(cause)

  /** Cancels the queue and invokes onUndeliveredElement for elements not delivered. */
  public fun cancel(cause: CancellationException? = null) {
    channel.cancel(cause)
  }

  override fun close() {
    channel.close()
  }
}
