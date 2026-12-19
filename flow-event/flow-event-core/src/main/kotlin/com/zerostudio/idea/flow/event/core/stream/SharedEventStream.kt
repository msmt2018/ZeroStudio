package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.StreamEmissionResult

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asFlow

/**
 * Multi-subscriber broadcast stream backed by one thread-safe SharedFlow.
 *
 * All collectors share the same bounded buffer. A slow collector can therefore apply backpressure
 * to publishers and other collectors. This class is process-local and ephemeral: it does not
 * persist events, acknowledge handler completion, or complete its flow. Collection lifetime is
 * owned by the caller's CoroutineScope.
 *
 * The [subscriberCount] and [replayCache] accessors are observation snapshots, not synchronization
 * barriers. Admission results likewise report the subscriber count observed before emission.
 */
public class SharedEventStream<T>(
  public val config: EventStreamConfig = EventStreamConfig(),
) {
  private val mutable = MutableSharedFlow<T>(
    replay = config.replay,
    extraBufferCapacity = config.extraBufferCapacity,
    onBufferOverflow = config.overflow,
  )

  /** Read-only broadcast flow shared by every collector. */
  public val flow: SharedFlow<T> = mutable.asSharedFlow()

  /** Current collector count; this is not a processing acknowledgement. */
  public val subscriberCount: Int
    get() = mutable.subscriptionCount.value

  /** Observable collector-count changes for optional diagnostics. */
  public val subscriptionCount: StateFlow<Int>
    get() = mutable.subscriptionCount

  /** Current replay cache snapshot. */
  public val replayCache: List<T>
    get() = mutable.replayCache

  /**
   * Emits to all active collectors, suspending while the shared buffer is full.
   *
   * With no active collectors and no replay slots, SharedFlow would discard the value immediately;
   * this method reports [StreamEmissionResult.NoSubscribers] instead.
   */
  public suspend fun emit(value: T): StreamEmissionResult {
    val subscribers = subscriberCount
    if (subscribers == 0 && config.replay == 0) {
      return StreamEmissionResult.NoSubscribers
    }

    mutable.emit(value)
    return StreamEmissionResult.Accepted(subscribers)
  }

  /**
   * Attempts admission without suspension.
   *
   * Returns [StreamEmissionResult.BufferFull] when an active slow collector prevents admission.
   * When replay is enabled, values can be accepted even while no collector is active.
   */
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

  /**
   * Exposes a plain Flow view that hides the SharedFlow runtime type.
   *
   * The underlying source remains hot and shared; this view only prevents consumers from depending
   * on SharedFlow-specific APIs such as replayCache and subscriptionCount.
   */
  @OptIn(ExperimentalCoroutinesApi::class)
  public fun asFlow(): Flow<T> = flow.asFlow()
}
