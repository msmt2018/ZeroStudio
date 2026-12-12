package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextHitTesterTest {
  private val tester = TextHitTester()

  @Test
  fun resolvesNearestGraphemeCaretStopAndAffinity() {
    val layout = snapshot(
      row(
        top = 0f,
        bottom = 20f,
        stops = listOf(
          stop(0, 0f, HitTestAffinity.AFTER),
          stop(2, 14f, HitTestAffinity.BEFORE),
          stop(2, 18f, HitTestAffinity.AFTER),
          stop(4, 30f, HitTestAffinity.BEFORE),
        ),
      ),
    )

    val before = tester.hitTest(layout, 13f, 10f)!!
    val after = tester.hitTest(layout, 19f, 10f)!!

    assertEquals(2L, before.offset.byteOffset)
    assertEquals(HitTestAffinity.BEFORE, before.affinity)
    assertEquals(2L, after.offset.byteOffset)
    assertEquals(HitTestAffinity.AFTER, after.affinity)
    assertEquals(0, before.visualLineIndex)
  }

  @Test
  fun resolvesVisualRowByVerticalCoordinate() {
    val layout = snapshot(
      row(0f, 20f, listOf(stop(0, 0f, HitTestAffinity.AFTER))),
      row(20f, 40f, listOf(stop(10, 0f, HitTestAffinity.AFTER))),
    )

    assertEquals(1, tester.hitTest(layout, 0f, 25f)?.visualLineIndex)
    assertEquals(10L, tester.hitTest(layout, 0f, 25f)?.offset?.byteOffset)
  }

  @Test
  fun hitTestsAcrossFragmentsThatShareOneNoWrapVisualRow() {
    val layout = snapshot(
      row(
        top = 0f,
        bottom = 20f,
        stops = listOf(
          stop(0, 0f, HitTestAffinity.AFTER),
          stop(10, 80f, HitTestAffinity.BEFORE),
        ),
        fragmentIndex = 0,
      ),
      row(
        top = 0f,
        bottom = 20f,
        stops = listOf(
          stop(10, 80f, HitTestAffinity.AFTER),
          stop(20, 160f, HitTestAffinity.BEFORE),
        ),
        fragmentIndex = 1,
      ),
    )

    val hit = tester.hitTest(layout, 159f, 10f)

    assertEquals(20L, hit?.offset?.byteOffset)
    assertEquals(1, hit?.visualLineIndex)
  }

  @Test
  fun rejectsNonFiniteAndOutOfViewportCoordinates() {
    val layout = snapshot(row(0f, 20f, listOf(stop(0, 0f, HitTestAffinity.AFTER))))

    assertNull(tester.hitTest(layout, Float.NaN, 10f))
    assertNull(tester.hitTest(layout, 0f, Float.POSITIVE_INFINITY))
    assertNull(tester.hitTest(layout, 0f, 20.1f))
    assertNull(tester.hitTest(layout, 0f, -0.1f))
  }

  @Test
  fun horizontalPositionPrefersAfterCaretAtBidiBoundary() {
    val layout = snapshot(
      row(
        0f,
        20f,
        listOf(
          stop(5, 12f, HitTestAffinity.BEFORE),
          stop(5, 28f, HitTestAffinity.AFTER),
        ),
      ),
    )

    assertEquals(28f, tester.horizontalPosition(layout, TextOffset(5)), 0f)
  }

  @Test
  fun returnsNullWhenRowHasNoCaretGeometry() {
    val layout = snapshot(row(0f, 20f, emptyList()))
    assertNull(tester.hitTest(layout, 4f, 10f))
  }

  private fun snapshot(vararg rows: VisualLineLayout) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(1),
    visibleRange = TextRange(TextOffset(0), TextOffset(100)),
    visualLines = rows.toList(),
    contentWidthPx = 100f,
    contentHeightPx = 100f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun row(
    top: Float,
    bottom: Float,
    stops: List<TextCaretStopLayout>,
    fragmentIndex: Int = 0,
  ) = VisualLineLayout(
    logicalLine = 0,
    fragmentIndex = fragmentIndex,
    documentRange = TextRange(TextOffset(0), TextOffset(100)),
    topPx = top,
    bottomPx = bottom,
    baselinePx = top + (bottom - top) * 0.8f,
    caretStops = stops,
  )

  private fun stop(offset: Long, x: Float, affinity: HitTestAffinity) =
    TextCaretStopLayout(TextOffset(offset), x, affinity)
}
