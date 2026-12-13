package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.EditorViewportState

/**
 * Restores scroll state only against a matching document layout.
 * Visual-row bounds are clamped to the rows represented by the current viewport snapshot.
 */
class ViewportStateRestorer {
  fun restore(
    saved: EditorViewportState,
    layout: EditorLayoutSnapshot,
  ): EditorViewportState {
    if (layout.visualLines.isEmpty()) {
      return EditorViewportState(
        firstVisibleVisualLine = 0L,
        lastVisibleVisualLine = 0L,
        horizontalScrollPx = saved.horizontalScrollPx,
        verticalScrollPx = saved.verticalScrollPx,
      )
    }
    val lastIndex = layout.visualLines.lastIndex.toLong()
    val first = saved.firstVisibleVisualLine.coerceAtMost(lastIndex)
    val last = saved.lastVisibleVisualLine.coerceAtLeast(first).coerceAtMost(lastIndex)
    return EditorViewportState(
      firstVisibleVisualLine = first,
      lastVisibleVisualLine = last,
      horizontalScrollPx = saved.horizontalScrollPx,
      verticalScrollPx = saved.verticalScrollPx,
    )
  }
}
