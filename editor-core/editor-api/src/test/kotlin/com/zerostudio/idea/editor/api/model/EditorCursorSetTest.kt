package com.zerostudio.idea.editor.api.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorCursorSetTest {
  private fun cursor(
    id: String,
    anchor: Long,
    active: Long = anchor,
  ) = EditorCursor(
    id = EditorCursorId(id),
    anchor = TextOffset(anchor),
    active = TextOffset(active),
  )

  @Test
  fun singleCursorIsTheDefaultAndPrimaryIdentityIsExplicit() {
    val set = EditorCursorSet.single(TextOffset(42))
    assertEquals(1, set.size)
    assertFalse(set.isMultiCursor)
    assertEquals(EditorCursorId("primary"), set.primaryCursorId)
    assertEquals(TextOffset(42), set.primary.caret)
  }

  @Test
  fun supportsMultipleIndependentCursorsAndStableIdentity() {
    val primary = cursor("primary", 8)
    val secondary = cursor("secondary", 2)
    val set = EditorCursorSet(listOf(primary, secondary), primary.id)

    assertTrue(set.isMultiCursor)
    assertEquals(primary, set.primary)
    assertEquals(secondary, set[secondary.id])
    assertEquals(listOf(primary, secondary), set.cursors)
  }

  @Test
  fun rejectsEmptySetsDuplicateIdsAndMissingPrimary() {
    assertThrows(IllegalArgumentException::class.java) {
      EditorCursorSet(emptyList(), EditorCursorId("primary"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorCursorSet(listOf(cursor("same", 1), cursor("same", 2)), EditorCursorId("same"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorCursorSet(listOf(cursor("one", 1)), EditorCursorId("missing"))
    }
  }

  @Test
  fun addingRemovingAndRetainingCursorsPreservesPrimaryInvariant() {
    val primary = cursor("primary", 10)
    val set = EditorCursorSet(listOf(primary), primary.id)
      .add(cursor("secondary", 20))
      .add(cursor("third", 30), makePrimary = true)

    assertEquals(EditorCursorId("third"), set.primaryCursorId)
    assertEquals(3, set.size)

    val withoutPrimary = set.remove(EditorCursorId("third"))
    assertEquals(EditorCursorId("primary"), withoutPrimary.primaryCursorId)
    assertEquals(2, withoutPrimary.size)
    assertEquals(1, withoutPrimary.retainPrimary().size)
  }

  @Test
  fun primaryCursorOwnsMergedOverlappingEditRangeAndRetainsDirection() {
    val first = cursor("first", 2, 8)
    val primary = cursor("primary", 12, 4)
    val third = cursor("third", 6, 10)
    val set = EditorCursorSet(listOf(first, primary, third), primary.id)

    val merged = set.coalescedForEditing()
    assertEquals(1, merged.size)
    assertEquals(primary.id, merged.primaryCursorId)
    assertEquals(TextOffset(12), merged.primary.anchor)
    assertEquals(TextOffset(2), merged.primary.active)
    assertTrue(merged.primary.isReversed)
  }

  @Test
  fun duplicateCaretsCoalesceButAdjacentSelectionsRemainDistinct() {
    val first = cursor("first", 5)
    val primary = cursor("primary", 5)
    val adjacent = cursor("adjacent", 5, 9)
    val next = cursor("next", 9, 12)
    val set = EditorCursorSet(listOf(first, primary, adjacent, next), primary.id)

    val coalesced = set.coalescedForEditing()
    assertEquals(2, coalesced.size)
    assertEquals(primary.id, coalesced.primaryCursorId)
    assertEquals(TextRange(TextOffset(5), TextOffset(9)), coalesced.cursors[0].range)
    assertEquals(TextRange(TextOffset(9), TextOffset(12)), coalesced.cursors[1].range)
  }

  @Test
  fun documentEditMappingPreservesCursorIdentityAndSelectionDirection() {
    val primary = cursor("primary", 12, 4)
    val secondary = cursor("secondary", 20)
    val original = EditorCursorSet(listOf(primary, secondary), primary.id)

    val mapped = original.mapOffsets { TextOffset(it.byteOffset + 3L) }
    assertEquals(primary.id, mapped.primaryCursorId)
    assertEquals(TextOffset(15), mapped.primary.anchor)
    assertEquals(TextOffset(7), mapped.primary.active)
    assertTrue(mapped.primary.isReversed)
    assertEquals(secondary.id, mapped.cursors[1].id)
  }

  @Test
  fun insertionAtEndpointUsesIndependentBeforeAfterAffinity() {
    val primary = EditorCursor(
      id = EditorCursorId("primary"),
      anchor = TextOffset(10),
      active = TextOffset(10),
      anchorAffinity = TextAnchorAffinity.BEFORE_INSERTION,
      activeAffinity = TextAnchorAffinity.AFTER_INSERTION,
    )
    val set = EditorCursorSet(listOf(primary), primary.id)

    val transformed = set.transformOffsets { offset, affinity ->
      if (affinity == TextAnchorAffinity.AFTER_INSERTION) {
        TextOffset(offset.byteOffset + 4L)
      } else {
        offset
      }
    }

    assertEquals(TextOffset(10), transformed.primary.anchor)
    assertEquals(TextOffset(14), transformed.primary.active)
  }

  @Test
  fun returnedCursorListIsDefensivelyUnmodifiable() {
    val source = mutableListOf(cursor("primary", 1))
    val set = EditorCursorSet(source, EditorCursorId("primary"))
    source += cursor("secondary", 2)

    assertEquals(1, set.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (set.cursors as MutableList).clear()
    }
  }

  @Test
  fun legacyCursorStateCanBeBridgedWithoutLosingPrimarySelection() {
    val legacy = EditorCursorState(
      selections = listOf(
        EditorSelection(TextOffset(1), TextOffset(1)),
        EditorSelection(TextOffset(4), TextOffset(8)),
      ),
      primarySelectionIndex = 1,
    )

    val migrated = EditorCursorSet.fromLegacy(legacy)
    assertEquals(2, migrated.size)
    assertEquals(EditorCursorId("legacy-1"), migrated.primaryCursorId)
    assertEquals(TextOffset(4), migrated.primary.anchor)
    assertEquals(TextOffset(8), migrated.primary.active)
  }
}
