package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportScrollControllerTest {
  @Test fun absoluteAndRelativeScrollAreClampedToLatestBounds() {
    val controller = ViewportScrollController(
      ViewportScrollStateController(EditorViewportState(3, 7, 10f, 20f)), ViewportScrollBounds(100f, 200f))
    assertEquals(EditorViewportState(3, 7, 100f, 200f), controller.scrollTo(500f, 900f))
    assertEquals(EditorViewportState(3, 7, 0f, 0f), controller.scrollBy(-1000f, -1000f))
  }

  @Test fun shrinkingContentImmediatelyClampsExistingPosition() {
    val controller = ViewportScrollController(
      ViewportScrollStateController(EditorViewportState(0, 2, 90f, 180f)), ViewportScrollBounds(100f, 200f))
    assertEquals(EditorViewportState(0, 2, 12f, 18f), controller.updateBounds(ViewportScrollBounds(12f, 18f)))
  }
}
