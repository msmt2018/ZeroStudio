package com.zerostudio.idea.flow.event.core.stream

/** Centralized constructors keep stream semantics explicit at call sites. */
public object EventStreamFactory {
  public fun <T> shared(config: EventStreamConfig = EventStreamConfig()): SharedEventStream<T> =
    SharedEventStream(config)

  public fun <T> state(initialValue: T): StateEventStream<T> =
    StateEventStream(initialValue)

  public fun <T> channel(
    capacity: Int = 64,
    onUndeliveredElement: ((T) -> Unit)? = null,
  ): ChannelEventStream<T> = ChannelEventStream(capacity, onUndeliveredElement)
}
