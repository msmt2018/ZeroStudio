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

class ScrollAnchorResolverTest {
  private val layout = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(2),
    visibleRange = TextRange(TextOffset(0), TextOffset(20)),
    visualLines = listOf(
      VisualLineLayout(0, 0, TextRange(TextOffset(0), TextOffset(10)), 10f, 20f, 18f),
      VisualLineLayout(1, 0, TextRange(TextOffset(10), TextOffset(20)), 20f, 30f, 28f),
    ),
    contentWidthPx = 40f,
    contentHeightPx = 30f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  @Test fun resolvesAnchorToViewportRelativeLayoutPosition() {
    val anchor = ScrollAnchor(DocumentId("doc"), DocumentVersion(2), TextOffset(5), 3f)
    assertEquals(7f, ScrollAnchorResolver().resolve(anchor, DocumentId("doc"), layout)!!, 0f)
  }

  @Test fun rejectsStaleLayoutVersion() {
    val anchor = ScrollAnchor(DocumentId("doc"), DocumentVersion(1), TextOffset(5), 3f)
    assertNull(ScrollAnchorResolver().resolve(anchor, DocumentId("doc"), layout))
  }

  @Test fun affinityIsRetainedAsBookmarkMetadata() {
    val anchor = ScrollAnchor(DocumentId("doc"), DocumentVersion(2), TextOffset(10), 0f, HitTestAffinity.AFTER)
    assertEquals(HitTestAffinity.AFTER, anchor.affinity)
  }
}
