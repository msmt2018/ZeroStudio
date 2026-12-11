package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.model.ActionProviderId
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

/** Resolves a bounded page of nodes from an external feature-owned data source. */
interface ActionDynamicGroupProvider {
  val providerId: ActionProviderId
  suspend fun resolve(
    request: ActionDynamicGroupRequest,
    context: ActionContext,
  ): ActionDynamicGroupResult
}

data class ActionDynamicGroupFailure(
  val nodeId: com.zerostudio.idea.actions.core.model.ActionNodeId,
  val providerId: ActionProviderId,
  val message: String,
)
