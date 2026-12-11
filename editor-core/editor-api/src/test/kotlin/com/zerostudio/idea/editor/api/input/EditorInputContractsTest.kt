package com.zerostudio.idea.editor.api.input

import com.zerostudio.idea.editor.api.features.KeyModifier
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorInputContractsTest {

  @Test
  fun inputStateRetainsStableMultiCursorIdentities() {
    val primaryId = EditorCursorId("primary")
    val secondaryId = EditorCursorId("secondary")
    val cursors = EditorCursorSet(
      listOf(
        EditorCursor(primaryId, TextOffset(0), TextOffset(0)),
        EditorCursor(secondaryId, TextOffset(8), TextOffset(8)),
      ),
      primaryId,
    )

    val state = EditorInputState(cursor = cursors, hasFocus = true)

    assertEquals(2, state.cursor.size)
    assertEquals(primaryId, state.cursor.primary.id)
    assertEquals(secondaryId, state.cursor.cursors[1].id)
  }

  @Test
  fun acceptsValidImeCompositionAndUtf16Selection() {
    val state = ImeCompositionState(
      composingText = "a😀b",
      composingStart = TextOffset(12),
      composingEnd = TextOffset(18),
      selectionStartUtf16 = 1,
      selectionEndUtf16 = 3,
      isActive = true,
    )

    assertEquals(1, state.selectionStartUtf16)
    assertEquals(3, state.selectionEndUtf16)
  }

  @Test
  fun rejectsCompositionRangeWithoutText() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(
        composingStart = TextOffset(4),
        composingEnd = TextOffset(6),
        isActive = true,
      )
    }
  }

  @Test
  fun rejectsUnorderedCompositionRange() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(
        composingText = "x",
        composingStart = TextOffset(9),
        composingEnd = TextOffset(3),
        isActive = true,
      )
    }
  }

  @Test
  fun rejectsCompositionRangeWithIncorrectUtf8Length() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(
        composingText = "abc",
        composingStart = TextOffset(4),
        composingEnd = TextOffset(6),
        isActive = true,
      )
    }
  }

  @Test
  fun rejectsMalformedUtf16ComposingText() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(composingText = "\uD800", isActive = true)
    }
  }

  @Test
  fun rejectsImeSelectionOutsideComposingText() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(
        composingText = "abc",
        selectionStartUtf16 = 0,
        selectionEndUtf16 = 4,
        isActive = true,
      )
    }
  }

  @Test
  fun rejectsImeSelectionInsideSurrogatePair() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(
        composingText = "a😀b",
        selectionStartUtf16 = 2,
        selectionEndUtf16 = 3,
        isActive = true,
      )
    }
  }

  @Test
  fun rejectsNegativeDeleteLengthsAndImeSelection() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorInputEvent.DeleteSurroundingText(beforeLengthUtf16 = -1, afterLengthUtf16 = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorInputEvent.SetImeSelection(startUtf16 = -1, endUtf16 = 0)
    }
  }

  @Test
  fun rejectsNonFinitePointerCoordinates() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorInputEvent.PointerMove(
        pointerId = 1L,
        xPx = Float.NaN,
        yPx = 0f,
        kind = PointerKind.TOUCH,
      )
    }
  }

  @Test
  fun rejectsNegativePointerIdentity() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorInputEvent.PointerDown(
        pointerId = -1L,
        xPx = 0f,
        yPx = 0f,
        kind = PointerKind.TOUCH,
      )
    }
  }

  @Test
  fun rejectsInactiveCompositionWithRetainedText() {
    assertThrows(IllegalArgumentException::class.java) {
      ImeCompositionState(composingText = "stale", isActive = false)
    }
  }

  @Test
  fun rejectsNegativeKeyRepeatCount() {
    assertThrows(IllegalArgumentException::class.java) {
      KeyStroke(keyCode = 29, repeatCount = -1)
    }
  }

  @Test
  fun keyStrokeSnapshotsCallerModifierSet() {
    val source = linkedSetOf(KeyModifier.CTRL)
    val stroke = KeyStroke(keyCode = 29, modifiers = source)

    source += KeyModifier.SHIFT

    assertEquals(setOf(KeyModifier.CTRL), stroke.modifiers)
  }

  @Test
  fun keyStrokeModifierSetCannotBeMutatedThroughReadOnlyView() {
    val stroke = KeyStroke(
      keyCode = 29,
      modifiers = setOf(KeyModifier.CTRL, KeyModifier.ALT),
    )

    assertThrows(UnsupportedOperationException::class.java) {
      (stroke.modifiers as MutableSet<KeyModifier>).clear()
    }
    assertEquals(setOf(KeyModifier.CTRL, KeyModifier.ALT), stroke.modifiers)
  }

  @Test
  fun keyStrokeRetainsValueCopyAndDestructuringSemantics() {
    val stroke = KeyStroke(keyCode = 29, scanCode = 7, modifiers = setOf(KeyModifier.CTRL))
    val (keyCode, scanCode, modifiers, action, repeatCount) = stroke

    assertEquals(29, keyCode)
    assertEquals(7, scanCode)
    assertEquals(setOf(KeyModifier.CTRL), modifiers)
    assertEquals(KeyAction.DOWN, action)
    assertEquals(0, repeatCount)
    assertEquals(stroke, stroke.copy())
    assertEquals(KeyAction.UP, stroke.copy(action = KeyAction.UP).action)
  }
}
