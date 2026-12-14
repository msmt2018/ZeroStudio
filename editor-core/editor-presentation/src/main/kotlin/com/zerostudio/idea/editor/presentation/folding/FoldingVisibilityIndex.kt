package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.presentation.layout.VisualLineIndex
import java.util.Collections

class FoldingLineResolver(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  private val resolver: (TextOffset) -> TextPosition,
) {
  fun positionAt(offset: TextOffset): TextPosition = resolver(offset)
}

data class FoldingPlaceholderAnchor(
  val regionId: String,
  val logicalLine: Long,
  val visualLineIndex: Int,
  val hiddenFirstLogicalLine: Long,
  val hiddenLastLogicalLine: Long,
  val placeholder: String,
) {
  init {
    require(regionId.isNotBlank() && logicalLine >= 0L && visualLineIndex >= 0)
    require(hiddenFirstLogicalLine > logicalLine)
    require(hiddenLastLogicalLine >= hiddenFirstLogicalLine && placeholder.isNotEmpty())
  }
}

/**
 * Immutable folded/unfolded viewport row mapping. It adapts the legacy FoldedLayout hidden-run
 * algorithm to canonical UTF-8 ranges and the current Compose VisualLineIndex. Every wrapped
 * fragment after a collapsed fold's start line is hidden; all fragments of that start line remain.
 * The index never reads text or mutates the underlying EditorLayoutSnapshot.
 */
class FoldingVisibilityIndex private constructor(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val innerVisualLineCount: Int,
  private val visualLineIndex: VisualLineIndex,
  hiddenStarts: IntArray,
  hiddenEndsExclusive: IntArray,
  visibleBefore: IntArray,
  hiddenThrough: IntArray,
  placeholders: List<FoldingPlaceholderAnchor>,
) {
  private val hiddenStarts = hiddenStarts.copyOf()
  private val hiddenEndsExclusive = hiddenEndsExclusive.copyOf()
  private val visibleBefore = visibleBefore.copyOf()
  private val hiddenThrough = hiddenThrough.copyOf()

  val hiddenVisualLineCount: Int = this.hiddenThrough.lastOrNull() ?: 0
  val visibleVisualLineCount: Int = innerVisualLineCount - hiddenVisualLineCount
  val placeholders: List<FoldingPlaceholderAnchor> =
    Collections.unmodifiableList(ArrayList(placeholders))

  init {
    require(innerVisualLineCount >= 0)
    require(this.hiddenStarts.size == this.hiddenEndsExclusive.size)
    require(this.hiddenStarts.size == this.visibleBefore.size)
    require(this.hiddenStarts.size == this.hiddenThrough.size)
    this.hiddenStarts.indices.forEach { index ->
      val start = this.hiddenStarts[index]
      val end = this.hiddenEndsExclusive[index]
      val priorHidden = if (index == 0) 0 else this.hiddenThrough[index - 1]
      require(start >= 0 && end > start && end <= innerVisualLineCount)
      require(index == 0 || start > this.hiddenEndsExclusive[index - 1])
      require(this.visibleBefore[index] == start - priorHidden)
      require(this.hiddenThrough[index] == priorHidden + end - start)
    }
    require(visibleVisualLineCount >= 0)
  }

  fun isHidden(innerVisualLineIndex: Int): Boolean {
    require(innerVisualLineIndex in 0 until innerVisualLineCount)
    val run = lastRunStartingAtOrBefore(innerVisualLineIndex)
    return run >= 0 && innerVisualLineIndex < hiddenEndsExclusive[run]
  }

  fun toVisibleIndex(innerVisualLineIndex: Int): Int? {
    require(innerVisualLineIndex in 0 until innerVisualLineCount)
    val run = lastRunStartingAtOrBefore(innerVisualLineIndex)
    if (run < 0) return innerVisualLineIndex
    if (innerVisualLineIndex < hiddenEndsExclusive[run]) {
      return (visibleBefore[run] - 1).takeIf { it >= 0 }
    }
    return innerVisualLineIndex - hiddenThrough[run]
  }

  fun toInnerIndex(visibleVisualLineIndex: Int): Int {
    require(visibleVisualLineIndex in 0 until visibleVisualLineCount)
    var low = 0
    var high = visibleBefore.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (visibleBefore[middle] <= visibleVisualLineIndex) low = middle + 1
      else high = middle
    }
    return if (low == 0) visibleVisualLineIndex
    else visibleVisualLineIndex + hiddenThrough[low - 1]
  }

  fun hiddenVisualLineRanges(): IntArray {
    val result = IntArray(hiddenStarts.size * 2)
    hiddenStarts.indices.forEach { index ->
      result[index * 2] = hiddenStarts[index]
      result[index * 2 + 1] = hiddenEndsExclusive[index]
    }
    return result
  }

  fun visibleIndexForLogicalLine(logicalLine: Long, fragmentIndex: Int = 0): Int? {
    val span = visualLineIndex.spanForLogicalLine(logicalLine) ?: return null
    if (fragmentIndex !in span.firstFragmentIndex until span.endFragmentIndexExclusive) return null
    val innerIndex = span.firstVisualLineIndex + fragmentIndex - span.firstFragmentIndex
    return toVisibleIndex(innerIndex)
  }

  private fun lastRunStartingAtOrBefore(index: Int): Int {
    var low = 0
    var high = hiddenStarts.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (hiddenStarts[middle] <= index) low = middle + 1 else high = middle
    }
    return low - 1
  }

  companion object {
    fun build(
      snapshot: FoldingSnapshot,
      state: FoldingState,
      visualLines: VisualLineIndex,
      lineResolver: FoldingLineResolver,
    ): FoldingVisibilityIndex {
      require(snapshot.documentId == state.documentId) {
        "Folding snapshot and state belong to different documents"
      }
      require(snapshot.documentVersion == state.documentVersion &&
        snapshot.documentVersion == visualLines.documentVersion
      ) { "Folding state, snapshot and layout must use the same document version" }

      require(lineResolver.documentId == snapshot.documentId &&
        lineResolver.documentVersion == snapshot.documentVersion
      ) { "Folding line resolver must use the exact document snapshot version" }

      // A range-scoped provider snapshot may omit collapsed IDs outside its computed range.
      // Retain those IDs in state; only regions present in this snapshot contribute viewport rows.
      val logicalRanges = ArrayList<LongRange>()
      val anchors = ArrayList<FoldingPlaceholderAnchor>()
      snapshot.regions.asSequence()
        .filter { it.id in state.collapsedRegionIds }
        .forEach { region ->
          val start = lineResolver.positionAt(region.range.start)
          val end = lineResolver.positionAt(region.range.end)
          require(start.line >= 0L && start.columnUtf16 >= 0)
          require(end.line >= start.line && end.columnUtf16 >= 0) {
            "Fold range resolves to a reversed logical-line interval"
          }

          val hiddenFirst = Math.addExact(start.line, 1L)
          val hiddenLast = if (end.line > start.line && end.columnUtf16 == 0) {
            end.line - 1L
          } else {
            end.line
          }
          if (hiddenFirst > hiddenLast) return@forEach
          logicalRanges += hiddenFirst..hiddenLast

          visualLines.spanForLogicalLine(start.line)?.let { span ->
            anchors += FoldingPlaceholderAnchor(
              regionId = region.id,
              logicalLine = start.line,
              visualLineIndex = span.endVisualLineIndexExclusive - 1,
              hiddenFirstLogicalLine = hiddenFirst,
              hiddenLastLogicalLine = hiddenLast,
              placeholder = region.placeholder,
            )
          }
        }

      val mergedLogicalRanges = mergeLogicalRanges(logicalRanges)
      val visibleAnchors = anchors.filterNot { isInsideRanges(it.logicalLine, mergedLogicalRanges) }
        .sortedWith(compareBy<FoldingPlaceholderAnchor> { it.visualLineIndex }
          .thenBy { it.hiddenFirstLogicalLine }
          .thenBy { it.regionId })

      val rowStarts = ArrayList<Int>()
      val rowEnds = ArrayList<Int>()
      visualLines.logicalLineSpans.forEach { span ->
        if (isInsideRanges(span.logicalLine, mergedLogicalRanges)) {
          val start = span.firstVisualLineIndex
          val end = span.endVisualLineIndexExclusive
          if (rowStarts.isNotEmpty() && start <= rowEnds.last()) {
            rowEnds[rowEnds.lastIndex] = maxOf(rowEnds.last(), end)
          } else {
            rowStarts += start
            rowEnds += end
          }
        }
      }

      val starts = IntArray(rowStarts.size)
      val ends = IntArray(rowStarts.size)
      val before = IntArray(rowStarts.size)
      val through = IntArray(rowStarts.size)
      var hiddenCount = 0
      rowStarts.indices.forEach { index ->
        starts[index] = rowStarts[index]
        ends[index] = rowEnds[index]
        before[index] = starts[index] - hiddenCount
        hiddenCount = Math.addExact(hiddenCount, ends[index] - starts[index])
        through[index] = hiddenCount
      }

      return FoldingVisibilityIndex(
        snapshot.documentId,
        snapshot.documentVersion,
        visualLines.visualLineCount,
        visualLines,
        starts,
        ends,
        before,
        through,
        visibleAnchors,
      )
    }

    private fun mergeLogicalRanges(ranges: List<LongRange>): List<LongRange> {
      if (ranges.isEmpty()) return emptyList()
      val ordered = ranges.sortedBy { it.first }
      val merged = ArrayList<LongRange>(ordered.size)
      var first = ordered.first().first
      var last = ordered.first().last
      ordered.drop(1).forEach { range ->
        if (last == Long.MAX_VALUE || range.first <= last + 1L) {
          last = maxOf(last, range.last)
        } else {
          merged += first..last
          first = range.first
          last = range.last
        }
      }
      merged += first..last
      return Collections.unmodifiableList(merged)
    }

    private fun isInsideRanges(line: Long, ranges: List<LongRange>): Boolean {
      var low = 0
      var high = ranges.size
      while (low < high) {
        val middle = (low + high) ushr 1
        if (ranges[middle].first <= line) low = middle + 1 else high = middle
      }
      val candidate = low - 1
      return candidate >= 0 && line <= ranges[candidate].last
    }
  }
}
