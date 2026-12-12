package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.time.Instant

/**
 * Immutable, payload-free context for an ordinary subscriber failure.
 *
 * The event payload is deliberately excluded: failures can outlive the collection that observed
 * them and may be sent to logging or diagnostics infrastructure. Retaining arbitrary payloads here
 * would extend their lifetime and could expose sensitive data.
 *
 * CancellationException and JVM Error are not subscriber failures and must not be wrapped in this
 * type. [cause] is the original ordinary Exception thrown by a filter or subscriber callback.
 */
public data class SubscriberFailure(
  public val topicId: String,
  public val eventId: EventId,
  public val scopeId: ScopeId,
  public val eventSource: String,
  public val occurredAt: Instant,
  public val failedAt: Instant,
  public val cause: Exception,
) {
  init {
    require(topicId.isNotBlank()) { "topicId must not be blank" }
    require(eventSource.isNotBlank()) { "eventSource must not be blank" }
    require(!failedAt.isBefore(occurredAt)) {
      "failedAt must not be earlier than occurredAt"
    }
  }

  public companion object {
    /** Builds a failure record without retaining the event payload. */
    public fun from(
      envelope: EventEnvelope<*>,
      cause: Exception,
      failedAt: Instant = Instant.now(),
    ): SubscriberFailure {
      require(cause !is kotlinx.coroutines.CancellationException) {
        "CancellationException must propagate and cannot be recorded as SubscriberFailure"
      }
      return SubscriberFailure(
        topicId = envelope.topicId,
        eventId = envelope.metadata.eventId,
        scopeId = envelope.metadata.scopeId,
        eventSource = envelope.metadata.source,
        occurredAt = envelope.metadata.occurredAt,
        failedAt = failedAt,
        cause = cause,
      )
    }
  }
}
