package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.Collections

/**
 * Bounded, pre-sampled minimap content for one document revision.
 *
 * Samples are produced by the document/layout indexing layer. This model never
 * owns source text and intentionally contains no API that can enumerate lines.
 */
class EditorMinimapModel(
  val documentVersion: DocumentVersion,
  val totalLogicalLines: Long,
  samples: List<EditorMinimapSample>,
  /** Optional for source compatibility; production producers should always bind document identity. */
  val documentId: DocumentId? = null,
) {
  val samples: List<EditorMinimapSample> = Collections.unmodifiableList(
    samples.sortedBy(EditorMinimapSample::firstLogicalLine),
  )

  init {
    require(totalLogicalLines > 0L)
    require(this.samples.size <= MAX_SAMPLES) { "Minimap sample count exceeds its frame budget" }
    require(this.samples.zipWithNext().all { (left, right) ->
      left.endLogicalLineExclusive <= right.firstLogicalLine
    }) { "Minimap samples must be ordered and non-overlapping" }
    require(this.samples.all { it.endLogicalLineExclusive <= totalLogicalLines }) {
      "Minimap samples must be inside the document line extent"
    }
    require(this.samples.sumOf { it.segments.size } <= MAX_SEGMENTS) {
      "Minimap segment count exceeds its frame budget"
    }
  }

  companion object {
    const val MAX_SAMPLES: Int = 8 * 1024
    const val MAX_SEGMENTS_PER_SAMPLE: Int = 32
    const val MAX_SEGMENTS: Int = 32 * 1024
  }
}

/** One horizontal color band in a sampled logical-line bucket. */
data class EditorMinimapSegment(
  val startColumnRatio: Float,
  val endColumnRatio: Float,
  val colorArgb: Int,
) {
  init {
    require(startColumnRatio.isFinite() && endColumnRatio.isFinite())
    require(startColumnRatio in 0f..1f && endColumnRatio in 0f..1f)
    require(startColumnRatio < endColumnRatio)
  }
}

/** A bounded vertical sample representing [firstLogicalLine, endLogicalLineExclusive). */
class EditorMinimapSample(
  val firstLogicalLine: Long,
  val endLogicalLineExclusive: Long,
  segments: List<EditorMinimapSegment>,
) {
  val segments: List<EditorMinimapSegment> = Collections.unmodifiableList(
    segments.sortedBy(EditorMinimapSegment::startColumnRatio),
  )

  init {
    require(firstLogicalLine >= 0L && endLogicalLineExclusive > firstLogicalLine)
    require(this.segments.size <= EditorMinimapModel.MAX_SEGMENTS_PER_SAMPLE)
    require(this.segments.zipWithNext().all { (left, right) ->
      left.endColumnRatio <= right.startColumnRatio
    }) { "Minimap segments in a sample must not overlap" }
  }
}

/** Immutable drawing input; viewport geometry is resolved by EditorMinimapViewportMapper. */
class EditorMinimapFrame(
  val model: EditorMinimapModel,
  val bounds: EditorDrawRect,
  val viewport: EditorDrawRect,
  val trackColorArgb: Int,
  val viewportColorArgb: Int,
  val viewportOutlineArgb: Int,
) {
  init {
    require(bounds.leftPx < bounds.rightPx && bounds.topPx < bounds.bottomPx)
    require(viewport.leftPx >= bounds.leftPx && viewport.rightPx <= bounds.rightPx)
    require(viewport.topPx >= bounds.topPx && viewport.bottomPx <= bounds.bottomPx)
    require(viewport.leftPx < viewport.rightPx && viewport.topPx < viewport.bottomPx)
  }
}
