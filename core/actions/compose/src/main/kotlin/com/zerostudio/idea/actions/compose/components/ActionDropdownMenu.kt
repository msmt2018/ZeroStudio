package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material3 menu renderer for resolved groups, nested submenus, headers and separators.
 * Submenus expand in-place so they remain inside the same menu window and preserve menu focus.
 */
@Composable
fun ActionDropdownMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    surface: ActionSurface = ActionSurface.OVERFLOW_MENU,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
) {
    val expandedSubmenus = remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
    ) {
        mutableStateSetOf<String>()
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
    ) {
        MenuNodes(
            nodes = snapshot.nodes,
            ancestorsEnabled = true,
            expandedSubmenus = expandedSubmenus,
            onAction = { action ->
                onAction(action)
                onDismissRequest()
            },
            iconContent = iconContent,
            surface = surface,
            onLoadMore = onLoadMore,
        )
    }
}

@Composable
private fun MenuNodes(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean,
    expandedSubmenus: MutableSet<String>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    iconContent: ActionIconContent?,
    surface: ActionSurface,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)?,
) {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val enabled = ancestorsEnabled && node.state.isInteractable
                    val style = actionStyle(node.definition, surface)
                    val badge = node.state.badge
                    DropdownMenuItem(
                        modifier = Modifier.semantics {
                            contentDescription = node.definition.accessibilityLabel
                                ?: node.definition.title
                            node.state.disabledReason?.let { reason ->
                                stateDescription = reason
                            }
                        },
                        text = {
                            Column {
                                Text(
                                    text = node.definition.title,
                                    style = style.toTextStyle(),
                                    maxLines = style.typography.maxLines,
                                    overflow = style.typography.overflow.toComposeOverflow(),
                                )
                                val supporting = node.state.subtitle
                                    ?: node.definition.subtitle
                                if (!supporting.isNullOrBlank()) {
                                    Text(
                                        text = supporting,
                                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        onClick = { onAction(node) },
                        enabled = enabled,
                        leadingIcon = if (node.definition.icon != null && iconContent != null) {
                            {
                                iconContent.Content(
                                    node.definition.icon!!,
                                    Modifier.size(style.layout.iconSizeDp.dp),
                                    null,
                                )
                            }
                        } else null,
                        trailingIcon = if (node.state.loading) {
                            { androidx.compose.material3.CircularProgressIndicator() }
                        } else if (!badge.isNullOrBlank()) {
                            { androidx.compose.material3.Badge { Text(badge) } }
                        } else null,
                    )
                }
            }
            is ResolvedActionTreeNode.Group -> {
                val groupTitle = node.title
                if (!groupTitle.isNullOrBlank()) {
                    Text(
                        text = groupTitle,
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    )
                }
                MenuNodes(
                    nodes = node.children,
                    ancestorsEnabled = ancestorsEnabled && node.enabled,
                    expandedSubmenus = expandedSubmenus,
                    onAction = onAction,
                    iconContent = iconContent,
                    surface = surface,
                    onLoadMore = onLoadMore,
                )
                val continuation = node.continuation
                if (continuation != null) {
                    DropdownMenuItem(
                        text = { Text("Load more") },
                        onClick = { onLoadMore?.invoke(node.id, continuation) },
                        enabled = ancestorsEnabled && node.enabled && onLoadMore != null,
                    )
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                val key = node.id.value
                val isExpanded = key in expandedSubmenus
                DropdownMenuItem(
                    text = { Text(node.title) },
                    onClick = {
                        if (isExpanded) expandedSubmenus.remove(key)
                        else expandedSubmenus.add(key)
                    },
                    enabled = ancestorsEnabled && node.enabled,
                    trailingIcon = { Text(if (isExpanded) "⌄" else "›") },
                )
                if (isExpanded) {
                    MenuNodes(
                        nodes = node.children,
                        ancestorsEnabled = ancestorsEnabled && node.enabled,
                        expandedSubmenus = expandedSubmenus,
                        onAction = onAction,
                        iconContent = iconContent,
                        surface = surface,
                        onLoadMore = onLoadMore,
                    )
                }
            }
            is ResolvedActionTreeNode.Separator -> HorizontalDivider()
            is ResolvedActionTreeNode.Header -> Text(
                text = node.title,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
            )
        }
    }
}
