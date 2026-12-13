package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportScrollBoundsTest {
  @Test fun derivesMaximumOffsetsFromMeasuredContentAndViewport() {
    val layout = EditorLayoutSnapshot(DocumentVersion(1), TextRange(TextOffset(0), TextOffset(1)),
      emptyList(), 900f, 1400f, false, false)
    assertEquals(ViewportScrollBounds(500f, 800f), ViewportScrollBounds.from(layout, 400f, 600f))
  }

  @Test fun contentSmallerThanViewportHasNoScrollRange() {
    val layout = EditorLayoutSnapshot(DocumentVersion(1), TextRange(TextOffset(0), TextOffset(0)),
      emptyList(), 100f, 200f, false, false)
    assertEquals(ViewportScrollBounds(0f, 0f), ViewportScrollBounds.from(layout, 400f, 600f))
  }

  @Test fun clampsBothAxesToMeasuredBounds() {
    val bounds = ViewportScrollBounds(20f, 30f)
    assertEquals(20f, bounds.clampHorizontal(100f), 0f)
    assertEquals(0f, bounds.clampVertical(-10f), 0f)
  }
}
