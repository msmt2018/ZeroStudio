package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.nio.charset.StandardCharsets

/** Memory and scheduling limits for the document fragment cache. */
data class DocumentFragmentPolicy(
  val pageSizeBytes: Int = 256 * 1024,
  val maxCachedBytes: Long = 8L * 1024L * 1024L,
  val maxReadBytes: Int = 1024 * 1024,
  val maxConcurrentPrefetches: Int = 2,
  val prefetchPageCount: Int = 2,
) {
  init {
    require(pageSizeBytes >= 4) { "A page must fit at least one UTF-8 scalar" }
    require(maxCachedBytes >= pageSizeBytes.toLong())
    require(maxReadBytes >= pageSizeBytes)
    require(maxConcurrentPrefetches >= 0)
    require(prefetchPageCount >= 0)
  }
}

/**
 * A decoded fragment in the global coordinate space of one logical document.
 *
 * Fragment boundaries are cache boundaries only. They are not logical document, line, UTF-8
 * scalar, CRLF, syntax-token or edit-transaction boundaries.
 */
data class DocumentFragment(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val pageIndex: Long,
  val range: TextRange,
  val text: String,
) {
  init {
    require(pageIndex >= 0L)
    require(text.toByteArray(StandardCharsets.UTF_8).size.toLong() == range.length) {
      "Fragment UTF-8 payload length must match its global byte range"
    }
  }
}

/**
 * Immutable collection of adjacent fragments covering a requested global byte range.
 *
 * An incomplete window may contain only a contiguous prefix of the requested range. It must
 * never contain gaps and then claim completeness.
 */
class DocumentFragmentWindow(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val requestedRange: TextRange,
  fragments: List<DocumentFragment>,
  val isComplete: Boolean,
) {
  val fragments: List<DocumentFragment> = fragments.toList()

  init {
    var expectedStart = requestedRange.start.byteOffset
    for (fragment in this.fragments) {
      require(fragment.documentId == documentId)
      require(fragment.version == version)
      require(fragment.range.start.byteOffset == expectedStart) {
        "Fragments must be ordered, contiguous and start at the requested offset"
      }
      require(fragment.range.end.byteOffset <= requestedRange.end.byteOffset)
      expectedStart = fragment.range.end.byteOffset
    }
    if (isComplete) {
      require(expectedStart == requestedRange.end.byteOffset) {
        "A complete fragment window must cover the requested range"
      }
    }
    if (requestedRange.isEmpty) {
      require(this.fragments.isEmpty())
      require(isComplete)
    }
  }
}

/** Cache accounting for one document fragment server. */
data class DocumentFragmentStatistics(
  val cachedBytes: Long,
  val cachedPageCount: Int,
  val pinnedPageCount: Int,
  val inFlightPrefetchCount: Int,
  val cacheHitCount: Long,
  val cacheMissCount: Long,
  val evictedPageCount: Long,
) {
  init {
    require(cachedBytes >= 0L)
    require(cachedPageCount >= 0)
    require(pinnedPageCount in 0..cachedPageCount)
    require(inFlightPrefetchCount >= 0)
    require(cacheHitCount >= 0L)
    require(cacheMissCount >= 0L)
    require(evictedPageCount >= 0L)
  }
}

enum class DocumentPrefetchPriority {
  BACKGROUND,
  NEAR_VIEWPORT,
  VISIBLE,
}

/**
 * A lease pins all fragments in [window] until closed.
 *
 * Closing a lease releases cache pins only; it must not close the document or its snapshot.
 * Implementations must make close idempotent.
 */
interface DocumentFragmentLease : AutoCloseable {
  val window: DocumentFragmentWindow
  override fun close()
}

/**
 * Version-aware bounded fragment service over one continuous logical document.
 *
 * The service may cache and prefetch decoded windows, but the authoritative text remains in the
 * document storage engine. Acquired leases pin their pages against eviction. Stale versions must
 * never be returned for a request bound to another snapshot.
 */
interface DocumentFragmentServer : AutoCloseable {
  val policy: DocumentFragmentPolicy

  suspend fun acquire(
    snapshot: DocumentSnapshot,
    range: TextRange,
    maxBytes: Int = policy.maxReadBytes,
  ): DocumentFragmentLease

  suspend fun prefetch(
    snapshot: DocumentSnapshot,
    range: TextRange,
    priority: DocumentPrefetchPriority = DocumentPrefetchPriority.NEAR_VIEWPORT,
  )

  /** Invalidates cached pages older than [minimumVersion], or all pages when it is null. */
  fun invalidate(documentId: DocumentId, minimumVersion: DocumentVersion? = null)

  /** Evicts unpinned pages until the cache is within its configured budget. */
  suspend fun trimToBudget()

  fun statistics(): DocumentFragmentStatistics

  /** Releases cached pages and background prefetch resources. Must be idempotent. */
  override fun close()
}
