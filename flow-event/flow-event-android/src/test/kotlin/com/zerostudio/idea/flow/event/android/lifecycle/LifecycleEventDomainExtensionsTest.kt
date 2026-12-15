package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.zerostudio.idea.flow.event.contracts.interaction.ActionTriggered
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LifecycleEventDomainExtensionsTest {
  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun domainSubscriptionStopsRestartsAndReleasesItsCoreRegistration() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val bus = InMemoryEventBus()
    val parentJob = SupervisorJob(coroutineContext[Job])
    val runtime =
      ApplicationEventRuntime(
        bus = bus,
        parentScope = CoroutineScope(coroutineContext + parentJob),
        shutdownBus = { bus.close() },
        releaseScope = { scopeId -> bus.releaseScope(scopeId) },
      )
    val domain = runtime.applicationDomain()
    val owner = TestLifecycleOwner()
    owner.registry.currentState = Lifecycle.State.CREATED
    val received = mutableListOf<String>()
    val subscription =
      domain.subscribeWithLifecycle(InteractionTopics.events, owner) { envelope ->
        received += (envelope.payload as ActionTriggered).actionId
      }

    try {
      runCurrent()
      assertEquals(0, bus.activeUpstreamCount)

      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertTrue(subscription.isActive)
      assertEquals(1, bus.activeUpstreamCount)
      publish(domain, "first")
      runCurrent()
      assertEquals(listOf("first"), received)

      owner.registry.currentState = Lifecycle.State.CREATED
      runCurrent()
      assertFalse(subscription.isActive)
      assertEquals(0, bus.activeUpstreamCount)
      publish(domain, "stopped")
      runCurrent()
      assertEquals(listOf("first"), received)

      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertTrue(subscription.isActive)
      assertEquals(1, bus.activeUpstreamCount)
      publish(domain, "restarted")
      runCurrent()
      assertEquals(listOf("first", "restarted"), received)

      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      assertTrue(subscription.isCompleted)
      assertEquals(0, bus.activeUpstreamCount)
    } finally {
      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      subscription.cancelAndJoin()
      runtime.close()
      parentJob.cancel()
      Dispatchers.resetMain()
    }
  }

  private suspend fun publish(
    domain: EventDomain,
    actionId: String,
  ) {
    domain.publish(
      InteractionTopics.events,
      ActionTriggered(actionId),
      EventMetadata(
        source = "lifecycle-domain-test",
        scopeId = ScopeId(domain.scope.id.value),
        schemaVersion = InteractionTopics.events.schemaVersion,
      ),
    )
  }

  private class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)

    override val lifecycle: Lifecycle
      get() = registry
  }
}
