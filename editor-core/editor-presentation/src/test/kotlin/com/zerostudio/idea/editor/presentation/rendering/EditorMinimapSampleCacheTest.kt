package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorMinimapSampleCacheTest {
  @Test
  fun cacheReturnsOnlyCurrentVersionAndDefensiveModelSnapshot() {
    val cache = EditorMinimapSampleCache(maxSamples = 4)
    val version = DocumentVersion(3)
    cache.reset(version, totalLines = 1_000_000L)

    assertTrue(cache.put(version, sample(0, 100)))
    assertTrue(cache.put(version, sample(500_000, 500_100)))
    val model = cache.snapshot(version)!!

    assertEquals(2, model.samples.size)
    assertEquals(1_000_000L, model.totalLogicalLines)
    assertNull(cache.snapshot(DocumentVersion(2)))
    assertFalse(cache.put(DocumentVersion(2), sample(100, 200)))
  }

  @Test
  fun overlappingReplacementInvalidatesOldGeometryAtomically() {
    val cache = EditorMinimapSampleCache(maxSamples = 4)
    val version = DocumentVersion(1)
    cache.reset(version, 10_000L)
    cache.put(version, sample(100, 200))
    cache.put(version, sample(300, 400))

    cache.put(version, sample(150, 350))
    val retained = cache.snapshot(version)!!.samples

    assertEquals(1, retained.size)
    assertEquals(150L, retained.single().firstLogicalLine)
    assertEquals(350L, retained.single().endLogicalLineExclusive)
  }

  @Test
  fun cacheEvictsLeastRecentlyUpdatedSampleAtItsHardCapacity() {
    val cache = EditorMinimapSampleCache(maxSamples = 2)
    val version = DocumentVersion(9)
    cache.reset(version, 1_000L)
    cache.put(version, sample(0, 10))
    cache.put(version, sample(100, 110))
    cache.put(version, sample(200, 210))

    val stats = cache.statistics()
    val retained = cache.snapshot(version)!!.samples

    assertEquals(2, stats.retainedSamples)
    assertEquals(1L, stats.evictions)
    assertEquals(listOf(100L, 200L), retained.map { it.firstLogicalLine })
  }

  @Test
  fun invalidationIsVersionFencedAndRangeScoped() {
    val cache = EditorMinimapSampleCache(maxSamples = 8)
    val version = DocumentVersion(4)
    cache.reset(version, 10_000L)
    cache.put(version, sample(0, 100))
    cache.put(version, sample(200, 300))

    assertFalse(cache.invalidate(DocumentVersion(3), 0, 250))
    assertTrue(cache.invalidate(version, 50, 250))
    assertEquals(0, cache.snapshot(version)!!.samples.size)
  }

  @Test(expected = IllegalArgumentException::class)
  fun cacheRejectsSamplesOutsideTheCurrentDocumentExtent() {
    val cache = EditorMinimapSampleCache(maxSamples = 8)
    val version = DocumentVersion(1)
    cache.reset(version, 100L)
    cache.put(version, sample(90, 101))
  }

  @Test(expected = IllegalArgumentException::class)
  fun resetRejectsVersionRegression() {
    val cache = EditorMinimapSampleCache(maxSamples = 8)
    cache.reset(DocumentVersion(2), 1_000L)
    cache.reset(DocumentVersion(1), 1_000L)
  }

  @Test(expected = IllegalArgumentException::class)
  fun oneVersionCannotHaveTwoDifferentLineExtents() {
    val cache = EditorMinimapSampleCache(maxSamples = 8)
    cache.reset(DocumentVersion(2), 1_000L)
    cache.reset(DocumentVersion(2), 1_001L)
  }

  @Test
  fun resetOnNewDocumentVersionDropsAllPriorSamples() {
    val cache = EditorMinimapSampleCache(maxSamples = 8)
    cache.reset(DocumentVersion(1), 1_000L)
    cache.put(DocumentVersion(1), sample(0, 10))

    cache.reset(DocumentVersion(2), 2_000L)

    assertEquals(0, cache.snapshot(DocumentVersion(2))!!.samples.size)
    assertEquals(2_000L, cache.statistics().totalLogicalLines)
  }

  private fun sample(start: Long, end: Long) =
    EditorMinimapSample(start, end, listOf(EditorMinimapSegment(0.1f, 0.8f, 0xff888888.toInt())))
}
