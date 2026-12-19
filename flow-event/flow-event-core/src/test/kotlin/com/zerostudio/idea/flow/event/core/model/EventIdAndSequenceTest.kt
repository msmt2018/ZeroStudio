package com.zerostudio.idea.flow.event.core.model

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventIdAndSequenceTest {
  @Test
  fun randomEventIdsAreUuidV4AndUseTheRfc4122Variant() {
    val first = EventId.random()
    val second = EventId.random()
    val parsed = UUID.fromString(first.value)

    assertEquals(4, parsed.version())
    assertEquals(2, parsed.variant())
    assertNotEquals(first, second)
  }

  @Test
  fun highVolumeGenerationProducesDistinctValidUuidV4Identities() {
    val identifiers = List(10_000) { EventId.random() }
    val uniqueIdentifiers = identifiers.toHashSet()

    assertEquals(identifiers.size, uniqueIdentifiers.size)
    assertTrue(identifiers.all { identifier ->
      val uuid = UUID.fromString(identifier.value)
      uuid.version() == 4 && uuid.variant() == 2
    })
  }

  @Test
  fun eventSequenceIsZeroBasedAndRejectsNegativeValues() {
    assertEquals(0L, EventSequence(0L).value)
    assertEquals(Long.MAX_VALUE, EventSequence(Long.MAX_VALUE).value)
  }

  @Test(expected = IllegalArgumentException::class)
  fun negativeEventSequenceIsRejected() {
    EventSequence(-1L)
  }
}
