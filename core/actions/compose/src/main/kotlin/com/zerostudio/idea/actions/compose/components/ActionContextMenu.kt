package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Context menu anchored to the supplied content bounds and an optional pointer-relative offset.
 * The caller owns pointer detection and coordinate conversion; this component owns only menu
 * presentation and delegates every selected action to the supplied dispatcher-facing callback.
 */
@Composable
fun ActionContextMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
    dismissOnAction: Boolean = true,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.focusGroup()) {
        content()
        ActionDropdownMenu(
            snapshot = snapshot,
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            onAction = onAction,
            offset = offset,
            surface = ActionSurface.CONTEXT_MENU,
            iconContent = iconContent,
            onLoadMore = onLoadMore,
            requiredSurfaces = requiredSurfaces,
            dismissOnAction = dismissOnAction,
            shortcutLabel = shortcutLabel,
            header = header,
            footer = footer,
        )
    }
}
