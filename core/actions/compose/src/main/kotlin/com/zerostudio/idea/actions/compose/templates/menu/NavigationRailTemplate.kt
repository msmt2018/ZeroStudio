package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionNavigationRail
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical `menu.navigation.rail` template for medium and expanded navigation layouts.
 *
 * Destination selection is projected from the resolved ActionState snapshot. The host retains
 * destination identity, back-stack policy, navigation and state restoration.
 */
@Composable
fun NavigationRailTemplate(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    alwaysShowLabel: Boolean = false,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ActionNavigationRail(
        snapshot = snapshot,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        alwaysShowLabel = alwaysShowLabel,
        header = header,
        footer = footer,
    )
}
