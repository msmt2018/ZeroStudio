package com.zerostudio.idea.editor.api.model

import com.zerostudio.idea.editor.api.engine.EngineCapabilities
import com.zerostudio.idea.editor.api.engine.EngineFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test

@Suppress("DEPRECATION")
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
  fun legacyCursorStateTakesAnImmutableSnapshotOfSelections() {
    val source = mutableListOf(EditorSelection(TextOffset(1), TextOffset(2), isPrimary = true))
    val state = EditorCursorState(source)

    source += EditorSelection(TextOffset(3), TextOffset(4))
    assertEquals(1, state.selections.size)
    assertEquals(TextOffset(1), state.primary.anchor)
    assertNotSame(source, state.selections)
    assertThrows(UnsupportedOperationException::class.java) {
      (state.selections as MutableList<EditorSelection>).add(
        EditorSelection(TextOffset(5), TextOffset(6)),
      )
    }
  }

  @Test
  fun legacyCursorStateRetainsDataClassValueSemantics() {
    val selections = listOf(EditorSelection(TextOffset(1), TextOffset(2), isPrimary = true))
    val state = EditorCursorState(selections)

    assertEquals(state, state.copy())
    assertEquals(state.hashCode(), state.copy().hashCode())
    assertEquals(selections, state.component1())
    assertEquals(0, state.component2())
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
