package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Action-aware modal sheet; execution and task lifetime remain host-owned. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionBottomSheetActions(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    sheetState: SheetState? = null,
    skipPartiallyExpanded: Boolean = false,
    actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    require(title.isNotBlank()) { "Bottom-sheet title cannot be blank" }
    require((actionSnapshot == null) == (onAction == null)) {
        "Bottom-sheet action snapshot and callback must be supplied together"
    }
    ActionBottomSheet(onDismissRequest, modifier, sheetState, skipPartiallyExpanded) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            if (subtitle != null) Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            if (actionSnapshot != null && onAction != null) {
                ActionToolbar(actionSnapshot, onAction, iconContent = iconContent, surface = ActionSurface.TOOLBAR)
            }
            Column(content = content)
            if (footer != null) footer()
        }
    }
}
