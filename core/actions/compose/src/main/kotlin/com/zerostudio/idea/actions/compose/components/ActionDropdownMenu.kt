package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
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
        modifier = modifier.focusGroup(),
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
    focusTarget: MenuFocusTarget? = null,
    childFocusRequester: FocusRequester = FocusRequester(),
) {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val dispatch = { onAction(node) }
                    val focusModifier = if (focusTarget?.actionNodeId == node.id) {
                        Modifier.focusRequester(childFocusRequester)
                    } else {
                        Modifier
                    }
                    when (node.definition.presentationKind) {
                        ActionPresentationKind.CHECKBOX_MENU_ITEM -> ActionCheckboxMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = focusModifier,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        ActionPresentationKind.RADIO_MENU_ITEM -> ActionRadioMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = focusModifier,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        ActionPresentationKind.SWITCH_MENU_ITEM -> ActionSwitchMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = focusModifier,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        else -> ActionMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = focusModifier,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                    }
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
                if (node.children.isNotEmpty()) {
                    key(node.id.value) {
                        ActionSubmenuBranch(
                            node = node,
                            ancestorsEnabled = ancestorsEnabled,
                            expandedSubmenus = expandedSubmenus,
                            onAction = onAction,
                            iconContent = iconContent,
                            surface = surface,
                            onLoadMore = onLoadMore,
                            shortcutLabel = shortcutLabel,
                            targetFocusRequester = if (focusTarget?.submenuNodeId == node.id.value) {
                                childFocusRequester
                            } else {
                                null
                            },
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


private data class MenuFocusTarget(
    val actionNodeId: ActionNodeId? = null,
    val submenuNodeId: String? = null,
)

@Composable
private fun ActionSubmenuBranch(
    node: ResolvedActionTreeNode.Submenu,
    ancestorsEnabled: Boolean,
    expandedSubmenus: MutableSet<String>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    iconContent: ActionIconContent?,
    surface: ActionSurface,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)?,
    shortcutLabel: ((ActionDefinition) -> String?)?,
    targetFocusRequester: FocusRequester? = null,
) {
    val submenuKey = node.id.value
    val isExpanded = submenuKey in expandedSubmenus
    val rememberedParentFocusRequester = remember(submenuKey) { FocusRequester() }
    val parentFocusRequester = targetFocusRequester ?: rememberedParentFocusRequester
    val childFocusRequester = remember(submenuKey) { FocusRequester() }
    val previousExpanded = remember(submenuKey) { mutableStateOf(isExpanded) }
    val firstChildFocusTarget = remember(node.children, ancestorsEnabled, node.enabled) {
        findFirstMenuFocusTarget(node.children, ancestorsEnabled && node.enabled)
    }

    LaunchedEffect(isExpanded, firstChildFocusTarget) {
        if (isExpanded) {
            if (firstChildFocusTarget != null) childFocusRequester.requestFocus()
        } else if (previousExpanded.value) {
            parentFocusRequester.requestFocus()
        }
        previousExpanded.value = isExpanded
    }

    val parentModifier = if (firstChildFocusTarget != null || targetFocusRequester != null) {
        Modifier.focusRequester(parentFocusRequester)
    } else {
        Modifier
    }
    ActionSubmenuItem(
        node = node,
        onOpen = {
            if (isExpanded) expandedSubmenus.remove(submenuKey)
            else expandedSubmenus.add(submenuKey)
        },
        modifier = parentModifier,
        ancestorsEnabled = ancestorsEnabled,
        expanded = isExpanded,
        trailingContent = { Text(if (isExpanded) "⌄" else "›") },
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
            shortcutLabel = shortcutLabel,
            focusTarget = firstChildFocusTarget,
            childFocusRequester = childFocusRequester,
        )
    }
}

private fun findFirstMenuFocusTarget(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean,
): MenuFocusTarget? {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible && ancestorsEnabled && node.state.isInteractable) {
                    return MenuFocusTarget(actionNodeId = node.id)
                }
            }
            is ResolvedActionTreeNode.Group -> {
                findFirstMenuFocusTarget(node.children, ancestorsEnabled && node.enabled)?.let {
                    return it
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                if (node.children.isNotEmpty() && ancestorsEnabled && node.enabled) {
                    return MenuFocusTarget(submenuNodeId = node.id.value)
                }
            }
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    return null
}
