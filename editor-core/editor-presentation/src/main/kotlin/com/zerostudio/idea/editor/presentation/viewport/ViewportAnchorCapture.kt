package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset

/** Captures a stable UTF-8 bookmark at the visual row crossing the viewport's top edge. */
class ViewportAnchorCapture {
  fun capture(documentId: DocumentId, layout: EditorLayoutSnapshot, viewportTopPx: Float): ScrollAnchor? {
    require(viewportTopPx.isFinite())
    if (layout.visualLines.isEmpty()) return null
    val row = layout.visualLines.firstOrNull {
      viewportTopPx >= it.topPx && viewportTopPx < it.bottomPx
    } ?: layout.visualLines.minByOrNull { distanceToInterval(viewportTopPx, it.topPx, it.bottomPx) }
      ?: return null

    return ScrollAnchor(
      documentId = documentId,
      documentVersion = layout.documentVersion,
      offset = TextOffset(row.documentRange.start.byteOffset),
      viewportTopPx = row.topPx - viewportTopPx,
      affinity = HitTestAffinity.AFTER,
    )
  }

  private fun distanceToInterval(value: Float, start: Float, end: Float): Float = when {
    value < start -> start - value
    value > end -> value - end
    else -> 0f
  }
}
