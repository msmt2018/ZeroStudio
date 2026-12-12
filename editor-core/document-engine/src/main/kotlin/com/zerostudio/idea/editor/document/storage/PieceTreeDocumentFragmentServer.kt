package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.DocumentFragment
import com.zerostudio.idea.editor.api.document.DocumentFragmentLease
import com.zerostudio.idea.editor.api.document.DocumentFragmentPolicy
import com.zerostudio.idea.editor.api.document.DocumentFragmentServer
import com.zerostudio.idea.editor.api.document.DocumentFragmentStatistics
import com.zerostudio.idea.editor.api.document.DocumentFragmentWindow
import com.zerostudio.idea.editor.api.document.DocumentPrefetchPriority
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Bounded, version-aware LRU fragment cache over immutable document snapshots.
 *
 * Cache keys include the exact requested byte window and document version. A lease increments
 * per-entry pins before returning, so trimming and invalidation cannot evict text currently used
 * by a viewport or parser. The cache is disposable; the Piece Tree remains authoritative.
 */
class PieceTreeDocumentFragmentServer(
  override val policy: DocumentFragmentPolicy = DocumentFragmentPolicy(),
) : DocumentFragmentServer {
  private data class PageKey(
    val documentId: DocumentId,
    val version: DocumentVersion,
    val startByte: Long,
    val maxBytes: Int,
  )

  private class CacheEntry(
    val key: PageKey,
    val fragment: DocumentFragment,
    val payloadBytes: Long,
  ) {
    var pins: Int = 0
    var invalidated: Boolean = false
  }

  private val lock = ReentrantLock()
  private val cache = LinkedHashMap<PageKey, CacheEntry>(16, 0.75f, true)
  private val cacheGenerations = HashMap<DocumentId, Long>()
  private val minimumCacheableVersion = HashMap<DocumentId, DocumentVersion>()
  private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val prefetchPermits = Semaphore(policy.maxConcurrentPrefetches.coerceAtLeast(1))
  private val inFlightPrefetches = AtomicInteger()
  private var cachedBytes = 0L
  private var cacheHits = 0L
  private var cacheMisses = 0L
  private var evictedPages = 0L
  private var closed = false

  override suspend fun acquire(
    snapshot: DocumentSnapshot,
    range: TextRange,
    maxBytes: Int,
  ): DocumentFragmentLease {
    require(maxBytes > 0) { "maxBytes must be positive" }
    require(range.end.byteOffset <= snapshot.byteLength) { "Fragment range exceeds snapshot" }
    val (generation, minimumVersionForCache) = lock.withLock {
      check(!closed) { "Fragment server is closed" }
      (cacheGenerations[snapshot.documentId] ?: 0L) to minimumCacheableVersion[snapshot.documentId]
    }
    val isCacheableVersion =
      minimumVersionForCache == null || snapshot.version.value >= minimumVersionForCache.value

    if (range.isEmpty) {
      snapshot.read(range, 1)
      return Lease(
        DocumentFragmentWindow(snapshot.documentId, snapshot.version, range, emptyList(), true),
        emptyList(),
      )
    }

    val byteBudget = minOf(maxBytes, policy.maxReadBytes).toLong()
    val fragments = ArrayList<DocumentFragment>()
    val pinnedEntries = ArrayList<CacheEntry>()
    var cursor = range.start.byteOffset
    val budgetEnd = minOf(range.end.byteOffset, Math.addExact(cursor, byteBudget))

    try {
      while (cursor < budgetEnd) {
        val windowBytes = minOf(
          policy.pageSizeBytes.toLong(),
          budgetEnd - cursor,
        ).toInt()
        val key = PageKey(snapshot.documentId, snapshot.version, cursor, windowBytes)
        val cached = lock.withLock {
          check(!closed) { "Fragment server is closed" }
          cache[key]?.also {
            it.pins++
            cacheHits = Math.addExact(cacheHits, 1L)
            pinnedEntries += it
          }
        }

        val entry: CacheEntry
        if (cached != null) {
          entry = cached
        } else {
          lock.withLock { cacheMisses = Math.addExact(cacheMisses, 1L) }
          val requested = TextRange(TextOffset(cursor), TextOffset(cursor + windowBytes))
          val chunk = snapshot.read(requested, windowBytes)
          if (chunk.range.isEmpty) break
          require(chunk.range.start.byteOffset == cursor) {
            "Snapshot returned a non-contiguous fragment"
          }
          val fragment = DocumentFragment(
            documentId = snapshot.documentId,
            version = snapshot.version,
            pageIndex = cursor,
            range = chunk.range,
            text = chunk.text,
          )
          val created = CacheEntry(key, fragment, chunk.range.length)
          entry = lock.withLock {
            check(!closed) { "Fragment server is closed" }
            val winner = cache[key]
            if (winner != null) {
              winner.pins++
              cacheHits = Math.addExact(cacheHits, 1L)
              pinnedEntries += winner
              winner
            } else {
              created.pins = 1
              pinnedEntries += created
              if (isCacheableVersion && (cacheGenerations[snapshot.documentId] ?: 0L) == generation) {
                cache[key] = created
                cachedBytes = Math.addExact(cachedBytes, created.payloadBytes)
                evictUnpinnedLocked()
              } else {
                // Invalidation raced the read. The lease may use this immutable fragment, but
                // the stale in-flight result must not repopulate the cache.
                created.invalidated = true
              }
              created
            }
          }
        }

        fragments += entry.fragment
        val next = entry.fragment.range.end.byteOffset
        check(next > cursor) { "Fragment read made no forward progress" }
        cursor = next
      }

      val complete = cursor == range.end.byteOffset
      val window = DocumentFragmentWindow(
        documentId = snapshot.documentId,
        version = snapshot.version,
        requestedRange = range,
        fragments = fragments,
        isComplete = complete,
      )
      return Lease(window, pinnedEntries)
    } catch (failure: Throwable) {
      release(pinnedEntries)
      throw failure
    }
  }

  override suspend fun prefetch(
    snapshot: DocumentSnapshot,
    range: TextRange,
    priority: DocumentPrefetchPriority,
  ) {
    if (policy.maxConcurrentPrefetches == 0 || policy.prefetchPageCount == 0 || range.isEmpty) return
    lock.withLock { check(!closed) { "Fragment server is closed" } }
    val prefetchBytes = Math.multiplyExact(
      policy.pageSizeBytes.toLong(),
      policy.prefetchPageCount.toLong(),
    )
    val prefetchRange = TextRange(
      range.start,
      TextOffset(minOf(range.end.byteOffset, Math.addExact(range.start.byteOffset, prefetchBytes))),
    )
    prefetchScope.launch {
      inFlightPrefetches.incrementAndGet()
      try {
        prefetchPermits.withPermit {
          val lease = acquire(snapshot, prefetchRange, policy.maxReadBytes)
          lease.close()
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: IllegalStateException) {
        // Closing the server cancels pending work; it is not a document read failure.
      } finally {
        inFlightPrefetches.decrementAndGet()
      }
    }
  }

  override fun invalidate(documentId: DocumentId, minimumVersion: DocumentVersion?) {
    lock.withLock {
      ensureOpen()
      cacheGenerations[documentId] = Math.addExact(cacheGenerations[documentId] ?: 0L, 1L)
      if (minimumVersion == null) {
        minimumCacheableVersion.remove(documentId)
      } else {
        val previousMinimum = minimumCacheableVersion[documentId]
        if (previousMinimum == null || minimumVersion.value > previousMinimum.value) {
          minimumCacheableVersion[documentId] = minimumVersion
        }
      }
      val iterator = cache.entries.iterator()
      while (iterator.hasNext()) {
        val entry = iterator.next().value
        val matches = entry.key.documentId == documentId &&
          (minimumVersion == null || entry.key.version.value < minimumVersion.value)
        if (matches) {
          entry.invalidated = true
          iterator.remove()
          cachedBytes -= entry.payloadBytes
          evictedPages = Math.addExact(evictedPages, 1L)
        }
      }
    }
  }

  override suspend fun trimToBudget() {
    lock.withLock {
      ensureOpen()
      evictUnpinnedLocked()
    }
  }

  override fun statistics(): DocumentFragmentStatistics = lock.withLock {
    val pinned = cache.values.count { it.pins > 0 }
    DocumentFragmentStatistics(
      cachedBytes = cachedBytes,
      cachedPageCount = cache.size,
      pinnedPageCount = pinned,
      inFlightPrefetchCount = inFlightPrefetches.get().coerceAtLeast(0),
      cacheHitCount = cacheHits,
      cacheMissCount = cacheMisses,
      evictedPageCount = evictedPages,
    )
  }

  override fun close() {
    lock.withLock {
      if (closed) return
      closed = true
      cache.clear()
      cacheGenerations.clear()
      minimumCacheableVersion.clear()
      cachedBytes = 0L
    }
    prefetchScope.cancel()
  }

  private fun release(entries: List<CacheEntry>) {
    lock.withLock {
      entries.forEach { entry ->
        if (entry.pins > 0) entry.pins--
        if ((closed || entry.invalidated) && entry.pins == 0) {
          if (cache.remove(entry.key) != null) {
            cachedBytes -= entry.payloadBytes
            if (entry.invalidated) evictedPages = Math.addExact(evictedPages, 1L)
          }
        }
      }
      if (!closed) evictUnpinnedLocked()
    }
  }

  private fun evictUnpinnedLocked() {
    val iterator = cache.entries.iterator()
    while (iterator.hasNext()) {
      val entry = iterator.next().value
      if (entry.pins == 0 && (entry.invalidated || cachedBytes > policy.maxCachedBytes)) {
        iterator.remove()
        cachedBytes -= entry.payloadBytes
        evictedPages = Math.addExact(evictedPages, 1L)
      }
    }
  }

  private fun ensureOpen() {
    check(!closed) { "Fragment server is closed" }
  }

  private inner class Lease(
    override val window: DocumentFragmentWindow,
    private val entries: List<CacheEntry>,
  ) : DocumentFragmentLease {
    private val released = AtomicBoolean(false)

    override fun close() {
      if (released.compareAndSet(false, true)) release(entries)
    }
  }
}
