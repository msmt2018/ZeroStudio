package com.zerostudio.idea.flow.event.core.dispatch

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import java.time.Instant

/**
 * Outcome of invoking one event handler.
 *
 * A successful result means the handler returned normally. It is not a durable acknowledgement
 * and does not imply that any other subscriber has completed processing.
 */
public sealed interface EventDispatchResult {
  public val topicId: String
  public val eventId: EventId
  public val completedAt: Instant

  public data class Dispatched(
    override val topicId: String,
    override val eventId: EventId,
    override val completedAt: Instant,
  ) : EventDispatchResult

  /**
   * A non-cancellation [Exception] thrown by the handler.
   *
   * Cancellation is never represented as a failure result: it is rethrown to preserve structured
   * concurrency and the caller's cancellation contract.
   */
  public data class Failed(
    override val topicId: String,
    override val eventId: EventId,
    override val completedAt: Instant,
    public val cause: Exception,
  ) : EventDispatchResult
}
