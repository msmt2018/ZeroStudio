package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PagePrefetchSchedulerTest {
  @Test fun boundsConcurrentLoads() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 2)
    val active = AtomicInteger()
    val peak = AtomicInteger()
    val started = AtomicInteger()
    val allStarted = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val run = async {
      scheduler.prefetch(demand(9L, listOf(1L, 2L, 3L))) {
        val now = active.incrementAndGet()
        peak.updateAndGet { maxOf(it, now) }
        if (started.incrementAndGet() == 2) allStarted.complete(Unit)
        try { release.await() } finally { active.decrementAndGet() }
      }
    }
    withTimeout(2_000) { allStarted.await() }
    assertEquals(2, peak.get())
    release.complete(Unit)
    run.await()
    assertEquals(2, peak.get())
    scheduler.close()
    scope.cancel()
  }

  @Test fun overlappingGenerationsShareSameRevisionPageLoad() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 2)
    val calls = AtomicInteger()
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val older = async {
      scheduler.prefetch(demand(10L, listOf(5L))) {
        calls.incrementAndGet()
        started.complete(Unit)
        release.await()
      }
    }
    started.await()
    val newer = async { scheduler.prefetch(demand(11L, listOf(5L))) { calls.incrementAndGet() } }
    withTimeout(2_000) {
      while (scheduler.statistics().activePageWaiters < 2L) yield()
    }
    scheduler.cancelGeneration(demand(10L, listOf(5L)).documentId, DocumentVersion(1), 10L)
    try {
      older.await()
      throw AssertionError("Cancelled generation completed normally")
    } catch (_: kotlinx.coroutines.CancellationException) { }
    release.complete(Unit)
    newer.await()
    assertEquals(1, calls.get())
    scheduler.close()
    scope.cancel()
  }

  private fun demand(generation: Long, pages: List<Long>) = PagePrefetchDemand(
    DocumentId("scheduler-doc"), DocumentVersion(1), generation, 0L,
    pages, PagePrefetchDemand.Direction.FORWARD, pages.size,
  )
}
