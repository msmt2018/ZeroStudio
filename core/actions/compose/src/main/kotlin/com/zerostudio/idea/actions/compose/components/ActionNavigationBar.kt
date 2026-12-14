package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.haptics.ActionHapticType
import com.zerostudio.idea.actions.compose.haptics.LocalActionHapticFeedback
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private data class NavigationBarEntry(
    val node: ResolvedActionTreeNode.Action,
    val ancestorsEnabled: Boolean,
)

/**
 * Material 3 bottom navigation surface backed by an immutable resolved ActionTreeSnapshot.
 *
 * The bar renders only visible actions that explicitly target NAVIGATION. Checked state is read
 * from the resolved ActionState snapshot; it is never mutated by this renderer. Group and submenu
 * enabled state is inherited by descendants. Navigation requests, destination changes, back-stack
 * policy, state publication and task execution remain owned by the host.
 *
 * This component intentionally does not impose a destination-count limit: adaptive hosts decide
 * whether a NavigationBar, NavigationRail, Drawer or another navigation surface is appropriate
 * for the current window and information architecture.
 */
@Composable
fun ActionNavigationBar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    alwaysShowLabel: Boolean = true,
) {
    val entries = collectNavigationBarEntries(snapshot.nodes)
    val haptics = LocalActionHapticFeedback.current

    NavigationBar(modifier = modifier) {
        entries.forEach { entry ->
            val node = entry.node
            val definition = node.definition
            val enabled = node.state.isInteractable && entry.ancestorsEnabled
            val icon = definition.icon
            val resolver = iconContent

            NavigationBarItem(
                selected = node.state.checked,
                onClick = {
                    if (enabled && !node.state.checked) {
                        onAction(node)
                        haptics?.perform(ActionHapticType.SEGMENT_TICK)
                    }
                },
                enabled = enabled,
                icon = {
                    if (icon != null && resolver != null) {
                        resolver.Content(
                            icon = icon,
                            modifier = Modifier.size(24.dp),
                            contentDescription = null,
                        )
                    } else {
                        Text(definition.title.take(1).uppercase())
                    }
                },
                label = { Text(definition.title) },
                alwaysShowLabel = alwaysShowLabel,
                badge = node.state.badge?.let { badge -> ({ Text(badge) }) },
            )
        }
    }
}

private fun collectNavigationBarEntries(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): List<NavigationBarEntry> = buildList {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (
                    node.state.visible &&
                    ActionSurface.NAVIGATION in node.definition.surfaces
                ) {
                    add(NavigationBarEntry(node, ancestorsEnabled))
                }
            }

            is ResolvedActionTreeNode.Group -> {
                addAll(collectNavigationBarEntries(node.children, ancestorsEnabled && node.enabled))
            }

            is ResolvedActionTreeNode.Submenu -> {
                addAll(collectNavigationBarEntries(node.children, ancestorsEnabled && node.enabled))
            }

            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}
