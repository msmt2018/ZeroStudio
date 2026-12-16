package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSelectionAnchorGeometryMapperTest {
  private val mapper = EditorSelectionAnchorGeometryMapper()

  @Test
  fun selectionAcrossWrappedRowsProducesRootLocalUnionOfMeasuredFragments() {
    val layout = layout(
      row(0L, 5L, 0, 0f, 20f, listOf(
        stop(0L, 10f),
        stop(2L, 20f),
        stop(5L, 50f, HitTestAffinity.BEFORE),
      )),
      row(5L, 10L, 1, 20f, 40f, listOf(
        stop(5L, 0f, HitTestAffinity.AFTER),
        stop(8L, 30f),
        stop(10L, 50f),
      )),
    )

    val bounds = mapper.mapPrimarySelectionBounds(
      layout = layout,
      documentId = DocumentId("document"),
      documentVersion = DocumentVersion(1L),
      selection = range(2L, 8L),
      viewportOriginInRoot = Offset(100f, 200f),
      gutterWidthPx = 10f,
      viewportWidthPx = 100f,
      viewportHeightPx = 40f,
    )

    assertEquals(Rect(110f, 200f, 150f, 240f), bounds)
  }

  @Test
  fun collapsedOrUnmeasuredSelectionDoesNotProduceAnAnchor() {
    val layout = layout(
      row(0L, 4L, 0, 0f, 20f, listOf(stop(0L, 10f), stop(4L, 50f))),
    )

    assertNull(mapper.mapPrimarySelectionBounds(
      layout, DocumentId("document"), DocumentVersion(1L), range(2L, 2L), Offset.Zero, 10f, 100f, 40f,
    ))
    assertNull(mapper.mapPrimarySelectionBounds(
      layout, DocumentId("document"), DocumentVersion(1L), range(1L, 3L), Offset.Zero, 10f, 100f, 40f,
    ))
  }

  @Test
  fun staleDocumentVersionIsRejected() {
    val layout = layout(
      row(0L, 4L, 0, 0f, 20f, listOf(stop(0L, 10f), stop(4L, 50f))),
    )

    val failure = runCatching {
      mapper.mapPrimarySelectionBounds(
        layout, DocumentId("document"), DocumentVersion(2L), range(0L, 4L), Offset.Zero, 10f, 100f, 40f,
      )
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
  }


  @Test
  fun staleDocumentIdentityIsRejected() {
    val layout = layout(
      row(0L, 4L, 0, 0f, 20f, listOf(stop(0L, 10f), stop(4L, 50f))),
    )

    val failure = runCatching {
      mapper.mapPrimarySelectionBounds(
        layout,
        DocumentId("another-document"),
        DocumentVersion(1L),
        range(0L, 4L),
        Offset.Zero,
        10f,
        100f,
        40f,
      )
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
  }

  private fun layout(vararg lines: VisualLineLayout) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(1L),
    documentId = DocumentId("document"),
    visibleRange = range(0L, 10L),
    visualLines = lines.toList(),
    contentWidthPx = 100f,
    contentHeightPx = 40f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun row(
    start: Long,
    end: Long,
    fragment: Int,
    top: Float,
    bottom: Float,
    stops: List<TextCaretStopLayout>,
  ) = VisualLineLayout(
    logicalLine = 0L,
    fragmentIndex = fragment,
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
