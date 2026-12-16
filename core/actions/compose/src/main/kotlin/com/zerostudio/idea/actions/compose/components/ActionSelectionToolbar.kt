package com.zerostudio.idea.actions.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Selection-specific toolbar projection. It uses the same Action IDs and handlers as other
 * surfaces while resolving the dedicated SELECTION_TOOLBAR presentation token set.
 */
@Composable
fun ActionSelectionToolbar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
) {
    ActionToolbar(
        snapshot = snapshot,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        surface = com.zerostudio.idea.actions.core.model.ActionSurface.SELECTION_TOOLBAR,
        contentDescription = "Selection actions",
        iconOnly = true,
    )
}
