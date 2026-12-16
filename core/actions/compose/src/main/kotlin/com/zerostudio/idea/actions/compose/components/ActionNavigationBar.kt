package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback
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
 * Badges are rendered as a Material 3 Badge overlay in the icon slot. This deliberately uses the
 * stable NavigationBarItem API rather than relying on a badge parameter that is not part of that
 * component's API.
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

    NavigationBar(modifier = modifier.focusGroup()) {
        entries.forEach { entry ->
            val node = entry.node
            val definition = node.definition
            val enabled = node.state.isInteractable && entry.ancestorsEnabled
            val icon = definition.icon
            val resolver = iconContent
            val badgeText = node.state.badge

            NavigationBarItem(
                selected = node.state.checked,
                onClick = {
                    if (enabled && !node.state.checked) {
                        haptics?.perform(ActionHapticEvent.SELECTION_TICK)
                        onAction(node)
                    }
                },
                enabled = enabled,
                icon = {
                    Box(
                        modifier = Modifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (icon != null && resolver != null) {
                            resolver.Content(
                                icon = icon,
                                modifier = Modifier.size(24.dp),
                                contentDescription = null,
                            )
                        } else {
                            Text(definition.title.take(1).uppercase())
                        }

                        if (!badgeText.isNullOrBlank()) {
                            Badge(
                                modifier = Modifier.align(Alignment.TopEnd),
                            ) {
                                Text(badgeText)
                            }
                        }
                    }
                },
                label = { Text(definition.title) },
                alwaysShowLabel = alwaysShowLabel,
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
