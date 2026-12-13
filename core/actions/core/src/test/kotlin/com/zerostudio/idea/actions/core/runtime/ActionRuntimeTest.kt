package com.zerostudio.idea.actions.core.runtime

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionCapabilities
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrationResult
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.state.ActionStateKey
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupProvider
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupRequest
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupResult
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.DynamicGroupNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRuntimeTest {
  @Test
  fun providerRegistrationAndRemovalAreOwnedByRuntime() {
    val runtime = newRuntime()
    val provider = TestProvider()
    val registration = runtime.registerProvider(provider)

    assertNotNull(runtime.actionSnapshots.value[TestProvider.ACTION_ID])
    assertTrue(runtime.actionSnapshots.value.actions.any { it.definition.providerId == TestProvider.PROVIDER_ID })
    val stateKey = ActionStateKey(
      TestProvider.ACTION_ID,
      ActionContextId("editor-session-1"),
    )
    runtime.publishActionState(
      TestProvider.ACTION_ID,
      stateKey.contextId,
      ActionState(revision = ActionRevision(1L)),
    )
    assertFalse(registration.isClosed)

    registration.close()

    assertNull(runtime.actionSnapshots.value[TestProvider.ACTION_ID])
    assertNull(runtime.actionState(TestProvider.ACTION_ID, stateKey.contextId))
    assertFalse(runtime.actionSnapshots.value.actions.any { it.definition.providerId == TestProvider.PROVIDER_ID })
    assertTrue(registration.isClosed)
    runtime.close()
  }

  @Test
  fun staleProviderLeaseCannotClearStateOwnedByANewerRegistration() {
    val runtime = newRuntime()
    val staleRegistration = runtime.registerProvider(TestProvider())

    assertTrue(runtime.unregisterProvider(TestProvider.PROVIDER_ID))
    val currentRegistration = runtime.registerProvider(TestProvider())
    val contextId = ActionContextId("editor-session-1")
    val currentState = ActionState(revision = ActionRevision(2L))
    runtime.publishActionState(TestProvider.ACTION_ID, contextId, currentState)

    staleRegistration.close()

    assertFalse(currentRegistration.isClosed)
    assertNotNull(runtime.actionSnapshots.value[TestProvider.ACTION_ID])
    assertEquals(currentState, runtime.actionState(TestProvider.ACTION_ID, contextId))

    currentRegistration.close()
    assertNull(runtime.actionState(TestProvider.ACTION_ID, contextId))
    runtime.close()
  }

  @Test
  fun explicitProviderRemovalClearsProviderActionState() {
    val runtime = newRuntime()
    runtime.registerProvider(TestProvider())
    val stateKey = ActionStateKey(
      TestProvider.ACTION_ID,
      ActionContextId("editor-session-1"),
    )
    runtime.publishActionState(
      TestProvider.ACTION_ID,
      stateKey.contextId,
      ActionState(revision = ActionRevision(1L)),
    )
    assertNotNull(runtime.actionState(TestProvider.ACTION_ID, stateKey.contextId))

    assertTrue(runtime.unregisterProvider(TestProvider.PROVIDER_ID))
    assertNull(runtime.actionSnapshots.value[TestProvider.ACTION_ID])
    assertNull(runtime.actionState(TestProvider.ACTION_ID, stateKey.contextId))
    assertFalse(runtime.unregisterProvider(TestProvider.PROVIDER_ID))
    runtime.close()
  }

  @Test
  fun closeIsIdempotentAndRejectsNewRegistrations() {
    val runtime = newRuntime()
    runtime.registerProvider(TestProvider())

    runtime.close()
    runtime.close()

    assertTrue(runtime.isClosed)
    assertNull(runtime.actionSnapshots.value[TestProvider.ACTION_ID])
    try {
      runtime.registerProvider(TestProvider())
      throw AssertionError("Registration after close must fail")
    } catch (_: IllegalStateException) {
      // Expected lifecycle rejection.
    }
  }

  @Test
  fun shortcutRegistrationIsBoundToRegisteredActionsAndRuntimeLifetime() {
    val runtime = newRuntime()
    runtime.registerProvider(TestProvider())
    val editorScope = ShortcutScope.editor(
      ShortcutScope.project(ShortcutScope.application("application"), "project"),
      "editor-session-1",
    )
    val shortcut = Shortcut(
      strokes = listOf(
        ShortcutStroke(ShortcutKey.C, setOf(ShortcutModifier.CTRL)),
      ),
      scope = editorScope,
    )

    val result = runtime.registerShortcut(TestProvider.ACTION_ID, shortcut)

    assertTrue(result is ShortcutRegistrationResult.Registered)
    assertEquals(1, runtime.shortcutSnapshot.bindings.size)
    (result as ShortcutRegistrationResult.Registered).handle.close()
    assertTrue(runtime.shortcutSnapshot.bindings.isEmpty())

    runtime.close()
    try {
      runtime.registerShortcut(TestProvider.ACTION_ID, shortcut)
      throw AssertionError("Shortcut registration after close must fail")
    } catch (_: IllegalStateException) {
      // Expected lifecycle rejection.
    }
  }

  @Test
  fun actionStateCannotBePublishedForAnUnregisteredAction() {
    val runtime = newRuntime()
    try {
      runtime.publishActionState(
        ActionId("missing.action"),
        ActionContextId("editor-session-1"),
        ActionState(revision = ActionRevision(1L)),
      )
      throw AssertionError("State for an unregistered action must be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected registry ownership validation.
    } finally {
      runtime.close()
    }
  }

  @Test
  fun resolvesDynamicGroupContinuationThroughRuntimeOwnedProviderSnapshot() = runBlocking {
    val runtime = newRuntime()
    runtime.registerProvider(TestProvider())
    val providerId = ActionProviderId("test.editor.dynamic")
    val requestedTokens = mutableListOf<String?>()
    runtime.registerDynamicGroupProvider(object : ActionDynamicGroupProvider {
      override val providerId = providerId

      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        requestedTokens += request.pageToken
        return if (request.pageToken == null) {
          ActionDynamicGroupResult(
            nodes = listOf(
              com.zerostudio.idea.actions.core.tree.ActionNode(
                ActionNodeId("dynamic.first"),
                TestProvider.ACTION_ID,
              ),
            ),
            nextPageToken = "page.2",
          )
        } else {
          ActionDynamicGroupResult(
            nodes = listOf(
              com.zerostudio.idea.actions.core.tree.ActionNode(
                ActionNodeId("dynamic.second"),
                TestProvider.ACTION_ID,
              ),
            ),
          )
        }
      }
    })
    val context = ActionContext(
      id = ActionContextId("editor-session-1"),
      revision = ActionRevision(1L),
      editorSessionId = "editor-session-1",
    )
    val tree = ActionTreeDefinition(
      id = ActionTreeId("editor.dynamic"),
      children = listOf(
        DynamicGroupNode(
          id = ActionNodeId("dynamic.group"),
          providerId = providerId,
          groupKey = "recent",
          pageSize = 10,
        ),
      ),
    )

    val firstPage = runtime.resolveTree(tree, context)
    val firstGroup = firstPage.nodes.single() as
      com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Group
    val continuation = requireNotNull(firstGroup.continuation)
    assertEquals("page.2", continuation.nextPageToken)

    val secondPage = runtime.resolveNextPage(continuation, tree, context)

    assertEquals(listOf(null, "page.2"), requestedTokens)
    assertEquals(1, secondPage.nodes.size)
    assertEquals(
      ActionNodeId("dynamic.second"),
      (secondPage.nodes.single() as
        com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Action).id,
    )
    assertNull(secondPage.continuation)
    runtime.close()
  }

  @Test
  fun resolvesAgainstThePublishedActionRegistrySnapshot() = runBlocking {
    val runtime = newRuntime()
    runtime.registerProvider(TestProvider())
    val context = ActionContext(
      id = ActionContextId("editor-session-1"),
      revision = ActionRevision(1L),
      editorSessionId = "editor-session-1",
    )
    val tree = com.zerostudio.idea.actions.core.tree.ActionTreeDefinition(
      id = com.zerostudio.idea.actions.core.model.ActionTreeId("editor.context"),
      children = listOf(
        com.zerostudio.idea.actions.core.tree.ActionNode(
          id = com.zerostudio.idea.actions.core.model.ActionNodeId("copy"),
          actionId = TestProvider.ACTION_ID,
        ),
      ),
    )

    val snapshot = runtime.resolveTree(tree, context)

    assertEquals(1, snapshot.nodes.size)
    assertTrue(snapshot.nodes.single() is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Action)
    runtime.close()
  }

  private fun newRuntime() = ActionRuntime(
    dispatchers = ActionExecutionDispatchers(
      main = Dispatchers.Unconfined,
      cpu = Dispatchers.Default,
      io = Dispatchers.IO,
      inherit = Dispatchers.Default,
    ),
  )

  private class TestProvider : ActionProvider {
    override val id = PROVIDER_ID
    override fun actions(): Collection<ActionHandler> = listOf(
      object : ActionHandler {
        override val definition = ActionDefinition(
          id = ACTION_ID,
          providerId = PROVIDER_ID,
          title = "Copy",
          capabilities = ActionCapabilities(),
        )

        override suspend fun evaluate(context: ActionContext) = ActionState(
          visible = true,
          enabled = true,
          revision = context.revision,
        )

        override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
      },
    )

    companion object {
      val PROVIDER_ID = ActionProviderId("test.editor")
      val ACTION_ID = ActionId("test.editor.copy")
    }
  }
}
