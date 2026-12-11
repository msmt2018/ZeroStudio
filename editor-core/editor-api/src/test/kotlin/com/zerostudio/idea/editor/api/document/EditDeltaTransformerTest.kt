package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextAnchorAffinity
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EditDeltaTransformerTest {
  @Test
  fun transformsOffsetsAcrossMultipleSimultaneousEdits() {
    val transformer = EditDeltaTransformer(
      listOf(
        TextEdit(TextRange(TextOffset(2), TextOffset(4)), "😀"),
        TextEdit(TextRange(TextOffset(8), TextOffset(8)), "abc"),
      ),
    )
    assertEquals(TextOffset(0), transformer.map(TextOffset(0)))
    assertEquals(TextOffset(8), transformer.map(TextOffset(6)))
    assertEquals(TextOffset(13), transformer.map(TextOffset(8)))
    assertEquals(TextOffset(16), transformer.map(TextOffset(11)))
  }

  @Test
  fun insertionStickinessMapsEndpointBeforeOrAfterInsertedPayload() {
    val transformer = EditDeltaTransformer(
      listOf(TextEdit(TextRange(TextOffset(5), TextOffset(5)), "é")),
    )
    assertEquals(TextOffset(5), transformer.map(TextOffset(5), TextAnchorAffinity.BEFORE_INSERTION))
    assertEquals(TextOffset(7), transformer.map(TextOffset(5), TextAnchorAffinity.AFTER_INSERTION))
    assertEquals(TextOffset(9), transformer.map(TextOffset(7)))
  }

  @Test
  fun mapRangeDefaultsIncludeInsertionsAtBothSelectionBoundaries() {
    val transformer = EditDeltaTransformer(
      listOf(
        TextEdit(TextRange(TextOffset(5), TextOffset(5)), "é"),
        TextEdit(TextRange(TextOffset(8), TextOffset(8)), "xy"),
      ),
    )

    assertEquals(
      TextRange(TextOffset(5), TextOffset(12)),
      transformer.mapRange(TextRange(TextOffset(5), TextOffset(8))),
    )
  }

  @Test
  fun mapRangeAllowsBoundaryInsertionsToRemainOutsideSelection() {
    val transformer = EditDeltaTransformer(
      listOf(TextEdit(TextRange(TextOffset(5), TextOffset(5)), "abc")),
    )

    assertEquals(
      TextRange(TextOffset(8), TextOffset(10)),
      transformer.mapRange(
        TextRange(TextOffset(5), TextOffset(7)),
        startAffinity = TextAnchorAffinity.AFTER_INSERTION,
        endAffinity = TextAnchorAffinity.BEFORE_INSERTION,
      ),
    )
  }

  @Test
  fun replacementInteriorCollapsesByAffinityAndEndMapsToReplacementEnd() {
    val transformer = EditDeltaTransformer(
      listOf(TextEdit(TextRange(TextOffset(3), TextOffset(9)), "x")),
    )
    assertEquals(TextOffset(3), transformer.map(TextOffset(6), TextAnchorAffinity.BEFORE_INSERTION))
    assertEquals(TextOffset(4), transformer.map(TextOffset(6), TextAnchorAffinity.AFTER_INSERTION))
    assertEquals(TextOffset(4), transformer.map(TextOffset(9)))
  }

  @Test
  fun transformsCursorSetPreservingIdentityAndSelectionDirection() {
    val cursor = EditorCursor(
      id = EditorCursorId("primary"),
      anchor = TextOffset(10),
      active = TextOffset(2),
      anchorAffinity = TextAnchorAffinity.BEFORE_INSERTION,
      activeAffinity = TextAnchorAffinity.AFTER_INSERTION,
    )
    val set = EditorCursorSet(listOf(cursor), cursor.id)
    val transformer = EditDeltaTransformer(
      listOf(TextEdit(TextRange(TextOffset(4), TextOffset(6)), "abc")),
    )
    val transformed = transformer.transform(set).primary
    assertEquals(cursor.id, transformed.id)
    assertEquals(TextOffset(11), transformed.anchor)
    assertEquals(TextOffset(2), transformed.active)
    assertEquals(true, transformed.isReversed)
  }

  @Test
  fun rejectsOverlappingAndAmbiguousSameStartEdits() {
    assertThrows(IllegalArgumentException::class.java) {
      EditDeltaTransformer(listOf(
        TextEdit(TextRange(TextOffset(1), TextOffset(4)), "a"),
        TextEdit(TextRange(TextOffset(3), TextOffset(5)), "b"),
      ))
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditDeltaTransformer(listOf(
        TextEdit(TextRange(TextOffset(2), TextOffset(2)), "a"),
        TextEdit(TextRange(TextOffset(2), TextOffset(2)), "b"),
      ))
    }
  }

  @Test
  fun rejectsMalformedUnicodeReplacementText() {
    assertThrows(IllegalArgumentException::class.java) {
      EditDeltaTransformer(listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), "\uD800")))
    }
  }
}
