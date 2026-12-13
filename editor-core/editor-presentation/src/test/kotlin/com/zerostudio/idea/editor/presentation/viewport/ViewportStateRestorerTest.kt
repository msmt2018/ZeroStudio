package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.EditorViewportState
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportStateRestorerTest {
  @Test fun preservesGlobalVisualRowIndicesWithoutAnAuthoritativeDocumentIndex() {
    val saved = EditorViewportState(120_000, 120_008, 34f, 56f)
    assertEquals(saved, ViewportStateRestorer().restore(saved))
  }

  @Test fun clampsOnlyWhenCallerSuppliesAnAuthoritativeMaximum() {
    val saved = EditorViewportState(120_000, 120_008, 34f, 56f)
    assertEquals(EditorViewportState(999, 999, 34f, 56f), ViewportStateRestorer().restore(saved, 999))
  }

  @Test fun rejectsNegativeGlobalVisualRowMaximum() {
    try {
      ViewportStateRestorer().restore(EditorViewportState(), -1)
      throw AssertionError("Expected negative visual-row maximum to be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
