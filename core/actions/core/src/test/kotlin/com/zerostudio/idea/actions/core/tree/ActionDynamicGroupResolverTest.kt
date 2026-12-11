package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionEvaluationCachePolicy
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
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionDynamicGroupResolverTest {
  private val context = ActionContext(
    id = ActionContextId("editor.dynamic"),
    revision = ActionRevision(7L),
  )

  private fun handler(
    id: String,
    cachePolicy: ActionEvaluationCachePolicy = ActionEvaluationCachePolicy.NEVER,
    evaluations: AtomicInteger? = null,
  ): ActionHandler {
    val definition = ActionDefinition(
      id = ActionId(id),
      providerId = ActionProviderId("editor.dynamic"),
      title = id,
    )
    return object : ActionHandler {
      override val definition = definition
      override val evaluationCachePolicy = cachePolicy
      override suspend fun evaluate(context: ActionContext): ActionState {
        evaluations?.incrementAndGet()
        return ActionState()
      }
      override suspend fun execute(request: ActionExecutionRequest) = ActionResult.Success()
    }
  }

  private fun actionNode(nodeId: String, actionId: String) = ActionNode(
    id = ActionNodeId(nodeId),
    actionId = ActionId(actionId),
  )

  @Test
  fun resolvesFirstPageAndLoadsNextPageAgainstSameSnapshots() = runBlocking {
    val actions = DefaultActionRegistry()
    actions.register(handler("editor.dynamic.first"))
    actions.register(handler("editor.dynamic.second"))
    val providerId = ActionProviderId("editor.dynamic")
    val provider = object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult = when (request.pageToken) {
        null -> ActionDynamicGroupResult(
          listOf(actionNode("dynamic.first.node", "editor.dynamic.first")),
          nextPageToken = "page-2",
        )
        "page-2" -> ActionDynamicGroupResult(
          listOf(actionNode("dynamic.second.node", "editor.dynamic.second")),
        )
        else -> error("Unexpected page token")
      }
    }
    val providers = ActionDynamicGroupRegistry()
    providers.register(provider)
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic.tree"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("dynamic.group"),
          providerId = providerId,
          groupKey = "recent-files",
          title = "Recent files",
          pageSize = 1,
        )
      ),
    )
    val resolver = ActionTreeResolver()

    val first = resolver.resolve(tree, context, actions.snapshots.value, providers.snapshot())
    val group = first.nodes.single() as ResolvedActionTreeNode.Group
    assertEquals(1, group.children.size)
    val continuation = group.continuation
    assertNotNull(continuation)

    val second = resolver.resolveNextPage(
      continuation!!,
      tree,
      context,
      actions.snapshots.value,
      providers.snapshot(),
    )
    assertEquals(1, second.nodes.size)
    assertTrue(second.nodes.single() is ResolvedActionTreeNode.Action)
    assertEquals(null, second.continuation)
    assertTrue(second.failures.isEmpty())
    providers.close()
  }

  @Test
  fun isolatesDynamicProviderFailureFromStaticActions() = runBlocking {
    val actions = DefaultActionRegistry()
    actions.register(handler("editor.static"))
    val providerId = ActionProviderId("editor.broken-dynamic")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult = error("dynamic source unavailable")
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic.failure-tree"),
      listOf(
        ActionNode(ActionNodeId("static.node"), ActionId("editor.static")),
        DynamicGroupNode(
          id = ActionNodeId("dynamic.failed.group"),
          providerId = providerId,
          groupKey = "remote",
        ),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(
      tree,
      context,
      actions.snapshots.value,
      providers.snapshot(),
    )

    assertEquals(1, snapshot.nodes.size)
    assertTrue(snapshot.nodes.single() is ResolvedActionTreeNode.Action)
    assertEquals(1, snapshot.dynamicFailures.size)
    assertTrue(snapshot.dynamicFailures.single().message.contains("unavailable"))
    providers.close()
  }

  @Test
  fun rejectsOversizedAndDuplicateProviderPagesWithoutCorruptingOtherGroups() = runBlocking {
    val actions = DefaultActionRegistry()
    actions.register(handler("editor.static"))
    val providerId = ActionProviderId("editor.invalid-dynamic")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ) = ActionDynamicGroupResult(
        listOf(
          actionNode("duplicate.node", "editor.static"),
          actionNode("duplicate.node", "editor.static"),
        )
      )
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic.invalid-tree"),
      listOf(
        ActionNode(ActionNodeId("static.node"), ActionId("editor.static")),
        DynamicGroupNode(
          id = ActionNodeId("dynamic.invalid.group"),
          providerId = providerId,
          groupKey = "invalid",
          pageSize = 2,
        ),
      ),
    )

    val snapshot = ActionTreeResolver().resolve(
      tree,
      context,
      actions.snapshots.value,
      providers.snapshot(),
    )

    assertEquals(1, snapshot.nodes.size)
    assertEquals(1, snapshot.dynamicFailures.size)
    providers.close()
  }

  @Test
  fun cachesProviderPagesAndResolvedTreeOnlyWhenEveryDependencyOptsIn() = runBlocking {
    val evaluations = AtomicInteger()
    val providerCalls = AtomicInteger()
    val actions = DefaultActionRegistry()
    actions.register(handler(
      "editor.cached.dynamic",
      ActionEvaluationCachePolicy.CONTEXT_REVISION,
      evaluations,
    ))
    val providerId = ActionProviderId("editor.cached-provider")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override val cachePolicy = DynamicGroupCachePolicy.CONTEXT_REVISION
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        providerCalls.incrementAndGet()
        return ActionDynamicGroupResult(
          listOf(actionNode("cached.dynamic.node", "editor.cached.dynamic"))
        )
      }
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.dynamic.cache-tree"),
      listOf(
        DynamicGroupNode(
          id = ActionNodeId("cached.dynamic.group"),
          providerId = providerId,
          groupKey = "cache",
        )
      ),
    )
    val resolver = ActionTreeResolver()

    val first = resolver.resolve(tree, context, actions.snapshots.value, providers.snapshot())
    val second = resolver.resolve(tree, context, actions.snapshots.value, providers.snapshot())

    assertSame(first, second)
    assertEquals(1, providerCalls.get())
    assertEquals(1, evaluations.get())
    providers.close()
  }

  @Test
  fun emptyFirstPageRemainsVisibleWhenItHasAContinuation() = runBlocking {
    val actions = DefaultActionRegistry()
    val providerId = ActionProviderId("editor.empty-page-provider")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ) = ActionDynamicGroupResult(emptyList(), nextPageToken = "next")
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.empty-page-tree"),
      listOf(DynamicGroupNode(
        id = ActionNodeId("empty.page.group"),
        providerId = providerId,
        groupKey = "deferred-results",
      )),
    )

    val snapshot = ActionTreeResolver().resolve(
      tree,
      context,
      actions.snapshots.value,
      providers.snapshot(),
    )

    val group = snapshot.nodes.single() as ResolvedActionTreeNode.Group
    assertTrue(group.children.isEmpty())
    assertNotNull(group.continuation)
    assertTrue(group.enabled)
    providers.close()
  }

  @Test
  fun revisionSafeContinuationPageCacheDoesNotCacheDynamicHandlers() = runBlocking {
    val providerCalls = AtomicInteger()
    val evaluations = AtomicInteger()
    val actions = DefaultActionRegistry()
    actions.register(handler("editor.page-cache", evaluations = evaluations))
    val providerId = ActionProviderId("editor.page-cache-provider")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override val cachePolicy = DynamicGroupCachePolicy.CONTEXT_REVISION
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ): ActionDynamicGroupResult {
        providerCalls.incrementAndGet()
        return ActionDynamicGroupResult(
          listOf(actionNode("page-cache.node", "editor.page-cache"))
        )
      }
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.page-cache-tree"),
      listOf(DynamicGroupNode(
        id = ActionNodeId("page-cache.group"),
        providerId = providerId,
        groupKey = "page-cache",
        pageSize = 10,
      )),
    )
    val resolver = ActionTreeResolver()
    val snapshot = resolver.resolve(tree, context, actions.snapshots.value, providers.snapshot())
    val continuation = DynamicGroupContinuation(
      nodeId = ActionNodeId("page-cache.group"),
      treeId = tree.id,
      treeRevision = tree.revision,
      providerId = providerId,
      groupKey = "page-cache",
      nextPageToken = "page-2",
      pageSize = 10,
      contextId = context.id,
      contextRevision = context.revision,
      actionRegistryVersion = actions.snapshots.value.version,
      providerRegistryVersion = providers.snapshot().version,
    )

    resolver.resolveNextPage(continuation, tree, context, actions.snapshots.value, providers.snapshot())
    resolver.resolveNextPage(continuation, tree, context, actions.snapshots.value, providers.snapshot())

    assertEquals(2, providerCalls.get())
    assertEquals(3, evaluations.get())
    providers.close()
  }

  @Test
  fun rejectsContinuationAfterContextRevisionChanges() = runBlocking {
    val actions = DefaultActionRegistry()
    actions.register(handler("editor.page"))
    val providerId = ActionProviderId("editor.page-provider")
    val providers = ActionDynamicGroupRegistry()
    providers.register(object : ActionDynamicGroupProvider {
      override val providerId = providerId
      override suspend fun resolve(
        request: ActionDynamicGroupRequest,
        context: ActionContext,
      ) = ActionDynamicGroupResult(
        listOf(actionNode("page.node", "editor.page")),
        nextPageToken = "next",
      )
    })
    val tree = ActionTreeDefinition(
      ActionTreeId("editor.page.tree"),
      listOf(DynamicGroupNode(
        id = ActionNodeId("page.group"),
        providerId = providerId,
        groupKey = "page",
      )),
    )
    val snapshot = ActionTreeResolver().resolve(
      tree,
      context,
      actions.snapshots.value,
      providers.snapshot(),
    )
    val continuation = (snapshot.nodes.single() as ResolvedActionTreeNode.Group).continuation!!

    val changedContext = ActionContext(
      id = context.id,
      revision = ActionRevision(8L),
    )
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        ActionTreeResolver().resolveNextPage(
          continuation,
          tree,
          changedContext,
          actions.snapshots.value,
          providers.snapshot(),
        )
      }
    }
    providers.close()
  }
}
