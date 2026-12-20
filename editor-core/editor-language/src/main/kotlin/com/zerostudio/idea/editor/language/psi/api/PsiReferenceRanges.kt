package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Reference whose source spelling is represented by multiple disjoint ranges.
 *
 * [rangeInElement] remains the compatibility envelope required by [PsiReference]; consumers
 * that support segmented references should use [rangesInElement] to preserve gaps and mapping.
 */
interface PsiMultiRangeReference : PsiReference {
  val rangesInElement: List<TextRange>
}

/** Immutable, ordered range set for a segmented reference. */
class PsiReferenceRangeSet(ranges: Collection<TextRange>) {
  val ranges: List<TextRange> = Collections.unmodifiableList(ranges.toList())

  init {
    require(this.ranges.isNotEmpty()) { "A reference must contain at least one source range" }
    var previousEnd = -1L
    this.ranges.forEach { range ->
      require(!range.isEmpty) { "Reference ranges must not be empty" }
      require(range.start.byteOffset >= previousEnd) {
        "Reference ranges must be ordered and non-overlapping"
      }
      previousEnd = range.end.byteOffset
    }
  }

  val startOffset: Long
    get() = ranges.first().start.byteOffset

  val endOffset: Long
    get() = ranges.last().end.byteOffset

  val coveredByteCount: Long
    get() = ranges.sumOf { it.length }
}

/** Maps offsets within a segmented reference without treating gaps as source text. */
class PsiReferenceOffsetMap(
  private val rangeSet: PsiReferenceRangeSet,
) {
  fun sourceRangeAt(relativeByteOffset: Long): TextRange? {
    require(relativeByteOffset >= 0L)
    var consumed = 0L
    for (range in rangeSet.ranges) {
      val next = consumed + range.length
      if (relativeByteOffset < next) {
        val start = range.start.byteOffset + (relativeByteOffset - consumed)
        return range.subRange(start, range.end.byteOffset)
      }
      consumed = next
    }
    return null
  }

  fun concatenatedOffsetOf(sourceByteOffset: Long): Long? {
    require(sourceByteOffset >= 0L)
    var consumed = 0L
    for (range in rangeSet.ranges) {
      if (sourceByteOffset in range.start.byteOffset until range.end.byteOffset) {
        return consumed + sourceByteOffset - range.start.byteOffset
      }
      consumed += range.length
    }
    return null
  }
}
