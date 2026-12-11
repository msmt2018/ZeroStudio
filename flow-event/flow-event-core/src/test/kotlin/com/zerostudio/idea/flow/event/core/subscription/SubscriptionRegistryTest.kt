package com.zerostudio.idea.flow.event.core.subscription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionRegistryTest {
  @Test
  fun closeCancelsOwnedJobsAndIsIdempotent() = runBlocking {
    val registry = SubscriptionRegistry()
    val started = CompletableDeferred<Unit>()
    val job = launch {
      started.complete(Unit)
      kotlinx.coroutines.awaitCancellation()
    }
    registry.register(job)
    started.await()
    assertEquals(1, registry.activeCount)

    registry.close()
    registry.close()
    job.join()

    assertTrue(registry.isClosed)
    assertEquals(0, registry.activeCount)
    assertTrue(job.isCancelled)
  }

  @Test
  fun handleCancelAndJoinWaitsForOwnedJobTermination() = runBlocking {
    val registry = SubscriptionRegistry()
    val started = CompletableDeferred<Unit>()
    val cleanupEntered = CompletableDeferred<Unit>()
    val finishCleanup = CompletableDeferred<Unit>()
    val job = launch {
      started.complete(Unit)
      try {
        kotlinx.coroutines.awaitCancellation()
      } finally {
        cleanupEntered.complete(Unit)
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
          finishCleanup.await()
        }
      }
    }
    val handle = registry.register(job)
    started.await()

    val cancellation = launch { handle.cancelAndJoin() }
    cleanupEntered.await()
    assertFalse(cancellation.isCompleted)
    finishCleanup.complete(Unit)
    cancellation.join()

    assertTrue(job.isCancelled)
    assertEquals(0, registry.activeCount)
    assertTrue(!registry.isClosed)
    registry.close()
  }

  @Test
  fun cancelAllKeepsRegistryReusable() = runBlocking {
    val registry = SubscriptionRegistry()
    val first = launch { kotlinx.coroutines.awaitCancellation() }
    registry.register(first)
    registry.cancelAll()
    first.join()

    assertFalse(registry.isClosed)
    val second = launch { kotlinx.coroutines.awaitCancellation() }
    registry.register(second)
    yield()
    assertEquals(1, registry.activeCount)
    registry.close()
    second.cancelAndJoin()
  }

  @Test
  fun concurrentRegistrationAndCloseNeverLeaveOwnedJobsActive() = runBlocking {
    val registry = SubscriptionRegistry()
    val jobs = java.util.Collections.synchronizedList(mutableListOf<Job>())
    val registrar = launch {
      repeat(500) {
        val job = Job()
        jobs += job
        try {
          registry.register(job)
        } catch (_: IllegalStateException) {
          assertTrue(registry.isClosed)
        }
      }
    }
    val closer = launch {
      yield()
      registry.close()
    }

    registrar.join()
    closer.join()
    registry.close()

    assertTrue(jobs.all { it.isCancelled })
    assertEquals(0, registry.activeCount)
  }

  @Test
  fun registrationAfterCloseCancelsJobAndFailsExplicitly() = runBlocking {
    val registry = SubscriptionRegistry()
    registry.close()
    val job = Job()

    try {
      registry.register(job)
      throw AssertionError("Expected a closed registry to reject registration")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("closed"))
    }

    assertTrue(job.isCancelled)
    assertEquals(0, registry.activeCount)
  }
}
