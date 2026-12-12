package com.zerostudio.idea.editor.presentation.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoWrapFragmentPositionerTest {
  @Test
  fun alignsLtrCoreAfterOverlappingContextWithoutDoubleCountingIt() {
    val positioner = NoWrapFragmentPositioner()

    assertEquals(0f, positioner.place(0f, 100f), 0f)
    assertEquals(20f, positioner.place(80f, 180f), 0f)

    assertEquals(0f, positioner.normalizationOffsetPx, 0f)
    assertEquals(200f, positioner.contentWidthPx, 0.001f)
  }

  @Test
  fun alignsRtlCoreInLogicalOrderAndNormalizesNegativeProgression() {
    val positioner = NoWrapFragmentPositioner()

    assertEquals(0f, positioner.place(300f, 200f), 0f)
    assertEquals(-100f, positioner.place(300f, 200f), 0f)

    assertEquals(-100f, positioner.normalizationOffsetPx, 0f)
    assertEquals(200f, positioner.contentWidthPx, 0.001f)
  }

  @Test
  fun expandsFinalExtentToIncludeMeasuredDirectionalRunGeometry() {
    val positioner = NoWrapFragmentPositioner()
    positioner.place(0f, 100f)
    positioner.includeVisualExtent(-12f, 105f)

    assertEquals(117f, positioner.contentWidthPx, 0.001f)
    assertEquals(12f, positioner.normalizationOffsetPx, 0.001f)
  }

  @Test
  fun acceptsMeasuredNonUniformSegmentAdvances() {
    val positioner = NoWrapFragmentPositioner()

    positioner.place(0f, 93.75f)
    val translation = positioner.place(17.5f, 111.25f)

    assertEquals(76.25f, translation, 0.001f)
    assertTrue(positioner.contentWidthPx > 0f)
  }

  @Test
  fun rejectsNonFiniteMeasuredBoundaries() {
    val positioner = NoWrapFragmentPositioner()

    try {
      positioner.place(Float.NaN, 10f)
      throw AssertionError("Expected invalid measured geometry to be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
