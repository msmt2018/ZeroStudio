package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Stable cache key. Document and frontend revisions are both represented by [fileIdentity];
 * [modificationCount] additionally invalidates semantic values when workspace PSI state changes
 * without changing the underlying text snapshot.
 */
data class PsiCacheKey(
  val namespace: String,
  val fileIdentity: LanguageFileIdentity,
  val modificationCount: Long,
) {
  init {
    require(namespace.isNotBlank())
    require(modificationCount >= 0L)
  }

  val documentId: DocumentId get() = fileIdentity.documentId
}

/** Cache invalidation raised when a value is computed across a document invalidation boundary. */
class PsiCacheInvalidatedException(
  val documentId: DocumentId,
) : IllegalStateException("PSI cache value invalidated while it was being computed: $documentId")

interface PsiCache : AutoCloseable {
  suspend fun <T : Any> getOrCompute(
    key: PsiCacheKey,
    compute: suspend () -> T,
  ): T

  fun <T : Any> get(key: PsiCacheKey): T?

  fun invalidate(documentId: DocumentId)

  fun invalidate(fileIdentity: LanguageFileIdentity)

  fun clear()

  override fun close()
}

/**
 * Bounded workspace cache with LRU eviction and generation-checked writes.
 *
 * Computation occurs outside the monitor, so parser or semantic work never blocks cache readers.
 * Concurrent misses may compute the same key more than once; only a result computed within the
 * current document generation is admitted. Values are ordinary immutable platform data and are
 * not automatically closed or treated as owners of PSI snapshots.
 */
class DefaultPsiCache(
  maxEntries: Int = 4_096,
  modificationTracker: PsiModificationTracker? = null,
) : PsiCache {
  private data class Entry(
    val generation: Long,
    val value: Any,
  )

  private val capacity = maxEntries.also { require(it > 0) }
  private val lock = Any()
  private val closed = AtomicBoolean(false)
  private val generations = LinkedHashMap<DocumentId, Long>(16, 0.75f, true)
  private val generationSequence = AtomicLong(0L)
  private val entries = LinkedHashMap<PsiCacheKey, Entry>(16, 0.75f, true)
  private val modificationSubscription = modificationTracker?.subscribe { event ->
    invalidate(event.documentId)
  }

  override suspend fun <T : Any> getOrCompute(
    key: PsiCacheKey,
    compute: suspend () -> T,
  ): T {
    checkOpen()
    val generation: Long
    synchronized(lock) {
      checkOpen()
      generation = generationOf(key.documentId)
      val cached = entries[key]
      if (cached != null && cached.generation == generation) {
        @Suppress("UNCHECKED_CAST")
        return cached.value as T
      }
      if (cached != null) entries.remove(key)
    }

    val computed = compute()
    synchronized(lock) {
      checkOpen()
      if (generationOf(key.documentId) != generation) {
        throw PsiCacheInvalidatedException(key.documentId)
      }
      entries[key] = Entry(generation, computed)
      trimToCapacity()
    }
    return computed
  }

  override fun <T : Any> get(key: PsiCacheKey): T? {
    checkOpen()
    synchronized(lock) {
      checkOpen()
      val generation = generationOf(key.documentId)
      val entry = entries[key] ?: return null
      if (entry.generation != generation) {
        entries.remove(key)
        return null
      }
      @Suppress("UNCHECKED_CAST")
      return entry.value as T
    }
  }

  override fun invalidate(documentId: DocumentId) {
    synchronized(lock) {
      if (closed.get()) return
      generations[documentId] = generationSequence.incrementAndGet()
      trimGenerations()
      val iterator = entries.keys.iterator()
      while (iterator.hasNext()) {
        if (iterator.next().documentId == documentId) iterator.remove()
      }
    }
  }

  override fun invalidate(fileIdentity: LanguageFileIdentity) {
    // Advancing the document generation also prevents an in-flight computation for this identity
    // from being inserted after invalidation. Removing all document entries is conservative but
    // safe because the generation is document-scoped.
    invalidate(fileIdentity.documentId)
  }

  override fun clear() {
    synchronized(lock) {
      checkOpen()
      entries.clear()
      generations.clear()
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    modificationSubscription?.close()
    synchronized(lock) {
      entries.clear()
      generations.clear()
    }
  }

  private fun generationOf(documentId: DocumentId): Long {
    val current = generations[documentId]
    if (current != null) return current
    val created = generationSequence.incrementAndGet()
    generations[documentId] = created
    trimGenerations()
    return created
  }

  /**
   * The generation table is bounded independently from the value table. Evicting a generation
   * deliberately invalidates any in-flight computation holding its old token: a recreated entry
   * receives a globally unique token and cannot accidentally validate stale work.
   */
  private fun trimGenerations() {
    while (generations.size > capacity) {
      val iterator = generations.entries.iterator()
      if (!iterator.hasNext()) return
      iterator.next()
      iterator.remove()
    }
  }

  private fun trimToCapacity() {
    while (entries.size > capacity) {
      val iterator = entries.entries.iterator()
      if (!iterator.hasNext()) return
      iterator.next()
      iterator.remove()
    }
  }

  private fun checkOpen() {
    check(!closed.get()) { "PSI cache is closed" }
  }
}
