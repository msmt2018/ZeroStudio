package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionTreeResolverTest {
  @Test
  fun resolvesActionsInStableOrderAndEvaluatesDuplicateActionIdsOnce() = runBlocking {
    val registry = DefaultActionRegistry()
    val cutCalls = AtomicInteger()
    registry.register(handler("editor.cut", order = 20, calls = cutCalls))
    registry.register(handler("editor.copy", order = 10))

    val tree = ActionTreeDefinition(
      ActionTreeId("editor.context"),
      listOf(
        SeparatorNode(ActionNodeId("separator.leading"), order = -1),
        ActionNode(ActionNodeId("cut.first"), ActionId("editor.cut")),
        ActionNode(ActionNodeId("copy"), ActionId("editor.copy")),
        ActionNode(ActionNodeId("cut.second"), ActionId("editor.cut")),
        SeparatorNode(ActionNodeId("separator.trailing"), order = 100),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(tree, context(), registry.snapshots.value)

    val actions = snapshot.nodes.filterIsInstance<ResolvedActionTreeNode.Action>()
    assertEquals(
      listOf(ActionId("editor.copy"), ActionId("editor.cut"), ActionId("editor.cut")),
      actions.map { it.definition.id },
    )
    assertEquals(1, cutCalls.get())
    assertTrue(snapshot.nodes.none { it is ResolvedActionTreeNode.Separator })
  }

  @Test
  fun hiddenActionsAreRemovedAndEmptyGroupsFollowVisibilityPolicy() = runBlocking {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.hidden", state = ActionState(visible = false)))
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.context"),
      listOf(
        GroupNode(
          id = ActionNodeId("hidden.group"),
          title = "Hidden",
          children = listOf(ActionNode(ActionNodeId("hidden.action"), ActionId("editor.hidden"))),
        ),
        GroupNode(
          id = ActionNodeId("always.group"),
          title = "Always",
          children = emptyList(),
          visibilityPolicy = GroupVisibilityPolicy.ALWAYS,
          enabledPolicy = GroupEnabledPolicy.ALWAYS,
        ),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(tree, context(), registry.snapshots.value)

    assertEquals(1, snapshot.nodes.size)
    val group = snapshot.nodes.single() as ResolvedActionTreeNode.Group
    assertEquals(ActionNodeId("always.group"), group.id)
    assertTrue(group.enabled)
    assertTrue(group.children.isEmpty())
  }

  @Test
  fun failedEvaluationHidesOnlyTheFailedActionAndReportsDiagnostic() = runBlocking {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.copy"))
    registry.register(handler("editor.cut", failure = IllegalStateException("editor unavailable")))
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.context"),
      listOf(
        ActionNode(ActionNodeId("copy"), ActionId("editor.copy")),
        ActionNode(ActionNodeId("cut"), ActionId("editor.cut")),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(tree, context(), registry.snapshots.value)

    assertEquals(1, snapshot.nodes.filterIsInstance<ResolvedActionTreeNode.Action>().size)
    assertEquals(ActionId("editor.cut"), snapshot.failures.single().actionId)
    assertEquals("editor unavailable", snapshot.failures.single().message)
  }


  @Test
  fun neverVisibleGroupsDoNotEvaluateTheirActions() = runBlocking {
    val registry = DefaultActionRegistry()
    val calls = AtomicInteger()
    registry.register(handler("editor.hidden", calls = calls))
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.context"),
      listOf(
        GroupNode(
          id = ActionNodeId("never.group"),
          children = listOf(ActionNode(ActionNodeId("never.action"), ActionId("editor.hidden"))),
          visibilityPolicy = GroupVisibilityPolicy.NEVER,
        ),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(tree, context(), registry.snapshots.value)

    assertTrue(snapshot.nodes.isEmpty())
    assertEquals(0, calls.get())
  }

  @Test
  fun rejectsTreesBeyondTheSupportedNestingDepth() {
    var node: ActionTreeNode =
      ActionNode(ActionNodeId("deep.action"), ActionId("editor.deep"))
    repeat(64) { depth ->
      node = GroupNode(
        id = ActionNodeId("deep.group." + depth),
        children = listOf(node),
      )
    }

    assertThrows(IllegalArgumentException::class.java) {
      ActionTreeDefinition(ActionTreeId("editor.deep-tree"), listOf(node))
    }
  }

  private fun context() = ActionContext(
    id = ActionContextId("editor-session-1"),
    revision = ActionRevision(1L),
    editorSessionId = "editor-session-1",
  )

  private fun handler(
    id: String,
    order: Int = 0,
    state: ActionState = ActionState(),
    calls: AtomicInteger? = null,
    failure: Exception? = null,
  ): ActionHandler {
    val definition = ActionDefinition(
      id = ActionId(id),
      providerId = ActionProviderId("editor.core"),
      title = id,
      order = order,
    )
    return object : ActionHandler {
      override val definition = definition
      override suspend fun evaluate(context: ActionContext): ActionState {
        calls?.incrementAndGet()
        failure?.let { throw it }
        return state
      }
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    }
  }
}
