package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionPanel
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical view.action.panel template.
 *
 * This is a typed template entry point over ActionPanel. Host-owned expansion, close behavior,
 * action dispatch, toolbar snapshots and body state are passed explicitly; no business lifecycle
 * or mutable Action state is retained by the template.
 */
@Composable
fun ActionPanelTemplate(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    expandLabel: String = "Expand",
    collapseLabel: String = "Collapse",
    closeLabel: String = "Close",
    iconContent: ActionIconContent? = null,
    headerContent: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    shape: Shape? = null,
    tonalElevation: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    ActionPanel(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        actionSnapshot = actionSnapshot,
        onAction = onAction,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        onClose = onClose,
        expandLabel = expandLabel,
        collapseLabel = collapseLabel,
        closeLabel = closeLabel,
        iconContent = iconContent,
        headerContent = headerContent,
        footer = footer,
        containerColor = containerColor,
        contentColor = contentColor,
        shape = shape,
        tonalElevation = tonalElevation,
        contentPadding = contentPadding,
        content = content,
    )
}
