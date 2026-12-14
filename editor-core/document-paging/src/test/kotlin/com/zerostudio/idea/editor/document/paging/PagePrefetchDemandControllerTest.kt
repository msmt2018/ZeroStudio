package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePrefetchDemandControllerTest {
  @Test
  fun newerViewportGenerationCancelsPreviousDemand() = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val executed = ArrayList<Long>()
    val controller = PagePrefetchDemandController(this) { demand ->
      if (demand.generation == 1L) {
        firstStarted.complete(Unit)
        awaitCancellation()
      }
      executed += demand.generation
    }

    val first = controller.submit(demand(1L))
    firstStarted.await()
    val second = controller.submit(demand(2L))
    second.join()

    assertTrue(first.isCancelled)
    assertEquals(listOf(2L), executed)
    assertEquals(null, controller.activeGeneration())
    controller.close()
  }


  @Test
  fun rapidlySupersededLazyDemandCannotLeaveOlderJobRunning() = runBlocking {
    val firstStarted = CompletableDeferred<Unit>()
    val executed = ArrayList<Long>()
    val controller = PagePrefetchDemandController(this) { demand ->
      if (demand.generation == 1L) {
        firstStarted.complete(Unit)
        awaitCancellation()
      }
      executed += demand.generation
    }

    val first = controller.submit(demand(1L))
    firstStarted.await()
    val intermediate = controller.submit(demand(2L))
    val latest = controller.submit(demand(3L))
    latest.join()

    assertTrue(first.isCancelled)
    assertTrue(intermediate.isCancelled)
    assertEquals(listOf(3L), executed)
    controller.close()
  }

  @Test
  fun generationMustIncreaseMonotonically() = runBlocking {
    val controller = PagePrefetchDemandController(this) { }
    controller.submit(demand(4L)).join()

    assertThrowsIllegalArgument { controller.submit(demand(3L)) }
    controller.close()
  }

  @Test
  fun closeCancelsOwnedDemandButDoesNotCloseCallerScope() = runBlocking {
    val started = CompletableDeferred<Unit>()
    val controller = PagePrefetchDemandController(this) {
      started.complete(Unit)
      awaitCancellation()
    }
    val job = controller.submit(demand(1L))
    started.await()

    controller.close()
    yield()

    assertTrue(job.isCancelled)
    assertTrue(coroutineContext.isActive)
  }

  private fun demand(generation: Long) = PagePrefetchDemand(
    documentId = com.zerostudio.idea.editor.api.model.DocumentId("controller"),
    documentVersion = com.zerostudio.idea.editor.api.model.DocumentVersion(1L),
    generation = generation,
    anchorPageIndex = 0L,
    pageIndices = emptyList(),
    direction = PagePrefetchDemand.Direction.NONE,
    maxPages = 1,
  )

  private fun assertThrowsIllegalArgument(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected non-monotonic generation to be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
