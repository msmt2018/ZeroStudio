package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PageRequestDeduplicatorTest {
  @Test fun samePageIdentitySharesOneLoadAcrossWaiters() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val deduplicator = PageRequestDeduplicator(scope)
    val calls = AtomicInteger()
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val first = async {
      deduplicator.await(key()) {
        calls.incrementAndGet()
        started.complete(Unit)
        release.await()
      }
    }
    started.await()
    val second = async { deduplicator.await(key()) { calls.incrementAndGet() } }
    awaitWaiters(deduplicator, 2)
    release.complete(Unit)
    first.await()
    second.await()
    assertEquals(1, calls.get())
    assertEquals(0, deduplicator.statistics().inFlightRequests)
    deduplicator.close()
    scope.cancel()
  }

  @Test fun cancellingOneWaiterDoesNotCancelLoadStillNeededByAnother() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val deduplicator = PageRequestDeduplicator(scope)
    val calls = AtomicInteger()
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val first = async {
      deduplicator.await(key()) {
        calls.incrementAndGet()
        started.complete(Unit)
        release.await()
      }
    }
    started.await()
    val second = async { deduplicator.await(key()) { calls.incrementAndGet() } }
    awaitWaiters(deduplicator, 2)
    first.cancelAndJoin()
    assertEquals(1L, deduplicator.statistics().activeWaiters)
    release.complete(Unit)
    second.await()
    assertEquals(1, calls.get())
    deduplicator.close()
    scope.cancel()
  }

  @Test fun finalWaiterCancellationCancelsUnderlyingLoader() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val deduplicator = PageRequestDeduplicator(scope)
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val waiter = async {
      deduplicator.await(key()) {
        started.complete(Unit)
        try { awaitCancellation() } finally { cancelled.complete(Unit) }
      }
    }
    started.await()
    waiter.cancelAndJoin()
    withTimeout(2_000) { cancelled.await() }
    assertEquals(0, deduplicator.statistics().inFlightRequests)
    deduplicator.close()
    scope.cancel()
  }

  @Test fun failedFlightIsRemovedAndCanBeRetried() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val deduplicator = PageRequestDeduplicator(scope)
    assertThrows(IllegalStateException::class.java) {
      runBlocking { deduplicator.await(key()) { error("load failed") } }
    }
    deduplicator.await(key()) { }
    assertEquals(0, deduplicator.statistics().inFlightRequests)
    deduplicator.close()
    scope.cancel()
  }

  @Test fun closeCancelsFlightsAndRejectsNewRequests() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val deduplicator = PageRequestDeduplicator(scope)
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val waiter = async {
      deduplicator.await(key()) {
        started.complete(Unit)
        try { awaitCancellation() } finally { cancelled.complete(Unit) }
      }
    }
    started.await()
    deduplicator.close()
    waiter.cancel()
    withTimeout(2_000) { cancelled.await() }
    assertTrue(deduplicator.statistics().isClosed)
    try {
      deduplicator.await(key()) { }
      throw AssertionError("Closed deduplicator accepted a request")
    } catch (_: IllegalStateException) { }
    scope.cancel()
  }

  private fun key() = PageRequestKey(DocumentId("dedup-doc"), DocumentVersion(4), 12L)

  private suspend fun awaitWaiters(deduplicator: PageRequestDeduplicator, expected: Long) {
    withTimeout(2_000) {
      while (deduplicator.statistics().activeWaiters < expected) yield()
    }
  }
}
