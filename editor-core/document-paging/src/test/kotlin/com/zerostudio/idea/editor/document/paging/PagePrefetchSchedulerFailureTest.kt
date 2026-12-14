package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PagePrefetchSchedulerFailureTest {
  @Test fun loaderFailurePropagatesAndLaterDemandCanRetry() = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val scheduler = PagePrefetchScheduler(scope, 1)
    val calls = AtomicInteger()
    val demand = PagePrefetchDemand(
      DocumentId("failure-doc"), DocumentVersion(2), 8L, 0L,
      listOf(2L), PagePrefetchDemand.Direction.FORWARD, 1,
    )
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        scheduler.prefetch(demand) {
          calls.incrementAndGet()
          throw IllegalArgumentException("storage read failed")
        }
      }
    }
    scheduler.prefetch(demand) { calls.incrementAndGet() }
    assertEquals(2, calls.get())
    scheduler.close()
    scope.cancel()
  }
}
