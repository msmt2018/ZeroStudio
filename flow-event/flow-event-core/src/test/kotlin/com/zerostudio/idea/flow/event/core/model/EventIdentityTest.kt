package com.zerostudio.idea.flow.event.core.model

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class EventIdentityTest {
  @Test
  fun randomEventIdsAreUuidV4AndUseTheRfc4122Variant() {
    val first = EventId.random()
    val second = EventId.random()
    val parsed = UUID.fromString(first.value)

    assertEquals(4, parsed.version())
    assertEquals(2, parsed.variant())
    assertNotEquals(first, second)
  }
}
