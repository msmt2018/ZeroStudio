package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Property-inspector shell sharing the host-controlled tool-window contract. */
@Composable
fun ActionSideInspector(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    pinned: Boolean = false,
    onPinnedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ActionToolWindow(
        title = title, modifier = modifier, subtitle = subtitle,
        placement = ActionToolWindowPlacement.RIGHT, expanded = expanded,
        onExpandedChange = onExpandedChange, pinned = pinned, onPinnedChange = onPinnedChange,
        onClose = onClose, actionSnapshot = actionSnapshot, onAction = onAction,
        iconContent = iconContent, header = header, footer = footer, content = content,
    )
}
