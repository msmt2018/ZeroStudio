package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Controlled Material 3 overflow surface for actions that do not fit in the primary toolbar.
 *
 * The caller owns [expanded] and its state restoration. The component owns neither action state
 * nor dispatch: selected entries are forwarded once to the host callback and use the same
 * resolved Action definitions and runtime path as every other Action surface.
 *
 * [triggerContent] may replace the default vertical-ellipsis trigger. Its callback must be wired
 * to the supplied [onClick] so expanded state remains controlled by the caller.
 */
@Composable
fun ActionOverflowMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    menuModifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    dismissOnAction: Boolean = true,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    header: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null,
    footer: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null,
    requiredSurfaces: Set<ActionSurface> = emptySet(),
    triggerContent: (@Composable (expanded: Boolean, onClick: () -> Unit) -> Unit)? = null,
) {
    Box(modifier = modifier) {
        val toggle = { onExpandedChange(!expanded) }
        if (triggerContent != null) {
            triggerContent(expanded, toggle)
        } else {
            IconButton(
                onClick = toggle,
                modifier = Modifier.semantics {
                    contentDescription = "More actions"
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                },
            ) {
                Text(text = "⋮")
            }
        }

        ActionDropdownMenu(
            snapshot = snapshot,
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            onAction = onAction,
            modifier = menuModifier,
            offset = offset,
            iconContent = iconContent,
            surface = ActionSurface.OVERFLOW_MENU,
            onLoadMore = onLoadMore,
            dismissOnAction = dismissOnAction,
            shortcutLabel = shortcutLabel,
            header = header,
            footer = footer,
            requiredSurfaces = requiredSurfaces,
        )
    }
}
