package com.zerostudio.idea.editor.api.layout

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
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
    require(widthPx >= 0f && heightPx >= 0f)
    require(density > 0f && fontSizePx > 0f && lineHeightPx > 0f)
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

data class VisualLineLayout(
  val logicalLine: Long,
  val fragmentIndex: Int,
  val documentRange: TextRange,
  val topPx: Float,
  val bottomPx: Float,
  val baselinePx: Float,
  val runs: List<TextRunLayout> = emptyList(),
  val isFoldPlaceholder: Boolean = false,
)

data class EditorLayoutSnapshot(
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val visibleRange: TextRange,
  val visualLines: List<VisualLineLayout>,
  val contentWidthPx: Float,
  val contentHeightPx: Float,
  val hasMoreAbove: Boolean,
  val hasMoreBelow: Boolean,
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
