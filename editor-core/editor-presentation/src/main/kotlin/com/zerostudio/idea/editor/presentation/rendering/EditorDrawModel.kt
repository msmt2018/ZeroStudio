package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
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
  val documentId: DocumentId,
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
  carets: List<EditorCaretGeometry> = emptyList(),
  decorations: List<EditorDecorationGeometry> = emptyList(),
  whitespaceMarks: List<EditorWhitespaceMark> = emptyList(),
  indentGuides: List<EditorDrawRect> = emptyList(),
  errorStripe: EditorErrorStripeGeometry? = null,
  inlineWidgets: List<EditorInlineWidgetGeometry> = emptyList(),
  val documentId: DocumentId? = null,
) {
  val lines: List<EditorDrawLine> = immutableCopy(lines)
  val selectionBackgrounds: List<EditorDrawRect> = immutableCopy(selectionBackgrounds)
  val carets: List<EditorCaretGeometry> = immutableCopy(carets)
  val decorations: List<EditorDecorationGeometry> = Collections.unmodifiableList(
    decorations.sortedWith(compareByDescending<EditorDecorationGeometry> { it.decoration.priority }
      .thenBy { it.decoration.id }),
  )
  val whitespaceMarks: List<EditorWhitespaceMark> = immutableCopy(whitespaceMarks)
  val indentGuides: List<EditorDrawRect> = immutableCopy(indentGuides)
  val inlineWidgets: List<EditorInlineWidgetGeometry> = immutableCopy(inlineWidgets)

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
    require(this.lines.sumOf { it.textRuns.size } <= MAX_TEXT_RUNS_PER_FRAME) {
      "Text-run count exceeds the frame budget"
    }
    require(this.lines.sumOf { it.gutterMarkers.size } <= MAX_GUTTER_MARKERS_PER_FRAME) {
      "Gutter marker count exceeds the frame budget"
    }
    require(this.lines.sumOf { line -> line.textRuns.sumOf { it.text.length } } <= MAX_TEXT_UNITS_PER_FRAME) {
      "Visible text payload exceeds the frame memory budget"
    }
    require(this.selectionBackgrounds.size <= MAX_SELECTION_RECTS) { "Selection rectangle count exceeds the frame budget" }
    require(this.carets.size <= MAX_CARETS) { "Caret count exceeds the frame budget" }
    require(this.decorations.size <= MAX_DECORATIONS) { "Decoration count exceeds the frame budget" }
    require(this.decorations.sumOf { it.fragments.size } <= MAX_DECORATION_FRAGMENTS) {
      "Decoration fragment count exceeds the frame budget"
    }
    require(this.inlineWidgets.size <= MAX_INLINE_WIDGETS) { "Inline widget count exceeds the frame budget" }
    require(this.inlineWidgets.sumOf { it.label.length } <= MAX_INLINE_WIDGET_LABEL_UNITS) {
      "Inline widget label payload exceeds the frame budget"
    }
    require(this.whitespaceMarks.size <= MAX_WHITESPACE_MARKS) { "Whitespace mark count exceeds the frame budget" }
    require(this.indentGuides.size <= MAX_INDENT_GUIDES) { "Indent guide count exceeds the frame budget" }
    require(this.decorations.all { it.decoration.documentVersion == documentVersion }) {
      "Decoration snapshots must match the draw frame document version"
    }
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
    require(this.selectionBackgrounds.all { it.isInside(viewportWidthPx, viewportHeightPx) }) {
      "Selection geometry must be clipped to the frame viewport"
    }
    require(this.decorations.flatMap { it.fragments }.all { it.isInside(viewportWidthPx, viewportHeightPx) }) {
      "Decoration geometry must be clipped to the frame viewport"
    }
    require(this.carets.all {
      it.xPx >= 0f && it.xPx <= viewportWidthPx && it.topPx >= 0f &&
        it.bottomPx <= viewportHeightPx && it.xPx + it.widthPx <= viewportWidthPx
    }) { "Caret geometry must be clipped to the frame viewport" }
    require(this.whitespaceMarks.all { it.xPx >= gutterWidthPx && it.xPx + it.extentPx <= viewportWidthPx &&
      it.centerYPx >= 0f && it.centerYPx <= viewportHeightPx }) {
      "Whitespace geometry must be clipped to the text viewport"
    }
    require(this.indentGuides.all { it.isInside(viewportWidthPx, viewportHeightPx) && it.leftPx >= gutterWidthPx }) {
      "Indent guides must be clipped to the text viewport"
    }
    require(this.inlineWidgets.all { it.documentVersion == documentVersion &&
      it.bounds.isInside(viewportWidthPx, viewportHeightPx) && it.bounds.leftPx >= gutterWidthPx }) {
      "Inline widgets must match the frame version and viewport"
    }
    require(errorStripe == null || (errorStripe.leftPx >= gutterWidthPx &&
      errorStripe.isInside(viewportWidthPx, viewportHeightPx))) {
      "Error stripe geometry must be clipped to the frame viewport"
    }
  }

  companion object {
    const val MAX_TEXT_RUN_UTF16_UNITS: Int = 16 * 1024
    const val MAX_TEXT_RUNS_PER_FRAME: Int = 64 * 1024
    const val MAX_GUTTER_MARKERS_PER_FRAME: Int = 16 * 1024
    const val MAX_TEXT_UNITS_PER_FRAME: Int = 2 * 1024 * 1024
    const val MAX_VISIBLE_LINES: Int = 8 * 1024
    const val MAX_SELECTION_RECTS: Int = 16 * 1024
    const val MAX_CARETS: Int = 1024
    const val MAX_DECORATIONS: Int = 16 * 1024
    const val MAX_DECORATION_FRAGMENTS: Int = 64 * 1024
    const val MAX_WHITESPACE_MARKS: Int = 64 * 1024
    const val MAX_INDENT_GUIDES: Int = 16 * 1024
    const val MAX_INLINE_WIDGETS: Int = 4 * 1024
    const val MAX_INLINE_WIDGET_LABEL_UNITS: Int = 1024 * 1024
    const val MAX_TEXT_RUNS_PER_LINE: Int = 4 * 1024
    const val MAX_GUTTER_MARKERS_PER_LINE: Int = 16

    private fun <T> immutableCopy(source: List<T>): List<T> =
      Collections.unmodifiableList(ArrayList(source))
  }
}

/** Resolved paragraph direction for an isolated visible glyph run. */
enum class EditorDrawTextDirection { LTR, RTL }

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
  val textDirection: EditorDrawTextDirection = EditorDrawTextDirection.LTR,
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


private fun EditorDrawRect.isInside(widthPx: Float, heightPx: Float): Boolean =
  leftPx >= 0f && topPx >= 0f && rightPx <= widthPx && bottomPx <= heightPx

/** Caret geometry is resolved by the layout layer; blink timing belongs to editor-runtime. */
data class EditorCaretGeometry(
  val xPx: Float,
  val topPx: Float,
  val bottomPx: Float,
  val widthPx: Float,
  val colorArgb: Int,
  val shape: EditorCaretShape = EditorCaretShape.BAR,
  val visible: Boolean = true,
) {
  init {
    require(xPx.isFinite() && topPx.isFinite() && bottomPx.isFinite() && widthPx.isFinite())
    require(topPx < bottomPx && widthPx > 0f)
  }
}

enum class EditorCaretShape {
  BAR,
  BLOCK,
  UNDERLINE,
}

/**
 * A decoration and its already-resolved visual fragments. A logical range may
 * produce several fragments after wrapping; byte-to-pixel mapping is not done here.
 */
class EditorDecorationGeometry(
  val decoration: EditorDecoration,
  fragments: List<EditorDrawRect>,
  val style: EditorDecorationStyle,
  val colorArgb: Int,
  val backgroundArgb: Int? = null,
  val thicknessPx: Float = 1f,
) {
  val fragments: List<EditorDrawRect> = Collections.unmodifiableList(ArrayList(fragments))

  init {
    require(this.fragments.isNotEmpty()) { "A visible decoration must have at least one geometry fragment" }
    require(this.fragments.size <= EditorDrawFrame.MAX_DECORATION_FRAGMENTS) {
      "Decoration fragment count exceeds the frame budget"
    }
    require(thicknessPx.isFinite() && thicknessPx > 0f)
    require(style != EditorDecorationStyle.BACKGROUND || backgroundArgb != null) {
      "Background decorations require a background color"
    }
  }
}

enum class EditorDecorationStyle {
  BACKGROUND,
  UNDERLINE,
  WAVY_UNDERLINE,
  DOTTED_UNDERLINE,
  OUTLINE,
}


enum class EditorWhitespaceKind { SPACE, TAB, LINE_BREAK }

/** Layout-resolved whitespace glyph marker; no document text is scanned by the renderer. */
data class EditorWhitespaceMark(
  val xPx: Float,
  val centerYPx: Float,
  val extentPx: Float,
  val radiusPx: Float,
  val colorArgb: Int,
  val kind: EditorWhitespaceKind,
) {
  init {
    require(xPx.isFinite() && centerYPx.isFinite() && extentPx.isFinite() && radiusPx.isFinite())
    require(extentPx > 0f && radiusPx > 0f)
  }
}

enum class EditorErrorStripeKind { ERROR, WARNING, INFO, SEARCH, DIFF, BREAKPOINT }

data class EditorErrorStripeMarker(
  val startRatio: Float,
  val endRatio: Float,
  val colorArgb: Int,
  val kind: EditorErrorStripeKind,
  val occurrenceCount: Int = 1,
) {
  init {
    require(startRatio.isFinite() && endRatio.isFinite())
    require(startRatio in 0f..1f && endRatio in 0f..1f && startRatio < endRatio)
    require(occurrenceCount > 0)
  }
}

/** Marker ratios are pre-aggregated against the scrollable document extent by the viewport layer. */
class EditorErrorStripeGeometry(
  val leftPx: Float,
  val topPx: Float,
  val widthPx: Float,
  val heightPx: Float,
  val trackColorArgb: Int,
  markers: List<EditorErrorStripeMarker>,
) {
  val markers: List<EditorErrorStripeMarker> = Collections.unmodifiableList(
    markers.sortedWith(compareBy<EditorErrorStripeMarker> { it.startRatio }.thenByDescending { it.kind.ordinal }),
  )

  init {
    require(leftPx.isFinite() && topPx.isFinite() && widthPx.isFinite() && heightPx.isFinite())
    require(leftPx >= 0f && topPx >= 0f && widthPx > 0f && heightPx > 0f)
    require(this.markers.size <= MAX_MARKERS)
  }

  fun isInside(viewportWidthPx: Float, viewportHeightPx: Float): Boolean =
    leftPx + widthPx <= viewportWidthPx && topPx + heightPx <= viewportHeightPx

  companion object { const val MAX_MARKERS = 8192 }
}

enum class EditorInlineWidgetKind { INLAY_HINT, CODE_LENS, PARAMETER_HINT, INLINE_COMPLETION, CUSTOM }

private const val MAX_INLINE_WIDGET_LABEL_UTF16_UNITS = 4096

/** Layout reserves [bounds]; this immutable snapshot supplies only the widget's paint payload. */
class EditorInlineWidgetGeometry(
  val id: String,
  val documentVersion: DocumentVersion,
  val kind: EditorInlineWidgetKind,
  val bounds: EditorDrawRect,
  val label: String,
  val textArgb: Int,
  val backgroundArgb: Int,
  val fontSizePx: Float,
  val horizontalPaddingPx: Float = 4f,
) {
  init {
    require(id.isNotBlank() && label.isNotEmpty())
    require(label.length <= MAX_INLINE_WIDGET_LABEL_UTF16_UNITS) {
      "Inline widget labels must be truncated by the layout/provider layer"
    }
    require(bounds.leftPx < bounds.rightPx && bounds.topPx < bounds.bottomPx)
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(horizontalPaddingPx.isFinite() && horizontalPaddingPx >= 0f)
    require(bounds.rightPx - bounds.leftPx >= horizontalPaddingPx * 2f)
  }
}
