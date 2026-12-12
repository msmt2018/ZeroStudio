package com.zerostudio.idea.actions.compose.templates.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Bounded drill-down dropdown menu with explicit back navigation.
 *
 * The UI displays one submenu level at a time, rather than inline-expanding the full tree.
 * Navigation state is transient and reset on any relevant tree/context/registry revision.
 * The host owns action state, dispatch, dynamic pagination and snapshot publication.
 *
 * maximumDepth is the number of submenu levels permitted below the root (1..8).
 * Submenu rows beyond that bound remain visible but disabled.
 */
@Composable
fun NestedMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    maximumDepth: Int = 5,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    validateNestedMenuMaximumDepth(maximumDepth)

    val path = remember(snapshot.treeId, snapshot.contextId, snapshot.contextRevision,
        snapshot.treeRevision, snapshot.registryVersion, snapshot.dynamicGroupRegistryVersion,
        maximumDepth) { mutableStateListOf<ActionNodeId>() }
    val current = resolveLevel(snapshot.nodes, path.toList())
    val title = resolveTitle(snapshot.nodes, path.toList())
    val back: () -> Unit = { if (path.isNotEmpty()) path.removeAt(path.lastIndex) }

    BackHandler(enabled = expanded && path.isNotEmpty(), onBack = back)
    val keyModifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && path.isNotEmpty() &&
            (event.key == Key.Escape || event.key == Key.Back || event.key == Key.Backspace)
        ) {
            back()
            true
        } else false
    }

    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest,
        modifier = modifier.then(keyModifier), offset = offset) {
        header?.invoke(this)
        if (path.isNotEmpty()) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text("Back", style = MaterialTheme.typography.titleSmall)
                        title?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                onClick = back,
                leadingIcon = { Text("‹", style = MaterialTheme.typography.titleLarge) },
                modifier = Modifier.semantics {
                    contentDescription = title?.let { "Back to $it" } ?: "Back to previous menu"
                },
            )
            HorizontalDivider()
        }
        renderLevel(current, path.size, maximumDepth, path, onAction, onLoadMore, onDismissRequest)
        footer?.invoke(this)
    }
}

@Composable
private fun renderLevel(
    nodes: List<ResolvedActionTreeNode>,
    depth: Int,
    maximumDepth: Int,
    path: MutableList<ActionNodeId>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)?,
    onDismissRequest: () -> Unit,
) {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> if (node.state.visible &&
                ActionSurface.DROPDOWN_MENU in node.definition.surfaces) {
                DropdownMenuItem(
                    text = { Text(node.definition.title) },
                    onClick = { onAction(node); onDismissRequest() },
                    enabled = node.state.isInteractable,
                )
            }
            is ResolvedActionTreeNode.Group -> {
                if (node.children.isNotEmpty() || node.continuation != null) {
                    node.title?.let { Text(it, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary) }
                    renderLevel(node.children, depth, maximumDepth, path, onAction, onLoadMore, onDismissRequest)
                    node.continuation?.let { continuation ->
                        DropdownMenuItem(text = { Text("Load more") },
                            onClick = { onLoadMore?.invoke(node.id, continuation) },
                            enabled = node.enabled && onLoadMore != null)
                    }
                }
            }
            is ResolvedActionTreeNode.Submenu -> if (node.children.isNotEmpty()) {
                val canOpen = depth < maximumDepth
                DropdownMenuItem(
                    text = { Text(node.title) },
                    onClick = { if (canOpen) path.add(node.id) },
                    enabled = node.enabled && canOpen,
                    trailingIcon = { Text(if (canOpen) "›" else "…") },
                    modifier = Modifier.semantics {
                        contentDescription = if (canOpen) "Open submenu ${node.title}"
                        else "Submenu ${node.title}, maximum depth reached"
                    },
                )
            }
            is ResolvedActionTreeNode.Separator -> HorizontalDivider()
            is ResolvedActionTreeNode.Header -> Text(node.title,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun resolveLevel(root: List<ResolvedActionTreeNode>, path: List<ActionNodeId>): List<ResolvedActionTreeNode> {
    var nodes = root
    path.forEach { id ->
        val submenu = findSubmenu(nodes, id) ?: return emptyList()
        nodes = submenu.children
    }
    return nodes
}

private fun resolveTitle(root: List<ResolvedActionTreeNode>, path: List<ActionNodeId>): String? {
    var nodes = root
    var title: String? = null
    path.forEach { id ->
        val submenu = findSubmenu(nodes, id) ?: return null
        title = submenu.title
        nodes = submenu.children
    }
    return title
}

private fun findSubmenu(nodes: List<ResolvedActionTreeNode>, id: ActionNodeId): ResolvedActionTreeNode.Submenu? {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Submenu -> if (node.id == id) return node
            is ResolvedActionTreeNode.Group -> findSubmenu(node.children, id)?.let { return it }
            else -> Unit
        }
    }
    return null
}

/** Validates the public maximum-depth contract independently of Composition. */
internal fun validateNestedMenuMaximumDepth(maximumDepth: Int) {
    require(maximumDepth in 1..8) { "maximumDepth must be between 1 and 8" }
}
