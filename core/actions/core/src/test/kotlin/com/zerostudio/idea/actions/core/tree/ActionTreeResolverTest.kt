package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.handler.ActionEvaluationCachePolicy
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
    registry.register(handler("editor.hidden", state = ActionState(visible = false, visibilityReason = "Selection is empty")))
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
  fun cacheRequiresExplicitContextRevisionPolicyAndUsesAllRevisionDimensions() = runBlocking {
    val registry = DefaultActionRegistry()
    val calls = AtomicInteger()
    registry.register(handler(
      "editor.cached",
      calls = calls,
      cachePolicy = ActionEvaluationCachePolicy.CONTEXT_REVISION,
    ))
    val resolver = ActionTreeResolver(maxCachedSnapshots = 4)
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.cached-tree"),
      listOf(ActionNode(ActionNodeId("cached.action"), ActionId("editor.cached"))),
      revision = 1L,
    )
    val firstContext = context()
    val first = resolver.resolve(tree, firstContext, registry.snapshots.value)
    val repeated = resolver.resolve(tree, firstContext, registry.snapshots.value)

    assertTrue(first === repeated)
    assertEquals(1, calls.get())

    val changedContext = ActionContext(
      id = firstContext.id,
      revision = ActionRevision(2L),
      editorSessionId = firstContext.editorSessionId,
    )
    resolver.resolve(tree, changedContext, registry.snapshots.value)
    assertEquals(2, calls.get())

    val changedTree = ActionTreeDefinition(tree.id, tree.children, revision = 2L)
    resolver.resolve(changedTree, changedContext, registry.snapshots.value)
    assertEquals(3, calls.get())

    resolver.invalidateContext(changedContext.id)
    assertEquals(0, resolver.cachedSnapshotCount)
  }

  @Test
  fun handlersWithoutExplicitCachePolicyAreAlwaysEvaluated() = runBlocking {
    val registry = DefaultActionRegistry()
    val calls = AtomicInteger()
    registry.register(handler("editor.dynamic", calls = calls))
    val resolver = ActionTreeResolver()
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic-tree"),
      listOf(ActionNode(ActionNodeId("dynamic.action"), ActionId("editor.dynamic"))),
    )

    resolver.resolve(tree, context(), registry.snapshots.value)
    resolver.resolve(tree, context(), registry.snapshots.value)

    assertEquals(2, calls.get())
    assertEquals(0, resolver.cachedSnapshotCount)
  }

  @Test
  fun resolvesDynamicGroupPageAndPublishesContinuation() = runBlocking {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.dynamic-action"))
    val dynamicGroups = ActionDynamicGroupRegistry()
    val providerId = ActionProviderId("editor.dynamic")
    var receivedPageSize = 0
    dynamicGroups.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        receivedPageSize = request.pageSize
        return ActionDynamicGroupResult(
          nodes = listOf(ActionNode(ActionNodeId("dynamic.item"), ActionId("editor.dynamic-action"))),
          nextPageToken = "page.2",
        )
      }
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic-tree"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("dynamic.group"),
          providerId = providerId,
          groupKey = "recent",
          pageSize = 25,
        )
      ),
    )

    val snapshot = ActionTreeResolver()
      .resolve(tree, context(), registry.snapshots.value, dynamicGroups.snapshot())

    val group = snapshot.nodes.single() as ResolvedActionTreeNode.Group
    assertEquals(25, receivedPageSize)
    assertEquals("page.2", group.continuation?.nextPageToken)
    assertEquals(1, group.children.filterIsInstance<ResolvedActionTreeNode.Action>().size)
    assertTrue(snapshot.dynamicFailures.isEmpty())
  }

  @Test
  fun missingDynamicProviderIsIsolatedAndReported() = runBlocking {
    val registry = DefaultActionRegistry()
    val providerId = ActionProviderId("editor.missing")
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.missing-dynamic"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("missing.group"),
          providerId = providerId,
          groupKey = "items",
        )
      ),
    )

    val snapshot = ActionTreeResolver().resolve(tree, context(), registry.snapshots.value)

    assertTrue(snapshot.nodes.isEmpty())
    assertEquals(1, snapshot.dynamicFailures.size)
    assertEquals(providerId, snapshot.dynamicFailures.single().providerId)
  }

  @Test
  fun recursiveDynamicGroupsAreRejectedWithoutUnboundedExpansion() = runBlocking {
    val registry = DefaultActionRegistry()
    val dynamicGroups = ActionDynamicGroupRegistry()
    val providerId = ActionProviderId("editor.recursive")
    dynamicGroups.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ) = ActionDynamicGroupResult(
        listOf(
          DynamicGroupNode(
            id = ActionNodeId("recursive.child"),
            providerId = providerId,
            groupKey = request.groupKey,
          )
        )
      )
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.recursive-tree"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("recursive.root"),
          providerId = providerId,
          groupKey = "loop",
        )
      ),
    )

    val snapshot = ActionTreeResolver()
      .resolve(tree, context(), registry.snapshots.value, dynamicGroups.snapshot())

    assertTrue(snapshot.nodes.isEmpty())
    assertEquals(1, snapshot.dynamicFailures.size)
    assertTrue(snapshot.dynamicFailures.single().message.contains("Nested DynamicGroupNode"))
  }

  @Test
  fun dynamicProviderCachePolicyParticipatesInCacheSafety() = runBlocking {
    val actionCalls = AtomicInteger()
    val outerProviderCalls = AtomicInteger()
    val innerProviderCalls = AtomicInteger()
    val registry = DefaultActionRegistry()
    registry.register(handler(
      "editor.outer-dynamic-action",
      calls = actionCalls,
      cachePolicy = ActionEvaluationCachePolicy.CONTEXT_REVISION,
    ))
    registry.register(handler(
      "editor.inner-dynamic-action",
      calls = actionCalls,
      cachePolicy = ActionEvaluationCachePolicy.CONTEXT_REVISION,
    ))
    val dynamicGroups = ActionDynamicGroupRegistry()
    val outerId = ActionProviderId("editor.dynamic.outer")
    val innerId = ActionProviderId("editor.dynamic.inner")
    dynamicGroups.register(object : ActionDynamicGroupProvider {
      override val providerId = outerId
      override val cachePolicy = DynamicGroupCachePolicy.CONTEXT_REVISION
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        outerProviderCalls.incrementAndGet()
        return ActionDynamicGroupResult(
          listOf(ActionNode(ActionNodeId("outer.action"), ActionId("editor.outer-dynamic-action")))
        )
      }
    })
    dynamicGroups.register(object : ActionDynamicGroupProvider {
      override val providerId = innerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        innerProviderCalls.incrementAndGet()
        return ActionDynamicGroupResult(
          listOf(ActionNode(ActionNodeId("inner.action"), ActionId("editor.inner-dynamic-action")))
        )
      }
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic-cache-tree"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("outer.dynamic"),
          providerId = outerId,
          groupKey = "outer",
        ),
        DynamicGroupNode(
          id = ActionNodeId("inner.dynamic"),
          providerId = innerId,
          groupKey = "inner",
        ),
      ),
    )
    val resolver = ActionTreeResolver()

    resolver.resolve(tree, context(), registry.snapshots.value, dynamicGroups.snapshot())
    resolver.resolve(tree, context(), registry.snapshots.value, dynamicGroups.snapshot())

    assertEquals(1, outerProviderCalls.get())
    assertEquals(2, innerProviderCalls.get())
    assertEquals(4, actionCalls.get())
    assertEquals(0, resolver.cachedSnapshotCount)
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
    cachePolicy: ActionEvaluationCachePolicy = ActionEvaluationCachePolicy.NEVER,
  ): ActionHandler {
    val definition = ActionDefinition(
      id = ActionId(id),
      providerId = ActionProviderId("editor.core"),
      title = id,
      order = order,
    )
    return object : ActionHandler {
      override val definition = definition
      override val evaluationCachePolicy = cachePolicy
      override suspend fun evaluate(context: ActionContext): ActionState {
        calls?.incrementAndGet()
        failure?.let { throw it }
        return state
      }
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    }
  }

  @Test
  fun diagnosticCaptureRetainsHiddenDisabledAndParentSuppressedNodes() = runBlocking {
    val registry = DefaultActionRegistry()
    registry.register(handler("editor.hidden", state = ActionState(visible = false)))
    registry.register(handler(
      "editor.disabled",
      state = ActionState(enabled = false, disabledReason = "Index is unavailable"),
    ))
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.diagnostics"),
      listOf(
        ActionNode(ActionNodeId("hidden.node"), ActionId("editor.hidden")),
        ActionNode(ActionNodeId("disabled.node"), ActionId("editor.disabled")),
        GroupNode(
          id = ActionNodeId("never.group"),
          children = listOf(
            ActionNode(ActionNodeId("suppressed.node"), ActionId("editor.not-evaluated")),
          ),
          visibilityPolicy = GroupVisibilityPolicy.NEVER,
        ),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(
      tree,
      context(),
      registry.snapshots.value,
      captureDiagnostics = true,
    )

    val byNode = snapshot.diagnostics.associateBy { it.nodeId }
    assertTrue(byNode.getValue(ActionNodeId("hidden.node")).reasons.any {
      it.code == ActionTreeDiagnosticCode.ACTION_HIDDEN_BY_HANDLER &&
        it.message == "Selection is empty"
    })
    assertTrue(byNode.getValue(ActionNodeId("disabled.node")).reasons.any {
      it.code == ActionTreeDiagnosticCode.ACTION_DISABLED_BY_HANDLER &&
        it.message == "Index is unavailable"
    })
    assertTrue(byNode.getValue(ActionNodeId("never.group")).reasons.any {
      it.code == ActionTreeDiagnosticCode.GROUP_VISIBILITY_NEVER
    })
    assertTrue(byNode.getValue(ActionNodeId("suppressed.node")).reasons.any {
      it.code == ActionTreeDiagnosticCode.PARENT_GROUP_HIDDEN
    })
    assertTrue(snapshot.nodes.filterIsInstance<ResolvedActionTreeNode.Action>()
      .none { it.id == ActionNodeId("hidden.node") })
  }

  @Test
  fun diagnosticCaptureBypassesNormalTreeCache() = runBlocking {
    val registry = DefaultActionRegistry()
    val calls = AtomicInteger()
    registry.register(handler(
      "editor.diagnostic-cache",
      calls = calls,
      cachePolicy = ActionEvaluationCachePolicy.CONTEXT_REVISION,
    ))
    val resolver = ActionTreeResolver()
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.diagnostic-cache-tree"),
      listOf(ActionNode(ActionNodeId("diagnostic-cache.node"), ActionId("editor.diagnostic-cache"))),
    )

    resolver.resolve(tree, context(), registry.snapshots.value, captureDiagnostics = false)
    val diagnostic = resolver.resolve(
      tree,
      context(),
      registry.snapshots.value,
      captureDiagnostics = true,
    )

    assertEquals(2, calls.get())
    assertTrue(diagnostic.diagnostics.isNotEmpty())
    assertEquals(1, resolver.cachedSnapshotCount)
  }

}
