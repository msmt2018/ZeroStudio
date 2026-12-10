package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks outstanding LSP4J CompletableFuture requests by document version.
 * Cancelling a future propagates JSON-RPC cancellation through LSP4J.
 */
class LspRequestRegistry : AutoCloseable {
  private data class RequestKey(
    val documentId: DocumentId,
    val version: DocumentVersion,
  )

  private val requests = ConcurrentHashMap<RequestKey, MutableSet<CompletableFuture<*>>>()
  @Volatile private var closed = false

  fun <T> track(
    documentId: DocumentId,
    version: DocumentVersion,
    future: CompletableFuture<T>,
  ): CompletableFuture<T> {
    check(!closed) { "LSP request registry is closed" }
    val key = RequestKey(documentId, version)
    val bucket = requests.computeIfAbsent(key) {
      ConcurrentHashMap.newKeySet<CompletableFuture<*>>()
    }
    bucket.add(future)
    future.whenComplete { _, _ ->
      bucket.remove(future)
      if (bucket.isEmpty()) requests.remove(key, bucket)
    }
    if (closed) future.cancel(true)
    return future
  }

  /** Cancel requests produced from any version other than [currentVersion]. */
  fun cancelStale(documentId: DocumentId, currentVersion: DocumentVersion) {
    requests.entries
      .filter { it.key.documentId == documentId && it.key.version != currentVersion }
      .forEach { (key, futures) ->
        futures.toList().forEach { it.cancel(true) }
        requests.remove(key, futures)
      }
  }

  fun cancelDocument(documentId: DocumentId) {
    requests.entries
      .filter { it.key.documentId == documentId }
      .forEach { (key, futures) ->
        futures.toList().forEach { it.cancel(true) }
        requests.remove(key, futures)
      }
  }

  override fun close() {
    closed = true
    requests.values.flatMap { it.toList() }.forEach { it.cancel(true) }
    requests.clear()
  }
}
