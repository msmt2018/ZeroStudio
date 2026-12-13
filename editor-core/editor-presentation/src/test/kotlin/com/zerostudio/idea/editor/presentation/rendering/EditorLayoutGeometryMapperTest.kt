package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLayoutGeometryMapperTest {
  private val mapper = EditorLayoutGeometryMapper()

  @Test
  fun selectionAcrossWrappedRowsProducesOneClippedRectanglePerVisualRow() {
    val layout = layout(
      row(0, 5, 0f, 20f, listOf(stop(0, 10f), stop(2, 20f), stop(5, 50f, HitTestAffinity.BEFORE))),
      row(5, 10, 20f, 40f, listOf(stop(5, 0f, HitTestAffinity.AFTER), stop(8, 30f), stop(10, 50f))),
    )

    val rectangles = mapper.mapSelections(
      layout = layout,
      selections = listOf(EditorSelectionRequest(DocumentVersion(1L), range(2, 8), 0x663399ff)),
      gutterWidthPx = 10f,
      viewportWidthPx = 100f,
      viewportHeightPx = 40f,
    )

    assertEquals(2, rectangles.size)
    assertEquals(20f, rectangles[0].leftPx, 0f)
    assertEquals(50f, rectangles[0].rightPx, 0f)
    assertEquals(10f, rectangles[1].leftPx, 0f)
    assertEquals(30f, rectangles[1].rightPx, 0f)
    assertEquals(0f, rectangles[0].topPx, 0f)
    assertEquals(20f, rectangles[1].topPx, 0f)
  }

  @Test
  fun caretAffinitySelectsTheCorrectVisualPositionAtBidiBoundary() {
    val layout = layout(
      row(
        0,
        4,
        0f,
        20f,
        listOf(
          stop(0, 10f),
          stop(2, 24f, HitTestAffinity.BEFORE),
          stop(2, 68f, HitTestAffinity.AFTER),
          stop(4, 80f),
        ),
      ),
    )

    val before = mapper.mapCarets(
      layout,
      listOf(EditorCaretRequest(DocumentVersion(1L), TextOffset(2), 0xff00ff00.toInt(), affinity = HitTestAffinity.BEFORE)),
      10f,
      100f,
      40f,
    )
    val after = mapper.mapCarets(
      layout,
      listOf(EditorCaretRequest(DocumentVersion(1L), TextOffset(2), 0xff00ff00.toInt(), affinity = HitTestAffinity.AFTER)),
      10f,
      100f,
      40f,
    )

    assertEquals(24f, before.single().xPx, 0f)
    assertEquals(68f, after.single().xPx, 0f)
  }

  @Test
  fun caretInsideViewportUsesMeasuredRowGeometryAndConfiguredShape() {
    val layout = layout(
      row(0, 3, -5f, 20f, listOf(stop(0, 12f), stop(3, 42f))),
    )

    val carets = mapper.mapCarets(
      layout,
      listOf(
        EditorCaretRequest(
          documentVersion = DocumentVersion(1L),
          offset = TextOffset(3),
          colorArgb = 0xffffffff.toInt(),
          widthPx = 2f,
          shape = EditorCaretShape.UNDERLINE,
          affinity = HitTestAffinity.AFTER,
        ),
      ),
      gutterWidthPx = 10f,
      viewportWidthPx = 100f,
      viewportHeightPx = 30f,
    )

    assertEquals(1, carets.size)
    assertEquals(42f, carets.single().xPx, 0f)
    assertEquals(0f, carets.single().topPx, 0f)
    assertEquals(20f, carets.single().bottomPx, 0f)
    assertEquals(EditorCaretShape.UNDERLINE, carets.single().shape)
  }

  @Test
  fun endpointsInsideGraphemesAreNotRoundedToUnmeasuredPositions() {
    val layout = layout(
      row(0, 4, 0f, 20f, listOf(stop(0, 10f), stop(4, 50f))),
    )

    val rectangles = mapper.mapSelections(
      layout,
      listOf(EditorSelectionRequest(DocumentVersion(1L), range(1, 3), 0x663399ff)),
      10f,
      100f,
      40f,
    )
    val carets = mapper.mapCarets(
      layout,
      listOf(EditorCaretRequest(DocumentVersion(1L), TextOffset(2), 0xffffffff.toInt())),
      10f,
      100f,
      40f,
    )

    assertTrue(rectangles.isEmpty())
    assertTrue(carets.isEmpty())
  }


  @Test
  fun staleSelectionAndCaretRequestsAreRejectedBeforeGeometryPublication() {
    val layout = layout(
      row(0, 3, 0f, 20f, listOf(stop(0, 10f), stop(3, 40f))),
    )

    val selectionFailure = runCatching {
      mapper.mapSelections(
        layout,
        listOf(EditorSelectionRequest(DocumentVersion(2L), range(0, 3), 0x663399ff)),
        10f,
        100f,
        40f,
      )
    }.exceptionOrNull()
    val caretFailure = runCatching {
      mapper.mapCarets(
        layout,
        listOf(EditorCaretRequest(DocumentVersion(2L), TextOffset(3), 0xffffffff.toInt())),
        10f,
        100f,
        40f,
      )
    }.exceptionOrNull()

    assertTrue(selectionFailure is IllegalArgumentException)
    assertTrue(caretFailure is IllegalArgumentException)
  }

  private fun layout(vararg lines: VisualLineLayout) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(1L),
    visibleRange = range(0, 10),
    visualLines = lines.toList(),
    contentWidthPx = 100f,
    contentHeightPx = 40f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun row(
    start: Long,
    end: Long,
    top: Float,
    bottom: Float,
    stops: List<TextCaretStopLayout>,
  ) = VisualLineLayout(
    logicalLine = 0L,
    fragmentIndex = 0,
    documentRange = range(start, end),
    topPx = top,
    bottomPx = bottom,
    baselinePx = (top + bottom) / 2f,
    caretStops = stops,
  )

  private fun stop(
    offset: Long,
    x: Float,
    affinity: HitTestAffinity = HitTestAffinity.AFTER,
  ) = TextCaretStopLayout(TextOffset(offset), x, affinity)

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
