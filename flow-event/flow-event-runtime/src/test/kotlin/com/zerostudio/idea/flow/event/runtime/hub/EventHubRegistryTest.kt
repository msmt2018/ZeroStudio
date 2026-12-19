package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.contracts.interaction.ActionTriggered
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventHubRegistryTest {
  @Test
  fun createOwnsHubsAndRejectsDuplicateOrPostCloseRegistration() = runBlocking {
    val registry = EventHubRegistry()
    val parentJob = SupervisorJob()
    val shutdownCount = AtomicInteger()
    val config = config(parentJob) { bus ->
      shutdownCount.incrementAndGet()
      bus.close()
    }

    try {
      val id = EventHubId("application")
      val hub = registry.create(id, config)
      assertSame(hub, registry.find(id))
      assertRejected { registry.create(id, config) }

      registry.close()

      assertEquals(EventHubRegistryState.CLOSED, registry.state)
      assertEquals(HubState.CLOSED, hub.state)
      assertEquals(1, shutdownCount.get())
      assertEquals(null, registry.find(id))
      assertRejected { registry.create(id, config) }
    } finally {
      parentJob.cancel()
    }
  }

  @Test
  fun concurrentCloseSharesCompletionAndClosesEachHubOnce() = runBlocking {
    val registry = EventHubRegistry()
    val parentJob = SupervisorJob()
    val shutdownCount = AtomicInteger()
    registry.create(
      EventHubId("application"),
      config(parentJob) { bus ->
        shutdownCount.incrementAndGet()
        bus.close()
      },
    )

    try {
      List(8) { async(Dispatchers.Default) { registry.close() } }.awaitAll()
      assertEquals(EventHubRegistryState.CLOSED, registry.state)
      assertEquals(1, shutdownCount.get())
    } finally {
      parentJob.cancel()
    }
  }

  @Test
  fun findEvictsHubClosedByItsParentJob() = runBlocking {
    val registry = EventHubRegistry()
    val parentJob = SupervisorJob()
    val id = EventHubId("parent-cancelled")
    val hub = registry.create(id, config(parentJob) { it.close() })

    parentJob.cancel()
    withTimeout(2_000L) {
      while (hub.state != HubState.CLOSED) yield()
    }

    assertNull(registry.find(id))
    registry.close()
  }

  @Test
  fun closeFromManagedSubscriptionFailsBeforeRegistryTransitions() = runBlocking {
    val registry = EventHubRegistry()
    val parentJob = SupervisorJob()
    val bus = InMemoryEventBus()
    val config = config(parentJob, bus) { it.close() }
    val id = EventHubId("application")
    val hub = registry.create(id, config)
    val domain = hub.createRootDomain("app", EventScopeType.APPLICATION)
    val closeFailure = CompletableDeferred<Throwable>()
    val scopeId = ScopeId(domain.scope.id.value)

    try {
      domain.subscribe(InteractionTopics.events) {
        try {
          registry.close()
        } catch (failure: Throwable) {
          closeFailure.complete(failure)
        }
      }
      withTimeout(2_000) {
        while (bus.subscriberCount(InteractionTopics.events, scopeId) == 0) yield()
      }
      domain.tryPublish(
        InteractionTopics.events,
        ActionTriggered("registry.close"),
        EventMetadata(
          source = "runtime-test",
          scopeId = scopeId,
          schemaVersion = InteractionTopics.events.schemaVersion,
        ),
      )

      assertTrue(withTimeout(2_000) { closeFailure.await() } is IllegalStateException)
      assertEquals(EventHubRegistryState.OPEN, registry.state)
      assertEquals(HubState.OPEN, hub.state)
      assertEquals(DomainState.OPEN, domain.state)
    } finally {
      registry.close()
      parentJob.cancel()
    }
  }

  @Test
  fun closeAttemptsAllHubsAndAggregatesFailures() = runBlocking {
    val registry = EventHubRegistry()
    val firstParent = SupervisorJob()
    val secondParent = SupervisorJob()
    val shutdownOrder = mutableListOf<String>()
    val firstBus = InMemoryEventBus()
    val secondBus = InMemoryEventBus()
    registry.create(
      EventHubId("first"),
      config(firstParent, firstBus) {
        shutdownOrder += "first"
        it.close()
        error("first shutdown failed")
      },
    )
    registry.create(
      EventHubId("second"),
      config(secondParent, secondBus) {
        shutdownOrder += "second"
        it.close()
        error("second shutdown failed")
      },
    )

    try {
      val failure = try {
        registry.close()
        throw AssertionError("Expected hub shutdown failures")
      } catch (cause: IllegalStateException) {
        cause
      }
      assertEquals("second shutdown failed", failure.message)
      assertEquals(listOf("second", "first"), shutdownOrder)
      assertEquals(1, failure.suppressed.size)
      assertEquals("first shutdown failed", failure.suppressed.single().message)
      assertEquals(EventHubRegistryState.CLOSED, registry.state)
    } finally {
      firstParent.cancel()
      secondParent.cancel()
    }
  }

  @Test
  fun hubIdRejectsBlankAndUntrimmedValues() = runBlocking {
    assertRejected { EventHubId(" ") }
    assertRejected { EventHubId(" application") }
  }

  private fun config(
    parentJob: Job,
    bus: InMemoryEventBus = InMemoryEventBus(),
    shutdown: suspend (InMemoryEventBus) -> Unit,
  ): EventHubConfig = EventHubConfig(
    bus = bus,
    parentScope = CoroutineScope(parentJob + Dispatchers.Default),
    shutdownBus = { shutdown(bus) },
    releaseScope = { scopeId -> bus.releaseScope(scopeId) },
  )

  private suspend fun assertRejected(block: suspend () -> Any?) {
    var rejected = false
    try {
      block()
    } catch (_: IllegalArgumentException) {
      rejected = true
    } catch (_: IllegalStateException) {
      rejected = true
    }
    assertTrue(rejected)
  }
}
