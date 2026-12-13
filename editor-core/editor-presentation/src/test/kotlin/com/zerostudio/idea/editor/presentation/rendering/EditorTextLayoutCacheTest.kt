package com.zerostudio.idea.editor.presentation.rendering

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTextLayoutCacheTest {
  @Test
  fun defaultCacheBudgetsAreBoundedForVisibleRunWorkloads() {
    val cache = EditorTextLayoutCache()
    val statistics = cache.statistics()

    assertEquals(0, statistics.entries)
    assertEquals(0, statistics.retainedTextUnits)
    assertEquals(0L, statistics.hits)
    assertEquals(0L, statistics.misses)
    assertEquals(0L, statistics.evictions)
    assertEquals(2_048, EditorTextLayoutCache.DEFAULT_MAX_ENTRIES)
    assertEquals(512 * 1024, EditorTextLayoutCache.DEFAULT_MAX_TEXT_UNITS)
  }

  @Test(expected = IllegalArgumentException::class)
  fun cacheRejectsZeroEntryBudget() {
    EditorTextLayoutCache(maxEntries = 0)
  }

  @Test(expected = IllegalArgumentException::class)
  fun cacheRejectsZeroTextBudget() {
    EditorTextLayoutCache(maxTextUnits = 0)
  }

  @Test
  fun clearIsSafeBeforeFirstMeasurement() {
    val cache = EditorTextLayoutCache(maxEntries = 4, maxTextUnits = 64)
    cache.clear()

    assertEquals(0, cache.statistics().entries)
    assertEquals(0, cache.statistics().retainedTextUnits)
  }
}
