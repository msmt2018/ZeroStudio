package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot

/**
 * Resolves a bookmark to layout-space Y only when the layout belongs to the exact revision.
 * No text reads, coordinate conversion, or fallback to stale geometry are performed.
 */
class ScrollAnchorResolver {
  fun resolve(anchor: ScrollAnchor, layout: EditorLayoutSnapshot): Float? {
    if (anchor.documentVersion != layout.documentVersion) return null
    val target = anchor.offset.byteOffset
    for (line in layout.visualLines) {
      val start = line.documentRange.start.byteOffset
      val end = line.documentRange.end.byteOffset
      val contains = when (anchor.affinity) {
        com.zerostudio.idea.editor.api.layout.HitTestAffinity.BEFORE -> target in start..end
        com.zerostudio.idea.editor.api.layout.HitTestAffinity.AFTER -> target in start..end
      }
      if (contains) return line.topPx - anchor.viewportTopPx
    }
    return null
  }
}
