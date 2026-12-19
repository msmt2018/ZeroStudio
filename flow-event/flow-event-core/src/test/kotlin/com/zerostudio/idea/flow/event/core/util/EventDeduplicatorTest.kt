package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.model.EventId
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

  @Test(expected = IllegalArgumentException::class)
  fun zeroCapacityIsRejected() {
    EventDeduplicator(0)
  }
}
