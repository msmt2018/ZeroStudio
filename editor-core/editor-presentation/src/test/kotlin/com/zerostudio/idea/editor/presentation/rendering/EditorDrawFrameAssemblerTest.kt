package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDrawFrameAssemblerTest {
  @Test
  fun assemblesOnlyVisibleGlyphRangesIntoAnImmutableVersionedFrame() = runBlockingTest {
    val snapshot = AsciiSnapshot("val hidden-document-tail")
    val layout = layout(snapshot.version)
    val assembler = EditorDrawFrameAssembler(
      textStyleResolver = { styleId ->
        assertEquals("keyword", styleId)
        EditorDrawTextStyle(colorArgb = 0xff80cbc4.toInt(), fontSizePx = 16f, fontWeight = 600)
      },
      gutterMarkerProvider = { line ->
        assertEquals(0L, line)
        listOf(EditorGutterMarker(EditorGutterMarkerKind.BREAKPOINT, 0xffff0000.toInt()))
      },
    )

    val frame = assembler.assemble(
      snapshot,
      layout,
      viewport(),
      generation = 9L,
      selections = listOf(EditorSelectionRequest(DocumentVersion(1L), range(0, 3), 0x663399ff)),
      carets = listOf(EditorCaretRequest(DocumentVersion(1L), TextOffset(3L), 0xffffffff.toInt())),
    )

    assertEquals(snapshot.documentId, frame.documentId)
    assertEquals(snapshot.version, frame.documentVersion)
    assertEquals(9L, frame.generation)
    assertEquals("1", frame.lines.single().gutterLabel)
    assertEquals("val", frame.lines.single().textRuns.single().text)
    assertEquals(1, frame.lines.single().gutterMarkers.size)
    assertEquals(1, frame.selectionBackgrounds.size)
    assertEquals(1, frame.carets.size)
    assertEquals(listOf(range(0, 3)), snapshot.readRanges)
    assertTrue(frame.lines.size == 1)
  }


  @Test
  fun frameAssemblyConsumesVersionMatchedDecorationStoreSnapshot() = runBlockingTest {
    val snapshot = AsciiSnapshot("val hidden-document-tail")
    val store = DecorationStore(snapshot.documentId, snapshot.version)
    store.replace(
      DecorationSourceSnapshot(
        sourceId = "diagnostics",
        documentId = snapshot.documentId,
        documentVersion = snapshot.version,
        generation = 1L,
        decorations = listOf(
          EditorDecoration(
            id = "diagnostic-1",
            kind = DecorationKind.DIAGNOSTIC,
            range = range(0, 3),
            documentVersion = snapshot.version,
            priority = 50,
          ),
        ),
      ),
    )
    val assembler = EditorDrawFrameAssembler(
      textStyleResolver = { EditorDrawTextStyle(0xffeeeeee.toInt(), 16f) },
      decorationFrameAssembler = EditorDecorationFrameAssembler(
        styleResolver = { entry ->
          assertEquals("diagnostics", entry.sourceId)
          EditorDecorationPaintStyle(
            style = EditorDecorationStyle.WAVY_UNDERLINE,
            colorArgb = 0xffff5555.toInt(),
          )
        },
      ),
    )

    val frame = assembler.assemble(
      snapshot = snapshot,
      layout = layout(snapshot.version),
      viewport = viewport(),
      generation = 11L,
      decorationSnapshot = store.snapshot(),
    )

    assertEquals(1, frame.decorations.size)
    assertEquals("diagnostic-1", frame.decorations.single().decoration.id)
    assertEquals(EditorDecorationStyle.WAVY_UNDERLINE, frame.decorations.single().style)
  }

  @Test
  fun wrappedFragmentsDoNotDuplicateGutterLabelsOrMarkers() = runBlockingTest {
    val snapshot = AsciiSnapshot("abcdef")
    var markerRequests = 0
    val layout = EditorLayoutSnapshot(
      documentVersion = snapshot.version,
      visibleRange = range(0, 6),
      visualLines = listOf(
        VisualLineLayout(
          logicalLine = 0L,
          fragmentIndex = 0,
          documentRange = range(0, 3),
          topPx = 0f,
          bottomPx = 24f,
          baselinePx = 18f,
          runs = listOf(TextRunLayout(range(0, 3), 48f, 72f, 18f)),
        ),
        VisualLineLayout(
          logicalLine = 0L,
          fragmentIndex = 1,
          documentRange = range(3, 6),
          topPx = 24f,
          bottomPx = 48f,
          baselinePx = 42f,
          runs = listOf(TextRunLayout(range(3, 6), 48f, 72f, 42f)),
        ),
      ),
      contentWidthPx = 72f,
      contentHeightPx = 48f,
      hasMoreAbove = false,
      hasMoreBelow = false,
    )
    val assembler = EditorDrawFrameAssembler(
      textStyleResolver = { EditorDrawTextStyle(0xffeeeeee.toInt(), 16f) },
      gutterMarkerProvider = {
        markerRequests++
        listOf(EditorGutterMarker(EditorGutterMarkerKind.BOOKMARK, 0xff00ff00.toInt()))
      },
    )

    val frame = assembler.assemble(snapshot, layout, viewport(), generation = 2L)

    assertEquals(1, markerRequests)
    assertEquals(1, frame.lines.count { it.gutterLabel != null })
    assertEquals(1, frame.lines.sumOf { it.gutterMarkers.size })
    assertEquals(listOf("abc", "def"), frame.lines.map { it.textRuns.single().text })
  }

  @Test
  fun refusesToAssembleLayoutFromAnotherDocumentVersion() = runBlockingTest {
    val snapshot = AsciiSnapshot("val")
    val failure = runCatching {
      assembler().assemble(snapshot, layout(DocumentVersion(2L)), viewport(), generation = 1L)
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
    assertTrue(snapshot.readRanges.isEmpty())
  }

  @Test
  fun refusesToPublishAFrameWhenAnyVisibleRunReadIsIncomplete() = runBlockingTest {
    val snapshot = AsciiSnapshot("val").apply { truncateReads = true }
    val failure = runCatching {
      assembler().assemble(snapshot, layout(snapshot.version), viewport(), generation = 1L)
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
  }

  @Test
  fun rejectsVisibleSourcePayloadThatExceedsPerRunBoundBeforeReading() = runBlockingTest {
    val oversizedByteCount = EditorDrawFrameAssembler.MAX_TEXT_RUN_SOURCE_BYTES.toLong() + 1L
    val snapshot = AsciiSnapshot("x".repeat(oversizedByteCount.toInt()))
    val oversized = layout(
      snapshot.version,
      visibleRange = range(0, oversizedByteCount),
      runRange = range(0, oversizedByteCount),
    )
    val failure = runCatching {
      assembler().assemble(snapshot, oversized, viewport(), generation = 1L)
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
    assertTrue(snapshot.readRanges.isEmpty())
  }

  private fun assembler() = EditorDrawFrameAssembler(
    textStyleResolver = { EditorDrawTextStyle(0xffeeeeee.toInt(), 16f) },
  )

  private fun layout(
    version: DocumentVersion,
    visibleRange: TextRange = range(0, 3),
    runRange: TextRange = range(0, 3),
  ) = EditorLayoutSnapshot(
    documentVersion = version,
    visibleRange = visibleRange,
    visualLines = listOf(
      VisualLineLayout(
        logicalLine = 0L,
        fragmentIndex = 0,
        documentRange = visibleRange,
        topPx = 0f,
        bottomPx = 24f,
        baselinePx = 18f,
        runs = listOf(TextRunLayout(runRange, 48f, 72f, 18f, "keyword")),
        caretStops = listOf(
          TextCaretStopLayout(runRange.start, 48f, HitTestAffinity.AFTER),
          TextCaretStopLayout(runRange.end, 72f, HitTestAffinity.BEFORE),
        ),
      ),
    ),
    contentWidthPx = 72f,
    contentHeightPx = 24f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun viewport() = EditorRenderViewport(
    widthPx = 320f,
    heightPx = 240f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private class AsciiSnapshot(
    private val source: String,
    override val documentId: DocumentId = DocumentId("draw-frame-assembler-test"),
  ) : DocumentSnapshot {
    override val version = DocumentVersion(1L)
    override val byteLength = source.toByteArray(Charsets.UTF_8).size.toLong()
    override val lineCount = 1L
    override val metadata = DocumentMetadata()
    val readRanges = mutableListOf<TextRange>()
    var truncateReads = false
    private var closed = false

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      check(!closed)
      readRanges += range
      require(range.end.byteOffset <= byteLength)
      val start = range.start.byteOffset.toInt()
      val requestedEnd = range.end.byteOffset.toInt()
      val end = if (truncateReads) (requestedEnd - 1).coerceAtLeast(start) else requestedEnd
      require(end - start <= maxBytes)
      val bytes = source.toByteArray(Charsets.UTF_8).copyOfRange(start, end)
      return TextChunk(
        range = TextRange(TextOffset(start.toLong()), TextOffset(end.toLong())),
        text = String(bytes, Charsets.UTF_8),
        isComplete = !truncateReads && end == requestedEnd,
      )
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      check(!closed)
      require(coordinate.encoding == TextCoordinateEncoding.UTF16 && coordinate.line == 0L)
      require(coordinate.column in 0..source.length.toLong())
      return TextOffset(coordinate.column)
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      check(!closed)
      require(encoding == TextCoordinateEncoding.UTF16 && offset.byteOffset in 0..byteLength)
      return TextCoordinate(0L, offset.byteOffset, encoding)
    }

    override fun close() {
      closed = true
    }
  }
}

/** Keeps the tests independent of kotlinx-coroutines-test; assembler reads are deterministic. */
private fun <T> runBlockingTest(block: suspend () -> T): T =
  kotlinx.coroutines.runBlocking { block() }
