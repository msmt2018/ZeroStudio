package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.model.DocumentId

/**
 * Resolves a bookmark only when both document identity and revision match the host's binding.
 * The layout contract currently carries revision but not DocumentId, so identity is supplied
 * by the document/session owner rather than inferred from layout geometry.
 *
 * At shared half-open row boundaries BEFORE affinity prefers the preceding row and AFTER
 * affinity prefers the following row. Viewport-edge anchors use a closed-boundary fallback.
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

    fun matches(start: Long, end: Long): Boolean = when (anchor.affinity) {
      HitTestAffinity.BEFORE -> target > start && target <= end
      HitTestAffinity.AFTER -> target >= start && target < end
    }

    layout.visualLines.firstOrNull { matches(it.documentRange.start.byteOffset, it.documentRange.end.byteOffset) }
      ?.let { return it.topPx - anchor.viewportTopPx }

    val edge = layout.visualLines.firstOrNull {
      target == it.documentRange.start.byteOffset || target == it.documentRange.end.byteOffset
    }
    return edge?.let { it.topPx - anchor.viewportTopPx }
  }
}
