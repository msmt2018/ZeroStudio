package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionDropdownMenu
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Determines whether a command menu remains available for successive independent actions. */
enum class MultiActionMenuDismissPolicy {
    KEEP_OPEN,
    DISMISS_AFTER_ACTION,
}

/**
 * Multi-command dropdown template for workflows where users may invoke several independent
 * commands from one menu session.
 *
 * The menu never batches or sequences business operations itself: each click is forwarded once to
 * the host. KEEP_OPEN is the default for multi-command workflows; the host may opt into dismissal.
 * Action state, execution, task ownership, pagination and snapshot publication remain host-owned.
 */
@Composable
fun MultiActionMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    dismissPolicy: MultiActionMenuDismissPolicy = MultiActionMenuDismissPolicy.KEEP_OPEN,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
) {
    ActionDropdownMenu(
        snapshot = snapshot,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        surface = ActionSurface.DROPDOWN_MENU,
        onLoadMore = onLoadMore,
        dismissOnAction = dismissPolicy == MultiActionMenuDismissPolicy.DISMISS_AFTER_ACTION,
        shortcutLabel = shortcutLabel,
        header = header,
        footer = footer,
        requiredSurfaces = requiredSurfaces.toSet(),
    )
}
