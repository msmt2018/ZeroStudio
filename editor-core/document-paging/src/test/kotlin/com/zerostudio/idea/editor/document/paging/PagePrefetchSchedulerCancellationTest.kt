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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePrefetchSchedulerCancellationTest {
  @Test fun cancellingLastDemandWaiterStopsLoader() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)
    val started = CompletableDeferred<Unit>()
    val loaderCancelled = CompletableDeferred<Unit>()
    val request = async {
      scheduler.prefetch(demand()) {
        started.complete(Unit)
        try { awaitCancellation() } finally { loaderCancelled.complete(Unit) }
      }
    }
    started.await()
    request.cancelAndJoin()
    withTimeout(2_000) { loaderCancelled.await() }
    assertEquals(0, scheduler.statistics().inFlightPageLoads)
    scheduler.close()
    scope.cancel()
  }

  @Test fun closeSynchronouslyRejectsNewDemandsAndCancelsExistingWork() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val request = async {
      scheduler.prefetch(demand()) {
        started.complete(Unit)
        try { awaitCancellation() } finally { cancelled.complete(Unit) }
      }
    }
    started.await()
    scheduler.close()
    assertTrue(scheduler.statistics().isClosed)
    request.cancel()
    withTimeout(2_000) { cancelled.await() }
    try {
      scheduler.prefetch(demand()) { }
      throw AssertionError("Closed scheduler accepted a demand")
    } catch (_: IllegalStateException) { }
    scope.cancel()
  }

  private fun demand() = PagePrefetchDemand(
    DocumentId("cancel-doc"), DocumentVersion(1), 3L, 0L,
    listOf(1L), PagePrefetchDemand.Direction.FORWARD, 1,
  )
}
