package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks outstanding LSP4J requests by document version.
 *
 * Bucket creation, insertion, removal and empty-bucket retirement are performed inside
 * ConcurrentHashMap.compute operations. The lifecycle lock additionally fences close/cancel
 * operations against new registrations, so no request can be inserted after a cancellation sweep
 * has detached the corresponding buckets.
 */
class LspRequestRegistry : AutoCloseable {
  private data class RequestKey(
    val documentId: DocumentId,
    val version: DocumentVersion,
  )

  private val lifecycleLock = Any()
  private val requests = ConcurrentHashMap<RequestKey, MutableSet<CompletableFuture<*>>>()

  @Volatile
  private var closed = false

  fun <T> track(
    documentId: DocumentId,
    version: DocumentVersion,
    future: CompletableFuture<T>,
  ): CompletableFuture<T> {
    val key = RequestKey(documentId, version)
    synchronized(lifecycleLock) {
      check(!closed) { "LSP request registry is closed" }
      requests.compute(key) { _, existing ->
        val bucket = existing ?: ConcurrentHashMap.newKeySet<CompletableFuture<*>>()
        bucket.add(future)
        bucket
      }
    }

    future.whenComplete { _, _ ->
      requests.computeIfPresent(key) { _, bucket ->
        bucket.remove(future)
        if (bucket.isEmpty()) null else bucket
      }
    }
    return future
  }

  /** Cancel requests produced from any version other than [currentVersion]. */
  fun cancelStale(documentId: DocumentId, currentVersion: DocumentVersion) {
    cancelMatching { key -> key.documentId == documentId && key.version != currentVersion }
  }

  fun cancelDocument(documentId: DocumentId) {
    cancelMatching { key -> key.documentId == documentId }
  }

  private fun cancelMatching(predicate: (RequestKey) -> Boolean) {
    val toCancel = synchronized(lifecycleLock) {
      val selected = mutableListOf<CompletableFuture<*>>()
      requests.keys.toList().forEach { key ->
        if (predicate(key)) {
          requests.computeIfPresent(key) { _, bucket ->
            selected.addAll(bucket)
            null
          }
        }
      }
      selected
    }
    toCancel.forEach { it.cancel(true) }
  }

  override fun close() {
    val toCancel = synchronized(lifecycleLock) {
      if (closed) return
      closed = true
      val selected = requests.values.flatMap { it.toList() }
      requests.clear()
      selected
    }
    toCancel.forEach { it.cancel(true) }
  }
}
