package com.zerostudio.idea.editor.presentation.rendering

import org.junit.Assert.*
import org.junit.Test

class EditorRowCacheTest {
  @Test fun styleInvalidationKeepsOldRecordingUntilRestyle() {
    val cache = cache()
    val entry = cache.entryFor(20L, 20L..24L)
    assertEquals(EditorRowCache.Action.RECORD, cache.actionFor(entry, false))
    cache.recorded(entry, true)
    cache.invalidateStyles(20L, 20L)
    assertEquals(EditorRowCache.State.STALE_STYLES, entry.state)
    assertEquals(EditorRowCache.Action.RESTYLE, cache.actionFor(entry, true))
    assertEquals(EditorRowCache.State.STALE_STYLES, entry.state)
    cache.recorded(entry, true)
    assertEquals(EditorRowCache.State.CURRENT, entry.state)
  }

  @Test fun editedStyledRowsAreUrgentAndCannotBeRecordedPlainly() {
    val cache = cache()
    val entry = cache.entryFor(5L, 5L..8L)
    cache.recorded(entry, true)
    cache.invalidateText(5L, 5L)
    assertEquals(EditorRowCache.State.STALE_TEXT, entry.state)
    assertEquals(EditorRowCache.Action.RECORD_STYLED, cache.actionFor(entry, true))
    assertThrows(IllegalArgumentException::class.java) { cache.recorded(entry, styled = false) }
  }

  @Test fun styleOnlyInvalidationCannotDropExistingStyledRecording() {
    val cache = cache()
    val entry = cache.entryFor(2L, 2L..4L)
    cache.recorded(entry, styled = true)
    cache.invalidateStyles(2L, 2L)
    assertEquals(EditorRowCache.Action.RESTYLE, cache.actionFor(entry, hasRecording = true))
    assertThrows(IllegalArgumentException::class.java) { cache.recorded(entry, styled = false) }
    assertEquals(EditorRowCache.State.STALE_STYLES, entry.state)
  }

  @Test fun newlyExposedRowsInEditUrgencyWindowAreRecordedStyled() {
    val cache = cache()
    cache.invalidateText(10L, 12L)
    val entry = cache.entryFor(11L, 10L..12L)
    assertEquals(EditorRowCache.Action.RECORD_STYLED, cache.actionFor(entry, false))
    cache.endFrame()
    val later = cache.entryFor(13L, 10L..13L)
    assertEquals(EditorRowCache.Action.RECORD, cache.actionFor(later, false))
  }

  @Test fun insertionMovesUnchangedRecordingsAndInvalidatesOnlyEditedRows() {
    val cache = cache()
    val before = cache.entryFor(5L, 5L..8L)
    val edited = cache.entryFor(6L, 5L..8L)
    val below = cache.entryFor(7L, 5L..8L)
    cache.recorded(before, true)
    cache.recorded(edited, true)
    cache.recorded(below, true)
    cache.onEdited(6L, 6L, 7L)
    assertSame(before, cache.peek(5L))
    assertEquals(EditorRowCache.State.STALE_TEXT, edited.state)
    assertSame(below, cache.peek(8L))
    assertEquals(8L, below.row)
    val inserted = cache.entryFor(7L, 6L..8L)
    assertNotSame(edited, inserted)
    assertEquals(EditorRowCache.Action.RECORD_STYLED, cache.actionFor(inserted, false))
  }

  @Test fun deletionReleasesRemovedRecordingAndMovesFollowingRowUp() {
    val cache = cache()
    val before = cache.entryFor(10L, 10L..13L)
    val removed = cache.entryFor(11L, 10L..13L)
    val below = cache.entryFor(12L, 10L..13L)
    cache.recorded(before, true)
    cache.recorded(removed, true)
    cache.recorded(below, true)
    cache.onEdited(11L, 11L, 10L)
    assertEquals(EditorRowCache.State.CURRENT, before.state)
    assertEquals(null, removed.row)
    assertSame(below, cache.peek(11L))
    assertEquals(11L, below.row)
    assertEquals(EditorRowCache.State.CURRENT, below.state)
  }

  @Test fun farthestOffscreenRecordingIsReused() {
    var created = 0
    val cache = EditorRowCache(capacity = { 3 }, create = { ++created })
    val first = cache.entryFor(0L, 0L..2L)
    cache.entryFor(1L, 1L..2L)
    cache.entryFor(2L, 1L..2L)
    val reused = cache.entryFor(3L, 1L..3L)
    assertSame(first, reused)
    assertEquals(3L, reused.row)
    assertEquals(3, created)
    assertEquals(3, cache.assignedRowCount)
  }

  @Test fun foreignEntriesAreRejectedAndClearReturnsAllHandles() {
    val first = cache()
    val second = cache()
    val entry = first.entryFor(1L, 1L..2L)
    assertThrows(IllegalArgumentException::class.java) { second.actionFor(entry, false) }
    assertEquals(listOf(entry.node), first.clear())
    assertTrue(first.isEmpty)
    assertFalse(second.isEmpty)
  }

  @Test fun viewportAndCapacityBoundsAreEnforced() {
    val cache = cache()
    assertThrows(IllegalArgumentException::class.java) {
      cache.entryFor(0L, 0L..EditorRowCache.MAX_VISIBLE_ROWS)
    }
    val invalid = EditorRowCache(capacity = { 0 }, create = { Any() })
    assertThrows(IllegalArgumentException::class.java) { invalid.entryFor(0L, 0L..0L) }
  }


  @Test fun sparePoolIsBoundedAndExcessHandlesAreReleased() {
    val released = ArrayList<Int>()
    var next = 0
    val cache = EditorRowCache(
      capacity = { 2 },
      create = { ++next },
      release = { released.add(it) },
    )
    cache.entryFor(0L, 0L..2L)
    cache.entryFor(1L, 0L..2L)
    cache.entryFor(2L, 0L..2L)

    cache.onEdited(firstRow = 0L, lastRowBefore = 2L, lastRowAfter = -1L)

    assertEquals(0, cache.assignedRowCount)
    assertEquals(2, cache.size)
    assertEquals(1, released.size)
    assertTrue(released.single() in 1..3)
  }

  @Test fun allRowsUrgencySentinelSurvivesPositiveLineDelta() {
    val cache = cache()
    val edited = cache.entryFor(5L, 5L..8L)
    val shifted = cache.entryFor(6L, 5L..8L)
    cache.recorded(edited, styled = true)
    cache.recorded(shifted, styled = true)
    cache.invalidateAllText()

    cache.onEdited(firstRow = 5L, lastRowBefore = 5L, lastRowAfter = 6L)

    assertEquals(EditorRowCache.State.STALE_TEXT, edited.state)
    assertEquals(7L, shifted.row)
    val inserted = cache.entryFor(6L, 5L..8L)
    assertEquals(EditorRowCache.Action.RECORD_STYLED, cache.actionFor(inserted, false))
  }

  @Test fun editOverflowIsPreflightedBeforeAnyCachedStateChanges() {
    val cache = cache()
    val first = cache.entryFor(Long.MAX_VALUE - 1L, (Long.MAX_VALUE - 1L)..Long.MAX_VALUE)
    val second = cache.entryFor(Long.MAX_VALUE, (Long.MAX_VALUE - 1L)..Long.MAX_VALUE)
    cache.recorded(first, styled = true)
    cache.recorded(second, styled = true)

    assertThrows(ArithmeticException::class.java) {
      cache.onEdited(
        firstRow = Long.MAX_VALUE - 1L,
        lastRowBefore = Long.MAX_VALUE - 1L,
        lastRowAfter = Long.MAX_VALUE,
      )
    }

    assertEquals(EditorRowCache.State.CURRENT, first.state)
    assertEquals(EditorRowCache.State.CURRENT, second.state)
    assertSame(first, cache.peek(Long.MAX_VALUE - 1L))
    assertSame(second, cache.peek(Long.MAX_VALUE))
  }

  @Test fun longLogicalRowsAreNotTruncatedToIntAndOverflowDoesNotPartiallyShift() {
    val cache = cache()
    val largeRow = 3_000_000_000L
    val entry = cache.entryFor(largeRow, largeRow..(largeRow + 2L))
    assertEquals(largeRow, entry.row)

    val edge = cache.entryFor(Long.MAX_VALUE, (Long.MAX_VALUE - 1L)..Long.MAX_VALUE)
    assertThrows(ArithmeticException::class.java) {
      cache.onEdited(Long.MAX_VALUE, Long.MAX_VALUE - 1L, Long.MAX_VALUE)
    }
    assertSame(edge, cache.peek(Long.MAX_VALUE))
    assertEquals(largeRow, cache.peek(largeRow)?.row)
  }

  private fun cache() = EditorRowCache(capacity = { 8 }, create = { Any() })
}
