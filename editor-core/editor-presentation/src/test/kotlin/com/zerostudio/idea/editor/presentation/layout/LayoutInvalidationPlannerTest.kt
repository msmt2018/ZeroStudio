package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutInvalidationPlannerTest {
  private val planner = LayoutInvalidationPlanner()

  @Test
  fun firstLayoutRequiresFullViewportLayout() {
    val plan = planner.plan(null, DocumentVersion(1), emptyList())
    assertTrue(plan.requiresLayout)
    assertFalse(plan.canReuseGeometry)
    assertEquals(LayoutInvalidationReason.INITIAL_LAYOUT, plan.reason)
  }

  @Test
  fun unchangedVersionKeepsGeometryWhenNoChangesAreReported() {
    val plan = planner.plan(snapshot(), DocumentVersion(1), emptyList())
    assertFalse(plan.requiresLayout)
    assertTrue(plan.canReuseGeometry)
    assertNull(plan.invalidatedRange)
  }

  @Test
  fun constraintsChangeInvalidatesWholeVisibleRange() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), emptyList(), constraintsChanged = true)
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.CONSTRAINTS_CHANGED, plan.reason)
  }

  @Test
  fun changeBeforeViewportInvalidatesWholeViewport() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), listOf(range(20, 30)))
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.CHANGE_BEFORE_VIEWPORT, plan.reason)
  }

  @Test
  fun changeInsideViewportInvalidatesFromEarliestEditToViewportEnd() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), listOf(range(300, 310), range(200, 210)))
    assertEquals(range(200, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.CHANGE_IN_VIEWPORT, plan.reason)
  }

  @Test
  fun changeStrictlyAfterViewportAllowsGeometryReuse() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), listOf(range(501, 520)))
    assertFalse(plan.requiresLayout)
    assertTrue(plan.canReuseGeometry)
    assertNull(plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.CHANGES_AFTER_VIEWPORT, plan.reason)
  }

  @Test
  fun insertionAtViewportEndIsConservativelyInvalidated() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), listOf(range(500, 500)))
    assertTrue(plan.requiresLayout)
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.CHANGE_AT_VIEWPORT_END, plan.reason)
  }

  @Test
  fun missingChangeRangesForNewVersionForcesFullRelayout() {
    val plan = planner.plan(snapshot(), DocumentVersion(2), emptyList())
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.UNKNOWN_CHANGE_RANGE, plan.reason)
  }

  @Test
  fun oversizedChangeBatchForcesFullViewportRelayout() {
    val changes = List(LayoutInvalidationPlanner.MAX_CHANGED_RANGES + 1) { range(200, 210) }
    val plan = planner.plan(snapshot(), DocumentVersion(2), changes)
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.TOO_MANY_CHANGED_RANGES, plan.reason)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsVersionRegression() {
    planner.plan(snapshot(), DocumentVersion(0), emptyList())
  }

  @Test
  fun changeRangesWithSameVersionAreTreatedAsInconsistent() {
    val plan = planner.plan(snapshot(), DocumentVersion(1), listOf(range(200, 210)))
    assertEquals(range(100, 500), plan.invalidatedRange)
    assertEquals(LayoutInvalidationReason.INCONSISTENT_CHANGE_VERSION, plan.reason)
  }

  private fun snapshot() = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(1),
    visibleRange = range(100, 500),
    visualLines = emptyList(),
    contentWidthPx = 320f,
    contentHeightPx = 240f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))
}
