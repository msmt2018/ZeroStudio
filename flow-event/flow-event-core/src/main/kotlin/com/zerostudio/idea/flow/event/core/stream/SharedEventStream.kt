package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.api.EventStream

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Multi-subscriber broadcast with one shared buffer.
 *
 * This is intentionally not a per-subscriber queue. A slow collector can apply backpressure to
 * publishers and other collectors according to SharedFlow semantics. It has no completion or
 * persistence semantics; cancel collectors through their owning CoroutineScope.
 */
public class SharedEventStream<T>(
  public val config: EventStreamConfig = EventStreamConfig(),
) : EventStream<T> {
  private val mutable = MutableSharedFlow<T>(
    replay = config.replay,
    extraBufferCapacity = config.extraBufferCapacity,
    onBufferOverflow = config.overflow,
  )

  override val flow = mutable.asSharedFlow()

  /** Current number of active collectors; this is not a processing acknowledgement. */
  public val subscriberCount: Int
    get() = mutable.subscriptionCount.value

  /**
   * Suspends according to the configured shared buffer. The reported subscriber count is a
   * pre-emission snapshot; collectors may cancel concurrently and acceptance is not an ACK.
   */
  public suspend fun emit(value: T): StreamEmissionResult {
    val subscribers = subscriberCount
    if (subscribers == 0 && config.replay == 0) {
      return StreamEmissionResult.NoSubscribers
    }
    mutable.emit(value)
    return StreamEmissionResult.Accepted(subscribers)
  }

  /** Attempts admission without suspension; the reported subscriber count is a pre-emission snapshot. */
  public fun tryEmit(value: T): StreamEmissionResult {
    val subscribers = subscriberCount
    if (subscribers == 0 && config.replay == 0) {
      return StreamEmissionResult.NoSubscribers
    }
    return if (mutable.tryEmit(value)) {
      StreamEmissionResult.Accepted(subscribers)
    } else {
      StreamEmissionResult.BufferFull
    }
  }
}
