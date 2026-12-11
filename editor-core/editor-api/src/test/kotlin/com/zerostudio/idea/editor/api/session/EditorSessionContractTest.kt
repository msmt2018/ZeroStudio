package com.zerostudio.idea.editor.api.session

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorViewportState
import com.zerostudio.idea.editor.api.model.TextOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.Assert.assertThrows

class EditorSessionContractTest {

  @Test
  fun defaultConfigurationIsValidAndStable() {
    val configuration = EditorConfiguration()

    assertEquals(4, configuration.tabWidth)
    assertEquals(14f, configuration.fontSizeSp)
    assertEquals(1f, configuration.lineHeightMultiplier)
    assertEquals(1f, configuration.lineSpacingMultiplier)
  }

  @Test
  fun configurationRejectsNonPositiveTabWidth() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorConfiguration(tabWidth = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorConfiguration(tabWidth = -1)
    }
  }

  @Test
  fun configurationRequiresFinitePositiveFontSize() {
    listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach { value ->
      assertThrows(IllegalArgumentException::class.java) {
        EditorConfiguration(fontSizeSp = value)
      }
    }
    assertEquals(Float.MAX_VALUE, EditorConfiguration(fontSizeSp = Float.MAX_VALUE).fontSizeSp)
  }

  @Test
  fun configurationRequiresFinitePositiveLineHeightAndSpacing() {
    val invalid = listOf(0f, -0.5f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
    invalid.forEach { value ->
      assertThrows(IllegalArgumentException::class.java) {
        EditorConfiguration(lineHeightMultiplier = value)
      }
      assertThrows(IllegalArgumentException::class.java) {
        EditorConfiguration(lineSpacingMultiplier = value)
      }
    }
    assertEquals(
      Float.MAX_VALUE,
      EditorConfiguration(
        lineHeightMultiplier = Float.MAX_VALUE,
        lineSpacingMultiplier = Float.MAX_VALUE,
      ).lineHeightMultiplier,
    )
  }

  @Test
  fun stateValueContainsOneVersionForCursorAndViewportCoordinates() {
    val cursorSet = EditorCursorSet.single(
      offset = TextOffset(128L),
      id = EditorCursorId("primary-caret"),
    )
    val viewport = EditorViewportState(
      firstVisibleVisualLine = 10L,
      lastVisibleVisualLine = 24L,
      horizontalScrollPx = 12.5f,
      verticalScrollPx = 240.0f,
    )
    val state = EditorState(
      documentVersion = DocumentVersion(7L),
      cursor = cursorSet,
      viewport = viewport,
    )

    assertEquals(DocumentVersion(7L), state.documentVersion)
    assertEquals(TextOffset(128L), state.cursor.primary.caret)
    assertEquals(viewport, state.viewport)
    assertEquals(state, state.copy())
    assertNotEquals(state, state.copy(documentVersion = DocumentVersion(8L)))
  }

  @Test
  fun stateCopyDoesNotAliasMutableCallerCollections() {
    val source = mutableListOf(
      com.zerostudio.idea.editor.api.model.EditorCursor(
        id = EditorCursorId("primary"),
        anchor = TextOffset(4L),
        active = TextOffset(4L),
      ),
    )
    val cursors = EditorCursorSet(source, EditorCursorId("primary"))
    val state = EditorState(
      documentVersion = DocumentVersion(1L),
      cursor = cursors,
    )

    source.clear()

    assertEquals(1, state.cursor.size)
    assertEquals(TextOffset(4L), state.cursor.primary.caret)
  }
}
