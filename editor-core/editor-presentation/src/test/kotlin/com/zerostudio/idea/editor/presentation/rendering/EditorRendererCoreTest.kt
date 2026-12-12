package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorRendererCoreTest {
  @Test
  fun drawFrameDefensivelyCopiesVisibleLineCollections() {
    val runs = mutableListOf(
      EditorDrawTextRun("val", range(0, 3), 40f, 70f, 18f, 14f, 0xffeeeeee.toInt()),
    )
    val markers = mutableListOf(EditorGutterMarker(EditorGutterMarkerKind.BREAKPOINT, 0xffff0000.toInt()))
    val lines = mutableListOf(
      EditorDrawLine(0, 0, 0f, 24f, 18f, "1", runs, markers),
    )
    val frame = frame(lines = lines)

    runs.clear()
    markers.clear()
    lines.clear()

    assertEquals(1, frame.lines.size)
    assertEquals("val", frame.lines.single().textRuns.single().text)
    assertEquals(EditorGutterMarkerKind.BREAKPOINT, frame.lines.single().gutterMarkers.single().kind)
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawTextRunRejectsUnsegmentedLongLinePayload() {
    EditorDrawTextRun(
      text = "x".repeat(EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS + 1),
      documentRange = range(0, EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS.toLong() + 1),
      xPx = 0f,
      rightPx = (EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS + 1).toFloat(),
      baselinePx = 16f,
      fontSizePx = 14f,
      colorArgb = 0xff000000.toInt(),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawLineRejectsUnboundedMarkerPayload() {
    EditorDrawLine(
      visualLineIndex = 0,
      logicalLine = 0,
      topPx = 0f,
      bottomPx = 24f,
      baselinePx = 18f,
      gutterLabel = "1",
      textRuns = emptyList(),
      gutterMarkers = List(EditorDrawFrame.MAX_GUTTER_MARKERS_PER_LINE + 1) {
        EditorGutterMarker(EditorGutterMarkerKind.BOOKMARK, 0xff00ff00.toInt())
      },
    )
  }

  @Test
  fun schedulerCoalescesOverlappingInvalidationsAndRequestsOneFrame() {
    val requested = mutableListOf<Long>()
    val scheduler = EditorDrawScheduler(requestFrame = { requested += it })

    scheduler.invalidate(rect(0f, 0f, 10f, 10f))
    scheduler.invalidate(rect(8f, 8f, 20f, 20f))

    assertEquals(1, requested.size)
    val pending = scheduler.consumePendingInvalidation()
    assertNotNull(pending)
    assertFalse(pending!!.fullFrame)
    assertEquals(1, pending.dirtyRectangles.size)
    assertEquals(0f, pending.dirtyRectangles.single().leftPx, 0f)
    assertEquals(20f, pending.dirtyRectangles.single().rightPx, 0f)
    assertNull(scheduler.consumePendingInvalidation())
  }

  @Test
  fun schedulerEscalatesOverflowToFullFrameAndCanBeCancelled() {
    val requested = mutableListOf<Long>()
    val scheduler = EditorDrawScheduler(maxDirtyRectangles = 1, requestFrame = { requested += it })

    scheduler.invalidate(rect(0f, 0f, 2f, 2f))
    scheduler.invalidate(rect(10f, 10f, 12f, 12f))
    assertTrue(scheduler.consumePendingInvalidation()!!.fullFrame)

    scheduler.invalidate(rect(1f, 1f, 2f, 2f))
    scheduler.cancelPending()
    assertNull(scheduler.consumePendingInvalidation())
  }

  private fun frame(lines: List<EditorDrawLine>) = EditorDrawFrame(
    documentVersion = DocumentVersion(1),
    visibleRange = range(0, 3),
    viewportWidthPx = 320f,
    viewportHeightPx = 240f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
    lines = lines,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private fun rect(left: Float, top: Float, right: Float, bottom: Float) =
    EditorDirtyRegion(left, top, right, bottom)
