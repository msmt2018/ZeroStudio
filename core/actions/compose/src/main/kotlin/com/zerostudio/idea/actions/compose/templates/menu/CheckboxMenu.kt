package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Multi-select dropdown menu. Every visible action must declare CHECKBOX_MENU_ITEM; checked state is projected from the resolved snapshot and the menu remains open after dispatch.
 *
 * Slots are composed only for this invocation and are never retained by the Core registry.
 */
@Composable
fun CheckboxMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ActionMenuTemplate(
        snapshot = snapshot,
        kind = ActionMenuTemplateKind.CHECKBOX,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        onLoadMore = onLoadMore,
        header = header,
        footer = footer,
    )
}
