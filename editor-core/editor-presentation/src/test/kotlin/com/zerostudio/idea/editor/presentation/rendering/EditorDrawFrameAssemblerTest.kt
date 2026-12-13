package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDrawFrameAssemblerTest {
  @Test
  fun assemblesUnicodeRunsFromOneBoundedVisualLineRead() {
    val snapshot = MemorySnapshot("A😀B")
    val layout = layout(
      snapshot = snapshot,
      runs = listOf(
        run(0, 1, 40f, 50f, "keyword"),
        run(1, 5, 50f, 72f, "identifier"),
        run(5, 6, 72f, 82f, null),
      ),
    )
    val assembler = EditorDrawFrameAssembler(
      textStyleResolver = EditorTextStyleResolver { styleId, defaults ->
        if (styleId == "keyword") defaults.copy(colorArgb = KEYWORD_COLOR) else defaults
      },
    )

    val frame = kotlinx.coroutines.runBlocking {
      assembler.assemble(snapshot, layout, style(), overlay(snapshot))
    }

    assertEquals(listOf("A", "😀", "B"), frame.lines.single().textRuns.map { it.text })
    assertEquals(listOf(range(0, 1), range(1, 5), range(5, 6)), frame.lines.single().textRuns.map { it.documentRange })
    assertEquals(KEYWORD_COLOR, frame.lines.single().textRuns.first().colorArgb)
    assertEquals("1", frame.lines.single().gutterLabel)
    assertEquals(EditorGutterMarkerKind.BREAKPOINT, frame.lines.single().gutterMarkers.single().kind)
    assertEquals(1, snapshot.reads.size)
    assertEquals(range(0, 6), snapshot.reads.single())
    assertEquals(snapshot.documentId, frame.documentId)
    assertFalse(snapshot.closed)
  }

  @Test
  fun skipsNonVisibleOverscanRowsWithoutReadingTheirText() {
    val snapshot = MemorySnapshot("abovevisible")
    val layout = EditorLayoutSnapshot(
      documentVersion = snapshot.version,
      visibleRange = range(0, snapshot.byteLength),
      documentId = snapshot.documentId,
      visualLines = listOf(
        VisualLineLayout(0, 0, range(0, 5), -30f, -6f, -12f, listOf(run(0, 5, 0f, 30f))),
        VisualLineLayout(1, 0, range(5, snapshot.byteLength), 0f, 24f, 18f, listOf(run(5, snapshot.byteLength, 0f, 40f))),
      ),
      contentWidthPx = 120f,
      contentHeightPx = 24f,
      hasMoreAbove = true,
      hasMoreBelow = false,
    )

    val frame = kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }

    assertEquals(1, frame.lines.size)
    assertEquals(1L, frame.lines.single().logicalLine)
    assertEquals(1, snapshot.reads.size)
    assertEquals(range(5, snapshot.byteLength), snapshot.reads.single())
  }

  @Test
  fun emptyVisualLineDoesNotIssueAZeroByteSnapshotRead() {
    val snapshot = MemorySnapshot("")
    val layout = layout(snapshot, runs = emptyList())

    val frame = kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }

    assertEquals(1, frame.lines.size)
    assertTrue(frame.lines.single().textRuns.isEmpty())
    assertTrue(snapshot.reads.isEmpty())
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsNonEmptyTextRunOnAnEmptyVisualLine() {
    val snapshot = MemorySnapshot("")
    val layout = layout(
      snapshot,
      runs = listOf(run(0, 1, 40f, 50f)),
    )

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsSnapshotAndLayoutVersionMismatchBeforeReading() {
    val snapshot = MemorySnapshot("abc", version = DocumentVersion(4))
    val layout = layout(snapshot, runs = listOf(run(0, 3, 40f, 60f)), version = DocumentVersion(5))

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsLayoutFromAnotherDocumentEvenWhenVersionsMatch() {
    val layoutOwner = MemorySnapshot("abc", documentId = DocumentId("layout-owner"))
    val otherDocument = MemorySnapshot("abc", documentId = DocumentId("other-document"))
    val layout = layout(layoutOwner, runs = listOf(run(0, 3, 40f, 60f)))

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(otherDocument, layout, style())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsOverlayFromAnotherDocumentEvenWhenVersionsMatch() {
    val snapshot = MemorySnapshot("abc")
    val layout = layout(snapshot, runs = listOf(run(0, 3, 40f, 60f)))
    val overlay = EditorDrawFrameOverlay(
      documentVersion = snapshot.version,
      documentId = DocumentId("other-document"),
    )

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style(), overlay)
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsIncompleteSnapshotWindowInsteadOfDrawingPartialText() {
    val snapshot = MemorySnapshot("abc", completeReads = false)
    val layout = layout(snapshot, runs = listOf(run(0, 3, 40f, 60f)))

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsTextRunBoundaryInsideUtf8Scalar() {
    val snapshot = MemorySnapshot("A😀B")
    val layout = layout(snapshot, runs = listOf(run(1, 2, 40f, 50f)))

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler().assemble(snapshot, layout, style())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsVisualLineThatExceedsConfiguredReadBudget() {
    val snapshot = MemorySnapshot("abcdef")
    val layout = layout(snapshot, runs = listOf(run(0, 6, 40f, 80f)))

    kotlinx.coroutines.runBlocking {
      EditorDrawFrameAssembler(maxSourceBytesPerVisualLine = 4)
        .assemble(snapshot, layout, style())
    }
  }

  private fun layout(
    snapshot: MemorySnapshot,
    runs: List<TextRunLayout>,
    version: DocumentVersion = snapshot.version,
  ) = EditorLayoutSnapshot(
    documentVersion = version,
    visibleRange = range(0, snapshot.byteLength),
    documentId = snapshot.documentId,
    visualLines = listOf(
      VisualLineLayout(
        logicalLine = 0,
        fragmentIndex = 0,
        documentRange = range(0, snapshot.byteLength),
        topPx = 0f,
        bottomPx = 24f,
        baselinePx = 18f,
        runs = runs,
      ),
    ),
    contentWidthPx = 240f,
    contentHeightPx = 24f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun run(
    start: Long,
    end: Long,
    left: Float,
    right: Float,
    styleId: String? = null,
  ) = TextRunLayout(
    range = range(start, end),
    xStartPx = left,
    xEndPx = right,
    baselinePx = 18f,
    styleId = styleId,
  )

  private fun style() = EditorDrawFrameStyle(
    viewportWidthPx = 320f,
    viewportHeightPx = 240f,
    gutterWidthPx = 40f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    defaultTextStyle = EditorDrawTextStyle(
      fontSizePx = 14f,
      colorArgb = 0xffeeeeee.toInt(),
    ),
  )

  private fun overlay(snapshot: MemorySnapshot) = EditorDrawFrameOverlay(
    documentVersion = snapshot.version,
    documentId = snapshot.documentId,
    gutterMarkersByLogicalLine = mapOf(
      0L to listOf(EditorGutterMarker(EditorGutterMarkerKind.BREAKPOINT, 0xffff0000.toInt())),
    ),
    selectionBackgrounds = listOf(EditorDrawRect(40f, 0f, 52f, 24f, 0xff334455.toInt())),
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private class MemorySnapshot(
    private val text: String,
    override val version: DocumentVersion = DocumentVersion(1),
    private val completeReads: Boolean = true,
    override val documentId: DocumentId = DocumentId("draw-frame-test"),
  ) : DocumentSnapshot {
    override val byteLength: Long = text.toByteArray(StandardCharsets.UTF_8).size.toLong()
    override val lineCount: Long = 1L
    override val metadata = DocumentMetadata()
    val reads = ArrayList<TextRange>()
    var closed = false
      private set

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      reads += range
      require(range.end.byteOffset <= byteLength)
      val requestedLength = range.length
      if (requestedLength > maxBytes.toLong()) {
        return TextChunk(range, "", false)
      }
      val start = utf16IndexAtByteOffset(range.start.byteOffset)
      val end = utf16IndexAtByteOffset(range.end.byteOffset)
      return TextChunk(range, text.substring(start, end), completeReads)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
      throw UnsupportedOperationException("Not used by this fixture")

    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding): TextCoordinate =
      throw UnsupportedOperationException("Not used by this fixture")

    override fun close() {
      closed = true
    }

    private fun utf16IndexAtByteOffset(target: Long): Int {
      var byteOffset = 0L
      var utf16Offset = 0
      while (utf16Offset < text.length) {
        if (byteOffset == target) return utf16Offset
        val codePoint = Character.codePointAt(text, utf16Offset)
        val charCount = Character.charCount(codePoint)
        val width = String(Character.toChars(codePoint)).toByteArray(StandardCharsets.UTF_8).size
        byteOffset += width
        utf16Offset += charCount
      }
      require(byteOffset == target) { "Fixture byte offset splits a UTF-8 scalar" }
      return utf16Offset
    }
  }

  private companion object {
    const val KEYWORD_COLOR = 0xffcc88ff.toInt()
  }
}
