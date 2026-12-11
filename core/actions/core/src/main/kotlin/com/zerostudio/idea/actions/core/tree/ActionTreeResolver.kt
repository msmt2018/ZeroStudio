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
  private val dynamicGroupRegistry: ActionDynamicGroupRegistry = ActionDynamicGroupRegistry(),
) {
  private data class CacheKey(
    val tree: ActionTreeDefinition,
    val contextId: ActionContextId,
    val contextRevision: ActionRevision,
    val registryVersion: Long,
    val dynamicGroupRegistryVersion: Long,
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
      cache.keys.removeAll { it.tree.id == treeId }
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
    val dynamicRegistrySnapshot = dynamicGroupRegistry.snapshot()
    val dynamicFailures = ArrayList<ActionDynamicGroupFailure>()
    val usedDynamicProviders = ArrayList<ActionDynamicGroupProvider>()
    val expandedChildren = expandDynamicGroups(
      nodes = definition.children,
      context = context,
      providers = dynamicRegistrySnapshot,
      failures = dynamicFailures,
      ancestry = LinkedHashSet(),
      depth = 1,
      nodeCounter = intArrayOf(0),
      usedProviders = usedDynamicProviders,
    )
    val dynamicCacheable = usedDynamicProviders.all {
      it.cachePolicy == DynamicGroupCachePolicy.CONTEXT_REVISION
    }
    val expandedDefinition = ActionTreeDefinition(definition.id, expandedChildren, definition.revision)
    val actionIds = LinkedHashSet<ActionId>()
    collectActionIds(expandedDefinition.children, actionIds)
    val orderedIds = actionIds.toList()
    val cacheKey = CacheKey(
      tree = definition,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      dynamicGroupRegistryVersion = dynamicRegistrySnapshot.version,
    )
    val canCache = dynamicCacheable && orderedIds.all { actionId ->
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

    val resolved = resolveNodes(expandedDefinition.children, evaluatedById)
    val snapshot = ActionTreeSnapshot(
      treeId = definition.id,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      nodes = normalizeSeparators(resolved),
      failures = failures.toList().sortedBy { it.actionId.value },
      treeRevision = definition.revision,
      dynamicFailures = dynamicFailures,
      dynamicGroupRegistryVersion = dynamicRegistrySnapshot.version,
    )
    if (canCache && snapshot.failures.isEmpty() && snapshot.dynamicFailures.isEmpty()) {
      cache(cacheKey, snapshot)
    }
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

  private data class DynamicGroupKey(
    val providerId: com.zerostudio.idea.actions.core.model.ActionProviderId,
    val groupKey: String,
    val pageToken: String?,
  )

  private fun collectDynamicGroupNodes(nodes: List<ActionTreeNode>): List<DynamicGroupNode> {
    val result = ArrayList<DynamicGroupNode>()
    nodes.forEach { node ->
      when (node) {
        is DynamicGroupNode -> result += node
        is GroupNode -> result += collectDynamicGroupNodes(node.children)
        is SubmenuNode -> result += collectDynamicGroupNodes(node.children)
        is ActionNode, is SeparatorNode, is HeaderNode -> Unit
      }
    }
    return result
  }

  private suspend fun expandDynamicGroups(
    nodes: List<ActionTreeNode>,
    context: ActionContext,
    providers: ActionDynamicGroupRegistrySnapshot,
    failures: MutableList<ActionDynamicGroupFailure>,
    ancestry: MutableSet<DynamicGroupKey>,
    depth: Int,
    nodeCounter: IntArray,
    usedProviders: MutableList<ActionDynamicGroupProvider>,
  ): List<ActionTreeNode> {
    require(depth <= 64) { "Expanded ActionTree exceeds maximum nesting depth of 64" }
    val expanded = ArrayList<ActionTreeNode>(nodes.size)
    nodes.forEach { node ->
      nodeCounter[0] = Math.incrementExact(nodeCounter[0])
      require(nodeCounter[0] <= 10_000) {
        "Expanded ActionTree exceeds maximum node count of 10000"
      }
      when (node) {
        is GroupNode -> expanded += GroupNode(
          id = node.id,
          title = node.title,
          children = expandDynamicGroups(
            node.children, context, providers, failures, ancestry, depth + 1, nodeCounter, usedProviders,
          ),
          order = node.order,
          visibilityPolicy = node.visibilityPolicy,
          enabledPolicy = node.enabledPolicy,
          continuation = node.continuation,
        )
        is SubmenuNode -> expanded += SubmenuNode(
          id = node.id,
          title = node.title,
          children = expandDynamicGroups(
            node.children, context, providers, failures, ancestry, depth + 1, nodeCounter,
          ),
          order = node.order,
        )
        is DynamicGroupNode -> {
          val key = DynamicGroupKey(node.providerId, node.groupKey, node.pageToken)
          val provider = providers[node.providerId]
          if (provider == null) {
            failures += ActionDynamicGroupFailure(
              node.id, node.providerId, "Dynamic group provider is not registered",
            )
            expanded += GroupNode(
              node.id, node.title, emptyList(), node.order,
              node.visibilityPolicy, node.enabledPolicy,
            )
          } else if (!ancestry.add(key)) {
            failures += ActionDynamicGroupFailure(
              node.id, node.providerId, "Recursive dynamic group expansion was rejected",
            )
            expanded += GroupNode(
              node.id, node.title, emptyList(), node.order,
              node.visibilityPolicy, node.enabledPolicy,
            )
          } else {
            usedProviders += provider
            try {
              val page = provider.resolve(
                ActionDynamicGroupRequest(node.groupKey, node.pageToken, node.pageSize),
                context,
              )
              require(page.nodes.size <= node.pageSize) {
                "Dynamic group provider returned more nodes than the requested page size"
              }
              require(page.nextPageToken == null || page.nextPageToken != node.pageToken) {
                "Dynamic group provider returned a non-advancing page token"
              }
              val children = expandDynamicGroups(
                page.nodes, context, providers, failures, ancestry, depth + 1, nodeCounter, usedProviders,
              )
              val continuation = page.nextPageToken?.let {
                DynamicGroupContinuation(node.providerId, node.groupKey, it, node.pageSize)
              }
              expanded += GroupNode(
                id = node.id,
                title = node.title,
                children = children,
                order = node.order,
                visibilityPolicy = node.visibilityPolicy,
                enabledPolicy = node.enabledPolicy,
                continuation = continuation,
              )
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (failure: Exception) {
              failures += ActionDynamicGroupFailure(
                node.id,
                node.providerId,
                failure.message?.takeIf(String::isNotBlank)
                  ?: failure::class.java.simpleName.ifBlank { "Dynamic group resolution failed" },
              )
              expanded += GroupNode(
                node.id, node.title, emptyList(), node.order,
                node.visibilityPolicy, node.enabledPolicy,
              )
            } finally {
              ancestry.remove(key)
            }
          }
        }
        is ActionNode, is SeparatorNode, is HeaderNode -> expanded += node
      }
    }
    return expanded
  }

  private fun collectActionIds(nodes: List<ActionTreeNode>, destination: MutableSet<ActionId>) {
    nodes.forEach { node ->
      when (node) {
        is ActionNode -> destination += node.actionId
        is GroupNode -> if (node.visibilityPolicy != GroupVisibilityPolicy.NEVER) {
          collectActionIds(node.children, destination)
        }
        is SubmenuNode -> collectActionIds(node.children, destination)
        is SeparatorNode, is HeaderNode, is DynamicGroupNode -> Unit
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
            node.id, node.title, enabled, children, node.order ?: 0, node.continuation,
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
        is DynamicGroupNode -> error("DynamicGroupNode must be expanded before tree resolution")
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
