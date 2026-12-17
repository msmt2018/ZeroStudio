package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.recommendation.ActionRecommendationSnapshot
import com.zerostudio.idea.actions.compose.templates.menu.FloatingSelectionToolbarTemplate
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private data class FloatingActionEntry(
    val node: ResolvedActionTreeNode.Action,
    val ancestorsEnabled: Boolean,
)

/**
 * Selection-anchored Material 3 floating action toolbar with contextual ranking and overflow.
 *
 * The editor host supplies the selection rectangle in the overlay root's local pixel coordinates.
 * This component owns presentation only: it does not read editor state, mutate selection, create an
 * Action runtime or execute handlers. Every action is forwarded as the original resolved node.
 */
@Composable
fun ActionFloatingToolbar(
    snapshot: ActionTreeSnapshot,
    visible: Boolean,
    anchorBounds: Rect?,
    overflowExpanded: Boolean,
    onOverflowExpandedChange: (Boolean) -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    viewportBounds: Rect? = null,
    recommendations: ActionRecommendationSnapshot? = null,
    maxVisibleActions: Int = 4,
    gap: Dp = 8.dp,
    edgeInset: Dp = 8.dp,
    iconContent: ActionIconContent? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    require(maxVisibleActions > 0) { "maxVisibleActions must be positive" }

    val entries = collectSelectionActions(snapshot.nodes)
    val validRecommendations = recommendations?.takeIf {
        it.contextId == snapshot.contextId &&
        it.contextRevision == snapshot.contextRevision &&
        (it.treeRevision == null || it.treeRevision == snapshot.treeRevision) &&
        (it.registryVersion == null || it.registryVersion == snapshot.registryVersion)
    }
    val ranked = entries.sortedWith(
        compareBy<FloatingActionEntry> {
            validRecommendations?.rankOf(it.node.definition.id) ?: Int.MAX_VALUE
        }.thenByDescending { it.node.definition.priority }
            .thenBy { it.node.order }
            .thenBy { it.node.definition.id.value },
    )
    val primary = ranked.take(maxVisibleActions)
    val overflow = ranked.drop(maxVisibleActions)

    FloatingSelectionToolbarTemplate(
        snapshot = snapshot,
        visible = visible && entries.isNotEmpty(),
        anchorBounds = anchorBounds,
        onAction = onAction,
        modifier = modifier,
        viewportBounds = viewportBounds,
        gap = gap,
        edgeInset = edgeInset,
        iconContent = iconContent,
        toolbarContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                primary.forEach { entry ->
                    val state = if (entry.ancestorsEnabled) entry.node.state else {
                        entry.node.state.copy(
                            enabled = false,
                            disabledReason = entry.node.state.disabledReason
                                ?: "Parent action group is disabled",
                        )
                    }
                    ActionIconButton(
                        definition = entry.node.definition,
                        state = state,
                        onClick = { onAction(entry.node) },
                        surface = ActionSurface.SELECTION_TOOLBAR,
                        iconContent = iconContent,
                    )
                }
                if (overflow.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { onOverflowExpandedChange(!overflowExpanded) }) {
                            Text("⋯", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { onOverflowExpandedChange(false) },
                        ) {
                            overflow.forEach { entry ->
                                val enabled = entry.ancestorsEnabled && entry.node.state.isInteractable
                                DropdownMenuItem(
                                    text = { Text(entry.node.definition.title) },
                                    enabled = enabled,
                                    onClick = {
                                        onOverflowExpandedChange(false)
                                        onAction(entry.node)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        content = content,
    )
}

private fun collectSelectionActions(
    nodes: List<ResolvedActionTreeNode>,
): List<FloatingActionEntry> = buildList {
    fun visit(node: ResolvedActionTreeNode, ancestorsEnabled: Boolean) {
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible &&
                    ActionSurface.SELECTION_TOOLBAR in node.definition.surfaces
                ) {
                    add(FloatingActionEntry(node, ancestorsEnabled))
                }
            }
            is ResolvedActionTreeNode.Group -> node.children.forEach {
                visit(it, ancestorsEnabled && node.enabled)
            }
            is ResolvedActionTreeNode.Submenu -> node.children.forEach {
                visit(it, ancestorsEnabled && node.enabled)
            }
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    nodes.forEach { visit(it, true) }
}
