package com.zerostudio.idea.actions.compose.menubar.model

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeNode
import com.zerostudio.idea.actions.core.tree.DynamicGroupNode
import com.zerostudio.idea.actions.core.tree.GroupEnabledPolicy
import com.zerostudio.idea.actions.core.tree.GroupNode
import com.zerostudio.idea.actions.core.tree.GroupVisibilityPolicy
import com.zerostudio.idea.actions.core.tree.HeaderNode
import com.zerostudio.idea.actions.core.tree.SeparatorNode
import com.zerostudio.idea.actions.core.tree.SubmenuNode

/**
 * Builds a recursive menu tree using the canonical Actions Core node types.
 *
 * The builder is a construction helper only: the returned definition is immutable, validated by
 * ActionTreeDefinition, and resolved/dispatched by the existing ActionRuntime and ActionDispatcher.
 */
class ActionMenuBarTreeBuilder internal constructor(
    private val treeId: ActionTreeId,
) {
    private val roots = mutableListOf<ActionTreeNode>()

    fun action(
        nodeId: ActionNodeId,
        actionId: ActionId,
        order: Int? = null,
    ) {
        roots += ActionNode(id = nodeId, actionId = actionId, order = order)
    }

    fun separator(nodeId: ActionNodeId, order: Int? = null) {
        roots += SeparatorNode(id = nodeId, order = order)
    }

    fun header(nodeId: ActionNodeId, title: String, order: Int? = null) {
        roots += HeaderNode(id = nodeId, title = title, order = order)
    }

    fun group(
        nodeId: ActionNodeId,
        title: String? = null,
        order: Int? = null,
        visibilityPolicy: GroupVisibilityPolicy = GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE,
        enabledPolicy: GroupEnabledPolicy = GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED,
        block: ActionMenuBarTreeBuilder.() -> Unit,
    ) {
        val nested = ActionMenuBarTreeBuilder(treeId).apply(block).buildChildren()
        roots += GroupNode(
            id = nodeId,
            title = title,
            children = nested,
            order = order,
            visibilityPolicy = visibilityPolicy,
            enabledPolicy = enabledPolicy,
        )
    }

    fun submenu(
        nodeId: ActionNodeId,
        title: String,
        order: Int? = null,
        block: ActionMenuBarTreeBuilder.() -> Unit,
    ) {
        val nested = ActionMenuBarTreeBuilder(treeId).apply(block).buildChildren()
        roots += SubmenuNode(
            id = nodeId,
            title = title,
            children = nested,
            order = order,
        )
    }

    fun dynamicGroup(
        nodeId: ActionNodeId,
        providerId: ActionProviderId,
        groupKey: String,
        title: String? = null,
        pageSize: Int = 50,
        order: Int? = null,
    ) {
        roots += DynamicGroupNode(
            id = nodeId,
            providerId = providerId,
            groupKey = groupKey,
            title = title,
            pageSize = pageSize,
            order = order,
        )
    }

    fun build(revision: Long = 0L): ActionTreeDefinition =
        ActionTreeDefinition(id = treeId, children = roots, revision = revision)

    private fun buildChildren(): List<ActionTreeNode> = roots.toList()
}

/** Creates a validated recursive ActionTreeDefinition for one desktop menu. */
fun actionMenuBarTree(
    id: ActionTreeId,
    revision: Long = 0L,
    block: ActionMenuBarTreeBuilder.() -> Unit,
): ActionTreeDefinition =
    ActionMenuBarTreeBuilder(id).apply(block).build(revision)
