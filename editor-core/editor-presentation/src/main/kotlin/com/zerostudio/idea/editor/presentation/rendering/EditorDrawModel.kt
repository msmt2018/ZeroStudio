package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * A bounded, immutable description of one visible editor frame.
 *
 * Text is supplied only for visible glyph runs. A frame must never retain a
 * document-wide String or derive text by materializing the backing document.
 */
class EditorDrawFrame(
  val documentVersion: DocumentVersion,
  val visibleRange: TextRange,
  val viewportWidthPx: Float,
  val viewportHeightPx: Float,
  val gutterWidthPx: Float,
  val backgroundArgb: Int,
  val gutterBackgroundArgb: Int,
  val lineNumberArgb: Int,
  val gutterFontSizePx: Float,
  val gutterHorizontalPaddingPx: Float,
  val gutterMarkerRadiusPx: Float,
  val gutterMarkerGapPx: Float,
  lines: List<EditorDrawLine>,
  selectionBackgrounds: List<EditorDrawRect> = emptyList(),
  val generation: Long = 0L,
) {
  val lines: List<EditorDrawLine> = immutableCopy(lines)
  val selectionBackgrounds: List<EditorDrawRect> = immutableCopy(selectionBackgrounds)

  init {
    require(viewportWidthPx.isFinite() && viewportWidthPx > 0f)
    require(viewportHeightPx.isFinite() && viewportHeightPx > 0f)
    require(gutterWidthPx.isFinite() && gutterWidthPx >= 0f && gutterWidthPx <= viewportWidthPx)
    require(gutterFontSizePx.isFinite() && gutterFontSizePx > 0f)
    require(gutterHorizontalPaddingPx.isFinite() && gutterHorizontalPaddingPx >= 0f)
    require(gutterMarkerRadiusPx.isFinite() && gutterMarkerRadiusPx > 0f)
    require(gutterMarkerGapPx.isFinite() && gutterMarkerGapPx >= 0f)
    require(generation >= 0L)
    require(this.lines.size <= MAX_VISIBLE_LINES) { "Visible line count exceeds the frame budget" }
    require(this.selectionBackgrounds.size <= MAX_SELECTION_RECTS) { "Selection rectangle count exceeds the frame budget" }
    require(this.lines.zipWithNext().all { (left, right) -> left.topPx <= right.topPx }) {
      "Visual lines must be ordered by top coordinate"
    }
    require(this.lines.all { it.bottomPx >= 0f && it.topPx <= viewportHeightPx }) {
      "A draw frame may contain only visible or partially visible lines"
    }
    require(this.lines.flatMap { it.textRuns }.all {
      it.documentRange.start.byteOffset >= visibleRange.start.byteOffset &&
        it.documentRange.end.byteOffset <= visibleRange.end.byteOffset
    }) { "Glyph runs must be contained in the frame's visible document range" }
    require(this.selectionBackgrounds.all {
      it.leftPx >= 0f && it.topPx >= 0f &&
        it.rightPx <= viewportWidthPx && it.bottomPx <= viewportHeightPx
    }) { "Selection geometry must be clipped to the frame viewport" }
  }

  companion object {
    const val MAX_TEXT_RUN_UTF16_UNITS: Int = 16 * 1024
    const val MAX_VISIBLE_LINES: Int = 8 * 1024
    const val MAX_SELECTION_RECTS: Int = 16 * 1024
    const val MAX_TEXT_RUNS_PER_LINE: Int = 4 * 1024
    const val MAX_GUTTER_MARKERS_PER_LINE: Int = 16

    private fun <T> immutableCopy(source: List<T>): List<T> =
      Collections.unmodifiableList(ArrayList(source))
  }
}

/** A single positioned text segment; shaping is performed by the Compose text renderer. */
data class EditorDrawTextRun(
  val text: String,
  val documentRange: TextRange,
  val xPx: Float,
  val rightPx: Float,
  val baselinePx: Float,
  val fontSizePx: Float,
  val colorArgb: Int,
  val fontWeight: Int = 400,
  val letterSpacingPx: Float = 0f,
) {
  init {
    require(text.length <= EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS) {
      "Text runs must be segmented before they reach the renderer"
    }
    require(xPx.isFinite() && rightPx.isFinite() && xPx <= rightPx && baselinePx.isFinite())
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(fontWeight in 1..1000)
    require(letterSpacingPx.isFinite())
  }
}

class EditorDrawLine(
  val visualLineIndex: Long,
  val logicalLine: Long,
  val topPx: Float,
  val bottomPx: Float,
  val baselinePx: Float,
  val gutterLabel: String?,
  textRuns: List<EditorDrawTextRun>,
  gutterMarkers: List<EditorGutterMarker> = emptyList(),
) {
  val textRuns: List<EditorDrawTextRun> = Collections.unmodifiableList(ArrayList(textRuns))
  val gutterMarkers: List<EditorGutterMarker> =
    Collections.unmodifiableList(gutterMarkers.sortedByDescending(EditorGutterMarker::priority))

  init {
    require(visualLineIndex >= 0L && logicalLine >= 0L)
    require(topPx.isFinite() && bottomPx.isFinite() && baselinePx.isFinite())
    require(topPx < bottomPx)
    require(baselinePx >= topPx && baselinePx <= bottomPx)
    require(this.textRuns.size <= EditorDrawFrame.MAX_TEXT_RUNS_PER_LINE) {
      "Text-run count exceeds the per-line frame budget"
    }
    require(this.gutterMarkers.size <= EditorDrawFrame.MAX_GUTTER_MARKERS_PER_LINE) {
      "Gutter marker count exceeds the per-line frame budget"
    }
    require(this.textRuns.all { it.baselinePx.isFinite() })
  }
}

data class EditorGutterMarker(
  val kind: EditorGutterMarkerKind,
  val colorArgb: Int,
  val priority: Int = 0,
)

enum class EditorGutterMarkerKind {
  BREAKPOINT,
  EXECUTION,
  ERROR,
  WARNING,
  BOOKMARK,
}

data class EditorDrawRect(
  val leftPx: Float,
  val topPx: Float,
  val rightPx: Float,
  val bottomPx: Float,
  val colorArgb: Int,
) {
  init {
    require(leftPx.isFinite() && topPx.isFinite())
    require(rightPx.isFinite() && bottomPx.isFinite())
    require(leftPx <= rightPx && topPx <= bottomPx)
  }
}
