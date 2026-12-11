package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy

/**
 * Creates the core stream primitives with their distinct delivery contracts.
 *
 * The factory is stateless. It does not own created streams or their coroutine lifetimes; callers
 * retain ownership and must cancel/close channel-backed queues when their domain is shut down.
 */
public object EventStreamFactory {
  /** Creates a multi-subscriber broadcast stream with shared bounded-buffer semantics. */
  public fun <T> shared(
    config: EventStreamConfig = EventStreamConfig(),
  ): SharedEventStream<T> = SharedEventStream(config)

  /** Creates a conflated latest-value state stream. */
  public fun <T> state(initialValue: T): StateEventStream<T> = StateEventStream(initialValue)

  /** Creates a competing-consumer work queue with suspending backpressure. */
  public fun <T> channel(
    bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
  ): ChannelEventStream<T> = ChannelEventStream(bufferPolicy)
}
