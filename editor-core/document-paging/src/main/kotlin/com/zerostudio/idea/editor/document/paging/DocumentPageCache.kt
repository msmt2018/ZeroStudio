package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.LinkedHashMap

enum class PageCacheAdmission { CACHED, REJECTED_OVERSIZE, REJECTED_PINNED_BUDGET }

/** Thread-safe revision-fenced cache with explicit page leases and byte-based LRU eviction. */
class DocumentPageCache(
  private val budget: PageCacheBudget,
  private val evictionPolicy: PageEvictionPolicy = LeastRecentlyUsedPageEviction,
) {
  private data class Entry(val page: ResidentDocumentPage, var pins: Int, var lastAccess: Long)
  private val entries = LinkedHashMap<Long, Entry>(16, 0.75f, true)
  private var activeDocument: DocumentId? = null
  private var activeVersion: DocumentVersion? = null
  private var residentBytes = 0L
  private var accessSequence = 0L

  @Synchronized
  fun bind(documentId: DocumentId, version: DocumentVersion) {
    if (activeDocument == documentId && activeVersion == version) return
    check(entries.values.none { it.pins > 0 }) { "Cannot switch document revision while leases are active" }
    entries.clear()
    residentBytes = 0L
    activeDocument = documentId
    activeVersion = version
    accessSequence = 0L
  }

  @Synchronized
  fun put(page: ResidentDocumentPage): PageCacheAdmission {
    if (page.descriptor.documentId != activeDocument || page.descriptor.documentVersion != activeVersion)
      return PageCacheAdmission.REJECTED_PINNED_BUDGET
    if (page.residentBytes > budget.maximumResidentBytes) return PageCacheAdmission.REJECTED_OVERSIZE

    val old = entries[page.descriptor.pageIndex]
    if (old != null && old.pins > 0 && old.page != page) return PageCacheAdmission.REJECTED_PINNED_BUDGET
    val oldBytes = old?.page?.residentBytes ?: 0L
    var projectedResidentBytes = residentBytes - oldBytes
    var candidates: MutableList<PageEvictionCandidate>? = null
    while (!budget.admits(projectedResidentBytes, page.residentBytes)) {
      val evictionCandidates = candidates ?: entries.asSequence()
        .filter { it.key != page.descriptor.pageIndex }
        .map { (index, entry) ->
          PageEvictionCandidate(index, entry.lastAccess, entry.page.residentBytes, entry.pins)
        }.toMutableList().also { candidates = it }
      val candidate = evictionPolicy.selectCandidate(evictionCandidates)
        ?: return PageCacheAdmission.REJECTED_PINNED_BUDGET
      val removed = entries.remove(candidate)
      if (removed == null) {
        evictionCandidates.removeAll { it.pageIndex == candidate }
        continue
      }
      evictionCandidates.removeAll { it.pageIndex == candidate }
      residentBytes -= removed.page.residentBytes
      projectedResidentBytes -= removed.page.residentBytes
    }
    if (old != null) {
      entries.remove(page.descriptor.pageIndex)
      residentBytes -= oldBytes
    }
    entries[page.descriptor.pageIndex] = Entry(page, old?.pins ?: 0, nextAccess())
    residentBytes += page.residentBytes
    return PageCacheAdmission.CACHED
  }

  @Synchronized
  fun acquire(pageIndex: Long): DocumentPageLease? {
    val entry = entries[pageIndex] ?: return null
    entry.pins++
    entry.lastAccess = nextAccess()
    return DocumentPageLease(entry.page) {
      synchronized(this) {
        val current = entries[pageIndex]
        check(current != null && current.page === entry.page) { "A pinned page must not be replaced before lease close" }
        check(current.pins > 0)
        current.pins--
        current.lastAccess = nextAccess()
      }
    }
  }

  @Synchronized
  fun invalidatePage(pageIndex: Long): Boolean {
    val entry = entries[pageIndex] ?: return false
    check(entry.pins == 0) { "Cannot invalidate a page while a lease pins it" }
    entries.remove(pageIndex)
    residentBytes -= entry.page.residentBytes
    return true
  }

  @Synchronized
  fun clear() {
    check(entries.values.none { it.pins > 0 }) { "Cannot clear cache while page leases are active" }
    entries.clear()
    residentBytes = 0L
  }

  @Synchronized
  fun statistics(): PageCacheStatistics = PageCacheStatistics(entries.size, residentBytes,
    entries.values.sumOf { it.pins.toLong() }, activeDocument, activeVersion)

  private fun nextAccess(): Long {
    check(accessSequence < Long.MAX_VALUE)
    return ++accessSequence
  }
}

data class PageCacheStatistics(
  val cachedPages: Int,
  val residentBytes: Long,
  val totalPins: Long,
  val documentId: DocumentId?,
  val documentVersion: DocumentVersion?,
)
