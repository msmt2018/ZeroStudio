package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TextLayoutEngineComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer

  private fun installTextMeasurer() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun laysOutMultipleLogicalLinesUsingCanonicalByteRanges() {
    installTextMeasurer()
    val source = "alpha\nbeta\ngamma"
    val snapshot = AsciiDocumentSnapshot(source)

    composeRule.runOnIdle {
      val result = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }

      assertEquals(DocumentVersion(7), result.documentVersion)
      assertEquals(3, result.visualLines.size)
      assertEquals(listOf(0L, 6L, 11L), result.visualLines.map { it.documentRange.start.byteOffset })
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.logicalLine < right.logicalLine && left.topPx < right.topPx
      })
      assertFalse(result.hasMoreAbove)
      assertFalse(result.hasMoreBelow)
    }
    snapshot.close()
  }

  @Test
  fun wrapsLongLogicalLineIntoContiguousVisualRows() {
    installTextMeasurer()
    val source = "wrap this paragraph without losing any source offsets ".repeat(12)
    val snapshot = AsciiDocumentSnapshot(source)

    composeRule.runOnIdle {
      val result = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = true, widthPx = 140f),
        )
      }

      assertTrue(result.visualLines.size > 1)
      assertEquals(0L, result.visualLines.first().documentRange.start.byteOffset)
      assertEquals(source.length.toLong(), result.visualLines.last().documentRange.end.byteOffset)
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.documentRange.end.byteOffset == right.documentRange.start.byteOffset
      })
    }
    snapshot.close()
  }

  @Test
  fun wrapsLongLogicalLineAcrossBoundedSegmentsWithoutDuplicatingOrSkippingRows() {
    installTextMeasurer()
    val source = "x".repeat(24 * 1024)
    val snapshot = AsciiDocumentSnapshot(source)
    val engine = engine()

    composeRule.runOnIdle {
      val result = runBlocking {
        engine.layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = true, widthPx = 140f),
        )
      }

      assertTrue(result.visualLines.size > 100)
      assertEquals(0L, result.visualLines.first().documentRange.start.byteOffset)
      assertEquals(source.length.toLong(), result.visualLines.last().documentRange.end.byteOffset)
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.documentRange.end.byteOffset == right.documentRange.start.byteOffset &&
          left.topPx <= right.topPx
      })
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.topPx < right.topPx || left.bottomPx == right.bottomPx
      })
    }
    snapshot.close()
  }

  @Test
  fun validatesSnapshotLeaseBeforeReturningCachedGeometryAndBindsDocumentIdentity() {
    installTextMeasurer()
    val snapshot = AsciiDocumentSnapshot("cached")
    val engine = engine()
    val range = TextRange(TextOffset(0), TextOffset(6))

    composeRule.runOnIdle {
      runBlocking {
        engine.layout(snapshot, range, constraints(wordWrap = false))
      }
    }
    snapshot.close()

    composeRule.runOnIdle {
      var rejectedClosedSnapshot = false
      try {
        runBlocking {
          engine.layout(snapshot, range, constraints(wordWrap = false))
        }
      } catch (_: IllegalStateException) {
        rejectedClosedSnapshot = true
      }
      assertTrue(rejectedClosedSnapshot)

      var rejectedDifferentDocument = false
      try {
        runBlocking {
          engine.layout(
            AsciiDocumentSnapshot("cached", DocumentId("different-document")),
            range,
            constraints(wordWrap = false),
          )
        }
      } catch (_: IllegalArgumentException) {
        rejectedDifferentDocument = true
      }
      assertTrue(rejectedDifferentDocument)
    }
  }

  @Test
  fun exposesComposeMeasuredGraphemeCaretStopsToHitTesting() {
    installTextMeasurer()
    val source = "abcd"
    val snapshot = AsciiDocumentSnapshot(source)
    val engine = engine()

    composeRule.runOnIdle {
      val result = runBlocking {
        engine.layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }
      val row = result.visualLines.single()
      assertEquals(5, row.caretStops.size)
      val stop = row.caretStops.first { it.offset.byteOffset == 2L }
      val hit = engine.hitTest(result, stop.xPx, (row.topPx + row.bottomPx) / 2f)
      assertEquals(stop.offset, hit?.offset)
      assertEquals(stop.affinity, hit?.affinity)
      assertEquals(stop.xPx, engine.horizontalPosition(result, stop.offset)!!, 0.5f)
    }
    snapshot.close()
  }

  @Test
  fun expandsTabsFromMeasuredDisplayColumnsAndKeepsSourceDocumentOffsets() {
    installTextMeasurer()
    val source = "a\tb"
    val snapshot = AsciiDocumentSnapshot(source)
    val resultHolder = arrayOfNulls<com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot>(1)
    composeRule.runOnIdle {
      resultHolder[0] = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }
    }

    val row = checkNotNull(resultHolder[0]).visualLines.single()
    assertEquals(TextRange(TextOffset(0), TextOffset(3)), row.documentRange)
    assertTrue(row.runs.isNotEmpty())
    assertTrue(row.runs.all {
      it.range.start.byteOffset >= 0L && it.range.end.byteOffset <= 3L
    })
    val tabLeading = row.caretStops.filter { it.offset.byteOffset == 1L }
    val tabTrailing = row.caretStops.filter { it.offset.byteOffset == 2L }
    assertTrue("Expanded tab must retain a source-leading caret", tabLeading.isNotEmpty())
    assertTrue("Expanded tab must retain a source-trailing caret", tabTrailing.isNotEmpty())
    assertTrue(
      "Measured tab expansion must create a positive visual advance",
      tabLeading.minOf { it.xPx } < tabTrailing.maxOf { it.xPx },
    )
    assertTrue(row.caretStops.all { it.offset.byteOffset in 0L..3L })
    snapshot.close()
  }

  @Test
  fun boundsTabDenseSegmentsToTheComposeExpandedTextBudget() {
    installTextMeasurer()
    val source = "\t".repeat(600)
    val snapshot = AsciiDocumentSnapshot(source)
    val resultHolder = arrayOfNulls<com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot>(1)

    composeRule.runOnIdle {
      resultHolder[0] = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false, tabWidth = 32),
        )
      }
    }

    val result = checkNotNull(resultHolder[0])
    assertTrue(result.visualLines.size > 1)
    assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
      left.documentRange.end == right.documentRange.start
    })
    assertEquals(source.length.toLong(), result.visualLines.last().documentRange.end.byteOffset)
    assertTrue(result.visualLines.all { row ->
      row.caretStops.all { it.offset.byteOffset in
        row.documentRange.start.byteOffset..row.documentRange.end.byteOffset
      }
    })
    snapshot.close()
  }

  @Test
  fun carriesMeasuredTabColumnsAcrossNoWrapLongLineSegments() {
    installTextMeasurer()
    val source = "x".repeat(20_000) + "\tZ"
    val snapshot = AsciiDocumentSnapshot(source)
    val resultHolder = arrayOfNulls<com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot>(1)

    composeRule.runOnIdle {
      resultHolder[0] = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }
    }

    val result = checkNotNull(resultHolder[0])
    assertEquals(2, result.visualLines.size)
    assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
      left.documentRange.end == right.documentRange.start
    })
    val second = result.visualLines.last()
    val tabLeading = second.caretStops.filter { it.offset.byteOffset == 20_000L }
    val tabTrailing = second.caretStops.filter { it.offset.byteOffset == 20_001L }
    assertTrue(tabLeading.isNotEmpty())
    assertTrue(tabTrailing.isNotEmpty())
    assertTrue(tabLeading.minOf { it.xPx } < tabTrailing.maxOf { it.xPx })
    assertEquals(source.length.toLong(), second.documentRange.end.byteOffset)
    snapshot.close()
  }

  @Test
  fun keepsNoWrapLongLineFragmentsOnOneVisualRowAndJoinsMeasuredCoreBoundaries() {
    installTextMeasurer()
    val source = "x".repeat(24 * 1024)
    val snapshot = AsciiDocumentSnapshot(source)
    val engine = engine()

    composeRule.runOnIdle {
      val result = runBlocking {
        engine.layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }

      assertEquals(2, result.visualLines.size)
      val first = result.visualLines[0]
      val second = result.visualLines[1]
      assertEquals(first.logicalLine, second.logicalLine)
      assertEquals(0, first.fragmentIndex)
      assertEquals(1, second.fragmentIndex)
      assertEquals(first.topPx, second.topPx, 0f)
      assertEquals(first.bottomPx, second.bottomPx, 0f)
      assertEquals(first.documentRange.end, second.documentRange.start)
      assertTrue(result.contentWidthPx > 320f)

      val seamOffset = first.documentRange.end
      val firstSeam = first.caretStops.first { it.offset == seamOffset }
      val secondSeam = second.caretStops.first { it.offset == seamOffset }
      assertEquals(firstSeam.xPx, secondSeam.xPx, 1f)

      val target = second.caretStops.first { it.offset.byteOffset > seamOffset.byteOffset }
      val hit = engine.hitTest(
        result,
        target.xPx,
        (first.topPx + first.bottomPx) / 2f,
      )
      assertEquals(target.offset, hit?.offset)
      assertEquals(1, hit?.visualLineIndex)
    }
    snapshot.close()
  }

  @Test
  fun segmentsLongLogicalLineWithoutReadingBeyondTheRequestedWindow() {
    installTextMeasurer()
    val source = "x".repeat(24 * 1024)
    val snapshot = AsciiDocumentSnapshot(source)

    composeRule.runOnIdle {
      val result = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = false),
        )
      }

      assertTrue(result.visualLines.size >= 2)
      assertEquals(0L, result.visualLines.first().documentRange.start.byteOffset)
      assertEquals(source.length.toLong(), result.visualLines.last().documentRange.end.byteOffset)
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.documentRange.end.byteOffset == right.documentRange.start.byteOffset
      })
    }
    snapshot.close()
  }

  @Test
  fun softWrapMapsExpandedTabsBackToContiguousSourceRanges() {
    installTextMeasurer()
    val source = "a\t" + "word".repeat(80)
    val snapshot = AsciiDocumentSnapshot(source)

    composeRule.runOnIdle {
      val result = runBlocking {
        engine().layout(
          snapshot,
          TextRange(TextOffset(0), TextOffset(source.length.toLong())),
          constraints(wordWrap = true, widthPx = 96f, tabWidth = 4),
        )
      }

      assertTrue(result.visualLines.size > 1)
      assertEquals(0L, result.visualLines.first().documentRange.start.byteOffset)
      assertEquals(source.length.toLong(), result.visualLines.last().documentRange.end.byteOffset)
      assertTrue(result.visualLines.zipWithNext().all { (left, right) ->
        left.documentRange.end.byteOffset == right.documentRange.start.byteOffset
      })
      assertTrue(result.visualLines.all { row ->
        row.documentRange.start.byteOffset < row.documentRange.end.byteOffset
      })
    }
    snapshot.close()
  }

  private fun engine() = TextLayoutEngine(
    textMeasurer = textMeasurer,
    baseTextStyle = TextStyle(fontSize = 16.sp),
  )

  private fun constraints(
    wordWrap: Boolean,
    widthPx: Float = 320f,
    tabWidth: Int = 4,
  ) = EditorLayoutConstraints(
    widthPx = widthPx,
    heightPx = 2_000f,
    density = 1f,
    fontSizePx = 16f,
    lineHeightPx = 20f,
    tabWidth = tabWidth,
    wordWrap = wordWrap,
  )

  /**
   * Small ASCII-only snapshot fixture. Production layout always uses the real Piece Tree-backed
   * DocumentSnapshot; this fixture verifies the public byte/coordinate contract in Compose tests.
   */
  private class AsciiDocumentSnapshot(
    private val source: String,
    override val documentId: DocumentId = DocumentId("text-layout-compose-test"),
  ) : DocumentSnapshot {
    private var closed = false
    private val bytes = source.toByteArray(StandardCharsets.UTF_8)
    private val lineStarts = buildList {
      add(0)
      source.forEachIndexed { index, char ->
        if (char == '\n') add(index + 1)
      }
    }

    override val version = DocumentVersion(7)
    override val byteLength = bytes.size.toLong()
    override val lineCount = lineStarts.size.toLong()
    override val metadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      check(!closed)
      require(range.end.byteOffset <= byteLength)
      val start = range.start.byteOffset.toInt()
      val end = minOf(range.end.byteOffset, start.toLong() + maxBytes).toInt()
      val actual = bytes.copyOfRange(start, end)
      return TextChunk(
        range = TextRange(TextOffset(start.toLong()), TextOffset(end.toLong())),
        text = String(actual, StandardCharsets.UTF_8),
        isComplete = end.toLong() == range.end.byteOffset,
      )
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      check(!closed)
      require(coordinate.encoding == TextCoordinateEncoding.UTF16)
      require(coordinate.line < lineStarts.size.toLong())
      val line = coordinate.line.toInt()
      val lineStart = lineStarts[line]
      val lineEnd = if (line + 1 < lineStarts.size) lineStarts[line + 1] - 1 else source.length
      require(coordinate.column <= (lineEnd - lineStart).toLong())
      return TextOffset((lineStart + coordinate.column.toInt()).toLong())
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      check(!closed)
      require(encoding == TextCoordinateEncoding.UTF16)
      require(offset.byteOffset <= byteLength)
      val value = offset.byteOffset.toInt()
      var line = lineStarts.binarySearch(value)
      if (line < 0) line = -line - 2
      line = line.coerceAtLeast(0)
      return TextCoordinate(
        line = line.toLong(),
        column = (value - lineStarts[line]).toLong(),
        encoding = encoding,
      )
    }

    override fun close() { closed = true }
  }
}
