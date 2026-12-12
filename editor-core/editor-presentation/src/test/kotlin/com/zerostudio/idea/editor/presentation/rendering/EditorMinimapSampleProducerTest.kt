package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorMinimapSampleProducerTest {
  @Test
  fun samplesRepresentativeLinesEvenlyAcrossTheDocument() = runBlocking {
    val snapshot = AsciiSnapshot((0 until 10).joinToString("\n") { "line-$it" })
    val classifiedLines = ArrayList<Long>()
    val producer = EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { line, text, truncated ->
        assertFalse(truncated)
        assertEquals("line-$line", text)
        classifiedLines += line
        listOf(EditorMinimapSegment(0f, 0.5f, line.toInt()))
      },
      maxSamples = 4,
      maxBytesPerSample = 32,
      maxTotalReadBytes = 128,
    )

    val model = producer.produce(snapshot)

    assertEquals(4, model.samples.size)
    assertEquals(listOf(1L, 3L, 6L, 8L), classifiedLines)
    assertEquals(listOf(0L, 2L, 5L, 7L), model.samples.map { it.firstLogicalLine })
    assertEquals(listOf(2L, 5L, 7L, 10L), model.samples.map { it.endLogicalLineExclusive })
    assertEquals(DocumentVersion(7L), model.documentVersion)
    assertEquals(DocumentId("minimap-test"), model.documentId)
    assertFalse(snapshot.closed)
  }

  @Test
  fun enforcesPerSampleAndAggregateReadBudgetsAndReportsTruncation() = runBlocking {
    val snapshot = AsciiSnapshot((0 until 10).joinToString("\n") { "abcdefghij" })
    val truncation = ArrayList<Boolean>()
    val producer = EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { _, text, isTruncated ->
        assertEquals("ab", text)
        truncation += isTruncated
        emptyList()
      },
      maxSamples = 4,
      maxBytesPerSample = 5,
      maxTotalReadBytes = 8,
    )

    producer.produce(snapshot)

    assertEquals(listOf(true, true, true, true), truncation)
    assertEquals(8L, snapshot.readBytes)
    assertTrue(snapshot.readRanges.all { it.length <= 2L })
  }

  @Test
  fun preservesEmptyLineBucketsAndStripsLineTerminators() = runBlocking {
    val snapshot = AsciiSnapshot("\n\n")
    val classified = ArrayList<Pair<Long, String>>()
    val model = EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { line, text, truncated ->
        assertFalse(truncated)
        classified += line to text
        emptyList()
      },
      maxSamples = 8,
    ).produce(snapshot)

    assertEquals(3, model.samples.size)
    assertEquals(listOf(0L to "", 1L to "", 2L to ""), classified)
    assertEquals(2, snapshot.readRanges.size)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsClassifierOutputAboveThePerSampleSegmentBudget() = runBlocking {
    val snapshot = AsciiSnapshot("line")
    EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { _, _, _ ->
        List(EditorMinimapModel.MAX_SEGMENTS_PER_SAMPLE + 1) { index ->
          val start = index.toFloat() / 33f
          EditorMinimapSegment(start, start + 0.01f, index)
        }
      },
      maxSamples = 1,
    ).produce(snapshot)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsAggregateSegmentOverflowBeforeConstructingTheModel() = runBlocking {
    val snapshot = AsciiSnapshot(List(1_025) { "x" }.joinToString("\\n"))
    val segments = List(EditorMinimapModel.MAX_SEGMENTS_PER_SAMPLE) { index ->
      EditorMinimapSegment(index / 32f, (index + 1) / 32f, index)
    }

    EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { _, _, _ -> segments },
      maxSamples = 1_025,
      maxBytesPerSample = 1,
      maxTotalReadBytes = 1_025,
    ).produce(snapshot)
  }

  @Test
  fun samplesTrailingEmptyLogicalLineAndKeepsSnapshotOwnershipWithCaller() = runBlocking {
    val snapshot = AsciiSnapshot("first\n")
    var sampledLastLine = false
    val model = EditorMinimapSampleProducer(
      classifier = EditorMinimapLineClassifier { line, text, _ ->
        if (line == 1L) {
          sampledLastLine = true
          assertEquals("", text)
        }
        emptyList()
      },
      maxSamples = 2,
    ).produce(snapshot)

    assertEquals(2L, model.totalLogicalLines)
    assertTrue(sampledLastLine)
    assertFalse(snapshot.closed)
  }

  private class AsciiSnapshot(
    private val source: String,
  ) : DocumentSnapshot {
    private val lineStarts = buildList {
      add(0)
      source.forEachIndexed { index, char ->
        if (char == '\n') add(index + 1)
      }
    }

    val readRanges = ArrayList<TextRange>()
    var readBytes: Long = 0L
      private set
    var closed: Boolean = false
      private set

    override val documentId = DocumentId("minimap-test")
    override val version = DocumentVersion(7L)
    override val byteLength: Long = source.length.toLong()
    override val lineCount: Long = lineStarts.size.toLong()
    override val metadata = DocumentMetadata()

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      check(!closed)
      require(maxBytes > 0)
      require(range.end.byteOffset <= byteLength)
      require(range.length <= maxBytes.toLong())
      readRanges += range
      readBytes += range.length
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt()
      return TextChunk(range, source.substring(start, end), isComplete = true)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      require(coordinate.encoding == TextCoordinateEncoding.UTF16)
      require(coordinate.column == 0L)
      require(coordinate.line >= 0L && coordinate.line < lineCount)
      return TextOffset(lineStarts[coordinate.line.toInt()].toLong())
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate = throw UnsupportedOperationException("Not needed by this test fixture")

    override fun close() {
      closed = true
    }
  }
}
