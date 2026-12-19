package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlin.time.Duration

/**
 * Explicit timeout boundary for an event admission or handler operation.
 *
 * A timeout means the requested operation did not complete within its deadline; it is not a
 * durable-delivery failure or a processing acknowledgement.
 */
public class EventTimeoutException(
  public val topicId: String,
  public val scopeId: ScopeId,
  public val timeout: Duration,
  public val eventId: EventId? = null,
  cause: Throwable? = null,
) : RuntimeException(
  "Event operation timed out after $timeout for topic '$topicId' in scope '$scopeId'",
  cause,
) {
  init {
    require(topicId.isNotBlank()) { "topicId must not be blank" }
    require(timeout.isPositive()) { "timeout must be positive" }
  }
}
