package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportScrollStateControllerTest {
  @Test fun updatesAndSnapshotsImmutableViewportState() {
    val controller = ViewportScrollStateController()
    val updated = controller.update(4, 8, 12f, 24f)
    assertEquals(EditorViewportState(4, 8, 12f, 24f), updated)
    assertEquals(updated, controller.snapshot())
  }

  @Test fun scrollDeltasClampAtOrigin() {
    val controller = ViewportScrollStateController(EditorViewportState(0, 0, 3f, 4f))
    assertEquals(EditorViewportState(0, 0, 0f, 0f), controller.scrollBy(-9f, -12f))
  }

  @Test fun resetClearsCoordinatesAndRows() {
    val controller = ViewportScrollStateController(EditorViewportState(2, 5, 6f, 7f))
    assertEquals(EditorViewportState(), controller.reset())
    assertEquals(EditorViewportState(), controller.snapshot())
  }
}
