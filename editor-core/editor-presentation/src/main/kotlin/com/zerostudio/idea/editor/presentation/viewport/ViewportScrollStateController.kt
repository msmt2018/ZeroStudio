package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState

/**
 * Thread-safe state owner for scroll coordinates and visible visual-row bounds.
 * The controller intentionally stores no document text or layout cache.
 */
class ViewportScrollStateController(initial: EditorViewportState = EditorViewportState()) {
  private var current = initial

  @Synchronized
  fun snapshot(): EditorViewportState = current

  @Synchronized
  fun update(
    firstVisibleVisualLine: Long,
    lastVisibleVisualLine: Long,
    horizontalScrollPx: Float = current.horizontalScrollPx,
    verticalScrollPx: Float = current.verticalScrollPx,
  ): EditorViewportState {
    val next = EditorViewportState(
      firstVisibleVisualLine = firstVisibleVisualLine,
      lastVisibleVisualLine = lastVisibleVisualLine,
      horizontalScrollPx = horizontalScrollPx,
      verticalScrollPx = verticalScrollPx,
    )
    current = next
    return next
  }

  @Synchronized
  fun scrollBy(dxPx: Float, dyPx: Float): EditorViewportState {
    require(dxPx.isFinite() && dyPx.isFinite())
    current = current.copy(
      horizontalScrollPx = (current.horizontalScrollPx + dxPx).coerceAtLeast(0f),
      verticalScrollPx = (current.verticalScrollPx + dyPx).coerceAtLeast(0f),
    )
    return current
  }

  @Synchronized
  fun reset(): EditorViewportState {
    current = EditorViewportState()
    return current
  }
}
