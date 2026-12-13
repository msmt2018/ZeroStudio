package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PagePrefetchSchedulerTest {
  @Test fun boundsConcurrentLoadsAndDeduplicatesWithinSameDemand() = runBlocking {
    val scope = CoroutineScope(Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 2)
    val active = AtomicInteger()
    val peak = AtomicInteger()
    val barrier = CompletableDeferred<Unit>()
    val demand = demand(listOf(1L, 2L, 3L))
    val run = async {
      scheduler.prefetch(demand) {
        val now = active.incrementAndGet()
        peak.updateAndGet { maxOf(it, now) }
        barrier.await()
        active.decrementAndGet()
      }
    }
    kotlinx.coroutines.yield()
    barrier.complete(Unit)
    run.await()
    assertEquals(2, peak.get())
    scheduler.close()
  }

  private fun demand(indices: List<Long>) = PagePrefetchDemand(
    DocumentId("prefetch-test"), DocumentVersion(1), 9L, 0L,
    indices, PagePrefetchDemand.Direction.FORWARD, indices.size,
  )
}
