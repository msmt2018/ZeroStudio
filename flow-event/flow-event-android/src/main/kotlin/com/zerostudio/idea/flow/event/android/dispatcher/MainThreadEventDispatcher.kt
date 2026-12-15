package com.zerostudio.idea.flow.event.android.dispatcher

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatcher
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatchResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs event handlers on the Android main dispatcher.
 *
 * The dispatcher is injectable for deterministic JVM tests. Handler exceptions are returned as
 * dispatch failures, cancellation is propagated unchanged, and fatal JVM Errors are not caught.
 * Keep handlers short; expensive work belongs on an explicit background dispatcher.
 */
public class MainThreadEventDispatcher(
  private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : EventDispatcher {
  override suspend fun <T : Event> dispatch(
    envelope: EventEnvelope<T>,
    handler: suspend (EventEnvelope<T>) -> Unit,
  ): EventDispatchResult = withContext(mainDispatcher) {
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
