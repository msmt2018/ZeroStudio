package com.zerostudio.idea.flow.event.core.dispatch

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Creates dispatchers with explicit, bounded handler concurrency.
 *
 * No dispatcher owns a CoroutineScope or launches detached work. Each invocation completes in the
 * caller's structured coroutine. The concurrent variant bounds simultaneous handler executions
 * across all callers sharing that dispatcher instance.
 */
public object EventDispatchers {
  private val sequentialDispatcher: EventDispatcher = SemaphoreEventDispatcher(parallelism = 1)

  /** Executes one handler at a time across all calls using the returned dispatcher. */
  public fun sequential(): EventDispatcher = sequentialDispatcher

  /**
   * Executes at most [parallelism] handlers concurrently.
   *
   * Completion order is not guaranteed when [parallelism] is greater than one. Use
   * [sequential] when processing order is part of the consumer contract.
   *
   * @throws IllegalArgumentException when [parallelism] is not positive.
   */
  public fun concurrent(parallelism: Int): EventDispatcher {
    require(parallelism > 0) { "parallelism must be positive" }
    return if (parallelism == 1) sequentialDispatcher
    else SemaphoreEventDispatcher(parallelism)
  }

  private class SemaphoreEventDispatcher(
    parallelism: Int,
  ) : EventDispatcher {
    private val permits = Semaphore(parallelism)

    override suspend fun <T : Event> dispatch(
      envelope: EventEnvelope<T>,
      handler: suspend (EventEnvelope<T>) -> Unit,
    ): EventDispatchResult = permits.withPermit {
      try {
        handler(envelope)
        EventDispatchResult.Dispatched(
          topicId = envelope.topicId,
          eventId = envelope.metadata.eventId,
          completedAt = Instant.now(),
        )
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        EventDispatchResult.Failed(
          topicId = envelope.topicId,
          eventId = envelope.metadata.eventId,
          completedAt = Instant.now(),
          cause = failure,
        )
      }
    }
  }
}
