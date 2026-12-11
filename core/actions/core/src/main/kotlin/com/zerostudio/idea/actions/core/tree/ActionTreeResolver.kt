package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.handler.ActionEvaluationCachePolicy
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.registry.RegistrySnapshot
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Resolves a declarative tree into a stable presentation snapshot.
 *
 * Every unique action is evaluated once per resolution. Evaluations are bounded and isolated;
 * cancellation is propagated, while a failed action evaluation hides only that action.
 */
class ActionTreeResolver(
  private val evaluationDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val maxConcurrentEvaluations: Int = 8,
  private val maxCachedSnapshots: Int = 256,
) {
  private data class CacheKey(
    val treeId: ActionTreeId,
    val treeRevision: Long,
    val contextId: ActionContextId,
    val contextRevision: ActionRevision,
    val registryVersion: Long,
  )

  private val cacheLock = Any()
  private val cache = LinkedHashMap<CacheKey, ActionTreeSnapshot>(16, 0.75f, true)

  init {
    require(maxConcurrentEvaluations > 0)
    require(maxCachedSnapshots >= 0)
  }

  val cachedSnapshotCount: Int get() = synchronized(cacheLock) { cache.size }

  fun invalidateContext(contextId: ActionContextId) {
    synchronized(cacheLock) {
      cache.keys.removeAll { it.contextId == contextId }
    }
  }

  fun invalidateTree(treeId: ActionTreeId) {
    synchronized(cacheLock) {
      cache.keys.removeAll { it.treeId == treeId }
    }
  }

  fun clearCache() {
    synchronized(cacheLock) { cache.clear() }
  }

  private fun cached(key: CacheKey): ActionTreeSnapshot? =
    synchronized(cacheLock) { cache[key] }

  private fun cache(key: CacheKey, snapshot: ActionTreeSnapshot) {
    if (maxCachedSnapshots == 0) return
    synchronized(cacheLock) {
      cache[key] = snapshot
      while (cache.size > maxCachedSnapshots) {
        val eldest = cache.entries.iterator()
        if (!eldest.hasNext()) break
        eldest.next()
        eldest.remove()
      }
    }
  }

  suspend fun resolve(
    definition: ActionTreeDefinition,
    context: ActionContext,
    registry: RegistrySnapshot,
  ): ActionTreeSnapshot = coroutineScope {
    val actionIds = LinkedHashSet<ActionId>()
    collectActionIds(definition.children, actionIds)
    val orderedIds = actionIds.toList()
    val cacheKey = CacheKey(
      treeId = definition.id,
      treeRevision = definition.revision,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
    )
    val canCache = orderedIds.all { actionId ->
      registry[actionId]?.handler?.evaluationCachePolicy ==
        ActionEvaluationCachePolicy.CONTEXT_REVISION
    }
    if (canCache) cached(cacheKey)?.let { return@coroutineScope it }

    val failures = ConcurrentLinkedQueue<ActionEvaluationFailure>()
    val outcomes = arrayOfNulls<EvaluatedAction>(orderedIds.size)
    val nextIndex = AtomicInteger(0)
    val workerCount = minOf(maxConcurrentEvaluations, orderedIds.size)

    // Bound coroutine creation as well as active handler evaluation.
    coroutineScope {
      repeat(workerCount) {
        launch(evaluationDispatcher) {
          while (true) {
            val index = nextIndex.getAndIncrement()
            if (index >= orderedIds.size) break
            val actionId = orderedIds[index]
            val registered = registry[actionId]
            if (registered == null) {
              failures += ActionEvaluationFailure(actionId, "Action is not registered")
            } else {
              outcomes[index] = evaluateSafely(
                actionId, registered.definition, registered.handler, context, failures,
              )
            }
          }
        }
      }
    }
    val evaluatedById = orderedIds.indices.associate { orderedIds[it] to outcomes[it] }

    val resolved = resolveNodes(definition.children, evaluatedById)
    val snapshot = ActionTreeSnapshot(
      treeId = definition.id,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      nodes = normalizeSeparators(resolved),
      failures = failures.toList().sortedBy { it.actionId.value },
      treeRevision = definition.revision,
    )
    if (canCache) cache(cacheKey, snapshot)
    snapshot
  }

  private suspend fun evaluateSafely(
    actionId: ActionId,
    actionDefinition: ActionDefinition,
    handler: ActionHandler,
    context: ActionContext,
    failures: MutableCollection<ActionEvaluationFailure>,
  ): EvaluatedAction? =
    try {
      EvaluatedAction(actionDefinition, handler.evaluate(context))
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      failures += ActionEvaluationFailure(
        actionId = actionId,
        message = failure.message?.takeIf(String::isNotBlank) ?: failure::class.java.simpleName,
      )
      null
    }

  private fun collectActionIds(nodes: List<ActionTreeNode>, destination: MutableSet<ActionId>) {
    nodes.forEach { node ->
      when (node) {
        is ActionNode -> destination += node.actionId
        is GroupNode -> if (node.visibilityPolicy != GroupVisibilityPolicy.NEVER) {
          collectActionIds(node.children, destination)
        }
        is SubmenuNode -> collectActionIds(node.children, destination)
        is SeparatorNode, is HeaderNode -> Unit
      }
    }
  }

  private fun resolveNodes(
    nodes: List<ActionTreeNode>,
    outcomes: Map<ActionId, EvaluatedAction?>,
  ): List<ResolvedActionTreeNode> {
    val result = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.sortedWith(
      compareBy<ActionTreeNode> { effectiveOrder(it, outcomes) }
        .thenByDescending { effectivePriority(it, outcomes) }
        .thenBy { it.id.value }
    ).forEach { node ->
      when (node) {
        is ActionNode -> {
          val evaluated = outcomes[node.actionId] ?: return@forEach
          if (!evaluated.state.visible) return@forEach
          result += ResolvedActionTreeNode.Action(
            node.id,
            evaluated.definition,
            evaluated.state,
            node.order ?: evaluated.definition.order,
          )
        }
        is GroupNode -> {
          val children = normalizeSeparators(resolveNodes(node.children, outcomes))
          val visible = when (node.visibilityPolicy) {
            GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE -> children.any(::isContentNode)
            GroupVisibilityPolicy.ALWAYS -> true
            GroupVisibilityPolicy.NEVER -> false
          }
          if (!visible) return@forEach
          val actionableChildren = children.filterNot {
            it is ResolvedActionTreeNode.Separator || it is ResolvedActionTreeNode.Header
          }
          val enabledChildren = actionableChildren.count(::isEnabledNode)
          val enabled = when (node.enabledPolicy) {
            GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED -> enabledChildren > 0
            GroupEnabledPolicy.WHEN_ALL_CHILDREN_ENABLED ->
              actionableChildren.isNotEmpty() && enabledChildren == actionableChildren.size
            GroupEnabledPolicy.ALWAYS -> true
            GroupEnabledPolicy.NEVER -> false
          }
          result += ResolvedActionTreeNode.Group(
            node.id, node.title, enabled, children, node.order ?: 0,
          )
        }
        is SubmenuNode -> {
          val children = normalizeSeparators(resolveNodes(node.children, outcomes))
          if (children.any(::isContentNode)) {
            result += ResolvedActionTreeNode.Submenu(
              node.id, node.title, children.any(::isEnabledNode), children, node.order ?: 0,
            )
          }
        }
        is SeparatorNode -> result += ResolvedActionTreeNode.Separator(node.id, node.order ?: 0)
        is HeaderNode -> result += ResolvedActionTreeNode.Header(node.id, node.title, node.order ?: 0)
      }
    }
    return result
  }

  private fun effectiveOrder(
    node: ActionTreeNode,
    outcomes: Map<ActionId, EvaluatedAction?>,
  ): Int =
    node.order ?: if (node is ActionNode) outcomes[node.actionId]?.definition?.order ?: 0 else 0

  private fun effectivePriority(
    node: ActionTreeNode,
    outcomes: Map<ActionId, EvaluatedAction?>,
  ): Int = if (node is ActionNode) outcomes[node.actionId]?.definition?.priority ?: 0 else 0

  private fun isContentNode(node: ResolvedActionTreeNode): Boolean =
    node is ResolvedActionTreeNode.Action ||
      node is ResolvedActionTreeNode.Group ||
      node is ResolvedActionTreeNode.Submenu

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
    while (result.lastOrNull() is ResolvedActionTreeNode.Separator ||
      result.lastOrNull() is ResolvedActionTreeNode.Header
    ) {
      result.removeAt(result.lastIndex)
    }
    return result
  }

  private data class EvaluatedAction(
    val definition: ActionDefinition,
    val state: ActionState,
  )
}
