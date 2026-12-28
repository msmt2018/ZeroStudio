package com.zerostudio.idea.actions.compose.menubar.components

import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarTreeBuilder
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.GroupEnabledPolicy
import com.zerostudio.idea.actions.core.tree.GroupVisibilityPolicy

/**
 * Type-safe DSL scope for defining one desktop menu's canonical ActionTree.
 *
 * This scope deliberately delegates all node creation and validation to Actions Core's
 * ActionMenuBarTreeBuilder. Menu definitions therefore remain consumable by the existing
 * ActionTreeResolver, ActionRuntime, and ActionDispatcher without a second execution model.
 */
@DslMarker
annotation class ActionMenuBarMenuDsl

@ActionMenuBarMenuDsl
class ActionMenuBarMenuScope internal constructor(
    private val treeId: ActionTreeId,
    private val revision: Long = 0L,
) {
    private val builder = ActionMenuBarTreeBuilder(treeId)

    fun action(
        nodeId: ActionNodeId,
        actionId: ActionId,
        order: Int? = null,
    ) {
        builder.action(nodeId = nodeId, actionId = actionId, order = order)
    }

    fun separator(
        nodeId: ActionNodeId,
        order: Int? = null,
    ) {
        builder.separator(nodeId = nodeId, order = order)
    }

    fun header(
        nodeId: ActionNodeId,
        title: String,
        order: Int? = null,
    ) {
        builder.header(nodeId = nodeId, title = title, order = order)
    }

    fun group(
        nodeId: ActionNodeId,
        title: String? = null,
        order: Int? = null,
        visibilityPolicy: GroupVisibilityPolicy = GroupVisibilityPolicy.WHEN_ANY_CHILD_VISIBLE,
        enabledPolicy: GroupEnabledPolicy = GroupEnabledPolicy.WHEN_ANY_CHILD_ENABLED,
        block: ActionMenuBarMenuScope.() -> Unit,
    ) {
        builder.group(
            nodeId = nodeId,
            title = title,
            order = order,
            visibilityPolicy = visibilityPolicy,
            enabledPolicy = enabledPolicy,
        ) {
            ActionMenuBarMenuScope(treeId = treeId).block()
                .also { nested -> appendScopeChildren(nested) }
        }
    }

    fun submenu(
        nodeId: ActionNodeId,
        title: String,
        order: Int? = null,
        block: ActionMenuBarMenuScope.() -> Unit,
    ) {
        builder.submenu(
            nodeId = nodeId,
            title = title,
            order = order,
        ) {
            ActionMenuBarMenuScope(treeId = treeId).block()
                .also { nested -> appendScopeChildren(nested) }
        }
    }

    fun dynamicGroup(
        nodeId: ActionNodeId,
        providerId: ActionProviderId,
        groupKey: String,
        title: String? = null,
        pageSize: Int = 50,
        order: Int? = null,
    ) {
        builder.dynamicGroup(
            nodeId = nodeId,
            providerId = providerId,
            groupKey = groupKey,
            title = title,
            pageSize = pageSize,
            order = order,
        )
    }

    fun build(): ActionTreeDefinition = builder.build(revision)

    private fun appendScopeChildren(nested: ActionMenuBarMenuScope) {
        nested.build().children.forEach { node ->
            when (node) {
                is com.zerostudio.idea.actions.core.tree.ActionNode ->
                    builder.action(node.id, node.actionId, node.order)
                is com.zerostudio.idea.actions.core.tree.SeparatorNode ->
                    builder.separator(node.id, node.order)
                is com.zerostudio.idea.actions.core.tree.HeaderNode ->
                    builder.header(node.id, node.title, node.order)
                is com.zerostudio.idea.actions.core.tree.GroupNode ->
                    builder.group(
                        nodeId = node.id,
                        title = node.title,
                        order = node.order,
                        visibilityPolicy = node.visibilityPolicy,
                        enabledPolicy = node.enabledPolicy,
                    ) {
                        appendNodes(node.children)
                    }
                is com.zerostudio.idea.actions.core.tree.SubmenuNode ->
                    builder.submenu(node.id, node.title, node.order) {
                        appendNodes(node.children)
                    }
                is com.zerostudio.idea.actions.core.tree.DynamicGroupNode ->
                    builder.dynamicGroup(
                        nodeId = node.id,
                        providerId = node.providerId,
                        groupKey = node.groupKey,
                        title = node.title,
                        pageSize = node.pageSize,
                        order = node.order,
                    )
            }
        }
    }

    private fun ActionMenuBarTreeBuilder.appendNodes(
        nodes: List<com.zerostudio.idea.actions.core.tree.ActionTreeNode>,
    ) {
        nodes.forEach { node ->
            when (node) {
                is com.zerostudio.idea.actions.core.tree.ActionNode ->
                    action(node.id, node.actionId, node.order)
                is com.zerostudio.idea.actions.core.tree.SeparatorNode ->
                    separator(node.id, node.order)
                is com.zerostudio.idea.actions.core.tree.HeaderNode ->
                    header(node.id, node.title, node.order)
                is com.zerostudio.idea.actions.core.tree.GroupNode ->
                    group(
                        nodeId = node.id,
                        title = node.title,
                        order = node.order,
                        visibilityPolicy = node.visibilityPolicy,
                        enabledPolicy = node.enabledPolicy,
                    ) {
                        appendNodes(node.children)
                    }
                is com.zerostudio.idea.actions.core.tree.SubmenuNode ->
                    submenu(node.id, node.title, node.order) {
                        appendNodes(node.children)
                    }
                is com.zerostudio.idea.actions.core.tree.DynamicGroupNode ->
                    dynamicGroup(
                        nodeId = node.id,
                        providerId = node.providerId,
                        groupKey = node.groupKey,
                        title = node.title,
                        pageSize = node.pageSize,
                        order = node.order,
                    )
            }
        }
    }
}

/** Creates one immutable menu tree from the menu-specific DSL. */
fun actionMenuBarMenu(
    treeId: ActionTreeId,
    revision: Long = 0L,
    block: ActionMenuBarMenuScope.() -> Unit,
): ActionTreeDefinition =
    ActionMenuBarMenuScope(treeId = treeId, revision = revision)
        .apply(block)
        .build()
