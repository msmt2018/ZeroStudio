package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewportPrefetchPlannerTest {
  private val planner = ViewportPrefetchPlanner(100f, 4)

  @Test fun prefetchesAheadAndScalesWithVelocityWithinBudget() {
    val result = planner.plan(TextRange(TextOffset(100), TextOffset(200)), 10_000, 250f, 100, 500)
    assertEquals(ViewportPrefetchDirection.AFTER, result.direction)
    assertEquals(TextRange(TextOffset(200), TextOffset(500)), result.range)
    assertEquals(3, result.velocityMultiplier)
  }

  @Test fun prefetchesBehindAndClampsAtDocumentStart() {
    val result = planner.plan(TextRange(TextOffset(20), TextOffset(120)), 10_000, -900f, 100, 2_000)
    assertEquals(ViewportPrefetchDirection.BEFORE, result.direction)
    assertEquals(TextRange(TextOffset(0), TextOffset(20)), result.range)
  }

  @Test fun stationaryOrDocumentEdgeProducesNoRequest() {
    assertNull(planner.plan(TextRange(TextOffset(0), TextOffset(10)), 10, 0f, 10, 100).range)
    assertNull(planner.plan(TextRange(TextOffset(0), TextOffset(10)), 10, 500f, 10, 100).range)
  }
}
