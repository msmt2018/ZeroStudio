package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventDeduplicatorTest {
  @Test
  fun recognizesDuplicatesWithinTheBoundedWindowAndEvictsOldest() {
    val deduplicator = EventDeduplicator(maxRetained = 2)
    val first = EventId("first")
    val second = EventId("second")
    val third = EventId("third")

    assertTrue(deduplicator.firstOccurrence(first))
    assertTrue(deduplicator.firstOccurrence(second))
    assertFalse(deduplicator.firstOccurrence(first))
    assertTrue(deduplicator.firstOccurrence(third))
    assertEquals(2, deduplicator.size())
    assertTrue(deduplicator.firstOccurrence(first))
  }

  @Test
  fun flowOperatorFiltersDuplicatesWithoutChangingFirstOccurrenceOrder() = runBlocking {
    data class Signal(val value: Int) : Event
    val scope = ScopeId("dedup:scope")
    fun envelope(id: String, value: Int) = EventEnvelope(
      topicId = "dedup.topic",
      metadata = EventMetadata(
        eventId = EventId(id),
        source = "dedup-test",
        scopeId = scope,
      ),
      payload = Signal(value),
    )

    val result = listOf(
      envelope("event-a", 1),
      envelope("event-b", 2),
      envelope("event-a", 3),
      envelope("event-c", 4),
    ).asFlow().distinctByEventId(maxRetained = 2).toList()

    assertEquals(listOf(1, 2, 4), result.map { it.payload.value })
  }

  @Test(expected = IllegalArgumentException::class)
  fun zeroCapacityIsRejected() {
    EventDeduplicator(0)
  }
}
