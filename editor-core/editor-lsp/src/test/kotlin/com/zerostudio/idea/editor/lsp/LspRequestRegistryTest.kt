package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LspRequestRegistryTest {
  private val documentId = DocumentId("request-registry-test")

  @Test
  fun requestTrackedAfterCompletedBucketRetirementCanStillBeCancelled() {
    val registry = LspRequestRegistry()
    val completed = CompletableFuture.completedFuture("done")
    registry.track(documentId, DocumentVersion(1), completed)

    val pending = CompletableFuture<String>()
    registry.track(documentId, DocumentVersion(1), pending)
    registry.cancelDocument(documentId)

    assertTrue(pending.isCancelled)
    registry.close()
  }

  @Test
  fun cancelStaleOnlyCancelsRequestsFromOlderVersions() {
    val registry = LspRequestRegistry()
    val stale = CompletableFuture<String>()
    val current = CompletableFuture<String>()
    registry.track(documentId, DocumentVersion(1), stale)
    registry.track(documentId, DocumentVersion(2), current)

    registry.cancelStale(documentId, DocumentVersion(2))

    assertTrue(stale.isCancelled)
    assertTrue(!current.isCancelled)
    registry.cancelDocument(documentId)
    assertTrue(current.isCancelled)
    registry.close()
  }

  @Test
  fun concurrentCompletionAndTrackingNeverLoseNewRequestsFromTheRegistry() {
    val registry = LspRequestRegistry()
    val workers = 8
    val iterations = 250
    val ready = CountDownLatch(workers)
    val start = CountDownLatch(1)
    val finished = CountDownLatch(workers)
    val executor = Executors.newFixedThreadPool(workers)
    val pending = java.util.concurrent.ConcurrentLinkedQueue<CompletableFuture<String>>()

    try {
      repeat(workers) {
        executor.execute {
          ready.countDown()
          try {
            check(start.await(5, TimeUnit.SECONDS))
            repeat(iterations) {
              val future = CompletableFuture<String>()
              registry.track(documentId, DocumentVersion(3), future)
              pending += future
              future.complete("completed")
            }
          } finally {
            finished.countDown()
          }
        }
      }

      assertTrue(ready.await(5, TimeUnit.SECONDS))
      start.countDown()
      assertTrue(finished.await(10, TimeUnit.SECONDS))
      val finalFuture = CompletableFuture<String>()
      registry.track(documentId, DocumentVersion(3), finalFuture)
      registry.cancelDocument(documentId)
      assertTrue(finalFuture.isCancelled)
      assertEquals(workers * iterations, pending.size)
    } finally {
      registry.close()
      executor.shutdownNow()
      assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
    }
  }
}
