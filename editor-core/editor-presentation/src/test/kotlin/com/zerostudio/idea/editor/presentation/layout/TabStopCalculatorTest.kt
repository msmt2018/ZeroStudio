package com.zerostudio.idea.editor.presentation.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TabStopCalculatorTest {
  @Test
  fun advancesToTheNextDefaultFourColumnStop() {
    val stop = TabStopCalculator().nextStop(
      currentColumn = 1,
      currentXPx = 7f,
      lineOriginXPx = 0f,
      spaceAdvancePx = 7f,
    )

    assertEquals(4, stop.column)
    assertEquals(28f, stop.xPx, 0f)
    assertEquals(21f, stop.advancePx, 0f)
  }

  @Test
  fun exactStopAdvancesToTheFollowingStop() {
    val stop = TabStopCalculator(4).nextStop(
      currentColumn = 8,
      currentXPx = 32f,
      lineOriginXPx = 0f,
      spaceAdvancePx = 4f,
    )

    assertEquals(12, stop.column)
    assertEquals(48f, stop.xPx, 0f)
  }

  @Test
  fun customTabWidthUsesTheLineOriginRatherThanAccumulatedRounding() {
    val calculator = TabStopCalculator(3)
    val stop = calculator.nextStop(
      currentColumn = 4,
      currentXPx = 13.3333f,
      lineOriginXPx = 1f,
      spaceAdvancePx = 3.25f,
    )

    assertEquals(6, stop.column)
    assertEquals(20.5f, stop.xPx, 0.0001f)
  }

  @Test
  fun approximateColumnClampsBeforeTheLineOrigin() {
    val calculator = TabStopCalculator()
    assertEquals(0, calculator.approximateColumnAt(-10f, 0f, 8f))
    assertEquals(3, calculator.approximateColumnAt(25f, 1f, 8f))
  }

  @Test
  fun rejectsInconsistentPixelAndColumnCoordinates() {
    assertThrows(IllegalArgumentException::class.java) {
      TabStopCalculator().nextStop(
        currentColumn = 4,
        currentXPx = 100f,
        lineOriginXPx = 0f,
        spaceAdvancePx = 8f,
      )
    }
  }

  @Test
  fun rejectsColumnOverflow() {
    assertThrows(IllegalArgumentException::class.java) {
      TabStopCalculator(32).nextStop(
        currentColumn = Int.MAX_VALUE,
        currentXPx = 1f,
        lineOriginXPx = 0f,
        spaceAdvancePx = 1f,
      )
    }
  }
}
