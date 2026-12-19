package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test

class SubscriptionRegistryBatchTest {
  @Test
  fun batchRegistrationPublishesAllEntriesAndClosesAsOneLease() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("application", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    val document = scope("document", EventScopeType.DOCUMENT, project)

    val group = registry.registerAll(
      listOf(
        SubscriptionSpec(
          topicId = "document.changed",
          scope = project,
          mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
          value = "project",
        ),
        SubscriptionSpec(
          topicId = "document.changed",
          scope = document,
          value = "document",
        ),
      ),
    )

    assertEquals(2, group.size)
    assertFalse(group.isClosed)
    assertEquals(2, registry.size)

    val received = ArrayList<String>()
    assertEquals(2, registry.forEachMatching("document.changed", document, received::add))
    assertEquals(listOf("document", "project"), received)

    group.close()
    group.close()

    assertTrue(group.isClosed)
    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("document.changed", document) { })
  }

  @Test
  fun conflictingTopologyRejectsWholeBatchWithoutPartialMutation() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("application", EventScopeType.APPLICATION)
    val firstWorkspace = scope("workspace-a", EventScopeType.WORKSPACE, application)
    val secondWorkspace = scope("workspace-b", EventScopeType.WORKSPACE, application)
    val firstProject = scope("shared-project", EventScopeType.PROJECT, firstWorkspace)
    val conflictingProject = scope("shared-project", EventScopeType.PROJECT, secondWorkspace)

    registry.register(
      "existing.topic",
      firstProject,
      EventScopeMatcher.Mode.EXACT,
      "existing",
    )

    assertThrows(IllegalArgumentException::class.java) {
      registry.registerAll(
        listOf(
          SubscriptionSpec(
            topicId = "new.topic",
            scope = firstWorkspace,
            value = "must-not-be-installed",
          ),
          SubscriptionSpec(
            topicId = "existing.topic",
            scope = conflictingProject,
            value = "conflicting",
          ),
        ),
      )
    }

    assertEquals(1, registry.size)
    assertEquals(0, registry.forEachMatching("new.topic", firstWorkspace) { })
    val existing = ArrayList<String>()
    assertEquals(1, registry.forEachMatching("existing.topic", firstProject, existing::add))
    assertEquals(listOf("existing"), existing)
  }

  @Test
  fun validatesConflictsBetweenEntriesInsideTheSameBatch() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("application", EventScopeType.APPLICATION)
    val firstWorkspace = scope("workspace-a", EventScopeType.WORKSPACE, application)
    val secondWorkspace = scope("workspace-b", EventScopeType.WORKSPACE, application)
    val firstProject = scope("shared-project", EventScopeType.PROJECT, firstWorkspace)
    val conflictingProject = scope("shared-project", EventScopeType.PROJECT, secondWorkspace)

    assertThrows(IllegalArgumentException::class.java) {
      registry.registerAll(
        listOf(
          SubscriptionSpec("topic", firstProject, value = "first"),
          SubscriptionSpec("topic", conflictingProject, value = "second"),
        ),
      )
    }

    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("topic", firstProject) { })
  }

  @Test
  fun largeBatchIsVisibleAsOneCompleteSetAndReleasesAllEntries() {
    val registry = SubscriptionRegistry<Int>()
    val workspace = scope("workspace", EventScopeType.WORKSPACE)
    val specifications = List(1_024) { index ->
      SubscriptionSpec(
        topicId = "workspace.events",
        scope = workspace,
        value = index,
      )
    }

    val group = registry.registerAll(specifications)
    assertEquals(1_024, group.size)
    assertEquals(1_024, registry.size)

    val received = HashSet<Int>()
    assertEquals(1_024, registry.forEachMatching("workspace.events", workspace, received::add))
    assertEquals((0 until 1_024).toSet(), received)

    group.close()
    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("workspace.events", workspace) { })
  }

  @Test
  fun closingBatchKeepsAnAlreadyCapturedDispatchSnapshotStable() = runBlocking {
    val registry = SubscriptionRegistry<String>()
    val workspace = scope("workspace", EventScopeType.WORKSPACE)
    val entered = CompletableDeferred<Unit>()
    val resume = CompletableDeferred<Unit>()
    val received = ArrayList<String>()
    val group = registry.registerAll(
      listOf(
        SubscriptionSpec("events", workspace, value = "first"),
        SubscriptionSpec("events", workspace, value = "second"),
      ),
    )

    val dispatch = launch {
      registry.forEachMatchingSuspending("events", workspace) { value ->
        received += value
        if (value == "first") {
          entered.complete(Unit)
          resume.await()
        }
      }
    }

    entered.await()
    group.close()
    resume.complete(Unit)
    dispatch.join()

    assertEquals(2, received.size)
    assertEquals(setOf("first", "second"), received.toSet())
    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("events", workspace) { })
  }

  @Test
  fun concurrentGroupCloseExecutesTheReleaseActionExactlyOnce() {
    val releaseCalls = AtomicInteger(0)
    val group = SubscriptionRegistrationGroup(size = 1) {
      releaseCalls.incrementAndGet()
    }
    val threads = List(16) { Thread { group.close() } }

    threads.forEach(Thread::start)
    threads.forEach(Thread::join)

    assertTrue(group.isClosed)
    assertEquals(1, releaseCalls.get())
  }

  @Test
  fun emptyBatchReturnsAnAlreadyCloseableNoOpLease() {
    val registry = SubscriptionRegistry<String>()
    val group = registry.registerAll(emptyList())

    assertEquals(0, group.size)
    assertFalse(group.isClosed)
    group.close()
    group.close()
    assertTrue(group.isClosed)
    assertEquals(0, registry.size)
  }

  private fun scope(
    id: String,
    type: EventScopeType,
    parent: EventScope? = null,
  ) = EventScope(ScopeId(id), type, parent)
}
