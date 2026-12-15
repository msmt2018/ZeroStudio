package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot

/** Maximum legal scroll offsets for one measured content/viewport geometry pair. */
data class ViewportScrollBounds(val maxHorizontalScrollPx: Float, val maxVerticalScrollPx: Float) {
  init {
    require(maxHorizontalScrollPx.isFinite() && maxHorizontalScrollPx >= 0f)
    require(maxVerticalScrollPx.isFinite() && maxVerticalScrollPx >= 0f)
  }
  fun clampHorizontal(valuePx: Float): Float { require(valuePx.isFinite()); return valuePx.coerceIn(0f, maxHorizontalScrollPx) }
  fun clampVertical(valuePx: Float): Float { require(valuePx.isFinite()); return valuePx.coerceIn(0f, maxVerticalScrollPx) }

  companion object {
    fun from(layout: EditorLayoutSnapshot, viewportWidthPx: Float, viewportHeightPx: Float): ViewportScrollBounds {
      require(viewportWidthPx.isFinite() && viewportWidthPx >= 0f)
      require(viewportHeightPx.isFinite() && viewportHeightPx >= 0f)
      return ViewportScrollBounds(
        (layout.contentWidthPx - viewportWidthPx).coerceAtLeast(0f),
        (layout.contentHeightPx - viewportHeightPx).coerceAtLeast(0f),
      )
    }
  }
}
