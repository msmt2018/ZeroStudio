package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Width-adaptive Material3 toolbar. Widths are supplied by the host as complete rendered item
 * footprints, avoiding speculative intrinsic measurement. Only actions declared for both
 * TOOLBAR and OVERFLOW_MENU may move; all others remain mandatory primary actions.
 *
 * Tree resolution, state, pagination, dispatch and overflow expansion remain host-owned.
 */
@Composable
fun ActionAdaptiveToolbar(
    snapshot: ActionTreeSnapshot,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    actionWidth: (ActionDefinition) -> Dp,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    itemSpacing: Dp = 4.dp,
    overflowTriggerWidth: Dp = 48.dp,
    actionPriority: (ActionDefinition) -> Int = { 0 },
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    contentDescription: String? = null,
) {
    require(itemSpacing >= 0.dp) { "Toolbar item spacing cannot be negative" }
    require(overflowTriggerWidth > 0.dp) { "Overflow trigger width must be positive" }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        if (maxWidth == Dp.Infinity) {
            ActionToolbar(
                snapshot = snapshot,
                onAction = onAction,
                modifier = Modifier.fillMaxWidth(),
                iconContent = iconContent,
                contentDescription = contentDescription,
                itemSpacing = itemSpacing,
            )
        } else {
            val measures = collectToolbarActions(snapshot.nodes).map { node ->
                val width = actionWidth(node.definition)
                require(width.value.isFinite() && width.value > 0f) {
                    "Action width for '${node.id}' must be finite and positive"
                }
                ActionToolbarItemMeasure(
                    nodeId = node.id,
                    widthPx = with(density) { width.roundToPx().coerceAtLeast(1) },
                    priority = actionPriority(node.definition),
                    overflowable = ActionSurface.OVERFLOW_MENU in node.definition.surfaces,
                )
            }
            val allocation = ActionToolbarLayoutPlanner.plan(
                items = measures,
                availableWidthPx = with(density) { maxWidth.roundToPx() },
                overflowTriggerWidthPx = with(density) { overflowTriggerWidth.roundToPx().coerceAtLeast(1) },
                itemSpacingPx = with(density) { itemSpacing.roundToPx() },
            )
            val primarySnapshot = snapshot.filterForToolbar(
                allocation.primaryNodeIds.toSet(),
                keepContinuations = true,
            )
            val alwaysOverflowIds = collectOverflowOnlyActions(snapshot.nodes).map { it.id }
            val overflowSnapshot = snapshot.filterForToolbar(
                (allocation.overflowNodeIds + alwaysOverflowIds).toSet(),
                keepContinuations = false,
            )

            Row(
                modifier = Modifier.fillMaxWidth().focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            ) {
                ActionToolbar(
                    snapshot = primarySnapshot,
                    onAction = onAction,
                    modifier = Modifier.weight(1f),
                    iconContent = iconContent,
                    contentDescription = contentDescription,
                    itemSpacing = itemSpacing,
                )
                if (allocation.hasOverflow || alwaysOverflowIds.isNotEmpty()) {
                    ActionOverflowMenu(
                        snapshot = overflowSnapshot,
                        expanded = overflowExpanded,
                        onExpandedChange = onOverflowExpandedChange,
                        onAction = onAction,
                        iconContent = iconContent,
                        onLoadMore = onLoadMore,
                        shortcutLabel = shortcutLabel,
                        requiredSurfaces = setOf(ActionSurface.OVERFLOW_MENU),
                    )
                }
            }
        }
    }
}

private fun collectToolbarActions(
    nodes: List<ResolvedActionTreeNode>,
): List<ResolvedActionTreeNode.Action> = buildList {
    fun visit(node: ResolvedActionTreeNode) {
        when (node) {
            is ResolvedActionTreeNode.Action ->
                if (node.state.visible && ActionSurface.TOOLBAR in node.definition.surfaces) add(node)
            is ResolvedActionTreeNode.Group -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Submenu -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    nodes.forEach(::visit)
}

private fun collectOverflowOnlyActions(
    nodes: List<ResolvedActionTreeNode>,
): List<ResolvedActionTreeNode.Action> = buildList {
    fun visit(node: ResolvedActionTreeNode) {
        when (node) {
            is ResolvedActionTreeNode.Action ->
                if (node.state.visible &&
                    ActionSurface.OVERFLOW_MENU in node.definition.surfaces &&
                    ActionSurface.TOOLBAR !in node.definition.surfaces
                ) add(node)
            is ResolvedActionTreeNode.Group -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Submenu -> node.children.forEach(::visit)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    nodes.forEach(::visit)
}

private fun ActionTreeSnapshot.filterForToolbar(
    includedIds: Set<ActionNodeId>,
    keepContinuations: Boolean,
): ActionTreeSnapshot {
    fun filter(nodes: List<ResolvedActionTreeNode>): List<ResolvedActionTreeNode> =
        nodes.mapNotNull { node ->
            when (node) {
                is ResolvedActionTreeNode.Action -> node.takeIf { it.id in includedIds }
                is ResolvedActionTreeNode.Group -> {
                    val children = filter(node.children)
                    if (children.isEmpty() && !(keepContinuations && node.continuation != null)) null
                    else ResolvedActionTreeNode.Group(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                        continuation = node.continuation.takeIf { keepContinuations },
                    )
                }
                is ResolvedActionTreeNode.Submenu -> {
                    val children = filter(node.children)
                    if (children.isEmpty()) null else ResolvedActionTreeNode.Submenu(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                    )
                }
                is ResolvedActionTreeNode.Separator,
                is ResolvedActionTreeNode.Header -> node
            }
        }
    return ActionTreeSnapshot(
        treeId = treeId,
        contextId = contextId,
        contextRevision = contextRevision,
        registryVersion = registryVersion,
        nodes = filter(nodes),
        failures = failures,
        treeRevision = treeRevision,
        dynamicFailures = dynamicFailures,
        dynamicGroupRegistryVersion = dynamicGroupRegistryVersion,
    )
}
