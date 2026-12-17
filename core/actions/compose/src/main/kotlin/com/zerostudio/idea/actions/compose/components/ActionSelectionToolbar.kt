package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Selection-specific toolbar projection. The first [maxInlineActions] actions use compact icon
 * buttons; remaining actions are reachable from the overflow menu. Every entry remains the
 * original resolved Action node and is dispatched by the existing host.
 */
@Composable
fun ActionSelectionToolbar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    maxInlineActions: Int = 4,
) {
    require(maxInlineActions > 0) { "maxInlineActions must be positive" }

    val actions = remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.registryVersion,
        snapshot.nodes,
    ) {
        flattenSelectionActions(snapshot.nodes)
    }
    val inlineSnapshot = remember(snapshot, actions, maxInlineActions) {
        snapshot.withNodes(actions.take(maxInlineActions))
    }
    val overflowSnapshot = remember(snapshot, actions, maxInlineActions) {
        snapshot.withNodes(actions.drop(maxInlineActions))
    }
    var overflowExpanded by remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
    ) {
        mutableStateOf(false)
    }

    Row(
        modifier = modifier.semantics { contentDescription = "Selection actions" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val hasOverflow = overflowSnapshot.nodes.isNotEmpty()
        ActionToolbar(
            snapshot = inlineSnapshot,
            onAction = onAction,
            modifier = if (hasOverflow) Modifier.weight(1f) else Modifier,
            iconContent = iconContent,
            surface = ActionSurface.SELECTION_TOOLBAR,
            iconOnly = true,
        )

        if (hasOverflow) {
            Box {
                IconButton(
                    onClick = { overflowExpanded = true },
                    modifier = Modifier.semantics {
                        contentDescription = "More selection actions"
                    },
                ) {
                    Text(
                        text = "⋯",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                key(snapshot.contextId, snapshot.contextRevision, overflowSnapshot.nodes) {
                    ActionDropdownMenu(
                        snapshot = overflowSnapshot,
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false },
                        onAction = onAction,
                        surface = ActionSurface.SELECTION_TOOLBAR,
                        iconContent = iconContent,
                        dismissOnAction = true,
                        requiredSurfaces = setOf(ActionSurface.SELECTION_TOOLBAR),
                    )
                }
            }
        }
    }
}

private fun flattenSelectionActions(
    nodes: List<ResolvedActionTreeNode>,
): List<ResolvedActionTreeNode.Action> {
    val result = ArrayList<ResolvedActionTreeNode.Action>()

    fun append(nodes: List<ResolvedActionTreeNode>, ancestorsEnabled: Boolean) {
        nodes.forEach { node ->
            when (node) {
                is ResolvedActionTreeNode.Action -> {
                    if (node.state.visible &&
                        ActionSurface.SELECTION_TOOLBAR in node.definition.surfaces
                    ) {
                        val resolved = if (ancestorsEnabled) {
                            node
                        } else {
                            node.copy(
                                state = node.state.copy(
                                    enabled = false,
                                    disabledReason = node.state.disabledReason
                                        ?: "Parent action group is disabled",
                                ),
                            )
                        }
                        result += resolved
                    }
                }
                is ResolvedActionTreeNode.Group ->
                    append(node.children, ancestorsEnabled && node.enabled)
                is ResolvedActionTreeNode.Submenu ->
                    append(node.children, ancestorsEnabled && node.enabled)
                is ResolvedActionTreeNode.Separator,
                is ResolvedActionTreeNode.Header -> Unit
            }
        }
    }

    append(nodes, ancestorsEnabled = true)
    return result
}


private fun ActionTreeSnapshot.withNodes(
    nodes: List<ResolvedActionTreeNode>,
): ActionTreeSnapshot = ActionTreeSnapshot(
    treeId = treeId,
    contextId = contextId,
    contextRevision = contextRevision,
    registryVersion = registryVersion,
    nodes = nodes,
    failures = failures,
    treeRevision = treeRevision,
    dynamicFailures = dynamicFailures,
    dynamicGroupRegistryVersion = dynamicGroupRegistryVersion,
)
