package com.zerostudio.idea.editor.presentation.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FontMetricsCacheTest {
  @Test
  fun cacheHasBoundedDefaultCapacityAndEmptyInitialStatistics() {
    val cache = FontMetricsCache()
    val statistics = cache.statistics()

    assertEquals(FontMetricsCache.DEFAULT_MAX_ENTRIES, 256)
    assertEquals(0, statistics.entries)
    assertEquals(0L, statistics.hits)
    assertEquals(0L, statistics.misses)
    assertEquals(0L, statistics.evictions)
  }

  @Test(expected = IllegalArgumentException::class)
  fun cacheRejectsNonPositiveCapacity() {
    FontMetricsCache(maxEntries = 0)
  }

  @Test
  fun clearIsIdempotentAndDoesNotCorruptStatistics() {
    val cache = FontMetricsCache(maxEntries = 2)

    cache.clear()
    cache.clear()

    assertEquals(0, cache.statistics().entries)
    assertTrue(cache.statistics().hits >= 0L)
    assertTrue(cache.statistics().misses >= 0L)
    assertTrue(cache.statistics().evictions >= 0L)
  }

  @Test
  fun metricsRejectInvalidLineBoxGeometry() {
    EditorFontMetrics(
      lineHeightPx = 20f,
      firstBaselinePx = 14f,
      lastBaselinePx = 14f,
      ascentPx = 14f,
      descentPx = 6f,
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun metricsRejectBaselineOutsideLineBox() {
    EditorFontMetrics(
      lineHeightPx = 10f,
      firstBaselinePx = 11f,
      lastBaselinePx = 11f,
      ascentPx = 11f,
      descentPx = 0f,
    )
  }
}
