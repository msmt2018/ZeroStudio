package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionSelectionToolbar
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Floating selection-action surface for editor text, code and structured selections.
 *
 * The host supplies the selection snapshot, visibility, placement and base content. This template
 * does not inspect pointer coordinates, infer selection bounds, mutate selection state, own focus,
 * or dispatch actions outside the callback. Repositioning is deterministic from [alignment] and
 * [offset], allowing the host to calculate collision-aware placement against its window bounds.
 */
@Composable
fun FloatingSelectionToolbarTemplate(
    snapshot: ActionTreeSnapshot,
    visible: Boolean,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.BottomCenter,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier) {
        content()
        if (visible) {
            Surface(
                modifier = Modifier
                    .align(alignment)
                    .offset(x = offset.x, y = offset.y),
                shape = MaterialTheme.shapes.large,
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
            ) {
                ActionSelectionToolbar(
                    snapshot = snapshot,
                    onAction = onAction,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    iconContent = iconContent,
                )
            }
        }
    }
}
