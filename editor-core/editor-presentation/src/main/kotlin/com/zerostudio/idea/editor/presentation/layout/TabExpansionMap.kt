package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import java.util.Collections

/**
 * A bounded, reversible UTF-16 mapping for replacing source tab characters
 * with the exact number of spaces selected by the tab-stop/layout policy.
 *
 * This class does not infer display columns or measure glyph widths. The
 * caller must provide one positive space count for every source tab, normally
 * obtained from [TabStopCalculator] after the layout layer has resolved the
 * current display column. Synthetic-space caret positions map to the source
 * tab's leading or trailing boundary according to [HitTestAffinity].
 *
 * Offsets are UTF-16 boundaries within one bounded shaping window. Callers
 * must map the resulting source offsets through DocumentSnapshot to canonical
 * UTF-8 byte offsets; this mapping never owns or reads a document.
 */
class TabExpansionMap private constructor(
  val sourceText: String,
  val expandedText: String,
  expansions: List<TabExpansion>,
) {
  private val expansions: List<TabExpansion> =
    Collections.unmodifiableList(ArrayList(expansions))

  val tabCount: Int get() = expansions.size

  /**
   * Maps an original UTF-16 boundary to its boundary in [expandedText].
   * The boundary before a tab maps before its synthetic spaces; the boundary
   * after the tab maps after all of them.
   */
  fun toExpandedOffset(sourceOffsetUtf16: Int): Int {
    require(sourceOffsetUtf16 in 0..sourceText.length)

    var low = 0
    var high = expansions.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (expansions[middle].sourceStartUtf16 < sourceOffsetUtf16) {
        low = middle + 1
      } else {
        high = middle
      }
    }

    val next = expansions.getOrNull(low)
    if (next?.sourceStartUtf16 == sourceOffsetUtf16) {
      return next.expandedStartUtf16
    }

    val previous = expansions.getOrNull(low - 1)
    if (previous != null && sourceOffsetUtf16 == previous.sourceStartUtf16 + 1) {
      return previous.expandedEndUtf16
    }
    val delta = previous?.let {
      it.expandedEndUtf16 - (it.sourceStartUtf16 + 1)
    } ?: 0
    return Math.addExact(sourceOffsetUtf16, delta)
  }

  /**
   * Maps an expanded UTF-16 boundary back to the original source.
   *
   * A position strictly inside synthetic spaces has no unique source
   * character. BEFORE maps it to the tab's leading boundary and AFTER maps
   * it to the boundary immediately following the original tab.
   */
  fun toSourceOffset(
    expandedOffsetUtf16: Int,
    affinity: HitTestAffinity,
  ): Int {
    require(expandedOffsetUtf16 in 0..expandedText.length)

    var low = 0
    var high = expansions.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (expansions[middle].expandedEndUtf16 < expandedOffsetUtf16) {
        low = middle + 1
      } else {
        high = middle
      }
    }

    val candidate = expansions.getOrNull(low)
    if (candidate != null) {
      when {
        expandedOffsetUtf16 < candidate.expandedStartUtf16 -> {
          val previous = expansions.getOrNull(low - 1)
          val delta = previous?.let {
            it.expandedEndUtf16 - (it.sourceStartUtf16 + 1)
          } ?: 0
          return Math.subtractExact(expandedOffsetUtf16, delta)
        }
        expandedOffsetUtf16 == candidate.expandedStartUtf16 ->
          return candidate.sourceStartUtf16
        expandedOffsetUtf16 < candidate.expandedEndUtf16 ->
          return when (affinity) {
            HitTestAffinity.BEFORE -> candidate.sourceStartUtf16
            HitTestAffinity.AFTER -> candidate.sourceStartUtf16 + 1
          }
        else -> return candidate.sourceStartUtf16 + 1
      }
    }

    val previous = expansions.lastOrNull()
    val delta = previous?.let {
      it.expandedEndUtf16 - (it.sourceStartUtf16 + 1)
    } ?: 0
    return Math.subtractExact(expandedOffsetUtf16, delta)
  }

  private data class TabExpansion(
    val sourceStartUtf16: Int,
    val expandedStartUtf16: Int,
    val expandedEndUtf16: Int,
  )

  companion object {
    const val MAX_SOURCE_UTF16_UNITS = GlyphRunShaper.MAX_TEXT_UNITS
    const val MAX_EXPANDED_UTF16_UNITS = GlyphRunShaper.MAX_TEXT_UNITS
    const val MAX_SPACES_PER_TAB = 4 * 1024

    /**
     * Creates a reversible expansion for one already-bounded source window.
     *
     * [spacesByTabOffset] is keyed by each tab's source-local UTF-16 offset.
     * Every tab must be present exactly once; entries for non-tab characters,
     * zero-width expansions and expansions beyond the aggregate budget fail
     * fast instead of silently corrupting document/caret coordinates.
     */
    fun create(
      sourceText: String,
      spacesByTabOffset: Map<Int, Int>,
    ): TabExpansionMap {
      require(sourceText.length <= MAX_SOURCE_UTF16_UNITS) {
        "Tab expansion is restricted to one bounded source window"
      }
      require(spacesByTabOffset.size <= sourceText.count { it == '\t' }) {
        "Tab expansion contains more entries than source tab characters"
      }

      val entries = spacesByTabOffset.entries.sortedBy { it.key }
      var previousOffset = -1
      var expandedLength = sourceText.length.toLong()
      for ((offset, spaces) in entries) {
        require(offset in sourceText.indices && sourceText[offset] == '\t') {
          "Tab expansion offsets must point to source tab characters"
        }
        require(offset > previousOffset) {
          "Tab expansion offsets must be unique and strictly increasing"
        }
        require(spaces in 1..MAX_SPACES_PER_TAB) {
          "Each tab must expand to a bounded positive number of spaces"
        }
        expandedLength = Math.addExact(expandedLength, spaces.toLong() - 1L)
        require(expandedLength <= MAX_EXPANDED_UTF16_UNITS.toLong()) {
          "Expanded shaping window exceeds the configured UTF-16 budget"
        }
        previousOffset = offset
      }

      require(entries.size == sourceText.count { it == '\t' }) {
        "Every source tab must have an explicit measured tab-stop expansion"
      }

      val expanded = StringBuilder(expandedLength.toInt())
      val mapped = ArrayList<TabExpansion>(entries.size)
      var sourceCursor = 0
      var expandedCursor = 0
      for ((sourceOffset, spaces) in entries) {
        val unchangedLength = sourceOffset - sourceCursor
        expanded.append(sourceText, sourceCursor, sourceOffset)
        expandedCursor = Math.addExact(expandedCursor, unchangedLength)
        val expandedStart = expandedCursor
        repeat(spaces) { expanded.append(' ') }
        expandedCursor = Math.addExact(expandedCursor, spaces)
        mapped += TabExpansion(
          sourceStartUtf16 = sourceOffset,
          expandedStartUtf16 = expandedStart,
          expandedEndUtf16 = expandedCursor,
        )
        sourceCursor = sourceOffset + 1
      }
      expanded.append(sourceText, sourceCursor, sourceText.length)

      return TabExpansionMap(
        sourceText = sourceText,
        expandedText = expanded.toString(),
        expansions = mapped,
      )
    }
  }
}
