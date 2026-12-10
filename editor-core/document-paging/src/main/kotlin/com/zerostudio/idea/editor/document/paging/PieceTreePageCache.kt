package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import x.github.module.piecetable.PieceTreeSnapshot
import java.util.LinkedHashMap

data class PieceTreeCachedPage(
  val pageIndex: Long,
  val startUtf16Offset: Int,
  val text: String,
  val documentVersion: Int,
) {
  val estimatedBytes: Long get() = text.length.toLong() * Char.SIZE_BYTES
}

data class PieceTreePageCacheStatistics(
  val cachedPages: Int,
  val cachedUtf16Units: Long,
  val estimatedBytes: Long,
  val documentVersion: Int?,
)

/**
 * Bounded, version-aware viewport cache over the authoritative Piece Tree snapshot.
 *
 * This cache never owns or mutates document text. Cache misses read only the requested page from
 * a stable PieceTreeSnapshot; edits invalidate all pages by version. The LRU budget is measured
 * conservatively as UTF-16 storage (two bytes per code unit), not as compressed file bytes.
 */
class PieceTreePageCache(
  private val document: PieceTreeDocumentBuffer,
  private val pageSizeUtf16Units: Int = DEFAULT_PAGE_SIZE_UTF16_UNITS,
  private val maximumCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) {
  private val monitor = Any()
  private val pages = LinkedHashMap<Long, PieceTreeCachedPage>(16, 0.75f, true)
  private var activeVersion: Int? = null
  private var cachedUtf16Units = 0L

  init {
    require(pageSizeUtf16Units > 0)
    require(maximumCacheBytes >= pageSizeUtf16Units.toLong() * Char.SIZE_BYTES)
  }

  fun pageAt(offsetUtf16: Long): PieceTreeCachedPage {
    require(offsetUtf16 >= 0L)
    val stable = document.snapshot()
    val version = stable.versionId
    val pageIndex = offsetUtf16 / pageSizeUtf16Units
    val startLong = pageIndex * pageSizeUtf16Units.toLong()
    require(startLong <= Int.MAX_VALUE.toLong()) { "Piece Tree page offset exceeds its Int coordinate limit" }
    val start = startLong.toInt()

    synchronized(monitor) {
      synchronizeVersion(version)
      pages[pageIndex]?.let { return it }
    }

    val page = readPage(stable, pageIndex, start, version)
    synchronized(monitor) {
      synchronizeVersion(version)
      pages[pageIndex]?.let { return it }
      val pageUnits = page.text.length.toLong()
      val pageBytes = pageUnits * Char.SIZE_BYTES
      if (pageBytes <= maximumCacheBytes) {
        pages[pageIndex] = page
        cachedUtf16Units += pageUnits
        evictToBudget()
      }
    }
    return page
  }

  fun invalidate() {
    synchronized(monitor) {
      pages.clear()
      cachedUtf16Units = 0L
      activeVersion = null
    }
  }

  fun statistics(): PieceTreePageCacheStatistics = synchronized(monitor) {
    PieceTreePageCacheStatistics(
      cachedPages = pages.size,
      cachedUtf16Units = cachedUtf16Units,
      estimatedBytes = cachedUtf16Units * Char.SIZE_BYTES,
      documentVersion = activeVersion,
    )
  }

  private fun readPage(
    snapshot: PieceTreeSnapshot,
    pageIndex: Long,
    start: Int,
    version: Int,
  ): PieceTreeCachedPage {
    val end = minOf(snapshot.length.toLong(), start.toLong() + pageSizeUtf16Units)
    val text = synchronized(snapshot) {
      if (start >= snapshot.length) "" else snapshot.substring(start, end.toInt())
    }
    return PieceTreeCachedPage(pageIndex, start, text, version)
  }

  private fun synchronizeVersion(version: Int) {
    if (activeVersion != version) {
      pages.clear()
      cachedUtf16Units = 0L
      activeVersion = version
    }
  }

  private fun evictToBudget() {
    val maxUnits = maximumCacheBytes / Char.SIZE_BYTES
    val iterator = pages.entries.iterator()
    while (cachedUtf16Units > maxUnits && iterator.hasNext()) {
      val entry = iterator.next()
      cachedUtf16Units -= entry.value.text.length
      iterator.remove()
    }
  }

  companion object {
    const val DEFAULT_PAGE_SIZE_UTF16_UNITS = 64 * 1024
    const val DEFAULT_MAX_CACHE_BYTES = 8L * 1024L * 1024L
  }
}
