package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.nio.charset.StandardCharsets
import java.util.Collections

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
 * A decoded fragment in the global coordinate space of one logical document. Fragment boundaries
 * are cache boundaries only, never logical line, UTF-8 scalar, CRLF, token or edit boundaries.
 * Each fragment is a non-empty contiguous page payload; the empty document uses an empty window.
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
    require(!range.isEmpty) { "A fragment must make forward progress" }
    require(text.toByteArray(StandardCharsets.UTF_8).size.toLong() == range.length) {
      "Fragment UTF-8 payload length must match its global byte range"
    }
  }
}

/**
 * Immutable adjacent fragments covering a requested global byte range.
 *
 * A non-empty request must return a non-empty contiguous prefix. Complete windows cover the
 * request exactly; incomplete windows stop strictly before its end. Empty requests are complete
 * and contain no fragments. The fragment collection is defensively copied and unmodifiable.
 */
class DocumentFragmentWindow(
  val documentId: DocumentId,
  val version: DocumentVersion,
  val requestedRange: TextRange,
  fragments: List<DocumentFragment>,
  val isComplete: Boolean,
) {
  val fragments: List<DocumentFragment> =
    Collections.unmodifiableList(ArrayList(fragments))

  init {
    var expectedStart = requestedRange.start.byteOffset
    for (fragment in this.fragments) {
      require(fragment.documentId == documentId) { "Fragment document identity mismatch" }
      require(fragment.version == version) { "Fragment version mismatch" }
      require(fragment.range.start.byteOffset == expectedStart) {
        "Fragments must be ordered, contiguous and start at the requested offset"
      }
      require(fragment.range.end.byteOffset <= requestedRange.end.byteOffset) {
        "A fragment cannot extend beyond the requested range"
      }
      expectedStart = fragment.range.end.byteOffset
    }

    if (requestedRange.isEmpty) {
      require(this.fragments.isEmpty()) { "An empty request cannot contain fragments" }
      require(isComplete) { "An empty request is always complete" }
    } else {
      require(this.fragments.isNotEmpty()) { "A non-empty request must return data or fail" }
      if (isComplete) {
        require(expectedStart == requestedRange.end.byteOffset) {
          "A complete fragment window must cover the requested range"
        }
      } else {
        require(expectedStart < requestedRange.end.byteOffset) {
          "A fully covered request must be marked complete"
        }
      }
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
 * Pins all fragments in [window] until closed. [window] remains readable only while open;
 * implementations reject access after close with IllegalStateException. Closing releases cache
 * pins only, never the document or borrowed snapshot. Close is thread-safe, idempotent and safe
 * to race with reads.
 */
interface DocumentFragmentLease : AutoCloseable {
  val window: DocumentFragmentWindow
  override fun close()
}

/**
 * Version-aware bounded fragment service over one continuous logical document.
 *
 * Acquired leases pin pages against eviction. Invalidation removes eligible stale unpinned pages;
 * pinned pages remain until their final lease closes. Trimming evicts only unpinned pages and may
 * remain over budget while every remaining page is pinned. Cache accounting and pin transitions
 * must be serialized so counters never become negative or over-pinned.
 *
 * Close is idempotent, cancels in-flight prefetch work and rejects new operations. Existing
 * leases remain readable until closed; their final close releases retained page resources.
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

  /** Invalidates unpinned cached pages older than [minimumVersion], or all eligible pages if null. */
  fun invalidate(documentId: DocumentId, minimumVersion: DocumentVersion? = null)

  /** Evicts unpinned pages until within budget, or until only pinned pages remain. */
  suspend fun trimToBudget()

  fun statistics(): DocumentFragmentStatistics

  /** Releases cache-owned pages and prefetch resources. Must be idempotent. */
  override fun close()
}
