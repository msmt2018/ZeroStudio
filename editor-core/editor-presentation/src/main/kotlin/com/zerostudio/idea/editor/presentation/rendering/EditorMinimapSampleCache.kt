package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.LinkedHashMap

/**
 * Bounded, version-fenced cache for minimap samples produced by document/layout indexes.
 *
 * The cache never scans document lines or reads text. Producers publish already-aggregated,
 * non-overlapping samples; the renderer receives an immutable snapshot. A version transition
 * clears all old geometry so stale background indexing cannot contaminate a new document frame.
 */
class EditorMinimapSampleCache(
  private val maxSamples: Int = DEFAULT_MAX_SAMPLES,
) {
  private val lock = Any()
  private val samples = LinkedHashMap<Long, EditorMinimapSample>(16, 0.75f, true)
  private var documentVersion: DocumentVersion? = null
  private var totalLogicalLines: Long = 0L
  private var evictionCount: Long = 0L

  init {
    require(maxSamples in 1..EditorMinimapModel.MAX_SAMPLES)
  }

  fun reset(version: DocumentVersion, totalLines: Long) {
    require(totalLines > 0L)
    synchronized(lock) {
      val currentVersion = documentVersion
      if (currentVersion == version) {
        require(totalLogicalLines == totalLines) {
          "A document version cannot describe two different logical-line extents"
        }
        return
      }
      require(currentVersion == null || version.value > currentVersion.value) {
        "Minimap cache version cannot move backwards"
      }
      documentVersion = version
      totalLogicalLines = totalLines
      samples.clear()
    }
  }

  /**
   * Adds/replaces one indexed sample. Returns false when the producer's document version is stale.
   * Overlapping samples are invalidated atomically to preserve EditorMinimapModel invariants.
   */
  fun put(version: DocumentVersion, sample: EditorMinimapSample): Boolean = synchronized(lock) {
    if (documentVersion != version) return@synchronized false
    require(sample.endLogicalLineExclusive <= totalLogicalLines) {
      "Minimap sample exceeds the current document line extent"
    }

    val overlaps = samples.values
      .filter { existing ->
        existing.firstLogicalLine < sample.endLogicalLineExclusive &&
          sample.firstLogicalLine < existing.endLogicalLineExclusive
      }
      .map(EditorMinimapSample::firstLogicalLine)
    overlaps.forEach { samples.remove(it) }

    samples[sample.firstLogicalLine] = sample
    while (samples.size > maxSamples) {
      val eldest = samples.entries.iterator()
      if (!eldest.hasNext()) break
      eldest.next()
      eldest.remove()
      evictionCount = Math.addExact(evictionCount, 1L)
    }
    true
  }

  /** Invalidates all cached samples intersecting a changed logical-line interval. */
  fun invalidate(version: DocumentVersion, firstLine: Long, endLineExclusive: Long): Boolean =
    synchronized(lock) {
      if (documentVersion != version) return@synchronized false
      require(firstLine >= 0L && endLineExclusive > firstLine)
      require(endLineExclusive <= totalLogicalLines) {
        "Invalidation range exceeds the current document line extent"
      }
      val affected = samples.values
        .filter { it.firstLogicalLine < endLineExclusive && firstLine < it.endLogicalLineExclusive }
        .map(EditorMinimapSample::firstLogicalLine)
      affected.forEach { samples.remove(it) }
      true
    }

  /** Returns null for stale versions or before reset; the snapshot is bounded and immutable. */
  fun snapshot(version: DocumentVersion): EditorMinimapModel? = synchronized(lock) {
    if (documentVersion != version) return@synchronized null
    EditorMinimapModel(version, totalLogicalLines, samples.values.toList())
  }

  fun statistics(): Statistics = synchronized(lock) {
    Statistics(
      documentVersion = documentVersion,
      totalLogicalLines = totalLogicalLines,
      retainedSamples = samples.size,
      maxSamples = maxSamples,
      evictions = evictionCount,
    )
  }

  data class Statistics(
    val documentVersion: DocumentVersion?,
    val totalLogicalLines: Long,
    val retainedSamples: Int,
    val maxSamples: Int,
    val evictions: Long,
  )

  companion object {
    const val DEFAULT_MAX_SAMPLES = 2_048
  }
}
