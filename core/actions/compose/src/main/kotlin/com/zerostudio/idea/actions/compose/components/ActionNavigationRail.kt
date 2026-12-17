package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.tree.ActionTreeProjectionEntry
import com.zerostudio.idea.actions.compose.tree.rememberFlattenedActionTree
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material3 navigation rail backed by the resolved ActionTreeSnapshot.
 * Destination navigation remains in ScreenNavigator/NavigationHost; this component only emits the
 * selected Action to the caller and never owns a second navigation stack.
 */
@Composable
fun ActionNavigationRail(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    alwaysShowLabel: Boolean = false,
    contentDescription: String? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val actions = rememberFlattenedActionTree(snapshot, ActionSurface.NAVIGATION)
        .filterIsInstance<ActionTreeProjectionEntry.Action>()
    NavigationRail(
        modifier = modifier.focusGroup().then(
            if (contentDescription == null) Modifier else Modifier.semantics {
                this.contentDescription = contentDescription
            },
        ),
        header = header,
    ) {
        actions.forEach { entry ->
            val node = entry.node
            val definition = node.definition
            rememberActionSelectionHaptics(identity = definition.id, selected = node.state.checked, toggle = false)
            val state = if (entry.ancestorsEnabled) node.state else node.state.copy(
                enabled = false,
                disabledReason = node.state.disabledReason,
            )
            NavigationRailItem(
                selected = state.checked,
                onClick = {
                    if (state.isInteractable && !state.checked) {
                        onAction(node)
                    }
                },
                enabled = state.isInteractable,
                icon = {
                    val icon = definition.icon
                    if (icon != null && iconContent != null) {
                        iconContent.Content(
                            icon = icon,
                            modifier = Modifier.size(24.dp),
                            contentDescription = definition.accessibilityLabel ?: definition.title,
                        )
                    } else {
                        Text(definition.title.take(1).uppercase())
                    }
                },
                label = { Text(definition.title) },
                alwaysShowLabel = alwaysShowLabel,
            )
        }
        footer?.invoke(this)
    }
}
