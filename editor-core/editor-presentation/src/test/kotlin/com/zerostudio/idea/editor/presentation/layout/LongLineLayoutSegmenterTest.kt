package com.zerostudio.idea.editor.presentation.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LongLineLayoutSegmenterTest {
  @Test
  fun coreRangesCoverTheWindowExactlyOnceAndContextRangesOverlap() {
    val source = "0123456789".repeat(80)
    val start = 9_000_000L
    val segmenter = LongLineLayoutSegmenter(maxSegmentUtf16Units = 96, contextUtf16Units = 8)

    val segments = segmenter.segment(start, source)

    assertTrue(segments.size > 1)
    assertEquals(start, segments.first().coreStartUtf16)
    assertEquals(start + source.length, segments.last().coreEndUtf16)
    assertTrue(segments.zipWithNext().all { (left, right) ->
      left.coreEndUtf16 == right.coreStartUtf16 &&
        left.contextEndUtf16 >= right.contextStartUtf16
    })
    assertTrue(segments.all { it.contextLength <= 96L })
    assertTrue(segments.all { it.coreLength > 0L })
  }

  @Test
  fun segmentBoundariesNeverSplitCombiningOrSurrogateGraphemes() {
    val source = buildString {
      repeat(24) {
        append("a")
        append('\u0301')
      }
      repeat(24) { append("😀") }
    }
    val start = 4_000L
    val index = GraphemeLayoutIndex(start, source)
    val segments = LongLineLayoutSegmenter(
      maxSegmentUtf16Units = 40,
      contextUtf16Units = 4,
    ).segment(start, source)

    segments.forEach { segment ->
      assertTrue(index.isBoundary(segment.coreStartUtf16))
      assertTrue(index.isBoundary(segment.coreEndUtf16))
      assertTrue(index.isBoundary(segment.contextStartUtf16))
      assertTrue(index.isBoundary(segment.contextEndUtf16))
    }
  }

  @Test
  fun slicesOnlyTheRequestedBoundedContextWindow() {
    val source = "prefix-" + "x".repeat(400) + "-suffix"
    val segmenter = LongLineLayoutSegmenter(maxSegmentUtf16Units = 80, contextUtf16Units = 8)
    val start = 100L
    val segment = segmenter.segment(start, source)[2]

    val slice = segmenter.slice(source, start, segment)

    assertEquals(segment.contextLength.toInt(), slice.length)
    assertEquals(
      source.substring(
        (segment.contextStartUtf16 - start).toInt(),
        (segment.contextEndUtf16 - start).toInt(),
      ),
      slice,
    )
    assertFalse(slice.length > 80)
  }

  @Test
  fun emptyWindowsProduceNoSegments() {
    assertTrue(LongLineLayoutSegmenter().segment(0L, "").isEmpty())
  }

  @Test
  fun rejectsWindowsThatExceedTheBoundedReaderBudget() {
    val source = "x".repeat(LongLineLayoutSegmenter.MAX_INPUT_WINDOW_UTF16_UNITS + 1)
    assertThrows(IllegalArgumentException::class.java) {
      LongLineLayoutSegmenter().segment(0L, source)
    }
  }

  @Test
  fun rejectsContextBudgetsThatLeaveNoCoreCapacity() {
    assertThrows(IllegalArgumentException::class.java) {
      LongLineLayoutSegmenter(maxSegmentUtf16Units = 64, contextUtf16Units = 32)
    }
  }

  @Test
  fun rejectsAClusterLargerThanTheConfiguredCoreBudget() {
    val source = "a" + "\u0301".repeat(100)
    assertThrows(IllegalArgumentException::class.java) {
      LongLineLayoutSegmenter(maxSegmentUtf16Units = 32, contextUtf16Units = 4)
        .segment(0L, source)
    }
  }
}
