package com.zerostudio.idea.editor.presentation.layout

import java.util.Collections

/**
 * Bounded layout segment metadata for a portion of a long logical line.
 *
 * [contextStartUtf16]..[contextEndUtf16] is the source range passed to the
 * shaping backend. [coreStartUtf16]..[coreEndUtf16] is the non-overlapping
 * range owned by this segment for drawing, hit testing and visual-line
 * indexing. Context overlap allows adjacent segments to retain nearby
 * grapheme/shaping context without duplicating document ownership.
 */
data class LongLineLayoutSegment(
  val index: Int,
  val contextStartUtf16: Long,
  val coreStartUtf16: Long,
  val coreEndUtf16: Long,
  val contextEndUtf16: Long,
) {
  init {
    require(index >= 0)
    require(contextStartUtf16 >= 0L)
    require(contextStartUtf16 <= coreStartUtf16)
    require(coreStartUtf16 < coreEndUtf16)
    require(coreEndUtf16 <= contextEndUtf16)
  }

  val contextLength: Long get() = contextEndUtf16 - contextStartUtf16
  val coreLength: Long get() = coreEndUtf16 - coreStartUtf16
  val coreStartInContext: Int get() = (coreStartUtf16 - contextStartUtf16).toInt()
  val coreEndInContext: Int get() = (coreEndUtf16 - contextStartUtf16).toInt()
}

/**
 * Splits one bounded Piece Tree text window into grapheme-safe layout cores.
 *
 * This is a window segmenter, not a document reader: callers obtain each
 * source window through DocumentSnapshot.readBounded (backed by the existing
 * Piece Tree snapshot adapter) and pass its absolute UTF-16 origin here.
 * The segmenter never queries Piece Tree internals, joins pages or retains
 * source text after returning segment metadata.
 *
 * Each context range is bounded by [maxSegmentUtf16Units]. Core ranges are
 * contiguous and non-overlapping; context may overlap adjacent cores.
 */
class LongLineLayoutSegmenter(
  private val maxSegmentUtf16Units: Int = DEFAULT_MAX_SEGMENT_UTF16_UNITS,
  private val contextUtf16Units: Int = DEFAULT_CONTEXT_UTF16_UNITS,
) {
  init {
    require(maxSegmentUtf16Units in 2..GlyphRunShaper.MAX_TEXT_UNITS)
    require(contextUtf16Units >= 0)
    require(contextUtf16Units.toLong() * 2L < maxSegmentUtf16Units.toLong()) {
      "Context budget must leave room for a non-empty segment core"
    }
  }

  fun segment(
    windowStartUtf16: Long,
    text: String,
  ): List<LongLineLayoutSegment> {
    require(windowStartUtf16 >= 0L)
    require(text.length <= MAX_INPUT_WINDOW_UTF16_UNITS) {
      "Long-line segmentation accepts only one bounded source window"
    }
    require(text.isEmpty() ||
      (!Character.isLowSurrogate(text.first()) && !Character.isHighSurrogate(text.last()))) {
      "Source window must not split a UTF-16 surrogate pair"
    }
    val windowEnd = Math.addExact(windowStartUtf16, text.length.toLong())
    if (text.isEmpty()) return emptyList()

    val graphemes = GraphemeLayoutIndex(windowStartUtf16, text)
    val coreBudget = maxSegmentUtf16Units - (contextUtf16Units * 2)
    val result = ArrayList<LongLineLayoutSegment>()
    var coreStart = windowStartUtf16

    while (coreStart < windowEnd) {
      val desiredEnd = coreStart + minOf(windowEnd - coreStart, coreBudget.toLong())
      var coreEnd = if (desiredEnd == windowEnd) {
        windowEnd
      } else {
        graphemes.floorBoundary(desiredEnd)
      }
      if (coreEnd <= coreStart) {
        coreEnd = graphemes.nextBoundary(coreStart)
      }
      require(coreEnd > coreStart && coreEnd - coreStart <= coreBudget.toLong()) {
        "A single grapheme cluster exceeds the configured segment core budget"
      }

      val desiredContextStart = maxOf(windowStartUtf16, coreStart - contextUtf16Units.toLong())
      val contextStart = graphemes.floorBoundary(desiredContextStart)
      val desiredContextEnd = coreEnd + minOf(windowEnd - coreEnd, contextUtf16Units.toLong())
      val contextEnd = graphemes.ceilBoundary(desiredContextEnd)
      require(contextEnd - contextStart <= maxSegmentUtf16Units.toLong()) {
        "Grapheme-safe context exceeds the configured shaping budget"
      }

      result += LongLineLayoutSegment(
        index = result.size,
        contextStartUtf16 = contextStart,
        coreStartUtf16 = coreStart,
        coreEndUtf16 = coreEnd,
        contextEndUtf16 = contextEnd,
      )
      coreStart = coreEnd
    }

    check(result.first().coreStartUtf16 == windowStartUtf16)
    check(result.last().coreEndUtf16 == windowEnd)
    check(result.zipWithNext().all { (left, right) ->
      left.coreEndUtf16 == right.coreStartUtf16 &&
        left.index + 1 == right.index
    })
    return Collections.unmodifiableList(result)
  }

  /** Extracts exactly one segment's bounded context text from the caller window. */
  fun slice(
    sourceWindow: String,
    sourceWindowStartUtf16: Long,
    segment: LongLineLayoutSegment,
  ): String {
    require(sourceWindowStartUtf16 >= 0L)
    require(sourceWindow.length <= MAX_INPUT_WINDOW_UTF16_UNITS)
    val sourceEnd = Math.addExact(sourceWindowStartUtf16, sourceWindow.length.toLong())
    require(segment.contextStartUtf16 >= sourceWindowStartUtf16 &&
      segment.contextEndUtf16 <= sourceEnd) {
      "Segment does not belong to the supplied source window"
    }
    val start = (segment.contextStartUtf16 - sourceWindowStartUtf16).toInt()
    val end = (segment.contextEndUtf16 - sourceWindowStartUtf16).toInt()
    return sourceWindow.substring(start, end)
  }

  companion object {
    const val DEFAULT_MAX_SEGMENT_UTF16_UNITS = GlyphRunShaper.MAX_TEXT_UNITS
    const val DEFAULT_CONTEXT_UTF16_UNITS = 128
    const val MAX_INPUT_WINDOW_UTF16_UNITS = 1024 * 1024
  }
}
