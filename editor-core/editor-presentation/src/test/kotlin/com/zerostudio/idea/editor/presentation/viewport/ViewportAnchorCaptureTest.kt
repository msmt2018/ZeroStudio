package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewportAnchorCaptureTest {
  private fun layout(rows: List<VisualLineLayout>) = EditorLayoutSnapshot(
    DocumentVersion(8), TextRange(TextOffset(0), TextOffset(40)), rows, 100f, 40f, false, false)

  @Test fun capturesRowCrossingViewportTopWithRevisionAndIdentity() {
    val snapshot = layout(listOf(
      VisualLineLayout(4, 0, TextRange(TextOffset(10), TextOffset(20)), 10f, 20f, 18f),
      VisualLineLayout(5, 0, TextRange(TextOffset(20), TextOffset(30)), 20f, 30f, 28f)))
    val anchor = ViewportAnchorCapture().capture(DocumentId("doc"), snapshot, 15f)!!
    assertEquals(TextOffset(10), anchor.offset)
    assertEquals(-5f, anchor.viewportTopPx, 0f)
    assertEquals(DocumentVersion(8), anchor.documentVersion)
    assertEquals(HitTestAffinity.AFTER, anchor.affinity)
  }

  @Test fun emptyLayoutHasNoAnchor() {
    assertNull(ViewportAnchorCapture().capture(DocumentId("doc"), layout(emptyList()), 0f))
  }
}
