package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private data class RailAction(
    val node: ResolvedActionTreeNode.Action,
    val state: com.zerostudio.idea.actions.core.state.ActionState,
)

/**
 * Material3 navigation rail backed by the resolved ActionTreeSnapshot.
 * Destination navigation remains in ScreenNavigator/NavigationHost; this component only emits the
 * selected Action to the caller and never owns a second navigation stack.
 */
@Composable
fun ActionNavigationRail(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    alwaysShowLabel: Boolean = false,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val actions = collectRailActions(snapshot.nodes)
    val haptics = LocalActionHapticFeedback.current
    NavigationRail(
        modifier = modifier.focusGroup().semantics { contentDescription = "Primary navigation" },
        header = header,
    ) {
        actions.forEach { entry ->
            val definition = entry.node.definition
            NavigationRailItem(
                selected = entry.state.checked,
                onClick = {
                    if (entry.state.isInteractable && !entry.state.checked) {
                        haptics?.perform(ActionHapticEvent.SELECTION_TICK)
                        onAction(entry.node)
                    }
                },
                enabled = entry.state.isInteractable,
                icon = {
                    val icon = definition.icon
                    if (icon != null && iconContent != null) {
                        iconContent.Content(
                            icon = icon,
                            modifier = Modifier.size(24.dp),
                            contentDescription = definition.accessibilityLabel ?: definition.title,
                        )
                    } else {
                        Text(definition.title.take(1).uppercase())
                    }
                },
                label = { Text(definition.title) },
                alwaysShowLabel = alwaysShowLabel,
            )
        }
        footer?.invoke(this)
    }
}

private fun collectRailActions(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): List<RailAction> = buildList {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible && ActionSurface.NAVIGATION in node.definition.surfaces) {
                    val state = if (ancestorsEnabled) node.state else node.state.copy(
                        enabled = false,
                        disabledReason = node.state.disabledReason ?: "Parent navigation group is disabled",
                    )
                    add(RailAction(node, state))
                }
            }
            is ResolvedActionTreeNode.Group ->
                addAll(collectRailActions(node.children, ancestorsEnabled && node.enabled))
            is ResolvedActionTreeNode.Submenu ->
                addAll(collectRailActions(node.children, ancestorsEnabled && node.enabled))
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}
