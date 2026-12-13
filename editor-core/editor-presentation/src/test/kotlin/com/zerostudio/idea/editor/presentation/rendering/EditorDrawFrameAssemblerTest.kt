package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentMetadata
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class EditorDrawFrameAssemblerTest {
  private val assembler = EditorDrawFrameAssembler()

  @Test
  fun assemblesVisibleTextAndGutterFromExactSnapshotRanges() = runBlocking {
    val snapshot = AsciiSnapshot("abc\ndef")
    val layout = layout(
      version = snapshot.version,
      visibleRange = range(0, 7),
      rows = listOf(
        row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 0f, 18f, 15f)),
        row(1, 4, 7, 20f, 40f, 35f, run(4, 7, 0f, 18f, 35f)),
      ),
    )
    val frame = assembler.assemble(
      snapshot = snapshot,
      layout = layout,
      style = style(gutterWidth = 40f),
      generation = 9L,
      gutterMarkersByLogicalLine = mapOf(
        1L to listOf(EditorGutterMarker(EditorGutterMarkerKind.BREAKPOINT, 0xffff0000.toInt())),
      ),
    )

    assertEquals(9L, frame.generation)
    assertEquals(2, frame.lines.size)
    assertEquals("1", frame.lines[0].gutterLabel)
    assertEquals("2", frame.lines[1].gutterLabel)
    assertEquals("abc", frame.lines[0].textRuns.single().text)
    assertEquals("def", frame.lines[1].textRuns.single().text)
    assertEquals(40f, frame.lines[0].textRuns.single().xPx, 0f)
    assertEquals(58f, frame.lines[0].textRuns.single().rightPx, 0f)
    assertEquals(1, frame.lines[1].gutterMarkers.size)
    assertEquals(listOf(range(0, 3), range(4, 7)), snapshot.readRanges)
  }

  @Test
  fun emitsGutterLabelAndMarkersOnlyForTheFirstVisibleFragmentOfALogicalLine() = runBlocking {
    val snapshot = AsciiSnapshot("abcdef")
    val layout = layout(
      snapshot.version,
      range(0, 6),
      listOf(
        row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 0f, 18f, 15f)),
        row(0, 3, 6, 20f, 40f, 35f, run(3, 6, 18f, 36f, 35f)),
      ),
    )

    val frame = assembler.assemble(
      snapshot,
      layout,
      style(),
      generation = 2L,
      gutterMarkersByLogicalLine = mapOf(
        0L to listOf(EditorGutterMarker(EditorGutterMarkerKind.BOOKMARK, 0xff00ff00.toInt())),
      ),
    )

    assertEquals("1", frame.lines[0].gutterLabel)
    assertEquals(null, frame.lines[1].gutterLabel)
    assertEquals(1, frame.lines[0].gutterMarkers.size)
    assertTrue(frame.lines[1].gutterMarkers.isEmpty())
  }

  @Test
  fun infersRtlRunDirectionAndUsesTheVisualLeftEdge() = runBlocking {
    val snapshot = AsciiSnapshot("abc")
    val layout = layout(
      snapshot.version,
      range(0, 3),
      listOf(row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 30f, 10f, 15f))),
    )

    val textRun = assembler.assemble(
      snapshot,
      layout,
      style(gutterWidth = 20f),
      generation = 1L,
    ).lines.single().textRuns.single()

    assertEquals(EditorDrawTextDirection.RTL, textRun.textDirection)
    assertEquals(30f, textRun.xPx, 0f)
    assertEquals(50f, textRun.rightPx, 0f)
  }

  @Test
  fun rejectsLayoutFromAnotherDocumentEvenWhenVersionMatches() {
    val snapshot = AsciiSnapshot("abc")
    val foreignLayout = layout(
      snapshot.version,
      range(0, 3),
      listOf(row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 0f, 18f, 15f))),
      documentId = DocumentId("different-document"),
    )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { assembler.assemble(snapshot, foreignLayout, style(), 2L) }
    }
    assertTrue(snapshot.readRanges.isEmpty())
  }

  @Test
  fun rejectsStaleLayoutBeforeReadingDocumentText() {
    val snapshot = AsciiSnapshot("abc")
    val staleLayout = layout(
      DocumentVersion(snapshot.version.value + 1L),
      range(0, 3),
      listOf(row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 0f, 18f, 15f))),
    )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { assembler.assemble(snapshot, staleLayout, style(), 2L) }
    }
    assertTrue(snapshot.readRanges.isEmpty())
  }

  @Test
  fun rejectsRunsAboveTheBoundedUtf16PayloadBeforeReading() {
    val source = "x".repeat(EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS + 1)
    val snapshot = AsciiSnapshot(source)
    val layout = layout(
      snapshot.version,
      range(0, source.length.toLong()),
      listOf(row(
        0, 0, source.length.toLong(), 0f, 20f, 15f,
        run(0, source.length.toLong(), 0f, 100f, 15f),
      )),
    )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { assembler.assemble(snapshot, layout, style(), 3L) }
    }
    assertTrue(snapshot.readRanges.isEmpty())
  }

  @Test
  fun rejectsGlyphRangesThatEscapeTheirOwningVisualRow() {
    val snapshot = AsciiSnapshot("abcdef")
    val layout = layout(
      snapshot.version,
      range(0, 6),
      listOf(row(0, 0, 3, 0f, 20f, 15f, run(3, 6, 0f, 18f, 15f))),
    )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { assembler.assemble(snapshot, layout, style(), 5L) }
    }
    assertTrue(snapshot.readRanges.isEmpty())
  }

  @Test
  fun rejectsIncompleteSnapshotReadsInsteadOfPublishingPartialGlyphText() {
    val snapshot = AsciiSnapshot("abc", truncateReads = true)
    val layout = layout(
      snapshot.version,
      range(0, 3),
      listOf(row(0, 0, 3, 0f, 20f, 15f, run(0, 3, 0f, 18f, 15f))),
    )

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { assembler.assemble(snapshot, layout, style(), 4L) }
    }
  }

  private fun style(gutterWidth: Float = 32f) = EditorDrawFrameStyle(
    viewportWidthPx = 320f,
    viewportHeightPx = 80f,
    gutterWidthPx = gutterWidth,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
    defaultTextPaint = EditorDrawTextPaint(colorArgb = 0xffeeeeee.toInt(), fontSizePx = 14f),
  )

  private fun layout(
    version: DocumentVersion,
    visibleRange: TextRange,
    rows: List<VisualLineLayout>,
    documentId: DocumentId = DocumentId("draw-frame-assembler-test"),
  ) = EditorLayoutSnapshot(
    documentVersion = version,
    visibleRange = visibleRange,
    visualLines = rows,
    contentWidthPx = 320f,
    contentHeightPx = 40f,
    hasMoreAbove = false,
    hasMoreBelow = false,
    documentId = documentId,
  )

  private fun row(
    line: Long,
    start: Long,
    end: Long,
    top: Float,
    bottom: Float,
    baseline: Float,
    vararg runs: TextRunLayout,
  ) = VisualLineLayout(
    logicalLine = line,
    fragmentIndex = 0,
    documentRange = range(start, end),
    topPx = top,
    bottomPx = bottom,
    baselinePx = baseline,
    runs = runs.toList(),
  )

  private fun run(start: Long, end: Long, xStart: Float, xEnd: Float, baseline: Float) =
    TextRunLayout(range(start, end), xStart, xEnd, baseline)

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private class AsciiSnapshot(
    private val source: String,
    private val truncateReads: Boolean = false,
  ) : DocumentSnapshot {
    private val bytes = source.toByteArray(StandardCharsets.UTF_8)
    private val lineStarts = buildList {
      add(0)
      source.forEachIndexed { index, char ->
        if (char == '\n') add(index + 1)
      }
    }
    val readRanges = ArrayList<TextRange>()

    override val documentId = DocumentId("draw-frame-assembler-test")
    override val version = DocumentVersion(7L)
    override val byteLength = bytes.size.toLong()
    override val lineCount = lineStarts.size.toLong()
    override val metadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      readRanges += range
      val start = range.start.byteOffset.toInt()
      val requestedEnd = range.end.byteOffset.toInt()
      val end = if (truncateReads) (requestedEnd - 1).coerceAtLeast(start)
        else minOf(requestedEnd, start + maxBytes)
      return TextChunk(
        range = TextRange(TextOffset(start.toLong()), TextOffset(end.toLong())),
        text = String(bytes, start, end - start, StandardCharsets.UTF_8),
        isComplete = end == requestedEnd,
      )
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      require(coordinate.encoding == TextCoordinateEncoding.UTF16)
      val line = coordinate.line.toInt()
      require(line in lineStarts.indices)
      val start = lineStarts[line]
      val lineEnd = if (line + 1 < lineStarts.size) lineStarts[line + 1] - 1 else source.length
      require(coordinate.column in 0L..(lineEnd - start).toLong())
      return TextOffset((start + coordinate.column.toInt()).toLong())
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      require(encoding == TextCoordinateEncoding.UTF16)
      require(offset.byteOffset in 0L..byteLength)
      val value = offset.byteOffset.toInt()
      val line = lineStarts.indices.lastOrNull { lineStarts[it] <= value } ?: 0
      return TextCoordinate(
        line = line.toLong(),
        column = (value - lineStarts[line]).toLong(),
        encoding = encoding,
      )
    }

    override fun close() = Unit
  }
}
