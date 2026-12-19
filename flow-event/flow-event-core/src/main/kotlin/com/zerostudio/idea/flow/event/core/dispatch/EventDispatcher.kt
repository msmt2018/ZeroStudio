package com.zerostudio.idea.flow.event.core.dispatch

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
/**
 * Executes a handler for a single event envelope.
 *
 * Implementations must be safe for concurrent calls and must preserve coroutine cancellation.
 * The default dispatcher executes in the caller's context; a configured dispatcher may add a
 * non-Job CoroutineContext for handler execution without replacing the caller's structured Job.
 * This interface does not create a background scope or detach handler work.
 */
public interface EventDispatcher {
  /**
   * Invokes [handler] and returns its outcome.
   *
   * Non-cancellation [Exception] values are returned as [EventDispatchResult.Failed]. Fatal
   * [Error] values and [kotlinx.coroutines.CancellationException] are not swallowed.
   */
  public suspend fun <T : Event> dispatch(
    envelope: EventEnvelope<T>,
    handler: suspend (EventEnvelope<T>) -> Unit,
  ): EventDispatchResult
}
