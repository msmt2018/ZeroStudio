package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import java.util.Collections

data class ActionDynamicGroupRequest(
  val groupKey: String,
  val pageToken: String?,
  val pageSize: Int,
) {
  init {
    require(groupKey.isNotBlank())
    require(pageToken == null || pageToken.isNotBlank())
    require(pageSize in 1..500)
  }
}

class ActionDynamicGroupResult(
  nodes: Collection<ActionTreeNode>,
  val nextPageToken: String? = null,
) {
  val nodes: List<ActionTreeNode> = Collections.unmodifiableList(nodes.toList())

  init {
    require(nextPageToken == null || nextPageToken.isNotBlank())
  }
}

enum class DynamicGroupCachePolicy {
  /** Default: dynamic provider data can change independently of the ActionContext. */
  NEVER,
  /** Safe only when all provider data dependencies are represented by ActionContext.revision. */
  CONTEXT_REVISION,
}

/** Resolves a bounded page of nodes from an external feature-owned data source. */
interface ActionDynamicGroupProvider {
  val providerId: ActionProviderId
  val cachePolicy: DynamicGroupCachePolicy
    get() = DynamicGroupCachePolicy.NEVER
  suspend fun resolve(
    request: ActionDynamicGroupRequest,
    context: ActionContext,
  ): ActionDynamicGroupResult
}

/**
 * Opaque continuation bound to the exact tree/context/provider snapshot that produced it.
 * A renderer must discard it when any of those revisions changes.
 */
data class DynamicGroupContinuation(
  val nodeId: ActionNodeId,
  val treeId: ActionTreeId,
  val treeRevision: Long,
  val providerId: ActionProviderId,
  val groupKey: String,
  val nextPageToken: String,
  val pageSize: Int,
  val contextId: ActionContextId,
  val contextRevision: ActionRevision,
  val actionRegistryVersion: Long,
  val providerRegistryVersion: Long,
) {
  init {
    require(treeRevision >= 0L)
    require(groupKey.isNotBlank() && nextPageToken.isNotBlank())
    require(pageSize in 1..500)
    require(actionRegistryVersion >= 0L)
    require(providerRegistryVersion >= 0L)
  }
}

class ActionDynamicGroupPageSnapshot(
  nodes: Collection<ResolvedActionTreeNode>,
  val continuation: DynamicGroupContinuation?,
  failures: Collection<ActionDynamicGroupFailure> = emptyList(),
  evaluationFailures: Collection<ActionEvaluationFailure> = emptyList(),
) {
  val nodes: List<ResolvedActionTreeNode> = Collections.unmodifiableList(nodes.toList())
  val failures: List<ActionDynamicGroupFailure> = Collections.unmodifiableList(failures.toList())
  val evaluationFailures: List<ActionEvaluationFailure> =
    Collections.unmodifiableList(evaluationFailures.toList())
}

data class ActionDynamicGroupFailure(
  val nodeId: com.zerostudio.idea.actions.core.model.ActionNodeId,
  val providerId: ActionProviderId,
  val message: String,
)
