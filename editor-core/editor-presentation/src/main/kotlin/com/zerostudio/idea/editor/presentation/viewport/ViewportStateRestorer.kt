package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState

/**
 * Restores a per-document viewport snapshot without confusing a bounded layout window with the
 * document's global visual-row index.
 *
 * [maxVisualLineIndex] must come from an authoritative document-wide visual-line index. When it
 * is absent, saved row indices are preserved: an EditorLayoutSnapshot contains only a viewport
 * window and its list indices cannot safely clamp global visual-row positions.
 */
class ViewportStateRestorer {
  fun restore(
    saved: EditorViewportState,
    maxVisualLineIndex: Long? = null,
  ): EditorViewportState {
    require(maxVisualLineIndex == null || maxVisualLineIndex >= 0L)
    val first = maxVisualLineIndex?.let { minOf(saved.firstVisibleVisualLine, it) }
      ?: saved.firstVisibleVisualLine
    val last = maxVisualLineIndex?.let { minOf(saved.lastVisibleVisualLine, it) }
      ?: saved.lastVisibleVisualLine
    return EditorViewportState(
      firstVisibleVisualLine = first,
      lastVisibleVisualLine = last.coerceAtLeast(first),
      horizontalScrollPx = saved.horizontalScrollPx,
      verticalScrollPx = saved.verticalScrollPx,
    )
  }
}
