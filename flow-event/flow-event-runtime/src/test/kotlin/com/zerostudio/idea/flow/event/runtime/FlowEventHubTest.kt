package com.zerostudio.idea.flow.event.runtime

import com.zerostudio.idea.flow.event.contracts.interaction.ActionTriggered
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import com.zerostudio.idea.flow.event.runtime.hub.HubState
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowEventHubTest {
  @Test
  fun domainOwnsScopedSubscriptionsAndReleasesNestedScopesOnClose() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val parentScope = CoroutineScope(parentJob + Dispatchers.Default)
    val releasedScopes = Collections.synchronizedList(mutableListOf<ScopeId>())
    val shutdownCount = AtomicInteger()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = parentScope,
      shutdownBus = {
        shutdownCount.incrementAndGet()
        bus.close()
      },
      releaseScope = { scopeId ->
        val released = bus.releaseScope(scopeId)
        assertTrue(released)
        releasedScopes.add(scopeId)
        released
      },
    )

    try {
      val app = hub.createRootDomain("app")
      val workspace = app.createChild("workspace", EventScopeType.WORKSPACE)
      val project = workspace.createChild("project", EventScopeType.PROJECT)
      val received = CompletableDeferred<String>()
      val projectResourceReleaseCount = AtomicInteger()
      project.registerResourceLease("file-watcher") {
        projectResourceReleaseCount.incrementAndGet()
      }

      project.subscribe(InteractionTopics.events) { envelope ->
        received.complete((envelope.payload as ActionTriggered).actionId)
      }

      val scopeId = ScopeId(project.scope.id.value)
      var outcome: ScopedDeliveryResult? = null
      withTimeout(2_000) {
        while (outcome == null) {
          val result = project.publish(
            InteractionTopics.events,
            ActionTriggered("build.project"),
            EventMetadata(
              source = "runtime-test",
              scopeId = scopeId,
              schemaVersion = InteractionTopics.events.schemaVersion,
            ),
          )
          if (result !is ScopedDeliveryResult.NoSubscribers) {
            outcome = result
          } else {
            delay(1)
          }
        }
      }
      assertTrue(outcome is ScopedDeliveryResult.Accepted)
      assertEquals("build.project", withTimeout(2_000) { received.await() })

      workspace.close()

      assertEquals(DomainState.CLOSED, workspace.state)
      assertEquals(DomainState.CLOSED, project.state)
      assertEquals(DomainState.OPEN, app.state)
      assertEquals(1, projectResourceReleaseCount.get())
      assertTrue(releasedScopes.contains(ScopeId(workspace.scope.id.value)))
      assertTrue(releasedScopes.contains(ScopeId(project.scope.id.value)))
      assertRejected {
        project.publish(
          InteractionTopics.events,
          ActionTriggered("late.project"),
          EventMetadata(
            source = "runtime-test",
            scopeId = scopeId,
            schemaVersion = InteractionTopics.events.schemaVersion,
          ),
        )
      }
    } finally {
      hub.close()
      parentJob.cancel()
    }

    assertEquals(1, shutdownCount.get())
    assertEquals(HubState.CLOSED, hub.state)
  }

  @Test
  fun concurrentCloseIsIdempotentAndRejectsNewDomains() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob: Job = SupervisorJob()
    val parentScope = CoroutineScope(parentJob + Dispatchers.Default)
    val shutdownCount = AtomicInteger()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = parentScope,
      shutdownBus = {
        shutdownCount.incrementAndGet()
        bus.close()
      },
      releaseScope = { scopeId ->
        bus.releaseScope(scopeId).also { assertTrue(it) }
      },
    )

    try {
      hub.createRootDomain("app")
      List(4) { async { hub.close() } }.awaitAll()

      assertEquals(HubState.CLOSED, hub.state)
      assertEquals(1, shutdownCount.get())
      assertRejected { hub.createRootDomain("late") }
      assertFalse(parentJob.isCancelled)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun failedScopeReleaseIsPropagatedAfterTransportShutdown() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val shutdownCount = AtomicInteger()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = {
        shutdownCount.incrementAndGet()
        bus.close()
      },
      releaseScope = { false },
    )

    hub.createRootDomain("app")
    try {
      hub.close()
      throw AssertionError("Expected failed scope release to fail shutdown")
    } catch (failure: IllegalStateException) {
      assertTrue(failure.message.orEmpty().contains("active subscriptions"))
    } finally {
      parentJob.cancel()
    }

    assertEquals(HubState.CLOSED, hub.state)
    assertEquals(1, shutdownCount.get())
  }

  @Test
  fun domainCloseFromOwnedSubscriptionFailsFastInsteadOfSelfJoining() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
    val domain = hub.createRootDomain("app")
    val closeRejected = CompletableDeferred<Boolean>()

    try {
      domain.subscribe(InteractionTopics.events) {
        closeRejected.complete(
          try {
            domain.close()
            false
          } catch (_: IllegalStateException) {
            true
          },
        )
      }

      val scopeId = ScopeId(domain.scope.id.value)
      var delivered = false
      withTimeout(2_000) {
        while (!delivered) {
          val result = domain.publish(
            InteractionTopics.events,
            ActionTriggered("runtime.close"),
            EventMetadata(
              source = "runtime-test",
              scopeId = scopeId,
              schemaVersion = InteractionTopics.events.schemaVersion,
            ),
          )
          delivered = result !is ScopedDeliveryResult.NoSubscribers
          if (!delivered) delay(1)
        }
        assertTrue(closeRejected.await())
      }

      assertEquals(DomainState.OPEN, domain.state)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun domainTryPublishUsesScopedNonSuspendingDelivery() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
    val domain = hub.createRootDomain("app")
    val scopeId = ScopeId(domain.scope.id.value)
    val metadata = EventMetadata(
      source = "runtime-test",
      scopeId = scopeId,
      schemaVersion = InteractionTopics.events.schemaVersion,
    )

    try {
      assertEquals(
        ScopedDeliveryResult.NoSubscribers,
        domain.tryPublish(InteractionTopics.events, ActionTriggered("try.publish"), metadata),
      )
      domain.subscribe(InteractionTopics.events) {}
      withTimeout(2_000) {
        while (bus.subscriberCount(InteractionTopics.events, scopeId) == 0) yield()
      }
      assertEquals(
        ScopedDeliveryResult.Accepted(1),
        domain.tryPublish(InteractionTopics.events, ActionTriggered("try.publish"), metadata),
      )
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun cancellingParentScopeClosesHubAndReleasesDomains() = runBlocking {
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob()
    val shutdownCompleted = CompletableDeferred<Unit>()
    val releasedScopeCount = AtomicInteger()
    val hub = FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = {
        bus.close()
        shutdownCompleted.complete(Unit)
      },
      releaseScope = { scopeId ->
        bus.releaseScope(scopeId).also { if (it) releasedScopeCount.incrementAndGet() }
      },
    )
    hub.createRootDomain("app")

    parentJob.cancel()
    withTimeout(2_000) {
      shutdownCompleted.await()
      while (hub.state != HubState.CLOSED) yield()
    }

    assertEquals(HubState.CLOSED, hub.state)
    assertEquals(1, releasedScopeCount.get())
  }

  private suspend fun assertRejected(block: suspend () -> Unit) {
    try {
      block()
    } catch (_: IllegalStateException) {
      return
    }
    throw AssertionError("Expected an IllegalStateException")
  }
}
