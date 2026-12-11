package com.zerostudio.idea.editor.api.model

import com.zerostudio.idea.editor.api.engine.EngineCapabilities
import com.zerostudio.idea.editor.api.engine.EngineFeature
import org.junit.Assert.assertEquals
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

  @Test
  fun legacyCursorStateDefensivelyCopiesAndProtectsSelections() {
    val source = mutableListOf(
      EditorSelection(TextOffset(1), TextOffset(1)),
      EditorSelection(TextOffset(4), TextOffset(8)),
    )
    val state = EditorCursorState(source, primarySelectionIndex = 1)

    source.clear()

    assertEquals(2, state.selections.size)
    assertEquals(EditorSelection(TextOffset(4), TextOffset(8)), state.primary)
    assertThrows(UnsupportedOperationException::class.java) {
      (state.selections as MutableList).clear()
    }
  }

  @Test
  fun legacyCursorStateCopyPreservesValueSemanticsAndSnapshotsInput() {
    val original = EditorCursorState(
      listOf(EditorSelection(TextOffset(1), TextOffset(1))),
    )
    val replacement = mutableListOf(EditorSelection(TextOffset(3), TextOffset(6)))
    val copy = original.copy(selections = replacement, primarySelectionIndex = 0)

    replacement.clear()

    assertEquals(1, copy.selections.size)
    assertEquals(EditorSelection(TextOffset(3), TextOffset(6)), copy.primary)
    assertEquals(
      EditorCursorState(listOf(EditorSelection(TextOffset(3), TextOffset(6)))),
      copy,
    )
  }
}
