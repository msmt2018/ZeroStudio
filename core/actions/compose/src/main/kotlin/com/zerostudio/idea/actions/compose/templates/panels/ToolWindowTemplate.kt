package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionToolWindow
import com.zerostudio.idea.actions.compose.components.ActionToolWindowPlacement
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

@Composable
fun ToolWindowTemplate(
    title: String, modifier: Modifier = Modifier, subtitle: String? = null,
    placement: ActionToolWindowPlacement = ActionToolWindowPlacement.RIGHT,
    expanded: Boolean = true, onExpandedChange: ((Boolean) -> Unit)? = null,
    pinned: Boolean = false, onPinnedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null, actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null, header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) = ActionToolWindow(title, modifier, subtitle, placement, expanded, onExpandedChange, pinned,
    onPinnedChange, onClose, actionSnapshot, onAction, iconContent, header, footer, content)
