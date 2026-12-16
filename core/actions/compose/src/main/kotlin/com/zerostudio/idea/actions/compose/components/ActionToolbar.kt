package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private sealed interface ToolbarEntry {
    data class Action(
        val node: ResolvedActionTreeNode.Action,
        val ancestorsEnabled: Boolean,
    ) : ToolbarEntry
    data object Separator : ToolbarEntry
}

/**
 * Renders a resolved immutable tree as a horizontally scrollable Material3 action surface.
 *
 * The selected surface is used both for filtering and token resolution. Tree resolution, dynamic
 * group pagination and invocation remain owned by Core/host services. Hidden actions are omitted;
 * disabled ancestor groups disable all descendant actions.
 */
@Composable
fun ActionToolbar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    surface: ActionSurface = ActionSurface.TOOLBAR,
    contentDescription: String? = null,
    itemSpacing: Dp = 4.dp,
    iconOnly: Boolean = false,
) {
    val entries = flatten(snapshot.nodes, surface)
    Row(
        modifier = modifier
            .focusGroup()
            .horizontalScroll(rememberScrollState())
            .semantics { this.contentDescription = contentDescription ?: "Actions toolbar" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
    ) {
        entries.forEachIndexed { index, entry ->
            when (entry) {
                ToolbarEntry.Separator -> {
                    if (index > 0 && index < entries.lastIndex) {
                        VerticalDivider(modifier = Modifier.height(24.dp))
                    }
                }
                is ToolbarEntry.Action -> {
                    val node = entry.node
                    val state = if (entry.ancestorsEnabled) node.state else node.state.copy(
                        enabled = false,
                        disabledReason = node.state.disabledReason ?: "Parent action group is disabled",
                    )
                    when {
                        iconOnly || node.definition.presentationKind == ActionPresentationKind.ICON_BUTTON -> ActionIconButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
                            surface = surface,
                            iconContent = iconContent,
                        )
                        node.definition.presentationKind == ActionPresentationKind.CHIP -> ActionChip(
                            node = node,
                            onClick = { onAction(node) },
                            ancestorsEnabled = entry.ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                        )
                        else -> ActionButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
                            surface = surface,
                            iconContent = iconContent,
                        )
                    }
                }
            }
        }
    }
}

private fun flatten(
    nodes: List<ResolvedActionTreeNode>,
    surface: ActionSurface,
): List<ToolbarEntry> {
    val entries = ArrayList<ToolbarEntry>()

    fun append(target: MutableList<ToolbarEntry>, node: ResolvedActionTreeNode, ancestorsEnabled: Boolean) {
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible && surface in node.definition.surfaces) {
                    target += ToolbarEntry.Action(node, ancestorsEnabled)
                }
            }
            is ResolvedActionTreeNode.Group -> {
                val children = ArrayList<ToolbarEntry>()
                node.children.forEach { append(children, it, ancestorsEnabled && node.enabled) }
                if (children.isNotEmpty()) {
                    if (target.isNotEmpty() && target.last() != ToolbarEntry.Separator) {
                        target += ToolbarEntry.Separator
                    }
                    target += children
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                val children = ArrayList<ToolbarEntry>()
                node.children.forEach { append(children, it, ancestorsEnabled && node.enabled) }
                if (children.isNotEmpty()) {
                    if (target.isNotEmpty() && target.last() != ToolbarEntry.Separator) {
                        target += ToolbarEntry.Separator
                    }
                    target += children
                }
            }
            is ResolvedActionTreeNode.Separator -> {
                if (target.isNotEmpty() && target.last() != ToolbarEntry.Separator) {
                    target += ToolbarEntry.Separator
                }
            }
            is ResolvedActionTreeNode.Header -> Unit
        }
    }

    nodes.forEach { append(entries, it, true) }
    while (entries.firstOrNull() == ToolbarEntry.Separator) entries.removeAt(0)
    while (entries.lastOrNull() == ToolbarEntry.Separator) entries.removeAt(entries.lastIndex)
    return entries
}
