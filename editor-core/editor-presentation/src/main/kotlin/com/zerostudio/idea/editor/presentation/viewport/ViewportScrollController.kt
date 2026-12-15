package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState

/**
 * Applies absolute and relative scroll requests against the latest measured content bounds.
 * Bounds are replaced atomically after layout; a resize or shorter document immediately clamps
 * the current position. No document text or layout cache is retained.
 */
class ViewportScrollController(
  private val state: ViewportScrollStateController = ViewportScrollStateController(),
  initialBounds: ViewportScrollBounds = ViewportScrollBounds(0f, 0f),
) {
  private var bounds = initialBounds

  @Synchronized fun snapshot(): EditorViewportState = state.snapshot()

  @Synchronized fun updateBounds(next: ViewportScrollBounds): EditorViewportState {
    bounds = next
    val current = state.snapshot()
    return state.update(current.firstVisibleVisualLine, current.lastVisibleVisualLine,
      bounds.clampHorizontal(current.horizontalScrollPx), bounds.clampVertical(current.verticalScrollPx))
  }

  @Synchronized fun scrollTo(horizontalPx: Float, verticalPx: Float): EditorViewportState {
    val current = state.snapshot()
    return state.update(current.firstVisibleVisualLine, current.lastVisibleVisualLine,
      bounds.clampHorizontal(horizontalPx), bounds.clampVertical(verticalPx))
  }

  @Synchronized fun scrollBy(dxPx: Float, dyPx: Float): EditorViewportState {
    require(dxPx.isFinite() && dyPx.isFinite())
    val current = state.snapshot()
    return scrollTo(
      (current.horizontalScrollPx + dxPx).coerceIn(0f, bounds.maxHorizontalScrollPx),
      (current.verticalScrollPx + dyPx).coerceIn(0f, bounds.maxVerticalScrollPx),
    )
  }

  @Synchronized fun reset(): EditorViewportState = state.reset()
}
