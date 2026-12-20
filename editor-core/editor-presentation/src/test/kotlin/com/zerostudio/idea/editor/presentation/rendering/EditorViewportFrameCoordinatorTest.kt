package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentMetadata
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.layout.EditorHitTestResult
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.nio.charset.StandardCharsets

class EditorViewportFrameCoordinatorTest {
  @Test
  fun initialViewportIsLaidOutAssembledAndPublished() = runBlocking {
    val snapshot = AsciiSnapshot("abc\ndef", version = 1L)
    val engine = RecordingLayoutEngine()
    val published = ArrayList<EditorDrawFrame>()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) { published += it }

    val frame = coordinator.render(request(snapshot))

    assertNotNull(frame)
    assertEquals(1, engine.layoutCalls)
    assertEquals(1, published.size)
    assertEquals(1L, published.single().generation)
    assertEquals("abc", published.single().lines.single().textRuns.single().text)
    coordinator.close()
  }

  @Test
  fun editsStrictlyAfterViewportReuseGeometryButReadTextFromNewSnapshot() = runBlocking {
    val first = AsciiSnapshot("abc\ndef", version = 1L)
    val engine = RecordingLayoutEngine()
    val published = ArrayList<EditorDrawFrame>()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) { published += it }
    val initial = coordinator.render(request(first))
    assertNotNull(initial)

    val next = AsciiSnapshot("abc\ndefgh", version = 2L)
    val reused = coordinator.render(
      request(
        snapshot = next,
        previousLayout = layout(first, range(0, 3)),
        previousConstraints = defaultConstraints(),
        changedRanges = listOf(range(8, 9)),
      ),
    )

    assertNotNull(reused)
    val reusedFrame = checkNotNull(reused)
    assertEquals(1, engine.layoutCalls)
    assertEquals(2, published.size)
    assertEquals(2L, reusedFrame.generation)
    assertEquals(DocumentVersion(2L), reusedFrame.documentVersion)
    assertEquals("abc", reusedFrame.lines.single().textRuns.single().text)
    coordinator.close()
  }

  @Test
  fun changesInsideViewportForceFreshLayout() = runBlocking {
    val snapshot = AsciiSnapshot("abc\ndef", version = 2L)
    val engine = RecordingLayoutEngine()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) {}
    val previous = layout(AsciiSnapshot("abc\ndef", version = 1L), range(0, 3))

    val frame = coordinator.render(
      request(
        snapshot = snapshot,
        previousLayout = previous,
        previousConstraints = defaultConstraints(),
        changedRanges = listOf(range(1, 2)),
      ),
    )

    assertNotNull(frame)
    assertEquals(1, engine.layoutCalls)
    coordinator.close()
  }

  @Test
  fun changedConstraintsForceFreshLayoutEvenWhenDocumentVersionIsUnchanged() = runBlocking {
    val snapshot = AsciiSnapshot("abc\ndef", version = 1L)
    val engine = RecordingLayoutEngine()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) {}
    val previous = layout(snapshot, range(0, 3))
    val wider = defaultConstraints(width = 180f)

    val frame = coordinator.render(
      request(
        snapshot = snapshot,
        previousLayout = previous,
        previousConstraints = defaultConstraints(),
        constraints = wider,
      ),
    )

    assertNotNull(frame)
    assertEquals(1, engine.layoutCalls)
    coordinator.close()
  }

  @Test
  fun newerRequestCancelsOlderLayoutAndOnlyPublishesNewestFrame() = runBlocking {
    val firstEntered = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()
    val engine = RecordingLayoutEngine(
      beforeLayout = { call ->
        if (call == 1) {
          firstEntered.complete(Unit)
          releaseFirst.await()
        }
      },
    )
    val published = ArrayList<EditorDrawFrame>()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) { published += it }
    val first = launch {
      coordinator.render(request(AsciiSnapshot("abc", version = 1L)))
    }
    firstEntered.await()

    val second = async {
      coordinator.render(request(AsciiSnapshot("xyz", version = 2L)))
    }
    val secondFrame = second.await()
    first.cancelAndJoin()

    assertNotNull(secondFrame)
    assertEquals(1, published.size)
    assertEquals("xyz", published.single().lines.single().textRuns.single().text)
    assertEquals(1L, published.single().generation)
    coordinator.close()
  }

  @Test
  fun detachCancelsPendingWorkAndResetsPublicationGateWithoutResettingFrameSequence() = runBlocking {
    val firstEntered = CompletableDeferred<Unit>()
    val releaseFirst = CompletableDeferred<Unit>()
    val engine = RecordingLayoutEngine(
      beforeLayout = { call ->
        if (call == 2) {
          firstEntered.complete(Unit)
          releaseFirst.await()
        }
      },
    )
    val published = ArrayList<EditorDrawFrame>()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) { published += it }
    coordinator.render(request(AsciiSnapshot("before", version = 1L)))
    val pending = launch {
      coordinator.render(request(AsciiSnapshot("old", version = 2L)))
    }
    firstEntered.await()
    coordinator.detach()
    pending.cancelAndJoin()

    val next = coordinator.render(request(AsciiSnapshot("new", version = 3L)))

    assertNotNull(next)
    assertEquals(2, published.size)
    assertEquals(1L, published.first().generation)
    assertEquals(2L, published.last().generation)
    coordinator.close()
  }

  @Test
  fun layoutFromForeignDocumentIsNeverReused() = runBlocking {
    val snapshot = AsciiSnapshot("abc", version = 2L, id = "target")
    val foreign = AsciiSnapshot("xyz", version = 1L, id = "foreign")
    val engine = RecordingLayoutEngine()
    val coordinator = EditorViewportFrameCoordinator(engine, frameAssembler()) {}
    val frame = coordinator.render(
      request(
        snapshot = snapshot,
        previousLayout = layout(foreign, range(0, 3)),
        previousConstraints = defaultConstraints(),
      ),
    )

    assertNotNull(frame)
    assertEquals(1, engine.layoutCalls)
    coordinator.close()
  }

  private fun request(
    snapshot: AsciiSnapshot,
    previousLayout: EditorLayoutSnapshot? = null,
    previousConstraints: EditorLayoutConstraints? = null,
    changedRanges: List<TextRange> = emptyList(),
    constraints: EditorLayoutConstraints = defaultConstraints(),
  ) = EditorViewportFrameRequest(
    snapshot = snapshot,
    visibleRange = range(0, minOf(3L, snapshot.byteLength)),
    constraints = constraints,
    viewport = viewport(),
    previousLayout = previousLayout,
    previousConstraints = previousConstraints,
    changedRanges = changedRanges,
  )

  private fun frameAssembler() = EditorDrawFrameAssembler(
    textStyleResolver = { EditorDrawTextStyle(colorArgb = 0xffeeeeee.toInt(), fontSizePx = 14f) },
  )

  private fun defaultConstraints(width: Float = 200f) = EditorLayoutConstraints(
    widthPx = width,
    heightPx = 100f,
    density = 1f,
    fontSizePx = 14f,
    lineHeightPx = 20f,
    tabWidth = 4,
    wordWrap = false,
  )

  private fun viewport() = EditorRenderViewport(
    widthPx = 240f,
    heightPx = 100f,
    gutterWidthPx = 40f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
  )

  private fun layout(
    snapshot: AsciiSnapshot,
    visibleRange: TextRange,
  ) = EditorLayoutSnapshot(
    documentVersion = snapshot.version,
    visibleRange = visibleRange,
    visualLines = listOf(
      VisualLineLayout(
        logicalLine = 0L,
        fragmentIndex = 0,
        documentRange = visibleRange,
        topPx = 0f,
        bottomPx = 20f,
        baselinePx = 15f,
        runs = listOf(TextRunLayout(visibleRange, 0f, 18f, 15f)),
      ),
    ),
    contentWidthPx = 200f,
    contentHeightPx = 20f,
    hasMoreAbove = false,
    hasMoreBelow = true,
    documentId = snapshot.documentId,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private class RecordingLayoutEngine(
    private val beforeLayout: suspend (Int) -> Unit = {},
  ) : EditorLayoutEngine {
    var layoutCalls = 0
      private set

    override suspend fun layout(
      snapshot: DocumentSnapshot,
      visibleRange: TextRange,
      constraints: EditorLayoutConstraints,
    ): EditorLayoutSnapshot {
      layoutCalls++
      beforeLayout(layoutCalls)
      return EditorLayoutSnapshot(
        documentVersion = snapshot.version,
        visibleRange = visibleRange,
        visualLines = listOf(
          VisualLineLayout(
            logicalLine = 0L,
            fragmentIndex = 0,
            documentRange = visibleRange,
            topPx = 0f,
            bottomPx = 20f,
            baselinePx = 15f,
            runs = listOf(TextRunLayout(visibleRange, 0f, 18f, 15f)),
          ),
        ),
        contentWidthPx = constraints.widthPx,
        contentHeightPx = 20f,
        hasMoreAbove = false,
        hasMoreBelow = snapshot.byteLength > visibleRange.end.byteOffset,
        documentId = snapshot.documentId,
      )
    }

    override fun hitTest(layout: EditorLayoutSnapshot, xPx: Float, yPx: Float): EditorHitTestResult? =
      null

    override fun horizontalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float? = null

    override fun verticalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float? = null
  }

  private class AsciiSnapshot(
    private val source: String,
    version: Long,
    id: String = "viewport-test",
  ) : DocumentSnapshot {
    private val bytes = source.toByteArray(StandardCharsets.UTF_8)
    private val lineStarts = buildList {
      add(0)
      source.forEachIndexed { index, char -> if (char == '\n') add(index + 1) }
    }

    override val documentId = DocumentId(id)
    override val version = DocumentVersion(version)
    override val byteLength = bytes.size.toLong()
    override val lineCount = lineStarts.size.toLong()
    override val metadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      require(range.end.byteOffset <= byteLength)
      require(range.length <= maxBytes.toLong())
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt()
      return TextChunk(range, String(bytes, start, end - start, StandardCharsets.UTF_8), true)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      require(coordinate.encoding == TextCoordinateEncoding.UTF16)
      val line = coordinate.line.toInt()
      require(line in lineStarts.indices)
      val start = lineStarts[line]
      val end = if (line + 1 < lineStarts.size) lineStarts[line + 1] - 1 else source.length
      require(coordinate.column in 0L..(end - start).toLong())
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
      return TextCoordinate(line.toLong(), (value - lineStarts[line]).toLong(), encoding)
    }

    override fun close() = Unit
  }
}
