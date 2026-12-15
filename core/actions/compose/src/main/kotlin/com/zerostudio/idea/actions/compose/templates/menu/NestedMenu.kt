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
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.compose.components.ActionMenuItem
import com.zerostudio.idea.actions.compose.components.ActionSubmenuItem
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
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    iconContent: ActionIconContent? = null,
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
        renderLevel(current, ancestorsEnabled = true, depth = path.size, maximumDepth = maximumDepth, path = path, onAction = onAction, onLoadMore = onLoadMore, onDismissRequest = onDismissRequest, shortcutLabel = shortcutLabel, iconContent = iconContent)
        footer?.invoke(this)
    }
}

@Composable
private fun renderLevel(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean,
    depth: Int,
    maximumDepth: Int,
    path: MutableList<ActionNodeId>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)?,
    onDismissRequest: () -> Unit,
    shortcutLabel: ((ActionDefinition) -> String?)?,
    iconContent: ActionIconContent?,
) {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> if (node.state.visible &&
                ActionSurface.DROPDOWN_MENU in node.definition.surfaces) {
                ActionMenuItem(
                    node = node,
                    onClick = { onAction(node); onDismissRequest() },
                    ancestorsEnabled = ancestorsEnabled,
                    surface = ActionSurface.DROPDOWN_MENU,
                    iconContent = iconContent,
                    shortcutLabel = shortcutLabel,
                )
            }
            is ResolvedActionTreeNode.Group -> {
                if (node.children.isNotEmpty() || node.continuation != null) {
                    node.title?.let { Text(it, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary) }
                    renderLevel(node.children, ancestorsEnabled && node.enabled, depth, maximumDepth, path, onAction, onLoadMore, onDismissRequest, shortcutLabel, iconContent)
                    node.continuation?.let { continuation ->
                        DropdownMenuItem(text = { Text("Load more") },
                            onClick = { onLoadMore?.invoke(node.id, continuation) },
                            enabled = ancestorsEnabled && node.enabled && onLoadMore != null)
                    }
                }
            }
            is ResolvedActionTreeNode.Submenu -> if (node.children.isNotEmpty()) {
                val canOpen = depth < maximumDepth
                ActionSubmenuItem(
                    node = node,
                    onOpen = { if (canOpen) path.add(node.id) },
                    ancestorsEnabled = ancestorsEnabled,
                    enabledOverride = canOpen,
                    trailingContent = { Text(if (canOpen) "›" else "…") },
                    openSubmenuLabel = { title ->
                        if (canOpen) "Open submenu " + title
                        else "Submenu " + title + ", maximum depth reached"
                    },
                    disabledReason = if (canOpen) null else "Maximum submenu depth reached",
                )
            }
            is ResolvedActionTreeNode.Separator -> HorizontalDivider()
            is ResolvedActionTreeNode.Header -> Text(node.title,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun resolveLevel(root: List<ResolvedActionTreeNode>, path: List<ActionNodeId>): List<ResolvedActionTreeNode> {
    var nodes = normalizeNestedNodes(root)
    path.forEach { id ->
        val submenu = findSubmenu(nodes, id) ?: return emptyList()
        nodes = normalizeNestedNodes(submenu.children)
    }
    return nodes
}

private fun resolveTitle(root: List<ResolvedActionTreeNode>, path: List<ActionNodeId>): String? {
    var nodes = normalizeNestedNodes(root)
    var title: String? = null
    path.forEach { id ->
        val submenu = findSubmenu(nodes, id) ?: return null
        title = submenu.title
        nodes = normalizeNestedNodes(submenu.children)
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

/** Projects a level onto Dropdown Menu visibility and removes redundant separators/empty groups. */
private fun normalizeNestedNodes(nodes: List<ResolvedActionTreeNode>): List<ResolvedActionTreeNode> {
    val projected = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action ->
                if (node.state.visible && ActionSurface.DROPDOWN_MENU in node.definition.surfaces) projected += node
            is ResolvedActionTreeNode.Group -> {
                val children = normalizeNestedNodes(node.children)
                if (children.isNotEmpty() || node.continuation != null) {
                    projected += ResolvedActionTreeNode.Group(
                        id = node.id, title = node.title, enabled = node.enabled,
                        children = children, order = node.order, continuation = node.continuation,
                    )
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                val children = normalizeNestedNodes(node.children)
                if (children.isNotEmpty()) projected += ResolvedActionTreeNode.Submenu(
                    id = node.id, title = node.title, enabled = node.enabled,
                    children = children, order = node.order,
                )
            }
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> projected += node
        }
    }
    val normalized = ArrayList<ResolvedActionTreeNode>(projected.size)
    projected.forEach { node ->
        if (node !is ResolvedActionTreeNode.Separator ||
            (normalized.isNotEmpty() && normalized.last() !is ResolvedActionTreeNode.Separator)
        ) normalized += node
    }
    while (normalized.firstOrNull() is ResolvedActionTreeNode.Separator) normalized.removeAt(0)
    while (normalized.lastOrNull() is ResolvedActionTreeNode.Separator) normalized.removeAt(normalized.lastIndex)
    return normalized
}
