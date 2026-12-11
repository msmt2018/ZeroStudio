package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.Collections

sealed interface ActionTreeNode {
  val id: ActionNodeId
  val order: Int?
}

data class ActionNode(
  override val id: ActionNodeId,
  val actionId: ActionId,
  override val order: Int? = null,
) : ActionTreeNode

enum class GroupVisibilityPolicy { WHEN_ANY_CHILD_VISIBLE, ALWAYS, NEVER }
enum class GroupEnabledPolicy {
  WHEN_ANY_CHILD_ENABLED,
  WHEN_ALL_CHILDREN_ENABLED,
  ALWAYS,
  NEVER,
}

class GroupNode(
  override val id: ActionNodeId,
  val title: String? = null,
  children: Collection<ActionTreeNode>,
  override val order: Int? = null,
  val visibilityPolicy: GroupVisibilityPolicy = GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE,
  val enabledPolicy: GroupEnabledPolicy = GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED,
  val continuation: DynamicGroupContinuation? = null,
) : ActionTreeNode {
  val children: List<ActionTreeNode> = Collections.unmodifiableList(children.toList())
  init { require(title == null || title.isNotBlank()) }

  override fun equals(other: Any?): Boolean =
    other is GroupNode && id == other.id && title == other.title &&
      children == other.children && order == other.order &&
      visibilityPolicy == other.visibilityPolicy && enabledPolicy == other.enabledPolicy &&
      continuation == other.continuation

  override fun hashCode(): Int =
    listOf(id, title, children, order, visibilityPolicy, enabledPolicy, continuation).hashCode()

  override fun toString(): String =
    "GroupNode(id=" + id + ", title=" + title + ", children=" + children +
      ", order=" + order + ", visibilityPolicy=" + visibilityPolicy +
      ", enabledPolicy=" + enabledPolicy + ", continuation=" + continuation + ")"
}


/** Continuation data exposed by a resolved dynamic group when another page is available. */
data class DynamicGroupContinuation(
  val providerId: ActionProviderId,
  val groupKey: String,
  val nextPageToken: String,
  val pageSize: Int,
) {
  init {
    require(groupKey.isNotBlank() && nextPageToken.isNotBlank())
    require(pageSize in 1..500)
  }
}

/** A provider-backed group whose children are resolved for the current immutable context. */
data class DynamicGroupNode(
  override val id: ActionNodeId,
  val providerId: ActionProviderId,
  val groupKey: String,
  val title: String? = null,
  val pageToken: String? = null,
  val pageSize: Int = 100,
  override val order: Int? = null,
  val visibilityPolicy: GroupVisibilityPolicy = GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE,
  val enabledPolicy: GroupEnabledPolicy = GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED,
) : ActionTreeNode {
  init {
    require(groupKey.isNotBlank())
    require(pageToken == null || pageToken.isNotBlank())
    require(title == null || title.isNotBlank())
    require(pageSize in 1..500)
  }
}

class SubmenuNode(
  override val id: ActionNodeId,
  val title: String,
  children: Collection<ActionTreeNode>,
  override val order: Int? = null,
) : ActionTreeNode {
  val children: List<ActionTreeNode> = Collections.unmodifiableList(children.toList())
  init { require(title.isNotBlank()) }

  override fun equals(other: Any?): Boolean =
    other is SubmenuNode && id == other.id && title == other.title &&
      children == other.children && order == other.order

  override fun hashCode(): Int = listOf(id, title, children, order).hashCode()

  override fun toString(): String =
    "SubmenuNode(id=" + id + ", title=" + title + ", children=" + children +
      ", order=" + order + ")"
}

/**
 * A bounded, provider-backed child group. The provider is resolved outside UI composition and
 * returns at most [pageSize] nodes; additional pages are represented by a continuation token.
 */
data class DynamicGroupNode(
  override val id: ActionNodeId,
  val providerId: ActionProviderId,
  val groupKey: String,
  val title: String? = null,
  val pageSize: Int = 50,
  override val order: Int? = null,
) : ActionTreeNode {
  init {
    require(groupKey.isNotBlank())
    require(title == null || title.isNotBlank())
    require(pageSize in 1..500) { "Dynamic group page size must be between 1 and 500" }
  }
}

data class SeparatorNode(
  override val id: ActionNodeId,
  override val order: Int? = null,
) : ActionTreeNode

data class HeaderNode(
  override val id: ActionNodeId,
  val title: String,
  override val order: Int? = null,
) : ActionTreeNode {
  init { require(title.isNotBlank()) }
}
