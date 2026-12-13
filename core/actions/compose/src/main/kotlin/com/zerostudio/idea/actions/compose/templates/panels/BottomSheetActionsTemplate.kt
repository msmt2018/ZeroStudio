package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionBottomSheetActions
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetActionsTemplate(
    title: String, onDismissRequest: () -> Unit, modifier: Modifier = Modifier,
    subtitle: String? = null, sheetState: SheetState? = null,
    skipPartiallyExpanded: Boolean = false, actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null, footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = ActionBottomSheetActions(title, onDismissRequest, modifier, subtitle, sheetState,
    skipPartiallyExpanded, actionSnapshot, onAction, iconContent, footer, content)
