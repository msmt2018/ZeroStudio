package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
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

  @Test(expected = IllegalArgumentException::class)
  fun drawFrameRejectsAggregateVisibleTextPayloadOverflow() {
    val runText = "x".repeat(EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS)
    val runs = List(129) { index ->
      EditorDrawTextRun(
        text = runText,
        documentRange = range(0, 3),
        xPx = 48f + index,
        rightPx = 320f,
        baselinePx = 18f,
        fontSizePx = 14f,
        colorArgb = 0xffeeeeee.toInt(),
      )
    }
    frame(
      lines = listOf(EditorDrawLine(0, 0, 0f, 24f, 18f, "1", runs)),
    )
  }

  @Test
  fun drawFrameDefensivelyCopiesCaretAndDecorationGeometry() {
    val carets = mutableListOf(EditorCaretGeometry(72f, 0f, 24f, 2f, 0xffeeeeee.toInt()))
    val decorations = mutableListOf(decorationGeometry())
    val frame = frame(lines = emptyList(), carets = carets, decorations = decorations)

    carets.clear()
    decorations.clear()

    assertEquals(1, frame.carets.size)
    assertEquals(1, frame.decorations.size)
    assertEquals("diagnostic-1", frame.decorations.single().decoration.id)
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawFrameRejectsDecorationFromStaleDocumentVersion() {
    frame(
      lines = emptyList(),
      decorations = listOf(decorationGeometry(version = DocumentVersion(2))),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawFrameRejectsCaretOutsideViewport() {
    frame(
      lines = emptyList(),
      carets = listOf(EditorCaretGeometry(319f, 0f, 24f, 2f, 0xffeeeeee.toInt())),
    )
  }

  @Test
  fun drawFrameDefensivelyCopiesWhitespaceGuidesAndInlineWidgets() {
    val marks = mutableListOf(
      EditorWhitespaceMark(60f, 12f, 4f, 1.5f, 0xff888888.toInt(), EditorWhitespaceKind.SPACE),
    )
    val guides = mutableListOf(EditorDrawRect(80f, 0f, 81f, 24f, 0xff555555.toInt()))
    val widgets = mutableListOf(inlineWidgetGeometry())
    val frame = frame(
      lines = emptyList(),
      whitespaceMarks = marks,
      indentGuides = guides,
      inlineWidgets = widgets,
    )

    marks.clear()
    guides.clear()
    widgets.clear()

    assertEquals(1, frame.whitespaceMarks.size)
    assertEquals(1, frame.indentGuides.size)
    assertEquals(1, frame.inlineWidgets.size)
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawFrameRejectsWhitespaceInsideGutter() {
    frame(
      lines = emptyList(),
      whitespaceMarks = listOf(
        EditorWhitespaceMark(20f, 12f, 4f, 1.5f, 0xff888888.toInt(), EditorWhitespaceKind.TAB),
      ),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun drawFrameRejectsInlineWidgetFromStaleDocumentVersion() {
    frame(
      lines = emptyList(),
      inlineWidgets = listOf(inlineWidgetGeometry(version = DocumentVersion(2))),
    )
  }

  @Test
  fun errorStripeSortsMarkersAndFrameBoundsTrackToViewport() {
    val stripe = EditorErrorStripeGeometry(
      leftPx = 310f,
      topPx = 0f,
      widthPx = 10f,
      heightPx = 240f,
      trackColorArgb = 0xff202020.toInt(),
      markers = listOf(
        EditorErrorStripeMarker(0.7f, 0.8f, 0xffff0000.toInt(), EditorErrorStripeKind.ERROR),
        EditorErrorStripeMarker(0.1f, 0.2f, 0xffffff00.toInt(), EditorErrorStripeKind.WARNING),
      ),
    )
    val frame = frame(lines = emptyList(), errorStripe = stripe)

    assertEquals(0.1f, frame.errorStripe!!.markers.first().startRatio, 0f)
  }

  @Test
  fun minimapModelDefensivelyCopiesAndOrdersSamples() {
    val samples = mutableListOf(
      EditorMinimapSample(
        firstLogicalLine = 500L,
        endLogicalLineExclusive = 750L,
        segments = listOf(EditorMinimapSegment(0.1f, 0.8f, 0xff00ff00.toInt())),
      ),
      EditorMinimapSample(
        firstLogicalLine = 0L,
        endLogicalLineExclusive = 250L,
        segments = listOf(EditorMinimapSegment(0.2f, 0.6f, 0xffaaaaaa.toInt())),
      ),
    )
    val model = EditorMinimapModel(DocumentVersion(1), 1_000_000L, samples)
    samples.clear()

    assertEquals(2, model.samples.size)
    assertEquals(0L, model.samples.first().firstLogicalLine)
  }

  @Test(expected = IllegalArgumentException::class)
  fun minimapModelRejectsOverlappingSamples() {
    EditorMinimapModel(
      DocumentVersion(1),
      100L,
      listOf(
        EditorMinimapSample(0L, 60L, emptyList()),
        EditorMinimapSample(50L, 80L, emptyList()),
      ),
    )
  }

  @Test
  fun minimapViewportMapperMapsMultiMillionLineDocumentsWithoutIntegerOverflow() {
    val mapper = EditorMinimapViewportMapper()
    val track = EditorDrawRect(0f, 10f, 20f, 1010f, 0)
    val thumb = mapper.mapViewport(
      totalLogicalLines = 20_000_000L,
      firstVisibleLogicalLine = 10_000_000L,
      visibleLogicalLineCount = 200L,
      track = track,
    )

    assertEquals(510f, thumb.topPx, 0.1f)
    assertTrue(thumb.bottomPx > thumb.topPx)
    assertEquals(
      19_999_999L,
      mapper.logicalLineAt(2_000f, 20_000_000L, 10f, 1_000f),
    )
    assertEquals(0L, mapper.logicalLineAt(-100f, 20_000_000L, 10f, 1_000f))
  }

  @Test
  fun minimapViewportMappingClampsEndOfDocumentAndMinimumThumb() {
    val mapper = EditorMinimapViewportMapper()
    val thumb = mapper.mapViewport(
      totalLogicalLines = 100L,
      firstVisibleLogicalLine = 95L,
      visibleLogicalLineCount = 20L,
      track = EditorDrawRect(0f, 0f, 12f, 100f, 0),
      minimumThumbHeightPx = 15f,
    )

    assertEquals(85f, thumb.topPx, 0.001f)
    assertEquals(100f, thumb.bottomPx, 0.001f)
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
  fun schedulerRetriesNewestGenerationWhenFrameRequestFailsDuringConcurrentInvalidation() {
    val callbackEntered = java.util.concurrent.CountDownLatch(1)
    val releaseCallback = java.util.concurrent.CountDownLatch(1)
    val requested = java.util.concurrent.CopyOnWriteArrayList<Long>()
    val callbackCount = java.util.concurrent.atomic.AtomicInteger()
    val scheduler = EditorDrawScheduler(requestFrame = { generation ->
      if (callbackCount.incrementAndGet() == 1) {
        callbackEntered.countDown()
        check(releaseCallback.await(5, java.util.concurrent.TimeUnit.SECONDS))
        throw IllegalStateException("simulated frame dispatcher failure")
      }
      requested += generation
    })
    val firstFailure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
    val firstRequest = Thread {
      try {
        scheduler.invalidate(rect(0f, 0f, 2f, 2f))
      } catch (failure: Throwable) {
        firstFailure.set(failure)
      }
    }

    firstRequest.start()
    assertTrue(callbackEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
    val newestGeneration = scheduler.invalidate(rect(10f, 10f, 12f, 12f))
    releaseCallback.countDown()
    firstRequest.join(5_000)

    assertFalse(firstRequest.isAlive)
    assertNull(firstFailure.get())
    assertEquals(listOf(newestGeneration), requested.toList())
    val pending = scheduler.consumePendingInvalidation()
    assertNotNull(pending)
    assertEquals(newestGeneration, pending!!.generation)
    assertFalse(pending.fullFrame)
    assertEquals(2, pending.dirtyRectangles.size)
  }

  @Test
  fun schedulerRetainsDirtyStateAndRearmsAfterTerminalDispatchFailure() {
    val requested = mutableListOf<Long>()
    var failFirstRequest = true
    val scheduler = EditorDrawScheduler(requestFrame = { generation ->
      if (failFirstRequest) {
        failFirstRequest = false
        throw IllegalStateException("dispatcher unavailable")
      }
      requested += generation
    })

    try {
      scheduler.invalidate(rect(0f, 0f, 2f, 2f))
      throw AssertionError("Expected the first frame request to fail")
    } catch (_: IllegalStateException) {
      // The dirty region remains pending even though no callback was accepted.
    }

    val nextGeneration = scheduler.invalidate(rect(10f, 10f, 12f, 12f))
    assertEquals(listOf(nextGeneration), requested)
    val pending = scheduler.consumePendingInvalidation()
    assertNotNull(pending)
    assertEquals(nextGeneration, pending!!.generation)
    assertEquals(2, pending.dirtyRectangles.size)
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

  private fun frame(
    lines: List<EditorDrawLine>,
    documentId: DocumentId = DocumentId("renderer-document"),
    carets: List<EditorCaretGeometry> = emptyList(),
    decorations: List<EditorDecorationGeometry> = emptyList(),
    whitespaceMarks: List<EditorWhitespaceMark> = emptyList(),
    indentGuides: List<EditorDrawRect> = emptyList(),
    errorStripe: EditorErrorStripeGeometry? = null,
    inlineWidgets: List<EditorInlineWidgetGeometry> = emptyList(),
  ) = EditorDrawFrame(
    documentId = documentId,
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
    carets = carets,
    decorations = decorations,
    whitespaceMarks = whitespaceMarks,
    indentGuides = indentGuides,
    errorStripe = errorStripe,
    inlineWidgets = inlineWidgets,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private fun decorationGeometry(version: DocumentVersion = DocumentVersion(1)) =
    EditorDecorationGeometry(
      decoration = EditorDecoration(
        id = "diagnostic-1",
        kind = DecorationKind.DIAGNOSTIC,
        range = range(0, 3),
        documentVersion = version,
        priority = 10,
      ),
      fragments = listOf(EditorDrawRect(50f, 2f, 80f, 22f, 0xffff0000.toInt())),
      style = EditorDecorationStyle.WAVY_UNDERLINE,
      colorArgb = 0xffff0000.toInt(),
      thicknessPx = 1.5f,
    )

  private fun inlineWidgetGeometry(version: DocumentVersion = DocumentVersion(1)) =
    EditorInlineWidgetGeometry(
      id = "hint-1",
      documentVersion = version,
      kind = EditorInlineWidgetKind.INLAY_HINT,
      bounds = EditorDrawRect(80f, 0f, 160f, 24f, 0),
      label = ": String",
      textArgb = 0xffaaaaaa.toInt(),
      backgroundArgb = 0xff303030.toInt(),
      fontSizePx = 12f,
    )

  private fun rect(left: Float, top: Float, right: Float, bottom: Float) =
    EditorDirtyRegion(left, top, right, bottom)
