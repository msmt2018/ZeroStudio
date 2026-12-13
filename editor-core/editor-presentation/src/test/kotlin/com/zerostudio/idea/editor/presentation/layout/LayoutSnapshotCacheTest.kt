package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutSnapshotCacheTest {
  @Test
  fun cacheHitsOnlyForExactVersionRangeAndConstraints() {
    val cache = LayoutSnapshotCache()
    val constraints = constraints()
    val source = snapshot(version = 3)

    assertTrue(cache.put(source, constraints))
    assertSame(cache.get(DocumentVersion(3), range(0, 100), constraints), cache.get(
      DocumentVersion(3), range(0, 100), constraints,
    ))
    assertNull(cache.get(DocumentVersion(4), range(0, 100), constraints))
    assertNull(cache.get(DocumentVersion(3), range(0, 101), constraints))
    assertNull(cache.get(DocumentVersion(3), range(0, 100), constraints.copy(widthPx = 640f)))
    assertEquals(1L, cache.statistics().hits)
    assertEquals(3L, cache.statistics().misses)
  }

  @Test
  fun storedSnapshotDoesNotAliasMutableInputCollections() {
    val cache = LayoutSnapshotCache()
    val runs = mutableListOf(TextRunLayout(range(0, 10), 0f, 10f, 12f))
    val caretStops = mutableListOf(caretStop(5))
    val rows = mutableListOf(row(runs = runs, caretStops = caretStops))
    val source = snapshot(rows = rows)

    cache.put(source, constraints())
    rows.clear()
    runs.clear()
    caretStops.clear()

    val stored = cache.get(DocumentVersion(1), range(0, 100), constraints())!!
    assertEquals(1, stored.visualLines.size)
    assertEquals(1, stored.visualLines.single().runs.size)
    assertEquals(1, stored.visualLines.single().caretStops.size)
  }

  @Test
  fun lruEvictsByEntryAndAggregateVisualLineBudget() {
    val byEntry = LayoutSnapshotCache(maxEntries = 2, maxVisualLines = 10)
    byEntry.put(snapshot(version = 1), constraints())
    byEntry.put(snapshot(version = 2), constraints())
    byEntry.get(DocumentVersion(1), range(0, 100), constraints())
    byEntry.put(snapshot(version = 3), constraints())
    assertNull(byEntry.get(DocumentVersion(2), range(0, 100), constraints()))
    assertEquals(1L, byEntry.statistics().evictions)

    val byRows = LayoutSnapshotCache(maxEntries = 10, maxVisualLines = 3)
    byRows.put(snapshot(version = 1, rows = listOf(row(), row())), constraints())
    byRows.put(snapshot(version = 2, rows = listOf(row(), row())), constraints())
    assertEquals(2, byRows.statistics().visualLines)
    assertEquals(1L, byRows.statistics().evictions)
  }

  @Test
  fun invalidationUsesHalfOpenRangesAndIncludesInsertionsAtBoundaries() {
    val cache = LayoutSnapshotCache()
    cache.put(snapshot(version = 1, visible = range(0, 100)), constraints())
    cache.put(snapshot(version = 1, visible = range(100, 200)), constraints())

    assertEquals(1, cache.invalidate(listOf(range(20, 30))))
    assertEquals(1, cache.invalidate(listOf(range(100, 100))))
    assertEquals(0, cache.invalidate(emptyList()))
    assertEquals(2, cache.statistics().invalidations)
  }

  @Test
  fun retainVersionRemovesOldGeometryWithoutTouchingCurrentVersion() {
    val cache = LayoutSnapshotCache()
    cache.put(snapshot(version = 1), constraints())
    cache.put(snapshot(version = 2), constraints())

    assertEquals(1, cache.retainVersion(DocumentVersion(2)))
    assertNull(cache.get(DocumentVersion(1), range(0, 100), constraints()))
    assertTrue(cache.get(DocumentVersion(2), range(0, 100), constraints()) != null)
  }

  @Test
  fun insertionAtSharedViewportBoundaryInvalidatesBothAdjacentEntries() {
    val cache = LayoutSnapshotCache()
    cache.put(snapshot(version = 1, visible = range(0, 100)), constraints())
    cache.put(snapshot(version = 1, visible = range(100, 200)), constraints())

    assertEquals(2, cache.invalidate(listOf(range(100, 100))))
    assertEquals(0, cache.statistics().entries)
  }

  @Test
  fun pathologicalInvalidationBatchFallsBackToClearingTheBoundedCache() {
    val cache = LayoutSnapshotCache()
    cache.put(snapshot(version = 1), constraints())

    val ranges = List(LayoutSnapshotCache.MAX_INVALIDATION_RANGES + 1) { range(1, 2) }
    assertEquals(1, cache.invalidate(ranges))
    assertEquals(0, cache.statistics().entries)
  }

  @Test
  fun lruEvictsEntriesToRespectAggregateCaretStopBudget() {
    val cache = LayoutSnapshotCache(maxEntries = 10, maxVisualLines = 10, maxCaretStops = 3)
    cache.put(
      snapshot(version = 1, rows = listOf(row(caretStops = listOf(
        caretStop(0), caretStop(1),
      )))),
      constraints(),
    )
    cache.put(
      snapshot(version = 2, rows = listOf(row(caretStops = listOf(
        caretStop(0), caretStop(1),
      )))),
      constraints(),
    )

    assertNull(cache.get(DocumentVersion(1), range(0, 100), constraints()))
    assertTrue(cache.get(DocumentVersion(2), range(0, 100), constraints()) != null)
  }

  @Test
  fun skipsSingleSnapshotExceedingCaretStopBudgetWithoutThrowing() {
    val cache = LayoutSnapshotCache(maxCaretStops = 2)
    val oversized = snapshot(rows = listOf(row(caretStops = listOf(
      caretStop(0), caretStop(1), caretStop(2),
    ))))

    assertFalse(cache.put(oversized, constraints()))
    assertEquals(0, cache.statistics().entries)
  }

  @Test
  fun skipsSingleSnapshotExceedingCacheBudgetWithoutThrowing() {
    val cache = LayoutSnapshotCache(maxVisualLines = 1)
    assertFalse(cache.put(snapshot(rows = listOf(row(), row())), constraints()))
    assertEquals(0, cache.statistics().entries)
  }

  private fun constraints() = EditorLayoutConstraints(
    widthPx = 320f,
    heightPx = 240f,
    density = 1f,
    fontSizePx = 16f,
    lineHeightPx = 20f,
    tabWidth = 4,
    wordWrap = true,
  )

  private fun snapshot(
    version: Long = 1,
    visible: TextRange = range(0, 100),
    rows: List<VisualLineLayout> = listOf(row()),
  ) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(version),
    visibleRange = visible,
    visualLines = rows,
    contentWidthPx = 320f,
    contentHeightPx = 240f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun row(
    runs: List<TextRunLayout> = emptyList(),
    caretStops: List<TextCaretStopLayout> = emptyList(),
  ) = VisualLineLayout(
    logicalLine = 0,
    fragmentIndex = 0,
    documentRange = range(0, 10),
    topPx = 0f,
    bottomPx = 20f,
    baselinePx = 16f,
    runs = runs,
    caretStops = caretStops,
  )

  private fun caretStop(offset: Long) = TextCaretStopLayout(
    offset = TextOffset(offset),
    xPx = offset.toFloat(),
    affinity = com.zerostudio.idea.editor.api.layout.HitTestAffinity.AFTER,
  )

  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))
}
