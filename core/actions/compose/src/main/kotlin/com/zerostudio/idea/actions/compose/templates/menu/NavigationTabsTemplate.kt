package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionNavigationTabs
import com.zerostudio.idea.actions.compose.components.ActionNavigationTabsLayout
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical `menu.navigation.tabs` template.
 *
 * Selection, destination identity and navigation policy remain in the host's resolved Action
 * snapshot and navigation runtime. This template configures only the Material 3 tab presentation.
 */
@Composable
fun NavigationTabsTemplate(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    layout: ActionNavigationTabsLayout = ActionNavigationTabsLayout.SCROLLABLE,
    maximumVisibleTabs: Int? = null,
    overflowLabel: String = "More",
) {
    ActionNavigationTabs(
        snapshot = snapshot,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        layout = layout,
        maximumVisibleTabs = maximumVisibleTabs,
        overflowLabel = overflowLabel,
    )
}
