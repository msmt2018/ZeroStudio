package com.zerostudio.idea.editor.api.layout

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

data class EditorLayoutConstraints(
  val widthPx: Float,
  val heightPx: Float,
  val density: Float,
  val fontSizePx: Float,
  val lineHeightPx: Float,
  val tabWidth: Int,
  val wordWrap: Boolean,
  val horizontalScrollPx: Float = 0f,
) {
  init {
    require(widthPx.isFinite() && widthPx >= 0f)
    require(heightPx.isFinite() && heightPx >= 0f)
    require(density.isFinite() && density > 0f)
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(lineHeightPx.isFinite() && lineHeightPx > 0f)
    require(horizontalScrollPx.isFinite() && horizontalScrollPx >= 0f)
    require(tabWidth > 0)
  }
}

data class TextRunLayout(
  val range: TextRange,
  val xStartPx: Float,
  val xEndPx: Float,
  val baselinePx: Float,
  val styleId: String? = null,
)

/**
 * One grapheme-boundary caret location in a visual row.
 *
 * The same logical byte offset may have two x positions at a BiDi boundary;
 * [affinity] preserves which adjacent logical side produced the visual caret.
 */
data class TextCaretStopLayout(
  val offset: TextOffset,
  val xPx: Float,
  val affinity: HitTestAffinity,
) {
  init {
    require(xPx.isFinite())
  }
}

data class VisualLineLayout(
  val logicalLine: Long,
  val fragmentIndex: Int,
  val documentRange: TextRange,
  val topPx: Float,
  val bottomPx: Float,
  val baselinePx: Float,
  val runs: List<TextRunLayout> = emptyList(),
  val isFoldPlaceholder: Boolean = false,
  val caretStops: List<TextCaretStopLayout> = emptyList(),
)

data class EditorLayoutSnapshot(
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val visibleRange: TextRange,
  val visualLines: List<VisualLineLayout>,
  val contentWidthPx: Float,
  val contentHeightPx: Float,
  val hasMoreAbove: Boolean,
  val hasMoreBelow: Boolean,
  /** Identity of the document whose snapshot produced this layout; null only for legacy/manual layouts. */
  val documentId: DocumentId? = null,
)

data class EditorHitTestResult(
  val offset: TextOffset,
  val affinity: HitTestAffinity,
  val visualLineIndex: Int,
)

enum class HitTestAffinity { BEFORE, AFTER }

interface EditorLayoutEngine {
  suspend fun layout(
    snapshot: DocumentSnapshot,
    visibleRange: TextRange,
    constraints: EditorLayoutConstraints,
  ): EditorLayoutSnapshot

  fun hitTest(layout: EditorLayoutSnapshot, xPx: Float, yPx: Float): EditorHitTestResult?
  fun horizontalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float?
  fun verticalPosition(layout: EditorLayoutSnapshot, offset: TextOffset): Float?
}
