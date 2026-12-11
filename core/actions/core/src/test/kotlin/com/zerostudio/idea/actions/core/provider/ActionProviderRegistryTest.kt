package com.zerostudio.idea.actions.core.provider

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionProviderRegistryTest {
  @Test
  fun providerRegistrationInstallsAllActionsAndCloseRemovesOnlyItsActions() {
    val actions = DefaultActionRegistry()
    val providers = ActionProviderRegistry(actions, ActionTaskRegistry())
    val editorProvider = provider("editor.core", "editor.undo", "editor.redo")
    val fileProvider = provider("file.core", "file.open")

    val editorRegistration = providers.register(editorProvider)
    val fileRegistration = providers.register(fileProvider)

    assertTrue(providers.contains(ActionProviderId("editor.core")))
    assertEquals(3, actions.snapshots.value.entries.size)
    editorRegistration.close()
    editorRegistration.close()

    assertFalse(providers.contains(ActionProviderId("editor.core")))
    assertTrue(editorRegistration.isClosed)
    assertEquals(1, actions.snapshots.value.entries.size)
    assertFalse(fileRegistration.isClosed)
    assertTrue(actions.find(ActionId("file.open")) != null)
  }

  @Test
  fun unloadingProviderCancelsItsActiveTasks() = runBlocking {
    val actions = DefaultActionRegistry()
    val tasks = ActionTaskRegistry()
    val providers = ActionProviderRegistry(actions, tasks)
    val providerId = ActionProviderId("editor.core")
    val actionId = ActionId("editor.longOperation")
    val started = CompletableDeferred<Unit>()
    val definition = ActionDefinition(
      id = actionId,
      providerId = providerId,
      title = "Long operation",
    )
    val longRunningHandler = object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext) = ActionState()
      override suspend fun execute(request: ActionExecutionRequest): ActionResult {
        started.complete(Unit)
        awaitCancellation()
      }
    }
    val provider = object : ActionProvider {
      override val id = providerId
      override fun actions(): Collection<ActionHandler> = listOf(longRunningHandler)
    }
    val registration = providers.register(provider)
    val dispatcher = ActionDispatcher(
      registry = actions,
      dispatchers = ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
      ),
      taskRegistry = tasks,
    )
    val owner = ActionTaskOwner("owner.provider-unload", dispatcher = Dispatchers.Unconfined)
    val request = ActionExecutionRequest(
      actionId = actionId,
      taskId = ActionTaskId("task.provider-unload"),
      context = ActionContext(
        id = ActionContextId("editor.session"),
        revision = ActionRevision(1L),
      ),
      source = ActionSource.PROGRAMMATIC,
    )
    val task = (dispatcher.dispatch(request, owner) as
      com.zerostudio.idea.actions.core.execution.ActionDispatchResult.Started).task

    started.await()
    registration.close()

    assertEquals(
      ActionResult.Cancelled(com.zerostudio.idea.actions.core.result.ActionCancellation.PROVIDER_UNREGISTERED),
      task.await(),
    )
    assertTrue(registration.isClosed)
    owner.close()
  }

  @Test
  fun duplicateProviderRegistrationDoesNotChangeActionRegistry() {
    val actions = DefaultActionRegistry()
    val providers = ActionProviderRegistry(actions)
    providers.register(provider("editor.core", "editor.undo"))
    val before = actions.snapshots.value

    assertThrows(IllegalStateException::class.java) {
      providers.register(provider("editor.core", "editor.redo"))
    }

    assertEquals(before.version, actions.snapshots.value.version)
    assertEquals(before.entries.keys, actions.snapshots.value.entries.keys)
  }

  @Test
  fun providerCannotRegisterActionsOwnedByAnotherProvider() {
    val actions = DefaultActionRegistry()
    val providers = ActionProviderRegistry(actions)
    val invalid = object : ActionProvider {
      override val id = ActionProviderId("editor.core")
      override fun actions() = listOf(handler("file.open", "file.core"))
    }

    assertThrows(IllegalArgumentException::class.java) { providers.register(invalid) }
    assertTrue(actions.snapshots.value.entries.isEmpty())
  }

  private fun provider(id: String, vararg actionIds: String) = object : ActionProvider {
    override val id = ActionProviderId(id)
    override fun actions(): Collection<ActionHandler> =
      actionIds.map { handler(it, id) }
  }

  private fun handler(id: String, provider: String): ActionHandler {
    val definition = ActionDefinition(
      id = ActionId(id),
      providerId = ActionProviderId(provider),
      title = id,
    )
    return object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext) = ActionState()
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    }
  }
}
