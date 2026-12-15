package com.zerostudio.idea.flow.event.runtime

import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.hub.HubState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ApplicationEventRuntimeTest {
  @Test
  fun concurrentAccessReturnsOneApplicationDomainAndCloseShutsDownOnce() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val parentScope = CoroutineScope(parentJob + Dispatchers.Default)
    val shutdownCount = AtomicInteger()
    val runtime =
      ApplicationEventRuntime(
        bus = bus,
        parentScope = parentScope,
        shutdownBus = {
          shutdownCount.incrementAndGet()
          bus.close()
        },
        releaseScope = { scopeId -> bus.releaseScope(scopeId) },
      )

    try {
      val domains =
        coroutineScope {
          List(32) { async { runtime.applicationDomain() } }.awaitAll()
        }

      assertTrue(domains.all { it === domains.first() })
      assertEquals(EventScopeType.APPLICATION, domains.first().scope.type)

      runtime.close()
      runtime.close()

      assertEquals(HubState.CLOSED, runtime.state)
      assertEquals(1, shutdownCount.get())
      assertTrue(parentJob.isActive)
      assertRejected { runtime.applicationDomain() }
    } finally {
      parentJob.cancel()
    }
  }

  @Test
  fun eachRuntimeOwnsAnIndependentApplicationDomain() = runBlocking {
    val (first, firstParentJob) = createRuntime()
    val (second, secondParentJob) = createRuntime()

    try {
      val firstDomain = first.applicationDomain()
      val secondDomain = second.applicationDomain()

      assertNotSame(firstDomain, secondDomain)
      assertEquals(firstDomain.scope.id.value, secondDomain.scope.id.value)
    } finally {
      first.close()
      second.close()
      firstParentJob.cancel()
      secondParentJob.cancel()
    }
  }

  private fun createRuntime(): Pair<ApplicationEventRuntime, Job> {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    return ApplicationEventRuntime(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    ) to parentJob
  }

  private suspend fun assertRejected(block: suspend () -> Unit) {
    try {
      block()
      throw AssertionError("Expected runtime to reject application domain access after close")
    } catch (expected: IllegalStateException) {
      assertEquals("Application event runtime is not open", expected.message)
    }
  }
}
