package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionNavigationDrawer
import com.zerostudio.idea.actions.compose.components.ActionNavigationDrawerType
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical `menu.navigation.drawer` template.
 *
 * The host selects the presentation mode from its adaptive window policy and owns drawer state,
 * navigation, destination restoration and close-after-selection behavior. This template only
 * binds the resolved NAVIGATION surface to the Material 3 drawer renderer.
 */
@Composable
fun NavigationDrawerTemplate(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    type: ActionNavigationDrawerType = ActionNavigationDrawerType.MODAL,
    drawerState: DrawerState? = null,
    gesturesEnabled: Boolean = true,
    iconContent: ActionIconContent? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ActionNavigationDrawer(
        snapshot = snapshot,
        onAction = onAction,
        content = content,
        modifier = modifier,
        type = type,
        drawerState = drawerState,
        gesturesEnabled = gesturesEnabled,
        iconContent = iconContent,
        header = header,
        footer = footer,
    )
}
