package com.zerostudio.idea.actions.compose.menubar.components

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

/** Prevents accidentally invoking an outer menu DSL receiver from a nested menu block. */
@DslMarker
annotation class ActionMenuBarMenuDsl

/**
 * Type-safe DSL for one desktop menu's canonical Actions Core tree.
 *
 * All emitted nodes are the existing ActionTreeNode implementations. ActionTreeDefinition
 * performs the final global identity and structural-bound validation when [build] is called.
 */
@ActionMenuBarMenuDsl
class ActionMenuBarMenuScope internal constructor() {
    private val nodes = mutableListOf<ActionTreeNode>()

    fun action(
        nodeId: ActionNodeId,
        actionId: ActionId,
        order: Int? = null,
    ) {
        nodes += ActionNode(id = nodeId, actionId = actionId, order = order)
    }

    fun separator(
        nodeId: ActionNodeId,
        order: Int? = null,
    ) {
        nodes += SeparatorNode(id = nodeId, order = order)
    }

    fun header(
        nodeId: ActionNodeId,
        title: String,
        order: Int? = null,
    ) {
        nodes += HeaderNode(id = nodeId, title = title, order = order)
    }

    fun group(
        nodeId: ActionNodeId,
        title: String? = null,
        order: Int? = null,
        visibilityPolicy: GroupVisibilityPolicy = GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE,
        enabledPolicy: GroupEnabledPolicy = GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED,
        block: ActionMenuBarMenuScope.() -> Unit,
    ) {
        val nested = ActionMenuBarMenuScope().apply(block)
        nodes += GroupNode(
            id = nodeId,
            title = title,
            children = nested.nodes,
            order = order,
            visibilityPolicy = visibilityPolicy,
            enabledPolicy = enabledPolicy,
        )
    }

    fun submenu(
        nodeId: ActionNodeId,
        title: String,
        order: Int? = null,
        block: ActionMenuBarMenuScope.() -> Unit,
    ) {
        val nested = ActionMenuBarMenuScope().apply(block)
        nodes += SubmenuNode(
            id = nodeId,
            title = title,
            children = nested.nodes,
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
        nodes += DynamicGroupNode(
            id = nodeId,
            providerId = providerId,
            groupKey = groupKey,
            title = title,
            pageSize = pageSize,
            order = order,
        )
    }

    internal fun build(
        treeId: ActionTreeId,
        revision: Long,
    ): ActionTreeDefinition = ActionTreeDefinition(
        id = treeId,
        children = nodes,
        revision = revision,
    )
}

/** Creates a validated immutable ActionTreeDefinition for one desktop menu. */
fun actionMenuBarMenu(
    treeId: ActionTreeId,
    revision: Long = 0L,
    block: ActionMenuBarMenuScope.() -> Unit,
): ActionTreeDefinition {
    require(revision >= 0L) { "Menu tree revision cannot be negative" }
    return ActionMenuBarMenuScope()
        .apply(block)
        .build(treeId = treeId, revision = revision)
}
