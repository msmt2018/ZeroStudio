package com.zerostudio.idea.flow.event.core.dispatch

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Creates dispatchers with explicit, bounded handler concurrency.
 *
 * No dispatcher owns a CoroutineScope or launches detached work. Each invocation completes in the
 * caller's structured coroutine. An optional context controls where the handler executes; a Job
 * cannot be supplied because it would replace the caller's structured parent.
 */
public object EventDispatchers {
  /** Executes one handler at a time across all calls using the returned dispatcher. */
  public fun sequential(
    context: CoroutineContext = EmptyCoroutineContext,
  ): EventDispatcher = SemaphoreEventDispatcher(parallelism = 1, context = context)

  /**
   * Executes at most [parallelism] handlers concurrently.
   *
   * Completion order is not guaranteed when [parallelism] is greater than one. Use [sequential]
   * when processing order is part of the consumer contract.
   */
  public fun concurrent(
    parallelism: Int,
    context: CoroutineContext = EmptyCoroutineContext,
  ): EventDispatcher {
    require(parallelism > 0) { "parallelism must be positive" }
    return SemaphoreEventDispatcher(parallelism, context)
  }

  private class SemaphoreEventDispatcher(
    parallelism: Int,
    private val context: CoroutineContext,
  ) : EventDispatcher {
    private val permits = Semaphore(parallelism)

    init {
      require(context[Job] == null) {
        "Dispatcher context must not contain a Job; structured parent ownership stays with the caller"
      }
    }

    override suspend fun <T : Event> dispatch(
      envelope: EventEnvelope<T>,
      handler: suspend (EventEnvelope<T>) -> Unit,
    ): EventDispatchResult = permits.withPermit {
      try {
        withContext(context) { handler(envelope) }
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
