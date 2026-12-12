package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.joinAll
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionRegistryTest {
  @Test
  fun exactAndDescendantRegistrationsMatchWithoutCrossingSiblingScopes() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("app", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val projectA = scope("project-a", EventScopeType.PROJECT, workspace)
    val documentA = scope("document-a", EventScopeType.DOCUMENT, projectA)
    val editorA = scope("editor-a", EventScopeType.EDITOR_INSTANCE, documentA)
    val projectB = scope("project-b", EventScopeType.PROJECT, workspace)

    registry.register("editor.events", application, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS, "app")
    registry.register("editor.events", projectA, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS, "project-a")
    registry.register("editor.events", documentA, EventScopeMatcher.Mode.EXACT, "document-a")
    registry.register("editor.events", projectB, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS, "project-b")

    val received = ArrayList<String>()
    assertEquals(2, registry.forEachMatching("editor.events", editorA, received::add))
    assertEquals(listOf("project-a", "app"), received)

    received.clear()
    assertEquals(3, registry.forEachMatching("editor.events", documentA, received::add))
    assertEquals(listOf("document-a", "project-a", "app"), received)

    received.clear()
    assertEquals(2, registry.forEachMatching("editor.events", projectB, received::add))
    assertEquals(listOf("project-b", "app"), received)
  }

  @Test
  fun closingRegistrationIsIdempotentAndUpdatesFutureDispatches() {
    val registry = SubscriptionRegistry<Int>()
    val project = scope("project", EventScopeType.PROJECT)
    val document = scope("document", EventScopeType.DOCUMENT, project)
    val registration = registry.register(
      "document.changed",
      project,
      EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      7,
    )

    assertEquals(1, registry.size)
    assertEquals(1, registry.forEachMatching("document.changed", document) { })
    registration.close()
    registration.close()

    assertTrue(registration.isClosed)
    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("document.changed", document) { })
  }

  @Test
  fun dispatchUsesStableSnapshotWhenCallbackMutatesRegistry() {
    val registry = SubscriptionRegistry<String>()
    val project = scope("project", EventScopeType.PROJECT)
    val calls = ArrayList<String>()
    val second = registry.register("events", project, value = "second")
    registry.register("events", project, value = "first")

    registry.forEachMatching("events", project) { value ->
      calls += value
      if (value == "first") second.close()
    }

    assertEquals(listOf("second", "first"), calls)
    calls.clear()
    registry.forEachMatching("events", project, calls::add)
    assertEquals(listOf("first"), calls)
  }

  @Test
  fun suspendingDispatchRetainsSnapshotAcrossConcurrentUnregistration() = runBlocking {
    val registry = SubscriptionRegistry<String>()
    val project = scope("project", EventScopeType.PROJECT)
    val entered = CompletableDeferred<Unit>()
    val resume = CompletableDeferred<Unit>()
    val calls = ArrayList<String>()
    val removed = registry.register("events", project, value = "removed")
    registry.register("events", project, value = "retained")

    val dispatch = launch {
      registry.forEachMatchingSuspending("events", project) { value ->
        calls += value
        if (value == "removed") {
          entered.complete(Unit)
          resume.await()
        }
      }
    }

    entered.await()
    removed.close()
    resume.complete(Unit)
    dispatch.join()

    assertEquals(listOf("removed", "retained"), calls)
    calls.clear()
    assertEquals(1, registry.forEachMatching("events", project, calls::add))
    assertEquals(listOf("retained"), calls)
  }

  @Test
  fun clearRemovesAllTopicsAndMakesExistingHandlesSafeToClose() {
    val registry = SubscriptionRegistry<String>()
    val scope = scope("workspace", EventScopeType.WORKSPACE)
    val first = registry.register("one", scope, value = "1")
    val second = registry.register("two", scope, value = "2")

    registry.clear()
    first.close()
    second.close()

    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("one", scope) { })
    assertEquals(0, registry.forEachMatching("two", scope) { })
    assertTrue(first.isClosed)
    assertTrue(second.isClosed)
  }

  @Test
  fun ignoresUnrelatedTopicsAndReturnsZeroForNoMatches() {
    val registry = SubscriptionRegistry<String>()
    val registeredScope = scope("project", EventScopeType.PROJECT)
    val otherScope = scope("other", EventScopeType.PROJECT)
    registry.register("topic.one", registeredScope, value = "one")

    assertEquals(0, registry.forEachMatching("topic.two", registeredScope) { })
    assertEquals(0, registry.forEachMatching("topic.one", otherScope) { })
  }

  @Test
  fun rejectsConflictingParentTopologyForAnAlreadyRegisteredScopeIdentity() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("app", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val registeredProject = scope("project", EventScopeType.PROJECT, workspace)
    registry.register(
      "project.events",
      registeredProject,
      EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      "project-listener",
    )

    val otherWorkspace = scope("other-workspace", EventScopeType.WORKSPACE, application)
    val conflictingProject = scope("project", EventScopeType.PROJECT, otherWorkspace)
    val conflictingDocument = scope("document", EventScopeType.DOCUMENT, conflictingProject)

    try {
      registry.forEachMatching("project.events", conflictingDocument) { }
      throw AssertionError("Expected conflicting scope topology to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("Conflicting event scope topology"))
    }
  }

  @Test
  fun releasesScopeTopologyWhenItsLastRegistrationIsClosed() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("app", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    val registration = registry.register(
      "project.events",
      project,
      EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      "listener",
    )

    registration.close()

    val alternateWorkspace = scope("alternate-workspace", EventScopeType.WORKSPACE, application)
    val alternateProject = scope("project", EventScopeType.PROJECT, alternateWorkspace)
    val received = ArrayList<String>()
    registry.register(
      "project.events",
      alternateProject,
      EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      "alternate-listener",
    )
    assertEquals(1, registry.forEachMatching("project.events", alternateProject, received::add))
    assertEquals(listOf("alternate-listener"), received)
  }

  @Test
  fun rejectsConflictingTopologyDuringRegistrationWithoutPartialMutation() {
    val registry = SubscriptionRegistry<String>()
    val application = scope("app", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    registry.register("project.events", project, value = "original")

    val otherWorkspace = scope("other-workspace", EventScopeType.WORKSPACE, application)
    val conflictingProject = scope("project", EventScopeType.PROJECT, otherWorkspace)
    try {
      registry.register("project.events", conflictingProject, value = "conflicting")
      throw AssertionError("Expected conflicting registration topology to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("Conflicting scope topology"))
    }

    assertEquals(1, registry.size)
    val received = ArrayList<String>()
    assertEquals(1, registry.forEachMatching("project.events", project, received::add))
    assertEquals(listOf("original"), received)
  }

  @Test
  fun concurrentRegistrationRemovalAndSnapshotDispatchRemainConsistent() = runBlocking {
    val registry = SubscriptionRegistry<Int>()
    val project = scope("stress-project", EventScopeType.PROJECT)
    val identities = AtomicInteger()
    val dispatchCount = AtomicInteger()

    val workers = List(6) { worker ->
      launch(Dispatchers.Default) {
        repeat(1_000) {
          if (worker < 4) {
            val value = identities.incrementAndGet()
            val lease = registry.register("stress.events", project, value = value)
            // Dispatch sees one immutable snapshot; each registration identity must occur
            // no more than once even while other workers rebuild and publish snapshots.
            val seen = ConcurrentHashMap.newKeySet<Int>()
            registry.forEachMatching("stress.events", project) { matched ->
              check(seen.add(matched)) { "Duplicate registration in one routing snapshot: $matched" }
            }
            dispatchCount.incrementAndGet()
            lease.close()
            lease.close()
          } else {
            val seen = ConcurrentHashMap.newKeySet<Int>()
            registry.forEachMatching("stress.events", project) { matched ->
              check(seen.add(matched)) { "Duplicate registration in one routing snapshot: $matched" }
            }
            dispatchCount.incrementAndGet()
          }
        }
      }
    }
    workers.joinAll()

    assertEquals(4_000, identities.get())
    assertEquals(6_000, dispatchCount.get())
    assertEquals(0, registry.size)
    assertEquals(0, registry.forEachMatching("stress.events", project) { })
  }

  private fun scope(
    id: String,
    type: EventScopeType,
    parent: EventScope? = null,
  ) = EventScope(ScopeId(id), type, parent)
}
