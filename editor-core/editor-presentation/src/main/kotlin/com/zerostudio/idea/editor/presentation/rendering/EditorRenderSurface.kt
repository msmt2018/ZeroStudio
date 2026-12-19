package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * Paints one immutable, already-prepared editor frame into a real Compose drawing node.
 *
 * This is the terminal paint boundary for [EditorRenderFramePipeline]: it performs no document
 * reads, layout, syntax analysis, event collection, coroutine work or frame scheduling. The host
 * owns session attachment, invalidation/preparation and frame-state observation, then supplies the
 * newest frame here. Recomposition with a new frame replaces the paint payload atomically.
 *
 * The supplied [EditorSurfaceRenderer] owns bounded paragraph/font-metric caches and can be shared
 * across recompositions for the lifetime of one editor surface. Callers that share a renderer
 * across multiple independent surfaces must provide independent instances instead. The default
 * renderer is keyed to [textMeasurer], so replacing the Compose measurer also releases caches
 * tied to the old paragraph measurer instead of retaining obsolete measurer identities.
 *
 * Accessibility semantics, pointer input, scrolling, selection handles and IME integration belong
 * to the enclosing editor host; this component intentionally exposes only deterministic painting.
 */
@Composable
fun EditorRenderSurface(
  frame: EditorDrawFrame?,
  modifier: Modifier = Modifier,
  textMeasurer: TextMeasurer = rememberTextMeasurer(),
  renderer: EditorSurfaceRenderer = remember(textMeasurer) { EditorSurfaceRenderer() },
) {
  Canvas(modifier = modifier) {
    val currentFrame = frame
    if (currentFrame != null) {
      with(renderer) {
        draw(currentFrame, textMeasurer)
      }
    }
  }
}
