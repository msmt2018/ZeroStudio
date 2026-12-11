package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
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
) : ActionTreeNode {
  val children: List<ActionTreeNode> = Collections.unmodifiableList(children.toList())
  init { require(title == null || title.isNotBlank()) }

  override fun equals(other: Any?): Boolean =
    other is GroupNode && id == other.id && title == other.title &&
      children == other.children && order == other.order &&
      visibilityPolicy == other.visibilityPolicy && enabledPolicy == other.enabledPolicy

  override fun hashCode(): Int =
    listOf(id, title, children, order, visibilityPolicy, enabledPolicy).hashCode()

  override fun toString(): String =
    "GroupNode(id=" + id + ", title=" + title + ", children=" + children +
      ", order=" + order + ", visibilityPolicy=" + visibilityPolicy +
      ", enabledPolicy=" + enabledPolicy + ")"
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
