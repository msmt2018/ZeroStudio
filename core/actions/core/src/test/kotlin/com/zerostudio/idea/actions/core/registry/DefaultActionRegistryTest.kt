package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultActionRegistryTest {
  @Test fun rejectsDuplicateIdsUnlessReplacementIsExplicit() {
    val registry = DefaultActionRegistry()
    val first = handler("editor.undo")
    val second = handler("editor.undo")
    registry.register(first)
    assertThrows(IllegalStateException::class.java) { registry.register(second) }
    registry.register(second, RegistrationMode.REPLACE_EXISTING)
    assertEquals(second, registry.find(ActionId("editor.undo")))
  }

  @Test fun staleRegistrationCannotRemoveReplacement() {
    val registry = DefaultActionRegistry()
    val first = registry.register(handler("editor.undo"))
    val replacement = handler("editor.undo")
    registry.register(replacement, RegistrationMode.REPLACE_EXISTING)
    first.close()
    assertEquals(replacement, registry.find(ActionId("editor.undo")))
  }

  @Test fun registrationCloseIsIdempotent() {
    val registry = DefaultActionRegistry()
    val registration = registry.register(handler("editor.redo"))
    registration.close()
    registration.close()
    assertTrue(registration.isClosed)
    assertNull(registry.find(ActionId("editor.redo")))
    assertEquals(2L, registry.snapshots.value.version)
  }

  @Test fun providerRemovalIsScoped() {
    val registry = DefaultActionRegistry()
    val editorUndo = registry.register(handler("editor.undo", "editor.core"))
    registry.register(handler("editor.redo", "editor.core"))
    registry.register(handler("file.save", "file.core"))
    assertEquals(2, registry.unregisterProvider(ActionProviderId("editor.core")))
    assertTrue(editorUndo.isClosed)
    assertNull(registry.find(ActionId("editor.undo")))
    assertNotNull(registry.find(ActionId("file.save")))
  }

  @Test fun queryUsesMetadataAndStableOrdering() {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.redo", title = "Redo", order = 20))
    registry.register(handler("editor.undo", title = "Undo", order = 10))
    registry.register(handler("file.undo", provider = "file.core", title = "Undo file", order = 5))
    val result = registry.query(ActionQuery(
      providerIds = setOf(ActionProviderId("editor.core")), text = "undo",
    ))
    assertEquals(listOf(ActionId("editor.undo")), result.map { it.definition.id })
  }

  @Test fun concurrentRegistrationsPublishCompleteSnapshots() {
    val registry = DefaultActionRegistry()
    val workers = 8
    val perWorker = 100
    val ready = CountDownLatch(workers)
    val start = CountDownLatch(1)
    val pool = Executors.newFixedThreadPool(workers)
    repeat(workers) { worker ->
      pool.execute {
        ready.countDown()
        start.await()
        repeat(perWorker) { index ->
          registry.register(handler("worker" + worker + ".action" + index, "worker" + worker + ".provider"))
        }
      }
    }
    assertTrue(ready.await(5, TimeUnit.SECONDS))
    start.countDown()
    pool.shutdown()
    assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS))
    assertEquals(workers * perWorker, registry.snapshots.value.entries.size)
    assertEquals(workers * perWorker.toLong(), registry.snapshots.value.version)
    assertFalse(registry.snapshots.value.entries.keys.any { it.value.isBlank() })
  }

  @Test
  fun batchRegistrationPublishesOneSnapshotAndRejectsPartialDuplicateBatch() {
    val registry = DefaultActionRegistry()
    val first = handler("editor.undo")
    val second = handler("editor.redo")
    val initialVersion = registry.snapshots.value.version

    registry.registerAll(listOf(first, second))
    assertEquals(initialVersion + 1L, registry.snapshots.value.version)
    assertEquals(2, registry.snapshots.value.entries.size)

    val beforeFailure = registry.snapshots.value
    assertThrows(IllegalStateException::class.java) {
      registry.registerAll(listOf(handler("editor.copy"), handler("editor.undo")))
    }
    assertEquals(beforeFailure.version, registry.snapshots.value.version)
    assertEquals(beforeFailure.entries.keys, registry.snapshots.value.entries.keys)
  }

  @Test fun closeIsIdempotentAndRejectsWrites() {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.undo"))
    registry.close()
    registry.close()
    assertTrue(registry.snapshots.value.entries.isEmpty())
    assertThrows(IllegalStateException::class.java) { registry.register(handler("editor.redo")) }
  }

  private fun handler(id: String, provider: String = "editor.core", title: String = id, order: Int = 0): ActionHandler {
    val definition = ActionDefinition(
      id = ActionId(id), providerId = ActionProviderId(provider), title = title,
      order = order, keywords = listOf("edit", "history"),
    )
    return object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext) = ActionState()
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    }
  }
}
