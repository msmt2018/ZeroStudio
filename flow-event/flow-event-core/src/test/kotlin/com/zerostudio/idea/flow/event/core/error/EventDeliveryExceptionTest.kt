package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Locks down exception-boundary identity and original-cause preservation. */
public class EventDeliveryExceptionTest {
  @Test
  public fun wrapperExposesStableIdentityAndOriginalSubscriberCause() {
    val cause = IllegalArgumentException("invalid event handling state")
    val failure = SubscriberFailure(
      topicId = "project.build.failed",
      eventId = EventId("event.delivery-exception.7"),
      scopeId = ScopeId("project:zero-studio"),
      eventSource = "build-runtime",
      occurredAt = Instant.parse("2026-12-14T00:00:00Z"),
      failedAt = Instant.parse("2026-12-14T00:00:02Z"),
      cause = cause,
    )
    val exception = EventDeliveryException(failure)
    assertSame(failure, exception.failure)
    assertEquals(failure.topicId, exception.topicId)
    assertEquals(failure.eventId, exception.eventId)
    assertSame(cause, exception.cause)
    assertEquals(
      "Event handler failed for topic 'project.build.failed' " +
        "(eventId=event.delivery-exception.7, scopeId=project:zero-studio)",
      exception.message,
    )
  }
}
