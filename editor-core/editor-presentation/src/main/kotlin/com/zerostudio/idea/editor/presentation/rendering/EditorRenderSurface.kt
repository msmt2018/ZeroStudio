package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * Native Compose drawing surface for one immutable, bounded editor frame.
 *
 * Frame construction and snapshot reads happen before composition through
 * [EditorDrawFrameAssembler]. This composable performs no document I/O, parsing, coordinate
 * conversion or state mutation in the draw phase. The remembered renderer owns only bounded
 * paragraph/font measurement caches and releases them when this surface leaves composition.
 *
 * Accessibility semantics and pointer hit testing are supplied by the host/input layer through
 * [modifier]; this paint surface does not invent text semantics from a partial viewport.
 */
@Composable
public fun EditorRenderSurface(
  frame: EditorDrawFrame,
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer()
  val renderer = remember { EditorSurfaceRenderer() }

  DisposableEffect(renderer) {
    onDispose {
      renderer.clearTextLayoutCache()
      renderer.clearFontMetricsCache()
    }
  }

  Canvas(modifier = modifier) {
    with(renderer) {
      draw(frame = frame, textMeasurer = textMeasurer)
    }
  }
}

/**
 * Optional, separately composed minimap surface.
 *
 * [EditorMinimapFrame] must already contain bounded samples and viewport geometry. This surface
 * never requests layout for the full document and is not implicitly added to [EditorRenderSurface].
 */
@Composable
public fun EditorMinimapSurface(
  frame: EditorMinimapFrame,
  modifier: Modifier = Modifier,
) {
  val renderer = remember { EditorMinimapRenderer() }
  Canvas(modifier = modifier) {
    with(renderer) {
      draw(frame)
    }
  }
}
