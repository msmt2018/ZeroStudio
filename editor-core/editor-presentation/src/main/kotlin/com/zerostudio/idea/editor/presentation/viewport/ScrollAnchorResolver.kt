package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.model.DocumentId

/**
 * Resolves a bookmark only when both document identity and revision match the host's binding.
 * The layout contract currently carries revision but not DocumentId, so the expected identity
 * is supplied by the document/session owner rather than inferred from layout geometry.
 */
class ScrollAnchorResolver {
  fun resolve(
    anchor: ScrollAnchor,
    expectedDocumentId: DocumentId,
    layout: EditorLayoutSnapshot,
  ): Float? {
    if (anchor.documentId != expectedDocumentId) return null
    if (anchor.documentVersion != layout.documentVersion) return null
    val target = anchor.offset.byteOffset
    for (line in layout.visualLines) {
      val start = line.documentRange.start.byteOffset
      val end = line.documentRange.end.byteOffset
      val contains = when (anchor.affinity) {
        HitTestAffinity.BEFORE -> target in start..end
        HitTestAffinity.AFTER -> target in start..end
      }
      if (contains) return line.topPx - anchor.viewportTopPx
    }
    return null
  }
}
