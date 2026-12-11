package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Host-owned select-all projection for a checkbox menu.
 *
 * The state is immutable and the callback is invoked only by direct user interaction. The menu
 * never mutates selection state; the host must publish a new ActionTreeSnapshot after the callback.
 */
data class CheckboxMenuSelectAllState(
    val label: String,
    val state: ToggleableState,
    val enabled: Boolean = true,
) {
    init {
        require(label.isNotBlank()) { "Select-all label cannot be blank" }
    }
}

/**
 * Multi-select dropdown menu. Every visible dropdown Action must use CHECKBOX_MENU_ITEM.
 *
 * The optional select-all row is rendered before caller-provided header content. Selection and
 * action execution remain host-owned, and selecting an individual item does not dismiss the menu.
 */
@Composable
fun CheckboxMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    selectAll: CheckboxMenuSelectAllState? = null,
    onSelectAll: (() -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    require((selectAll == null) == (onSelectAll == null)) {
        "selectAll state and onSelectAll callback must be supplied together"
    }

    ActionMenuTemplate(
        snapshot = snapshot,
        kind = ActionMenuTemplateKind.CHECKBOX,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        onLoadMore = onLoadMore,
        header = {
            if (selectAll != null) {
                DropdownMenuItem(
                    modifier = Modifier.semantics {
                        contentDescription = selectAll.label
                        role = Role.Checkbox
                        toggleableState = selectAll.state
                    },
                    text = { Text(selectAll.label) },
                    onClick = { onSelectAll?.invoke() },
                    enabled = selectAll.enabled,
                    leadingIcon = {
                        TriStateCheckbox(
                            state = selectAll.state,
                            onClick = null,
                            enabled = selectAll.enabled,
                        )
                    },
                )
                HorizontalDivider()
            }
            header?.invoke(this)
        },
        footer = footer,
    )
}
