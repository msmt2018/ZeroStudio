package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset

/**
 * Stable viewport bookmark bound to a document revision.
 *
 * [viewportTopPx] is the anchor's vertical position relative to the viewport's top edge.
 * The byte offset is canonical UTF-8 and must not be converted to UTF-16 without the
 * version-bound document coordinate bridge.
 */
data class ScrollAnchor(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val offset: TextOffset,
  val viewportTopPx: Float,
  val affinity: HitTestAffinity = HitTestAffinity.BEFORE,
) {
  init {
    require(viewportTopPx.isFinite())
  }
}
