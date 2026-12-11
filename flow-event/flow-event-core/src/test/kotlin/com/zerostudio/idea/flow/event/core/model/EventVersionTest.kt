package com.zerostudio.idea.flow.event.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventVersionTest {
  @Test
  fun initialVersionAdvancesWithoutMutatingTheOriginal() {
    val initial = EventVersion.Initial
    val next = initial.next()

    assertEquals(0L, initial.value)
    assertEquals(EventVersion(1L), next)
    assertTrue(initial < next)
  }

  @Test
  fun versionsCompareByTheirMonotonicRevision() {
    assertTrue(EventVersion(8L) > EventVersion(3L))
    assertFalse(EventVersion(3L) > EventVersion(8L))
  }

  @Test(expected = IllegalArgumentException::class)
  fun negativeVersionsAreRejected() {
    EventVersion(-1L)
  }

  @Test(expected = IllegalStateException::class)
  fun advancingMaximumVersionFailsInsteadOfWrapping() {
    EventVersion(Long.MAX_VALUE).next()
  }

  @Test
  fun eventOriginPreservesStableIdentifier() {
    val origin = EventOrigin("flow-event.editor.document")

    assertEquals("flow-event.editor.document", origin.value)
    assertEquals(origin.value, origin.toString())
  }

  @Test(expected = IllegalArgumentException::class)
  fun blankEventOriginsAreRejected() {
    EventOrigin("  ")
  }
}
