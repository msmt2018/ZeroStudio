package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Resolves selection and caret paint geometry exclusively from measured visual-row caret stops.
 *
 * No character-width estimation, document reads, clock access or mutable editor state is used.
 * Exact byte-offset matches are required because the layout engine emits grapheme-safe stops;
 * an endpoint inside a grapheme is rejected rather than rounded to a visually misleading column.
 */
class EditorLayoutGeometryMapper {
  fun mapSelections(
    layout: EditorLayoutSnapshot,
    selections: List<EditorSelectionRequest>,
    gutterWidthPx: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
  ): List<EditorDrawRect> {
    validateViewport(gutterWidthPx, viewportWidthPx, viewportHeightPx)
    require(selections.size <= MAX_SELECTIONS) { "Selection count exceeds the geometry budget" }
    require(selections.all { it.documentVersion == layout.documentVersion }) {
      "Selection requests must match the layout document version"
    }
    val result = ArrayList<EditorDrawRect>()

    selections.forEach selectionLoop@ { selection ->
      if (selection.range.isEmpty) return@selectionLoop
      layout.visualLines.forEach lineLoop@ { line ->
        val start = maxOf(selection.range.start.byteOffset, line.documentRange.start.byteOffset)
        val end = minOf(selection.range.end.byteOffset, line.documentRange.end.byteOffset)
        if (start >= end) return@lineLoop

        val startStop = line.findStop(TextOffset(start), HitTestAffinity.AFTER)
          ?: line.findStop(TextOffset(start), HitTestAffinity.BEFORE)
          ?: return@lineLoop
        val endStop = line.findStop(TextOffset(end), HitTestAffinity.BEFORE)
          ?: line.findStop(TextOffset(end), HitTestAffinity.AFTER)
          ?: return@lineLoop

        val left = minOf(startStop.xPx, endStop.xPx).coerceIn(gutterWidthPx, viewportWidthPx)
        val right = maxOf(startStop.xPx, endStop.xPx).coerceIn(gutterWidthPx, viewportWidthPx)
        val top = line.topPx.coerceIn(0f, viewportHeightPx)
        val bottom = line.bottomPx.coerceIn(0f, viewportHeightPx)
        if (left < right && top < bottom) {
          require(result.size < EditorDrawFrame.MAX_SELECTION_RECTS) {
            "Selection geometry exceeds the draw-frame rectangle budget"
          }
          result += EditorDrawRect(left, top, right, bottom, selection.colorArgb)
        }
      }
    }
    return result
  }

  fun mapCarets(
    layout: EditorLayoutSnapshot,
    carets: List<EditorCaretRequest>,
    gutterWidthPx: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
  ): List<EditorCaretGeometry> {
    validateViewport(gutterWidthPx, viewportWidthPx, viewportHeightPx)
    require(carets.size <= EditorDrawFrame.MAX_CARETS) { "Caret count exceeds the geometry budget" }
    require(carets.all { it.documentVersion == layout.documentVersion }) {
      "Caret requests must match the layout document version"
    }
    return buildList(carets.size) {
      carets.forEach { request ->
        val match = layout.visualLines.firstNotNullOfOrNull { line ->
          line.findStop(request.offset, request.affinity)?.let { line to it }
        } ?: return@forEach
        val (line, stop) = match
        val x = stop.xPx
        val top = line.topPx.coerceAtLeast(0f)
        val bottom = line.bottomPx.coerceAtMost(viewportHeightPx)
        if (x < gutterWidthPx || x >= viewportWidthPx || top >= bottom) return@forEach
        val width = request.widthPx.coerceAtMost(viewportWidthPx - x)
        if (width <= 0f) return@forEach
        add(
          EditorCaretGeometry(
            xPx = x,
            topPx = top,
            bottomPx = bottom,
            widthPx = width,
            colorArgb = request.colorArgb,
            shape = request.shape,
            visible = request.visible,
          ),
        )
      }
    }
  }

  private fun VisualLineLayout.findStop(
    offset: TextOffset,
    affinity: HitTestAffinity,
  ) = caretStops.firstOrNull { it.offset == offset && it.affinity == affinity }
    ?: caretStops.firstOrNull { it.offset == offset }

  private fun validateViewport(gutterWidthPx: Float, widthPx: Float, heightPx: Float) {
    require(gutterWidthPx.isFinite() && gutterWidthPx >= 0f)
    require(widthPx.isFinite() && widthPx > 0f && gutterWidthPx <= widthPx)
    require(heightPx.isFinite() && heightPx > 0f)
  }

  companion object {
    const val MAX_SELECTIONS = 1_024
  }
}

data class EditorSelectionRequest(
  val documentVersion: DocumentVersion,
  val range: TextRange,
  val colorArgb: Int,
)

data class EditorCaretRequest(
  val documentVersion: DocumentVersion,
  val offset: TextOffset,
  val colorArgb: Int,
  val widthPx: Float = 1.5f,
  val shape: EditorCaretShape = EditorCaretShape.BAR,
  val affinity: HitTestAffinity = HitTestAffinity.AFTER,
  val visible: Boolean = true,
) {
  init {
    require(widthPx.isFinite() && widthPx > 0f)
  }
}
