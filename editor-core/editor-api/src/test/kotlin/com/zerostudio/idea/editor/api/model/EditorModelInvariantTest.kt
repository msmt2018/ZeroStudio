package com.zerostudio.idea.editor.api.model

import com.zerostudio.idea.editor.api.engine.EngineCapabilities
import com.zerostudio.idea.editor.api.engine.EngineFeature
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorModelInvariantTest {
  @Test
  fun rejectsMultiplePrimarySelections() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorCursorState(
        listOf(
          EditorSelection(TextOffset(0), TextOffset(0), isPrimary = true),
          EditorSelection(TextOffset(2), TextOffset(2), isPrimary = true),
        ),
      )
    }
  }

  @Test
  fun rejectsContradictoryEngineCapabilities() {
    assertThrows(IllegalArgumentException::class.java) {
      EngineCapabilities(
        supported = setOf(EngineFeature.LSP),
        experimental = setOf(EngineFeature.LSP),
      )
    }
  }
}
