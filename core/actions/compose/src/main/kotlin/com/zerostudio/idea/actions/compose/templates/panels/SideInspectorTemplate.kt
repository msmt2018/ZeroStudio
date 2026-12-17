package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionSideInspector
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

@Composable
fun SideInspectorTemplate(
    title: String, modifier: Modifier = Modifier, subtitle: String? = null,
    expanded: Boolean = true, onExpandedChange: ((Boolean) -> Unit)? = null,
    pinned: Boolean = false, onPinnedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null, actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null, header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) = ActionSideInspector(title, modifier, subtitle, expanded, onExpandedChange, pinned,
    onPinnedChange, onClose, actionSnapshot, onAction, iconContent, header, footer, content)
