package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.contracts.interaction.ActionTriggered
import com.zerostudio.idea.flow.event.contracts.interaction.InteractionTopics
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeLifecycleManagerTest {
  @Test
  fun typedManagersCreateNestedScopesAndCloseDescendants() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val app = hub.createRootDomain("app")
    val workspaces = WorkspaceScopeManager(app)

    try {
      val workspace = workspaces.open("workspace")
      val project = ProjectScopeManager(workspace).open("project")
      val document = DocumentScopeManager(project).open("document")

      assertEquals(EventScopeType.WORKSPACE, workspace.scope.type)
      assertEquals(EventScopeType.PROJECT, project.scope.type)
      assertEquals(EventScopeType.DOCUMENT, document.scope.type)
      assertSame(workspace, workspaces.find("workspace"))

      assertTrue(workspaces.close("workspace"))

      assertEquals(DomainState.CLOSED, workspace.state)
      assertEquals(DomainState.CLOSED, project.state)
      assertEquals(DomainState.CLOSED, document.state)
      assertEquals(null, workspaces.find("workspace"))
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun closeReleasesChildrenInReverseCreationOrderAndRejectsNewScopes() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val parent = hub.createRootDomain("app")
    val manager = WindowScopeManager(parent)
    val releaseOrder = CopyOnWriteArrayList<String>()
    manager.open("first").registerResourceLease("test") { releaseOrder += "first" }
    manager.open("second").registerResourceLease("test") { releaseOrder += "second" }

    try {
      manager.close()
      manager.close()

      assertEquals(listOf("second", "first"), releaseOrder)
      assertEquals(ScopeManagerState.CLOSED, manager.state)
      assertFalse(manager.close("first"))
      assertRejected { manager.open("late") }
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun closingOneScopeIsIdempotentAndAllowsReuseAfterCompletion() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val manager = FileScopeManager(hub.createRootDomain("app"))

    try {
      assertFalse(manager.close("missing"))
      val first = manager.open("file")
      assertTrue(manager.close("file"))
      assertFalse(manager.close("file"))

      val reopened = manager.open("file")
      assertTrue(first !== reopened)
      assertEquals(DomainState.OPEN, reopened.state)
    } finally {
      manager.close()
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun parentClosureEndsManagedScopesAndClearsLookups() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val app = hub.createRootDomain("app")
    val manager = AccountScopeManager(app)
    val account = manager.open("account")

    try {
      app.close()

      assertEquals(DomainState.CLOSED, account.state)
      assertEquals(ScopeManagerState.CLOSED, manager.state)
      assertEquals(null, manager.find("account"))
    } finally {
      manager.close()
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun closeFromManagedSubscriptionFailsWithoutClosingManager() = runBlocking {
    val parentJob = SupervisorJob()
    val bus = InMemoryEventBus()
    val hub = createHub(parentJob, bus)
    val manager = SessionScopeManager(hub.createRootDomain("app"))
    val session = manager.open("session")
    val scopeId = ScopeId(session.scope.id.value)
    val closeFailure = CompletableDeferred<Throwable>()

    try {
      session.subscribe(InteractionTopics.events) {
        try {
          manager.close()
        } catch (failure: Throwable) {
          closeFailure.complete(failure)
        }
      }
      withTimeout(2_000) {
        while (bus.subscriberCount(InteractionTopics.events, scopeId) == 0) yield()
      }
      session.tryPublish(
        InteractionTopics.events,
        ActionTriggered("scope.close"),
        EventMetadata(
          source = "runtime-test",
          scopeId = scopeId,
          schemaVersion = InteractionTopics.events.schemaVersion,
        ),
      )

      assertTrue(withTimeout(2_000) { closeFailure.await() } is IllegalStateException)
      assertEquals(ScopeManagerState.OPEN, manager.state)
      assertSame(session, manager.find("session"))
      assertEquals(DomainState.OPEN, session.state)
    } finally {
      manager.close()
      hub.close()
      parentJob.cancel()
    }
  }

  private fun createHub(parentJob: Job, bus: InMemoryEventBus = InMemoryEventBus()): FlowEventHub {
    return FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
  }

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
