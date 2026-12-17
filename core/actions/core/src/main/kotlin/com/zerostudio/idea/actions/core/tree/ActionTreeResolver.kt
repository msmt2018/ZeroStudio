package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.handler.ActionEvaluationCachePolicy
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.registry.RegistrySnapshot
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll

/**
 * Resolves declarative action trees into immutable, context-bound snapshots.
 *
 * Handler and dynamic-provider work is bounded independently of tree size. Provider failures are
 * isolated to their dynamic group; cancellation is always propagated. Dynamic pages are validated
 * before they are admitted into the resolved tree.
 */
class ActionTreeResolver(
  private val evaluationDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val maxConcurrentEvaluations: Int = 8,
  private val maxCachedSnapshots: Int = 256,
) {
  private data class CacheKey(
    val tree: ActionTreeDefinition,
    val contextId: ActionContextId,
    val contextRevision: ActionRevision,
    val registryVersion: Long,
    val dynamicProviderRegistryVersion: Long,
  )

  private data class DynamicNodeAtDepth(val node: DynamicGroupNode, val depth: Int)
  private data class NodeStats(val ids: Set<ActionNodeId>, val count: Int)
  private data class DynamicPageCacheKey(
    val treeId: ActionTreeId,
    val nodeId: ActionNodeId,
    val treeRevision: Long,
    val providerId: com.zerostudio.idea.actions.core.model.ActionProviderId,
    val groupKey: String,
    val pageSize: Int,
    val pageToken: String?,
    val contextId: ActionContextId,
    val contextRevision: ActionRevision,
    val providerRegistryVersion: Long,
  )

  private data class DynamicResolution(
    val children: List<ActionTreeNode>,
    val continuations: Map<ActionNodeId, DynamicGroupContinuation>,
    val failures: List<ActionDynamicGroupFailure>,
    val cacheable: Boolean,
  )

  private data class EvaluatedAction(
    val definition: com.zerostudio.idea.actions.core.model.ActionDefinition,
    val state: ActionState,
  )

  private data class EvaluationBatch(
    val outcomes: Map<ActionId, EvaluatedAction?>,
    val failures: List<ActionEvaluationFailure>,
  )

  private val cacheLock = Any()
  private val cache = LinkedHashMap<CacheKey, ActionTreeSnapshot>(16, 0.75f, true)
  private val dynamicPageCache =
    LinkedHashMap<DynamicPageCacheKey, ActionDynamicGroupResult>(16, 0.75f, true)

  init {
    require(maxConcurrentEvaluations > 0) { "maxConcurrentEvaluations must be positive" }
    require(maxCachedSnapshots >= 0) { "maxCachedSnapshots cannot be negative" }
  }

  val cachedSnapshotCount: Int get() = synchronized(cacheLock) { cache.size }

  fun invalidateContext(contextId: ActionContextId) {
    synchronized(cacheLock) {
      cache.keys.removeAll { it.contextId == contextId }
      dynamicPageCache.keys.removeAll { it.contextId == contextId }
    }
  }

  fun invalidateTree(treeId: ActionTreeId) {
    synchronized(cacheLock) {
      cache.keys.removeAll { it.tree.id == treeId }
      dynamicPageCache.keys.removeAll { it.treeId == treeId }
    }
  }

  fun clearCache() {
    synchronized(cacheLock) {
      cache.clear()
      dynamicPageCache.clear()
    }
  }

  private fun cachedDynamicPage(key: DynamicPageCacheKey): ActionDynamicGroupResult? =
    synchronized(cacheLock) { dynamicPageCache[key] }

  private fun cacheDynamicPage(key: DynamicPageCacheKey, result: ActionDynamicGroupResult) {
    if (maxCachedSnapshots == 0) return
    synchronized(cacheLock) {
      dynamicPageCache[key] = result
      while (dynamicPageCache.size > maxCachedSnapshots) {
        val iterator = dynamicPageCache.entries.iterator()
        if (!iterator.hasNext()) break
        iterator.next()
        iterator.remove()
      }
    }
  }

  private fun cached(key: CacheKey): ActionTreeSnapshot? =
    synchronized(cacheLock) { cache[key] }

  private fun cache(key: CacheKey, snapshot: ActionTreeSnapshot) {
    if (maxCachedSnapshots == 0) return
    synchronized(cacheLock) {
      cache[key] = snapshot
      while (cache.size > maxCachedSnapshots) {
        val iterator = cache.entries.iterator()
        if (!iterator.hasNext()) break
        iterator.next()
        iterator.remove()
      }
    }
  }

  suspend fun resolve(
    definition: ActionTreeDefinition,
    context: ActionContext,
    registry: RegistrySnapshot,
    dynamicProviders: ActionDynamicGroupRegistrySnapshot = ActionDynamicGroupRegistrySnapshot.Empty,
    captureDiagnostics: Boolean = false,
  ): ActionTreeSnapshot = coroutineScope {
    val dynamicResolution = resolveDynamicGroups(
      definition = definition,
      context = context,
      providers = dynamicProviders,
      actionRegistryVersion = registry.version,
    )
    val expandedDefinition = ActionTreeDefinition(
      id = definition.id,
      children = dynamicResolution.children,
      revision = definition.revision,
    )

    val actionIds = LinkedHashSet<ActionId>()
    collectActionIds(expandedDefinition.children, actionIds)
    val orderedIds = actionIds.toList()
    val canCache = dynamicResolution.cacheable && orderedIds.all { actionId ->
      registry[actionId]?.handler?.evaluationCachePolicy ==
        ActionEvaluationCachePolicy.CONTEXT_REVISION
    }
    val cacheKey = CacheKey(
      tree = definition,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      dynamicProviderRegistryVersion = dynamicProviders.version,
    )
    if (canCache && !captureDiagnostics) cached(cacheKey)?.let { return@coroutineScope it }

    val evaluated = evaluateActions(orderedIds, context, registry)
    val resolved = resolveNodes(
      expandedDefinition.children,
      evaluated.outcomes,
      dynamicResolution.continuations,
    )
    val snapshot = ActionTreeSnapshot(
      treeId = definition.id,
      contextId = context.id,
      contextRevision = context.revision,
      registryVersion = registry.version,
      nodes = normalizeSeparators(resolved),
      failures = evaluated.failures,
      treeRevision = definition.revision,
      dynamicFailures = dynamicResolution.failures,
      dynamicGroupRegistryVersion = dynamicProviders.version,
      diagnostics = if (captureDiagnostics) {
        collectDiagnostics(
          expandedDefinition.children,
          evaluated.outcomes,
          evaluated.failures,
          dynamicResolution.failures,
        )
      } else {
        emptyList()
      },
    )
    if (canCache && !captureDiagnostics && snapshot.failures.isEmpty() && snapshot.dynamicFailures.isEmpty()) {
      cache(cacheKey, snapshot)
    }
    snapshot
  }

  /**
   * Loads the next page for a previously resolved dynamic group.
   *
   * A continuation is valid only for the exact ActionContext revision, action registry version and
   * dynamic-provider registry version that produced it. Stale continuations are rejected.
   */
  suspend fun resolveNextPage(
    continuation: DynamicGroupContinuation,
    definition: ActionTreeDefinition,
    context: ActionContext,
    registry: RegistrySnapshot,
    dynamicProviders: ActionDynamicGroupRegistrySnapshot,
  ): ActionDynamicGroupPageSnapshot {
    require(definition.id == continuation.treeId &&
      definition.revision == continuation.treeRevision) {
      "Dynamic group continuation belongs to a different ActionTree revision"
    }
    val currentNode = findDynamicNode(definition.children, continuation.nodeId)
    require(
      currentNode != null &&
        currentNode.providerId == continuation.providerId &&
        currentNode.groupKey == continuation.groupKey &&
        currentNode.pageSize == continuation.pageSize
    ) {
      "Dynamic group continuation no longer matches its ActionTree node"
    }
    require(context.id == continuation.contextId &&
      context.revision == continuation.contextRevision) {
      "Dynamic group continuation belongs to a different ActionContext revision"
    }
    require(registry.version == continuation.actionRegistryVersion) {
      "Dynamic group continuation belongs to a different ActionRegistry snapshot"
    }
    require(dynamicProviders.version == continuation.providerRegistryVersion) {
      "Dynamic group continuation belongs to a different provider registry snapshot"
    }

    val provider = dynamicProviders[continuation.providerId]
      ?: return ActionDynamicGroupPageSnapshot(
        nodes = emptyList(),
        continuation = null,
        failures = listOf(
          ActionDynamicGroupFailure(
            continuation.nodeId,
            continuation.providerId,
            "Dynamic group provider is no longer registered",
          )
        ),
      )

    val pageCacheKey = DynamicPageCacheKey(
      treeId = continuation.treeId,
      nodeId = continuation.nodeId,
      treeRevision = continuation.treeRevision,
      providerId = continuation.providerId,
      groupKey = continuation.groupKey,
      pageSize = continuation.pageSize,
      pageToken = continuation.nextPageToken,
      contextId = context.id,
      contextRevision = context.revision,
      providerRegistryVersion = dynamicProviders.version,
    )
    val result = try {
      if (provider.cachePolicy == DynamicGroupCachePolicy.CONTEXT_REVISION) {
        cachedDynamicPage(pageCacheKey) ?: provider.resolve(
          ActionDynamicGroupRequest(
            groupKey = continuation.groupKey,
            pageToken = continuation.nextPageToken,
            pageSize = continuation.pageSize,
          ),
          context,
        )
      } else {
        provider.resolve(
          ActionDynamicGroupRequest(
            groupKey = continuation.groupKey,
            pageToken = continuation.nextPageToken,
            pageSize = continuation.pageSize,
          ),
          context,
        )
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      return ActionDynamicGroupPageSnapshot(
        emptyList(),
        null,
        listOf(dynamicFailure(continuation.nodeId, continuation.providerId, failure)),
      )
    }

    val validation = validateDynamicPage(
      nodes = result.nodes,
      baseDepth = 1,
      reservedIds = emptySet(),
      existingNodeCount = 0,
    )
    if (validation != null || result.nodes.size > continuation.pageSize) {
      return ActionDynamicGroupPageSnapshot(
        emptyList(),
        null,
        listOf(
          ActionDynamicGroupFailure(
            continuation.nodeId,
            continuation.providerId,
            validation ?: "Dynamic provider returned more nodes than the requested page size",
          )
        ),
      )
    }
    if (result.nextPageToken != null &&
      result.nextPageToken == continuation.nextPageToken
    ) {
      return ActionDynamicGroupPageSnapshot(
        emptyList(),
        null,
        listOf(
          ActionDynamicGroupFailure(
            continuation.nodeId,
            continuation.providerId,
            "Dynamic provider returned a non-advancing page token",
          )
        ),
      )
    }

    if (provider.cachePolicy == DynamicGroupCachePolicy.CONTEXT_REVISION) {
      cacheDynamicPage(pageCacheKey, result)
    }
    val actionIds = LinkedHashSet<ActionId>()
    collectActionIds(result.nodes, actionIds)
    val evaluated = evaluateActions(actionIds.toList(), context, registry)
    val resolvedNodes = normalizeSeparators(
      resolveNodes(result.nodes, evaluated.outcomes, emptyMap())
    )
    val next = result.nextPageToken?.let {
      DynamicGroupContinuation(
        nodeId = continuation.nodeId,
        treeId = continuation.treeId,
        treeRevision = continuation.treeRevision,
        providerId = continuation.providerId,
        groupKey = continuation.groupKey,
        nextPageToken = it,
        pageSize = continuation.pageSize,
        contextId = continuation.contextId,
        contextRevision = continuation.contextRevision,
        actionRegistryVersion = continuation.actionRegistryVersion,
        providerRegistryVersion = continuation.providerRegistryVersion,
      )
    }
    return ActionDynamicGroupPageSnapshot(
      nodes = resolvedNodes,
      continuation = next,
      evaluationFailures = evaluated.failures,
    )
  }

  private suspend fun resolveDynamicGroups(
    definition: ActionTreeDefinition,
    context: ActionContext,
    providers: ActionDynamicGroupRegistrySnapshot,
    actionRegistryVersion: Long,
  ): DynamicResolution = coroutineScope {
    val dynamicNodes = ArrayList<DynamicNodeAtDepth>()
    collectDynamicNodes(definition.children, 1, dynamicNodes)
    if (dynamicNodes.isEmpty()) {
      return@coroutineScope DynamicResolution(
        definition.children,
        emptyMap(),
        emptyList(),
        cacheable = true,
      )
    }

    val rawResults = arrayOfNulls<ActionDynamicGroupResult>(dynamicNodes.size)
    val failures = ConcurrentLinkedQueue<ActionDynamicGroupFailure>()
    val nextIndex = AtomicInteger(0)
    val workerCount = minOf(maxConcurrentEvaluations, dynamicNodes.size)

    val workers = List(workerCount) {
      launch(evaluationDispatcher) {
        while (true) {
          val index = nextIndex.getAndIncrement()
          if (index >= dynamicNodes.size) break
          val dynamicNode = dynamicNodes[index].node
          val provider = providers[dynamicNode.providerId]
          if (provider == null) {
            failures += ActionDynamicGroupFailure(
              dynamicNode.id,
              dynamicNode.providerId,
              "Dynamic group provider is not registered",
            )
            continue
          }
          try {
            val pageCacheKey = DynamicPageCacheKey(
              treeId = definition.id,
              nodeId = dynamicNode.id,
              treeRevision = definition.revision,
              providerId = dynamicNode.providerId,
              groupKey = dynamicNode.groupKey,
              pageSize = dynamicNode.pageSize,
              pageToken = null,
              contextId = context.id,
              contextRevision = context.revision,
              providerRegistryVersion = providers.version,
            )
            val result = if (provider.cachePolicy == DynamicGroupCachePolicy.CONTEXT_REVISION) {
              cachedDynamicPage(pageCacheKey) ?: provider.resolve(
                ActionDynamicGroupRequest(
                  groupKey = dynamicNode.groupKey,
                  pageToken = null,
                  pageSize = dynamicNode.pageSize,
                ),
                context,
              )
            } else {
              provider.resolve(
                ActionDynamicGroupRequest(
                  groupKey = dynamicNode.groupKey,
                  pageToken = null,
                  pageSize = dynamicNode.pageSize,
                ),
                context,
              )
            }
            if (result.nodes.size > dynamicNode.pageSize) {
              failures += ActionDynamicGroupFailure(
                dynamicNode.id,
                dynamicNode.providerId,
                "Dynamic provider returned more nodes than the requested page size",
              )
            } else if (containsDynamicNode(result.nodes)) {
              failures += ActionDynamicGroupFailure(
                dynamicNode.id,
                dynamicNode.providerId,
                "Nested DynamicGroupNode values are not supported in provider pages",
              )
            } else {
              rawResults[index] = result
            }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            failures += dynamicFailure(dynamicNode.id, dynamicNode.providerId, failure)
          }
        }
      }
    }
    workers.joinAll()

    // Admit provider results in tree order so generated NodeIds remain globally deterministic.
    val reservedIds = collectNodeStats(definition.children, 1).ids.toMutableSet()
    var totalNodeCount = countNodes(definition.children)
    val expanded = LinkedHashMap<ActionNodeId, List<ActionTreeNode>>()
    val continuations = LinkedHashMap<ActionNodeId, DynamicGroupContinuation>()
    var cacheable = true

    dynamicNodes.forEachIndexed { index, item ->
      val dynamicNode = item.node
      val provider = providers[dynamicNode.providerId]
      if (provider?.cachePolicy != DynamicGroupCachePolicy.CONTEXT_REVISION) {
        cacheable = false
      }
      val result = rawResults[index] ?: return@forEachIndexed
      val validation = validateDynamicPage(
        nodes = result.nodes,
        baseDepth = item.depth + 1,
        reservedIds = reservedIds,
        existingNodeCount = totalNodeCount,
      )
      if (validation != null) {
        failures += ActionDynamicGroupFailure(dynamicNode.id, dynamicNode.providerId, validation)
        cacheable = false
        return@forEachIndexed
      }
      val stats = collectNodeStats(result.nodes, item.depth + 1)
      reservedIds += stats.ids
      totalNodeCount += stats.count
      expanded[dynamicNode.id] = result.nodes
      if (provider?.cachePolicy == DynamicGroupCachePolicy.CONTEXT_REVISION) {
        cacheDynamicPage(
          DynamicPageCacheKey(
            treeId = definition.id,
            nodeId = dynamicNode.id,
            treeRevision = definition.revision,
            providerId = dynamicNode.providerId,
            groupKey = dynamicNode.groupKey,
            pageSize = dynamicNode.pageSize,
            pageToken = null,
            contextId = context.id,
            contextRevision = context.revision,
            providerRegistryVersion = providers.version,
          ),
          result,
        )
      }
      result.nextPageToken?.let { token ->
        continuations[dynamicNode.id] = DynamicGroupContinuation(
          nodeId = dynamicNode.id,
          treeId = definition.id,
          treeRevision = definition.revision,
          providerId = dynamicNode.providerId,
          groupKey = dynamicNode.groupKey,
          nextPageToken = token,
          pageSize = dynamicNode.pageSize,
          contextId = context.id,
          contextRevision = context.revision,
          actionRegistryVersion = actionRegistryVersion,
          providerRegistryVersion = providers.version,
        )
      }
    }

    DynamicResolution(
      children = replaceDynamicNodes(definition.children, expanded, continuations),
      continuations = continuations,
      failures = failures.toList().sortedBy { it.nodeId.value },
      cacheable = cacheable && failures.isEmpty(),
    )
  }

  private fun replaceDynamicNodes(
    nodes: List<ActionTreeNode>,
    expanded: Map<ActionNodeId, List<ActionTreeNode>>,
    continuations: Map<ActionNodeId, DynamicGroupContinuation>,
  ): List<ActionTreeNode> = nodes.map { node ->
    when (node) {
      is DynamicGroupNode -> GroupNode(
        id = node.id,
        title = node.title,
        children = expanded[node.id].orEmpty(),
        order = node.order,
        visibilityPolicy = if (node.id in continuations) {
          GroupVisibilityPolicy.ALWAYS
        } else {
          GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE
        },
        enabledPolicy = if (node.id in continuations) {
          GroupEnabledPolicy.ALWAYS
        } else {
          GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED
        },
      )
      is GroupNode -> GroupNode(
        id = node.id,
        title = node.title,
        children = replaceDynamicNodes(node.children, expanded, continuations),
        order = node.order,
        visibilityPolicy = node.visibilityPolicy,
        enabledPolicy = node.enabledPolicy,
      )
      is SubmenuNode -> SubmenuNode(
        id = node.id,
        title = node.title,
        children = replaceDynamicNodes(node.children, expanded, continuations),
        order = node.order,
      )
      is ActionNode, is SeparatorNode, is HeaderNode -> node
    }
  }

  private suspend fun evaluateActions(
    actionIds: List<ActionId>,
    context: ActionContext,
    registry: RegistrySnapshot,
  ): EvaluationBatch = coroutineScope {
    val failures = ConcurrentLinkedQueue<ActionEvaluationFailure>()
    val outcomes = arrayOfNulls<EvaluatedAction>(actionIds.size)
    val nextIndex = AtomicInteger(0)
    val workerCount = minOf(maxConcurrentEvaluations, actionIds.size)

    val workers = List(workerCount) {
      launch(evaluationDispatcher) {
        while (true) {
          val index = nextIndex.getAndIncrement()
          if (index >= actionIds.size) break
          val actionId = actionIds[index]
          val registered = registry[actionId]
          if (registered == null) {
            failures += ActionEvaluationFailure(actionId, "Action is not registered")
          } else {
            outcomes[index] = evaluateSafely(
              actionId,
              registered.definition,
              registered.handler,
              context,
              failures,
            )
          }
        }
      }
    }
    workers.joinAll()
    EvaluationBatch(
      outcomes = actionIds.indices.associate { actionIds[it] to outcomes[it] },
      failures = failures.toList().sortedBy { it.actionId.value },
    )
  }

  private suspend fun evaluateSafely(
    actionId: ActionId,
    definition: com.zerostudio.idea.actions.core.model.ActionDefinition,
    handler: ActionHandler,
    context: ActionContext,
    failures: MutableCollection<ActionEvaluationFailure>,
  ): EvaluatedAction? = try {
    EvaluatedAction(definition, handler.evaluate(context))
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (failure: Exception) {
    failures += ActionEvaluationFailure(
      actionId,
      failure.message?.takeIf(String::isNotBlank)
        ?: failure::class.java.simpleName.ifBlank { "Action evaluation failed" },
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
        is DynamicGroupNode, is SeparatorNode, is HeaderNode -> Unit
      }
    }
  }

  private fun resolveNodes(
    nodes: List<ActionTreeNode>,
    outcomes: Map<ActionId, EvaluatedAction?>,
    continuations: Map<ActionNodeId, DynamicGroupContinuation>,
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
          val children = normalizeSeparators(resolveNodes(node.children, outcomes, continuations))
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
            id = node.id,
            title = node.title,
            enabled = enabled,
            children = children,
            order = node.order ?: 0,
            continuation = continuations[node.id],
          )
        }
        is SubmenuNode -> {
          val children = normalizeSeparators(resolveNodes(node.children, outcomes, continuations))
          if (children.any(::isContentNode)) {
            result += ResolvedActionTreeNode.Submenu(
              node.id,
              node.title,
              children.any(::isEnabledNode),
              children,
              node.order ?: 0,
            )
          }
        }
        is DynamicGroupNode -> Unit
        is SeparatorNode -> result += ResolvedActionTreeNode.Separator(node.id, node.order ?: 0)
        is HeaderNode -> result += ResolvedActionTreeNode.Header(node.id, node.title, node.order ?: 0)
      }
    }
    return result
  }


  private fun collectDiagnostics(
    nodes: List<ActionTreeNode>,
    outcomes: Map<ActionId, EvaluatedAction?>,
    failures: List<ActionEvaluationFailure>,
    dynamicFailures: List<ActionDynamicGroupFailure>,
  ): List<ActionTreeNodeDiagnostic> {
    val result = ArrayList<ActionTreeNodeDiagnostic>()
    val failureByAction = failures.associateBy { it.actionId }

    fun actionVisible(node: ActionTreeNode): Boolean = when (node) {
      is ActionNode -> outcomes[node.actionId]?.state?.visible == true
      is GroupNode -> when (node.visibilityPolicy) {
        GroupVisibilityPolicy.NEVER -> false
        GroupVisibilityPolicy.ALWAYS -> true
        GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE -> node.children.any(::actionVisible)
      }
      is SubmenuNode -> node.children.any(::actionVisible)
      is DynamicGroupNode -> dynamicFailures.none { it.nodeId == node.id }
      is SeparatorNode, is HeaderNode -> false
    }

    fun actionEnabled(node: ActionTreeNode): Boolean = when (node) {
      is ActionNode -> outcomes[node.actionId]?.state?.let {
        it.visible && it.isInteractable
      } == true
      is GroupNode -> {
        val enabledChildren = node.children.count(::actionEnabled)
        when (node.enabledPolicy) {
          GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED -> enabledChildren > 0
          GroupEnabledPolicy.WHEN_ALL_CHILDREN_ENABLED ->
            node.children.any(::actionVisible) && enabledChildren == node.children.count(::actionVisible)
          GroupEnabledPolicy.ALWAYS -> true
          GroupEnabledPolicy.NEVER -> false
        }
      }
      is SubmenuNode -> node.children.any(::actionEnabled)
      is DynamicGroupNode -> dynamicFailures.none { it.nodeId == node.id }
      is SeparatorNode, is HeaderNode -> false
    }

    fun visit(
      source: ActionTreeNode,
      parentId: ActionNodeId?,
      depth: Int,
      parentVisible: Boolean,
      parentEnabled: Boolean,
    ) {
      when (source) {
        is ActionNode -> {
          val evaluated = outcomes[source.actionId]
          val evaluationFailure = failureByAction[source.actionId]
          val visible = parentVisible && evaluated?.state?.visible == true
          val enabled = visible && parentEnabled && evaluated?.state?.isInteractable == true
          val reasons = ArrayList<ActionTreeDiagnosticReason>()
          if (!parentVisible) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_HIDDEN,
            "An ancestor group is hidden",
          )
          if (parentVisible && evaluated == null) {
            val failure = evaluationFailure
            reasons += if (failure != null && failure.message == "Action is not registered") {
              ActionTreeDiagnosticReason(
                ActionTreeDiagnosticCode.ACTION_NOT_REGISTERED,
                failure.message,
              )
            } else if (failure != null) {
              ActionTreeDiagnosticReason(
                ActionTreeDiagnosticCode.ACTION_EVALUATION_FAILED,
                failure.message,
              )
            } else {
              ActionTreeDiagnosticReason(
                ActionTreeDiagnosticCode.ACTION_NOT_REGISTERED,
                "Action is not registered",
              )
            }
          }
          if (parentVisible && evaluated != null && !evaluated.state.visible) {
            reasons += ActionTreeDiagnosticReason(
              ActionTreeDiagnosticCode.ACTION_HIDDEN_BY_HANDLER,
              evaluated.state.visibilityReason ?: "Handler evaluated this action as hidden",
            )
          }
          if (visible && !parentEnabled) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_DISABLED,
            "An ancestor group is disabled",
          )
          if (visible && evaluated != null && !evaluated.state.enabled) {
            reasons += ActionTreeDiagnosticReason(
              ActionTreeDiagnosticCode.ACTION_DISABLED_BY_HANDLER,
              evaluated.state.disabledReason ?: "Handler disabled this action",
            )
          }
          if (visible && evaluated?.state?.isBusy == true) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.ACTION_BUSY,
            evaluated.state.progressText ?: "Action is busy",
          )
          result += ActionTreeNodeDiagnostic(
            nodeId = source.id,
            actionId = source.actionId,
            title = evaluated?.definition?.title,
            type = ActionTreeDiagnosticNodeType.ACTION,
            parentNodeId = parentId,
            depth = depth,
            visible = visible,
            enabled = enabled,
            reasons = reasons,
          )
        }
        is GroupNode -> {
          val childrenVisible = source.children.any(::actionVisible)
          val childrenEnabled = source.children.count(::actionEnabled)
          val visibleByPolicy = when (source.visibilityPolicy) {
            GroupVisibilityPolicy.NEVER -> false
            GroupVisibilityPolicy.ALWAYS -> true
            GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE -> childrenVisible
          }
          val enabledByPolicy = when (source.enabledPolicy) {
            GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED -> childrenEnabled > 0
            GroupEnabledPolicy.WHEN_ALL_CHILDREN_ENABLED ->
              source.children.any(::actionVisible) &&
                childrenEnabled == source.children.count(::actionVisible)
            GroupEnabledPolicy.ALWAYS -> true
            GroupEnabledPolicy.NEVER -> false
          }
          val visible = parentVisible && visibleByPolicy
          val enabled = visible && parentEnabled && enabledByPolicy
          val reasons = ArrayList<ActionTreeDiagnosticReason>()
          if (!parentVisible) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_HIDDEN,
            "An ancestor group is hidden",
          )
          if (source.visibilityPolicy == GroupVisibilityPolicy.NEVER) {
            reasons += ActionTreeDiagnosticReason(
              ActionTreeDiagnosticCode.GROUP_VISIBILITY_NEVER,
              "Group visibility policy is NEVER",
            )
          } else if (source.visibilityPolicy == GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE &&
            !childrenVisible
          ) {
            reasons += ActionTreeDiagnosticReason(
              ActionTreeDiagnosticCode.GROUP_HAS_NO_VISIBLE_CHILDREN,
              "No child action is visible",
            )
          }
          if (visible && !parentEnabled) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_DISABLED,
            "An ancestor group is disabled",
          )
          if (visible && !enabledByPolicy) {
            val code = if (source.enabledPolicy == GroupEnabledPolicy.NEVER) {
              ActionTreeDiagnosticCode.GROUP_DISABLED_BY_POLICY
            } else {
              ActionTreeDiagnosticCode.GROUP_HAS_NO_ENABLED_CHILDREN
            }
            reasons += ActionTreeDiagnosticReason(code, "Group enabled policy evaluated to false")
          }
          result += ActionTreeNodeDiagnostic(
            nodeId = source.id,
            title = source.title,
            type = ActionTreeDiagnosticNodeType.GROUP,
            parentNodeId = parentId,
            depth = depth,
            visible = visible,
            enabled = enabled,
            reasons = reasons,
          )
          source.children.forEach {
            visit(it, source.id, depth + 1, visible, enabled)
          }
        }
        is SubmenuNode -> {
          val childrenVisible = source.children.any(::actionVisible)
          val childrenEnabled = source.children.any(::actionEnabled)
          val visible = parentVisible && childrenVisible
          val enabled = visible && parentEnabled && childrenEnabled
          val reasons = ArrayList<ActionTreeDiagnosticReason>()
          if (!parentVisible) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_HIDDEN,
            "An ancestor group is hidden",
          )
          if (parentVisible && !childrenVisible) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.SUBMENU_HAS_NO_VISIBLE_CHILDREN,
            "Submenu has no visible child actions",
          )
          if (visible && !parentEnabled) reasons += ActionTreeDiagnosticReason(
            ActionTreeDiagnosticCode.PARENT_GROUP_DISABLED,
            "An ancestor group is disabled",
          )
          result += ActionTreeNodeDiagnostic(
            nodeId = source.id,
            title = source.title,
            type = ActionTreeDiagnosticNodeType.SUBMENU,
            parentNodeId = parentId,
            depth = depth,
            visible = visible,
            enabled = enabled,
            reasons = reasons,
          )
          source.children.forEach {
            visit(it, source.id, depth + 1, visible, enabled)
          }
        }
        is DynamicGroupNode -> {
          val failure = dynamicFailures.firstOrNull { it.nodeId == source.id }
          result += ActionTreeNodeDiagnostic(
            nodeId = source.id,
            title = source.title ?: source.groupKey,
            type = ActionTreeDiagnosticNodeType.DYNAMIC_GROUP,
            parentNodeId = parentId,
            depth = depth,
            visible = parentVisible && failure == null,
            enabled = parentEnabled && failure == null,
            reasons = if (failure == null) emptyList() else listOf(
              ActionTreeDiagnosticReason(
                ActionTreeDiagnosticCode.DYNAMIC_GROUP_FAILED,
                failure.message,
              )
            ),
          )
        }
        is SeparatorNode -> result += ActionTreeNodeDiagnostic(
          source.id, type = ActionTreeDiagnosticNodeType.SEPARATOR,
          parentNodeId = parentId, depth = depth,
          visible = parentVisible, enabled = null,
        )
        is HeaderNode -> result += ActionTreeNodeDiagnostic(
          source.id, title = source.title, type = ActionTreeDiagnosticNodeType.HEADER,
          parentNodeId = parentId, depth = depth,
          visible = parentVisible, enabled = null,
        )
      }
    }

    nodes.forEach { visit(it, null, 0, parentVisible = true, parentEnabled = true) }
    dynamicFailures.forEach { failure ->
      if (result.none { it.nodeId == failure.nodeId }) {
        result += ActionTreeNodeDiagnostic(
          nodeId = failure.nodeId,
          type = ActionTreeDiagnosticNodeType.DYNAMIC_GROUP,
          depth = 0,
          visible = false,
          enabled = false,
          reasons = listOf(
            ActionTreeDiagnosticReason(
              ActionTreeDiagnosticCode.DYNAMIC_GROUP_FAILED,
              failure.message,
            )
          ),
        )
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
      ) result += node
    }
    while (result.lastOrNull() is ResolvedActionTreeNode.Separator ||
      result.lastOrNull() is ResolvedActionTreeNode.Header
    ) result.removeAt(result.lastIndex)
    return result
  }

  private fun findDynamicNode(
    nodes: List<ActionTreeNode>,
    nodeId: ActionNodeId,
  ): DynamicGroupNode? {
    nodes.forEach { node ->
      when (node) {
        is DynamicGroupNode -> if (node.id == nodeId) return node
        is GroupNode -> findDynamicNode(node.children, nodeId)?.let { return it }
        is SubmenuNode -> findDynamicNode(node.children, nodeId)?.let { return it }
        is ActionNode, is SeparatorNode, is HeaderNode -> Unit
      }
    }
    return null
  }

  private fun collectDynamicNodes(
    nodes: List<ActionTreeNode>,
    depth: Int,
    destination: MutableList<DynamicNodeAtDepth>,
  ) {
    nodes.forEach { node ->
      when (node) {
        is DynamicGroupNode -> destination += DynamicNodeAtDepth(node, depth)
        is GroupNode -> if (node.visibilityPolicy != GroupVisibilityPolicy.NEVER) {
          collectDynamicNodes(node.children, depth + 1, destination)
        }
        is SubmenuNode -> collectDynamicNodes(node.children, depth + 1, destination)
        is ActionNode, is SeparatorNode, is HeaderNode -> Unit
      }
    }
  }

  private fun collectNodeStats(nodes: List<ActionTreeNode>, baseDepth: Int): NodeStats {
    val ids = LinkedHashSet<ActionNodeId>()
    val pending = ArrayDeque<Pair<ActionTreeNode, Int>>()
    nodes.asReversed().forEach { pending.addLast(it to baseDepth) }
    var count = 0
    while (pending.isNotEmpty()) {
      val (node, depth) = pending.removeLast()
      require(depth <= MAX_DEPTH) {
        "Expanded action tree exceeds maximum depth of $MAX_DEPTH"
      }
      require(ids.add(node.id)) {
        "Duplicate ActionNodeId '\${node.id.value}' in dynamic page"
      }
      count += 1
      nodeChildren(node).asReversed().forEach {
        pending.addLast(it to (depth + 1))
      }
    }
    return NodeStats(ids, count)
  }

  private fun validateDynamicPage(
    nodes: List<ActionTreeNode>,
    baseDepth: Int,
    reservedIds: Set<ActionNodeId>,
    existingNodeCount: Int,
  ): String? = try {
    require(!containsDynamicNode(nodes)) {
      "Nested DynamicGroupNode values are not supported in provider pages"
    }
    val stats = collectNodeStats(nodes, baseDepth)
    require(stats.count <= MAX_NODES - existingNodeCount) {
      "Expanded action tree exceeds maximum node count of $MAX_NODES"
    }
    require(stats.ids.none { it in reservedIds }) {
      "Dynamic provider returned duplicate ActionNodeId values"
    }
    null
  } catch (failure: IllegalArgumentException) {
    failure.message ?: "Invalid dynamic group page"
  }

  private fun containsDynamicNode(nodes: List<ActionTreeNode>): Boolean =
    nodes.any { node ->
      when (node) {
        is DynamicGroupNode -> true
        is GroupNode -> containsDynamicNode(node.children)
        is SubmenuNode -> containsDynamicNode(node.children)
        is ActionNode, is SeparatorNode, is HeaderNode -> false
      }
    }

  private fun nodeChildren(node: ActionTreeNode): List<ActionTreeNode> = when (node) {
    is GroupNode -> node.children
    is SubmenuNode -> node.children
    is ActionNode, is DynamicGroupNode, is SeparatorNode, is HeaderNode -> emptyList()
  }

  private fun countNodes(nodes: List<ActionTreeNode>): Int =
    nodes.sumOf { 1 + countNodes(nodeChildren(it)) }

  private fun dynamicFailure(
    nodeId: ActionNodeId,
    providerId: com.zerostudio.idea.actions.core.model.ActionProviderId,
    failure: Exception,
  ) = ActionDynamicGroupFailure(
    nodeId,
    providerId,
    failure.message?.takeIf(String::isNotBlank)
      ?: failure::class.java.simpleName.ifBlank { "Dynamic group resolution failed" },
  )

  private companion object {
    const val MAX_DEPTH = 64
    const val MAX_NODES = 10_000
  }
}
