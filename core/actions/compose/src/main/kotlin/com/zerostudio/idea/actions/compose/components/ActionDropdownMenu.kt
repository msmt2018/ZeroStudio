package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material 3 renderer for a resolved Action tree.
 *
 * The renderer owns only transient submenu expansion. Action state, pagination, dispatch and
 * lifecycle remain owned by Core and the host. A selected action is dispatched exactly once;
 * dismissal is controlled independently so multi-select menus can remain open.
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
    dismissOnAction: Boolean = true,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
) {
    val requiredSurfaceSnapshot = requiredSurfaces.toSet()
    val expandedSubmenus = remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
        surface,
        requiredSurfaceSnapshot,
    ) {
        mutableStateSetOf<String>()
    }
    val visibleNodes = remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.treeRevision,
        snapshot.registryVersion,
        snapshot.dynamicGroupRegistryVersion,
        surface,
        requiredSurfaceSnapshot,
    ) {
        normalizeMenuNodes(snapshot.nodes, surface, requiredSurfaceSnapshot)
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
    ) {
        header?.invoke(this)
        MenuNodes(
            nodes = visibleNodes,
            ancestorsEnabled = true,
            expandedSubmenus = expandedSubmenus,
            onAction = { action ->
                onAction(action)
                if (dismissOnAction) onDismissRequest()
            },
            iconContent = iconContent,
            surface = surface,
            onLoadMore = onLoadMore,
            shortcutLabel = shortcutLabel,
        )
        footer?.invoke(this)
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
    shortcutLabel: ((ActionDefinition) -> String?)?,
) {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val enabled = ancestorsEnabled && node.state.isInteractable
                    val style = actionStyle(node.definition, surface)
                    val badge = node.state.badge
                    val presentation = node.definition.presentationKind
                    val shortcutText = shortcutLabel?.invoke(node.definition)?.takeIf(String::isNotBlank)
                    DropdownMenuItem(
                        modifier = Modifier.semantics {
                            contentDescription = buildString {
                                append(node.definition.accessibilityLabel ?: node.definition.title)
                                shortcutText?.let { append(", shortcut ").append(it) }
                            }
                            val semanticState = when (presentation) {
                                ActionPresentationKind.CHECKBOX_MENU_ITEM -> {
                                    role = Role.Checkbox
                                    toggleableState = when {
                                        node.state.indeterminate -> ToggleableState.Indeterminate
                                        node.state.checked -> ToggleableState.On
                                        else -> ToggleableState.Off
                                    }
                                    when {
                                        node.state.indeterminate -> "Partially checked"
                                        node.state.checked -> "Checked"
                                        else -> "Not checked"
                                    }
                                }
                                ActionPresentationKind.RADIO_MENU_ITEM -> {
                                    role = Role.RadioButton
                                    selected = node.state.checked
                                    if (node.state.checked) "Selected" else "Not selected"
                                }
                                else -> null
                            }
                            val disabledReason = node.state.disabledReason
                                ?: if (!ancestorsEnabled) "Parent action group is disabled" else null
                            val description = listOfNotNull(semanticState, disabledReason)
                                .joinToString(separator = ". ")
                            if (description.isNotBlank()) stateDescription = description
                        },
                        text = {
                            Column {
                                Text(
                                    text = node.definition.title,
                                    style = style.toTextStyle(),
                                    maxLines = style.typography.maxLines,
                                    overflow = style.typography.overflow.toComposeOverflow(),
                                )
                                val supporting = node.state.subtitle ?: node.definition.subtitle
                                if (!supporting.isNullOrBlank()) {
                                    Text(
                                        text = supporting,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        trailingIcon = if (
                            presentation == ActionPresentationKind.CHECKBOX_MENU_ITEM ||
                            presentation == ActionPresentationKind.RADIO_MENU_ITEM ||
                            node.state.loading || !badge.isNullOrBlank() || shortcutText != null
                        ) {
                            {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    when {
                                        presentation == ActionPresentationKind.CHECKBOX_MENU_ITEM ->
                                            Checkbox(
                                                checked = node.state.checked,
                                                onCheckedChange = null,
                                                enabled = enabled,
                                            )
                                        presentation == ActionPresentationKind.RADIO_MENU_ITEM ->
                                            RadioButton(
                                                selected = node.state.checked,
                                                onClick = null,
                                                enabled = enabled,
                                            )
                                        node.state.loading -> androidx.compose.material3.CircularProgressIndicator()
                                        !badge.isNullOrBlank() -> androidx.compose.material3.Badge { Text(badge) }
                                    }
                                    shortcutText?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else null,
                    )
                }
            }
            is ResolvedActionTreeNode.Group -> {
                val visibleChildren = node.children
                val hasContinuation = node.continuation != null
                if (visibleChildren.isNotEmpty() || hasContinuation) {
                    val groupTitle = node.title
                    if (!groupTitle.isNullOrBlank()) {
                        Text(
                            text = groupTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    MenuNodes(
                        nodes = visibleChildren,
                        ancestorsEnabled = ancestorsEnabled && node.enabled,
                        expandedSubmenus = expandedSubmenus,
                        onAction = onAction,
                        iconContent = iconContent,
                        surface = surface,
                        onLoadMore = onLoadMore,
                        shortcutLabel = shortcutLabel,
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
            }
            is ResolvedActionTreeNode.Submenu -> {
                val children = node.children
                if (children.isNotEmpty()) {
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
                            nodes = children,
                            ancestorsEnabled = ancestorsEnabled && node.enabled,
                            expandedSubmenus = expandedSubmenus,
                            onAction = onAction,
                            iconContent = iconContent,
                            surface = surface,
                            onLoadMore = onLoadMore,
                            shortcutLabel = shortcutLabel,
                        )
                    }
                }
            }
            is ResolvedActionTreeNode.Separator -> HorizontalDivider()
            is ResolvedActionTreeNode.Header -> Text(
                text = node.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * Removes invisible actions, empty groups and redundant separators before measuring/rendering.
 * Node identity and source order are preserved for every remaining entry.
 */
private fun normalizeMenuNodes(
    nodes: List<ResolvedActionTreeNode>,
    surface: ActionSurface,
    requiredSurfaces: Set<ActionSurface>,
): List<ResolvedActionTreeNode> {
    val visible = ArrayList<ResolvedActionTreeNode>(nodes.size)
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action ->
                if (node.state.visible &&
                    surface in node.definition.surfaces &&
                    requiredSurfaces.all(node.definition.surfaces::contains)
                ) visible += node
            is ResolvedActionTreeNode.Group -> {
                val children = normalizeMenuNodes(node.children, surface, requiredSurfaces)
                if (children.isNotEmpty() || node.continuation != null) {
                    visible += ResolvedActionTreeNode.Group(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                        continuation = node.continuation,
                    )
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                val children = normalizeMenuNodes(node.children, surface, requiredSurfaces)
                if (children.isNotEmpty()) {
                    visible += ResolvedActionTreeNode.Submenu(
                        id = node.id,
                        title = node.title,
                        enabled = node.enabled,
                        children = children,
                        order = node.order,
                    )
                }
            }
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> visible += node
        }
    }

    val normalized = ArrayList<ResolvedActionTreeNode>(visible.size)
    visible.forEach { node ->
        if (node !is ResolvedActionTreeNode.Separator ||
            (normalized.isNotEmpty() && normalized.last() !is ResolvedActionTreeNode.Separator)
        ) {
            normalized += node
        }
    }
    while (normalized.lastOrNull() is ResolvedActionTreeNode.Separator) {
        normalized.removeAt(normalized.lastIndex)
    }
    while (normalized.firstOrNull() is ResolvedActionTreeNode.Separator) {
        normalized.removeAt(0)
    }
    return normalized
}
