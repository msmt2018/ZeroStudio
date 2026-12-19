package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks outstanding LSP4J requests by document version.
 *
 * Bucket creation, insertion, removal and empty-bucket retirement are all performed inside
 * ConcurrentHashMap.compute operations for the same key. This prevents a tracker from adding a
 * future to a bucket after another thread has detached that bucket from the map.
 */
class LspRequestRegistry : AutoCloseable {
  private data class RequestKey(
    val documentId: DocumentId,
    val version: DocumentVersion,
  )

  private val requests = ConcurrentHashMap<RequestKey, MutableSet<CompletableFuture<*>>>()

  @Volatile
  private var closed = false

  fun <T> track(
    documentId: DocumentId,
    version: DocumentVersion,
    future: CompletableFuture<T>,
  ): CompletableFuture<T> {
    val key = RequestKey(documentId, version)
    requests.compute(key) { _, existing ->
      check(!closed) { "LSP request registry is closed" }
      val bucket = existing ?: ConcurrentHashMap.newKeySet<CompletableFuture<*>>()
      bucket.add(future)
      bucket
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
    val toCancel = mutableListOf<CompletableFuture<*>>()
    requests.keys.toList().forEach { key ->
      if (!predicate(key)) return@forEach
      requests.computeIfPresent(key) { _, bucket ->
        toCancel += bucket
        null
      }
    }
    toCancel.forEach { it.cancel(true) }
  }

  override fun close() {
    closed = true
    val toCancel = requests.values.flatMap { it.toList() }
    requests.clear()
    toCancel.forEach { it.cancel(true) }
  }
}
