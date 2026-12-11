package com.zerostudio.idea.flow.event.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertFailsWith

class EventIdentityTest {
  @Test
  fun randomEventIdsAreDistinctAndUuidBacked() {
    val first = EventId.random()
    val second = EventId.random()

    assertNotEquals(first, second)
    assertEquals(36, first.value.length)
    assertEquals(36, second.value.length)
  }

  @Test
  fun eventIdPreservesCallerSuppliedIdentity() {
    val id = EventId("external-event-42")

    assertEquals("external-event-42", id.value)
  }

  @Test
  fun eventIdRejectsBlankValues() {
    assertFailsWith<IllegalArgumentException> { EventId("") }
    assertFailsWith<IllegalArgumentException> { EventId("  \t") }
  }

  @Test
  fun eventSequenceAcceptsZeroAndMaximumValue() {
    assertEquals(0L, EventSequence(0L).value)
    assertEquals(Long.MAX_VALUE, EventSequence(Long.MAX_VALUE).value)
  }

  @Test
  fun eventSequenceRejectsNegativeValues() {
    assertFailsWith<IllegalArgumentException> { EventSequence(-1L) }
    assertFailsWith<IllegalArgumentException> { EventSequence(Long.MIN_VALUE) }
  }

  @Test
  fun correlationAndCausationRemainDistinctStrongTypes() {
    assertEquals("operation-1", CorrelationId("operation-1").value)
    assertEquals("event-1", CausationId("event-1").value)
    assertFailsWith<IllegalArgumentException> { CorrelationId(" ") }
    assertFailsWith<IllegalArgumentException> { CausationId("") }
  }
}
