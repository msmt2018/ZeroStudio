package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashMap

/**
 * Bounded LRU for immutable, text-free viewport layout snapshots.
 *
 * The cache is intentionally scoped to one document by its owner. Its key includes the
 * document version, exact byte range and every layout constraint, so geometry measured
 * under a different width, density, font size, wrapping mode or horizontal scroll is never
 * reused accidentally. The cache never owns a DocumentSnapshot, source text or Piece Tree root.
 */
class LayoutSnapshotCache(
  private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
  private val maxVisualLines: Int = DEFAULT_MAX_VISUAL_LINES,
  private val maxCaretStops: Int = DEFAULT_MAX_CARET_STOPS,
) {
  private val entries = LinkedHashMap<LayoutSnapshotCacheKey, EditorLayoutSnapshot>(16, 0.75f, true)
  private var visualLineCount = 0
  private var caretStopCount = 0
  private var hits = 0L
  private var misses = 0L
  private var evictions = 0L
  private var invalidations = 0L

  init {
    require(maxEntries > 0)
    require(maxVisualLines > 0)
    require(maxCaretStops > 0)
  }

  @Synchronized
  fun get(
    version: DocumentVersion,
    visibleRange: TextRange,
    constraints: EditorLayoutConstraints,
  ): EditorLayoutSnapshot? {
    val result = entries[LayoutSnapshotCacheKey(version, visibleRange, constraints)]
    if (result == null) misses = Math.addExact(misses, 1L)
    else hits = Math.addExact(hits, 1L)
    return result
  }

  /**
   * Stores a defensive, immutable copy. Returns false when the snapshot exceeds this cache's
   * row or caret-stop budget; an oversized snapshot remains usable by its caller but is not retained.
   */
  @Synchronized
  fun put(
    snapshot: EditorLayoutSnapshot,
    constraints: EditorLayoutConstraints,
  ): Boolean {
    val incomingCaretStops = snapshot.visualLines.fold(0) { count, line ->
      Math.addExact(count, line.caretStops.size)
    }
    if (snapshot.visualLines.size > maxVisualLines || incomingCaretStops > maxCaretStops) return false
    val key = LayoutSnapshotCacheKey(snapshot.documentVersion, snapshot.visibleRange, constraints)
    val old = entries.remove(key)
    if (old != null) {
      visualLineCount -= old.visualLines.size
      caretStopCount -= old.visualLines.sumOf { it.caretStops.size }
    }

    if (snapshot.visualLines.size > maxVisualLines - visualLineCount ||
      incomingCaretStops > maxCaretStops - caretStopCount
    ) {
      evictUntilFits(snapshot.visualLines.size, incomingCaretStops)
    }
    if (snapshot.visualLines.size > maxVisualLines - visualLineCount ||
      incomingCaretStops > maxCaretStops - caretStopCount
    ) {
      // This can only occur if a caller configured a budget smaller than the snapshot.
      return false
    }

    entries[key] = immutableSnapshot(snapshot)
    visualLineCount = Math.addExact(visualLineCount, snapshot.visualLines.size)
    caretStopCount = Math.addExact(caretStopCount, incomingCaretStops)
    while (entries.size > maxEntries) evictLeastRecentlyUsed()
    return true
  }

  /** Removes snapshots from all document versions except [version]. */
  @Synchronized
  fun retainVersion(version: DocumentVersion): Int =
    removeEntries { it.documentVersion != version }

  /** Removes entries whose visible byte ranges intersect any supplied invalidation range. */
  @Synchronized
  fun invalidate(ranges: List<TextRange>): Int {
    if (ranges.isEmpty()) return 0
    if (ranges.size > MAX_INVALIDATION_RANGES) {
      // Pathological edit batches are cheaper and safer to handle by dropping this small cache.
      return removeEntries { true }
    }
    return removeEntries { key -> ranges.any { it.intersectsForLayout(key.visibleRange) } }
  }

  @Synchronized
  fun clear() {
    entries.clear()
    visualLineCount = 0
    caretStopCount = 0
  }

  @Synchronized
  fun statistics(): LayoutSnapshotCacheStatistics =
    LayoutSnapshotCacheStatistics(
      entries = entries.size,
      visualLines = visualLineCount,
      hits = hits,
      misses = misses,
      evictions = evictions,
      invalidations = invalidations,
    )

  private fun evictUntilFits(incomingRows: Int, incomingCaretStops: Int) {
    while (entries.isNotEmpty() &&
      (incomingRows > maxVisualLines - visualLineCount ||
        incomingCaretStops > maxCaretStops - caretStopCount)
    ) {
      evictLeastRecentlyUsed()
    }
  }

  private fun evictLeastRecentlyUsed() {
    val iterator = entries.entries.iterator()
    if (!iterator.hasNext()) return
    val entry = iterator.next()
    visualLineCount -= entry.value.visualLines.size
    caretStopCount -= entry.value.visualLines.sumOf { it.caretStops.size }
    iterator.remove()
    evictions = Math.addExact(evictions, 1L)
  }

  private inline fun removeEntries(
    predicate: (LayoutSnapshotCacheKey) -> Boolean,
  ): Int {
    val iterator = entries.entries.iterator()
    var removed = 0
    while (iterator.hasNext()) {
      val entry = iterator.next()
      if (predicate(entry.key)) {
        visualLineCount -= entry.value.visualLines.size
        caretStopCount -= entry.value.visualLines.sumOf { it.caretStops.size }
        iterator.remove()
        removed++
      }
    }
    invalidations = Math.addExact(invalidations, removed.toLong())
    return removed
  }

  private fun immutableSnapshot(source: EditorLayoutSnapshot): EditorLayoutSnapshot {
    val lines = source.visualLines.map { line ->
      line.copy(
        runs = Collections.unmodifiableList(ArrayList(line.runs)),
        caretStops = Collections.unmodifiableList(ArrayList(line.caretStops)),
      )
    }
    return source.copy(visualLines = Collections.unmodifiableList(lines))
  }

  private fun TextRange.intersectsForLayout(other: TextRange): Boolean {
    if (isEmpty) return start.byteOffset in other.start.byteOffset..other.end.byteOffset
    if (other.isEmpty) return other.start.byteOffset in start.byteOffset..end.byteOffset
    return start.byteOffset < other.end.byteOffset && other.start.byteOffset < end.byteOffset
  }

  companion object {
    const val DEFAULT_MAX_ENTRIES = 64
    const val DEFAULT_MAX_VISUAL_LINES = 16 * 1024
    const val DEFAULT_MAX_CARET_STOPS = 256 * 1024
    const val MAX_INVALIDATION_RANGES = 4096
  }
}

private data class LayoutSnapshotCacheKey(
  val documentVersion: DocumentVersion,
  val visibleRange: TextRange,
  val constraints: EditorLayoutConstraints,
)

data class LayoutSnapshotCacheStatistics(
  val entries: Int,
  val visualLines: Int,
  val hits: Long,
  val misses: Long,
  val evictions: Long,
  val invalidations: Long,
)
