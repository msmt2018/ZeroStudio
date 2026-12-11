package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import com.zerostudio.idea.actions.core.model.ActionPresentationKind

private sealed interface ToolbarEntry {
    data class Action(
        val node: ResolvedActionTreeNode.Action,
        val ancestorsEnabled: Boolean,
    ) : ToolbarEntry
    data object Separator : ToolbarEntry
}

/**
 * Renders a resolved immutable tree as a horizontally scrollable Material3 action toolbar.
 *
 * Tree resolution, dynamic-group pagination and invocation remain owned by Core/host services.
 * Hidden actions are omitted; disabled ancestor groups disable all descendant actions.
 */
@Composable
fun ActionToolbar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    contentDescription: String? = null,
) {
    val entries = flatten(snapshot.nodes, true).filter { entry ->
        entry !is ToolbarEntry.Action ||
            ActionSurface.TOOLBAR in entry.node.definition.surfaces
    }
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .semantics { this.contentDescription = contentDescription ?: "Actions toolbar" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    if (node.definition.presentationKind == ActionPresentationKind.ICON_BUTTON) {
                        ActionIconButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
                            iconContent = iconContent,
                        )
                    } else {
                        ActionButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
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
    ancestorsEnabled: Boolean,
): List<ToolbarEntry> = buildList {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) add(ToolbarEntry.Action(node, ancestorsEnabled))
            }
            is ResolvedActionTreeNode.Group -> {
                if (isNotEmpty() && node.children.isNotEmpty()) add(ToolbarEntry.Separator)
                addAll(flatten(node.children, ancestorsEnabled && node.enabled))
            }
            is ResolvedActionTreeNode.Submenu -> {
                if (isNotEmpty() && node.children.isNotEmpty()) add(ToolbarEntry.Separator)
                addAll(flatten(node.children, ancestorsEnabled && node.enabled))
            }
            is ResolvedActionTreeNode.Separator -> add(ToolbarEntry.Separator)
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}.fold(ArrayList()) { result, entry ->
    if (entry == ToolbarEntry.Separator && (result.isEmpty() || result.last() == ToolbarEntry.Separator)) {
        result
    } else {
        result.add(entry)
        result
    }
}.dropLastWhile { it == ToolbarEntry.Separator }
