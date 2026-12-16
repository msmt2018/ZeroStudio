package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.tree.ActionTreeProjectionEntry
import com.zerostudio.idea.actions.compose.tree.rememberFlattenedActionTree
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Renders a resolved immutable tree as a horizontally scrollable Material3 action surface.
 *
 * The selected surface is used both for filtering and token resolution. Tree resolution, dynamic
 * group pagination and invocation remain owned by Core/host services. Hidden actions are omitted;
 * disabled ancestor groups disable all descendant actions.
 */
@Composable
fun ActionToolbar(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    surface: ActionSurface = ActionSurface.TOOLBAR,
    contentDescription: String? = null,
    itemSpacing: Dp = 4.dp,
    iconOnly: Boolean = false,
) {
    val entries = rememberFlattenedActionTree(snapshot, surface, insertGroupSeparators = true)
    Row(
        modifier = modifier
            .focusGroup()
            .horizontalScroll(rememberScrollState())
            .then(
                if (contentDescription == null) Modifier else Modifier.semantics {
                    this.contentDescription = contentDescription
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
    ) {
        entries.forEachIndexed { index, entry ->
            when (entry) {
                ActionTreeProjectionEntry.Separator -> {
                    if (index > 0 && index < entries.lastIndex) {
                        VerticalDivider(modifier = Modifier.height(24.dp))
                    }
                }
                is ActionTreeProjectionEntry.Action -> {
                    val node = entry.node
                    val state = if (entry.ancestorsEnabled) node.state else node.state.copy(
                        enabled = false,
                        disabledReason = node.state.disabledReason,
                    )
                    when {
                        iconOnly || node.definition.presentationKind == ActionPresentationKind.ICON_BUTTON -> ActionIconButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
                            surface = surface,
                            iconContent = iconContent,
                        )
                        node.definition.presentationKind == ActionPresentationKind.CHIP -> ActionChip(
                            node = node,
                            onClick = { onAction(node) },
                            ancestorsEnabled = entry.ancestorsEnabled,
                            surface = surface,
                            iconContent = iconContent,
                        )
                        else -> ActionButton(
                            definition = node.definition,
                            state = state,
                            onClick = { onAction(node) },
                            surface = surface,
                            iconContent = iconContent,
                        )
                    }
                }
                is ActionTreeProjectionEntry.Header -> Unit
            }
        }
    }
}
