package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.lang.reflect.Modifier
import java.time.Instant
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/** Verifies payload-free failure context construction and cancellation classification. */
public class SubscriberFailureTest {
  private data class SensitivePayload(val token: String) : Event

  @Test
  public fun fromPreservesEventIdentityAndProvenanceWithoutPayloadField() {
    val occurredAt = Instant.parse("2026-12-14T00:00:00Z")
    val failedAt = Instant.parse("2026-12-14T00:00:01Z")
    val eventId = EventId("event.failure-context.42")
    val scopeId = ScopeId("document:error-context")
    val cause = IllegalStateException("handler failed")
    val envelope = EventEnvelope(
      topicId = "editor.document.changed",
      metadata = EventMetadata(eventId = eventId, source = "editor-core", scopeId = scopeId, occurredAt = occurredAt),
      payload = SensitivePayload("must-not-be-retained"),
    )

    val failure = SubscriberFailure.from(envelope, cause, failedAt)

    assertEquals("editor.document.changed", failure.topicId)
    assertEquals(eventId, failure.eventId)
    assertEquals(scopeId, failure.scopeId)
    assertEquals("editor-core", failure.eventSource)
    assertEquals(occurredAt, failure.occurredAt)
    assertEquals(failedAt, failure.failedAt)
    assertSame(cause, failure.cause)
    assertEquals(
      setOf("topicId", "eventId", "scopeId", "eventSource", "occurredAt", "failedAt", "cause"),
      SubscriberFailure::class.java.declaredFields
        .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
        .map { it.name }
        .toSet(),
    )
  }

  @Test
  public fun fromRejectsCancellationExceptionRatherThanClassifyingItAsFailure() {
    val thrown = assertThrows(IllegalArgumentException::class.java) {
      SubscriberFailure.from(envelope(), CancellationException("subscriber cancelled"))
    }
    assertEquals(
      "CancellationException must propagate and cannot be recorded as SubscriberFailure",
      thrown.message,
    )
  }

  @Test
  public fun constructorRejectsBlankTopicAndSource() {
    val eventId = EventId("event.failure-context.validation")
    val scopeId = ScopeId("document:error-context")
    val cause = IllegalStateException("handler failed")
    assertThrows(IllegalArgumentException::class.java) {
      SubscriberFailure(" ", eventId, scopeId, "editor", Instant.EPOCH, Instant.EPOCH, cause)
    }
    assertThrows(IllegalArgumentException::class.java) {
      SubscriberFailure("editor.document.changed", eventId, scopeId, " ", Instant.EPOCH, Instant.EPOCH, cause)
    }
  }

  private fun envelope(): EventEnvelope<SensitivePayload> =
    EventEnvelope(
      topicId = "editor.document.changed",
      metadata = EventMetadata(
        eventId = EventId("event.failure-context.validation"),
        source = "editor-core",
        scopeId = ScopeId("document:error-context"),
      ),
      payload = SensitivePayload("sensitive"),
    )
}
