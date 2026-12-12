package com.zerostudio.idea.editor.presentation.layout

/**
 * Selects complete soft-wrapped rows owned by one bounded long-line segment.
 *
 * A segment's context may end in the middle of a visual row. Such a row must
 * be deferred and re-shaped by the next segment from its original visual-row
 * start; treating the truncated context edge as a wrap boundary would insert
 * a synthetic row break. The caller advances the next segment from
 * [nextStartUtf16], not from the fixed core boundary.
 *
 * The input rows are produced by [LineWrapEngine] from a paragraph whose
 * first UTF-16 offset is [expectedStartUtf16]. Compose remains authoritative
 * for shaping and line breaking; this resolver only establishes ownership.
 */
class WrappedFragmentSeamResolver {
  fun resolve(
    rows: List<WrappedVisualLine>,
    expectedStartUtf16: Long,
    coreEndUtf16: Long,
    contextEndUtf16: Long,
    logicalLineEndUtf16: Long,
  ): WrappedFragmentSeamResolution {
    require(expectedStartUtf16 >= 0L)
    require(coreEndUtf16 > expectedStartUtf16)
    require(contextEndUtf16 >= coreEndUtf16)
    require(logicalLineEndUtf16 >= contextEndUtf16)
    require(rows.isNotEmpty()) { "A non-empty wrapped context must produce visual rows" }
    require(rows.first().startUtf16 == expectedStartUtf16) {
      "Wrapped context must begin at the expected unconsumed visual-row boundary"
    }
    require(rows.last().endUtf16 == contextEndUtf16) {
      "Wrapped rows must cover the complete measured context"
    }
    require(rows.zipWithNext().all { (left, right) ->
      left.endUtf16 == right.startUtf16 && left.index < right.index
    }) {
      "Wrapped rows must be contiguous and ordered"
    }

    // When more source follows the context window, its final row may merely
    // be clipped by the window boundary. Defer it and remeasure from its
    // start after the next context window has been appended.
    val hasMoreSource = contextEndUtf16 < logicalLineEndUtf16
    val completeRows = if (hasMoreSource) rows.dropLast(1) else rows
    val ownedRows = completeRows.takeWhile { it.startUtf16 < coreEndUtf16 }
    if (ownedRows.isEmpty()) {
      throw IllegalStateException(
        "Wrapped segment made no progress; increase the bounded context or reduce the core span",
      )
    }
    check(ownedRows.first().startUtf16 == expectedStartUtf16)
    check(ownedRows.zipWithNext().all { (left, right) ->
      left.endUtf16 == right.startUtf16
    })
    return WrappedFragmentSeamResolution(
      rows = ownedRows,
      nextStartUtf16 = ownedRows.last().endUtf16,
    )
  }
}

/** Complete visual rows emitted by one segment and the next unconsumed source boundary. */
data class WrappedFragmentSeamResolution(
  val rows: List<WrappedVisualLine>,
  val nextStartUtf16: Long,
) {
  init {
    require(rows.isNotEmpty())
    require(nextStartUtf16 == rows.last().endUtf16)
  }
}
