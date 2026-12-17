package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionQuickActionRanking
import com.zerostudio.idea.actions.compose.components.ActionQuickActions
import com.zerostudio.idea.actions.compose.components.ActionQuickActionsLabels
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical renderer for the `menu.quick.actions` template.
 *
 * Recent/frequent usage collection, pin persistence, suggestion ranking and storage remain
 * application responsibilities. This template accepts an immutable ranking snapshot and emits
 * only callbacks for the host's existing ActionInvoker/Dispatcher pipeline.
 */
@Composable
fun QuickActionsTemplate(
    snapshot: ActionTreeSnapshot,
    ranking: ActionQuickActionRanking,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    labels: ActionQuickActionsLabels = ActionQuickActionsLabels(),
    maxItemsPerSection: Int = 5,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    emptyContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ActionQuickActions(
        snapshot = snapshot,
        ranking = ranking,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        labels = labels,
        maxItemsPerSection = maxItemsPerSection,
        header = header,
        footer = footer,
        emptyContent = emptyContent,
    )
}
