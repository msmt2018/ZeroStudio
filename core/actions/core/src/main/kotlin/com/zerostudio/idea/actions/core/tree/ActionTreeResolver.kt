package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.registry.RegistrySnapshot
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Resolves a declarative tree into a stable presentation snapshot.
 *
 * Every unique action is evaluated once per resolution. Evaluations are bounded and isolated;
 * cancellation is propagated, while a failed action evaluation hides only that action.
 */
class ActionTreeResolver(
  private val evaluationDispatcher: CoroutineDispatcher = Dispatchers.Default,
  maxConcurrentEvaluations: Int = 8,
) {
  private val evaluationSemaphore = Semaphore(maxConcurrentEvaluations)

  init { require(maxConcurrentEvaluations > 0) }

  suspend fun resolve(
    definition: ActionTreeDefinition,
    context: ActionContext,
    registry: RegistrySnapshot,
  ): ActionTreeSnapshot = coroutineScope {
    val actionIds = LinkedHashSet<ActionId>()
    collectActionIds(definition.children, actionIds)

    val failures = ConcurrentHashMap<ActionId, ActionEvaluationFailure>()
    val states = actionIds.map { actionId ->
      async(evaluationDispatcher) {
        actionId to evaluationSemaphore.withPermit {
          val registered = registry[actionId]
          if (registered == null) {
            null
          } else {
            evaluateSafely(actionId, registered.handler, context, failures)
          }
        }
      }
    }.awaitAll().toMap()

    val resolved = resolveNodes(definition.children, states)
    ActionTreeSnapshot(
      treeId = definition.id,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      nodes = normalizeSeparators(resolved),
      failures = failures.values.sortedBy { it.actionId.value },
    )
  }

  private suspend fun evaluateSafely(
    actionId: ActionId,
    handler: ActionHandler,
    context: ActionContext,
    failures: MutableMap<ActionId, ActionEvaluationFailure>,
  ): ActionState? =
    try {
      handler.evaluate(context)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Throwable) {
      failures[actionId] = ActionEvaluationFailure(
        actionId = actionId,
        message = failure.message?.takeIf(String::isNotBlank) ?: failure::class.java.simpleName,
      )
      null
    }

  private fun collectActionIds(nodes: List<ActionTreeNode>, destination: MutableSet<ActionId>) {
    nodes.forEach { node ->
      when (node) {
        is ActionNode -> destination += node.actionId
        is GroupNode -> collectActionIds(node.children, destination)
        is SubmenuNode -> collectActionIds(node.children, destination)
        is SeparatorNode, is HeaderNode -> Unit
      }
    }
  }

  private fun resolveNodes(
    nodes: List<ActionTreeNode>,
    states: Map<ActionId, ActionState?>,
  ): List<ResolvedActionTreeNode> {
    val result = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.sortedWith(compareBy<ActionTreeNode> { it.order }.thenBy { it.id.value }).forEach { node ->
      when (node) {
        is ActionNode -> {
          val state = states[node.actionId] ?: return@forEach
          if (!state.visible) return@forEach
          val registeredDefinition = currentDefinitions[node.actionId]
          if (registeredDefinition != null) {
            result += ResolvedActionTreeNode.Action(node.id, registeredDefinition, state, node.order)
          }
        }
        is GroupNode -> {
          val children = resolveNodes(node.children, states)
          val visible = when (node.visibilityPolicy) {
            GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE -> children.isNotEmpty()
            GroupVisibilityPolicy.ALWAYS -> true
            GroupVisibilityPolicy.NEVER -> false
          }
          if (!visible) return@forEach
          val enabledChildren = children.count(::isEnabledNode)
          val enabled = when (node.enabledPolicy) {
            GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED -> enabledChildren > 0
            GroupEnabledPolicy.WHEN_ALL_CHILDREN_ENABLED -> children.isNotEmpty() && enabledChildren == children.size
            GroupEnabledPolicy.ALWAYS -> true
            GroupEnabledPolicy.NEVER -> false
          }
          result += ResolvedActionTreeNode.Group(node.id, node.title, enabled, normalizeSeparators(children), node.order)
        }
        is SubmenuNode -> {
          val children = normalizeSeparators(resolveNodes(node.children, states))
          if (children.isNotEmpty()) {
            result += ResolvedActionTreeNode.Submenu(
              node.id, node.title, children.any(::isEnabledNode), children, node.order,
            )
          }
        }
        is SeparatorNode -> result += ResolvedActionTreeNode.Separator(node.id, node.order)
        is HeaderNode -> result += ResolvedActionTreeNode.Header(node.id, node.title, node.order)
      }
    }
    return result
  }

  private fun isEnabledNode(node: ResolvedActionTreeNode): Boolean =
    when (node) {
      is ResolvedActionTreeNode.Action -> node.state.enabled && !node.state.loading
      is ResolvedActionTreeNode.Group -> node.enabled
      is ResolvedActionTreeNode.Submenu -> node.enabled
      is ResolvedActionTreeNode.Separator, is ResolvedActionTreeNode.Header -> false
    }

  private fun normalizeSeparators(
    nodes: List<ResolvedActionTreeNode>,
  ): List<ResolvedActionTreeNode> {
    val result = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.forEach { node ->
      if (node !is ResolvedActionTreeNode.Separator ||
        (result.isNotEmpty() && result.last() !is ResolvedActionTreeNode.Separator)
      ) {
        result += node
      }
    }
    while (result.lastOrNull() is ResolvedActionTreeNode.Separator) result.removeAt(result.lastIndex)
    return result
  }

  private lateinit var currentDefinitions: Map<ActionId, com.zerostudio.idea.actions.core.model.ActionDefinition>
}
