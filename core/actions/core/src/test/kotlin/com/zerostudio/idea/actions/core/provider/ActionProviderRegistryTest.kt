package com.zerostudio.idea.actions.core.provider

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionProviderRegistryTest {
  @Test
  fun providerRegistrationInstallsAllActionsAndCloseRemovesOnlyItsActions() {
    val actions = DefaultActionRegistry()
    val providers = ActionProviderRegistry(actions)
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
