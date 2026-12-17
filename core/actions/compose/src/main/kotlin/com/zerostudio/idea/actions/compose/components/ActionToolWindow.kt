package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

enum class ActionToolWindowPlacement { LEFT, RIGHT, BOTTOM }

/** Embedded IDE pane; workspace owns placement, focus, persistence and task lifecycle. */
@Composable
fun ActionToolWindow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    placement: ActionToolWindowPlacement = ActionToolWindowPlacement.RIGHT,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    pinned: Boolean = false,
    onPinnedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    iconContent: ActionIconContent? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    require(title.isNotBlank()) { "Tool-window title cannot be blank" }
    require((actionSnapshot == null) == (onAction == null)) {
        "Tool-window action snapshot and callback must be supplied together"
    }
    Surface(
        modifier = modifier.then(
            if (placement == ActionToolWindowPlacement.BOTTOM) Modifier.fillMaxWidth().heightIn(min = 120.dp)
            else Modifier.widthIn(min = 240.dp, max = 560.dp).fillMaxHeight(),
        ),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 1.dp,
        shape = MaterialTheme.shapes.large,
    ) {
        Column {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (onPinnedChange != null) TextButton(onClick = { onPinnedChange(!pinned) }) {
                        Text(if (pinned) "Unpin" else "Pin")
                    }
                    if (onExpandedChange != null) TextButton(onClick = { onExpandedChange(!expanded) }) {
                        Text(if (expanded) "Collapse" else "Expand")
                    }
                    if (onClose != null) TextButton(onClick = onClose) { Text("Close") }
                }
                if (actionSnapshot != null && onAction != null) ActionToolbar(
                    actionSnapshot, onAction, iconContent = iconContent,
                )
                header?.invoke()
            }
            if (expanded) {
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), content = content)
                if (footer != null) Column(Modifier.fillMaxWidth().padding(16.dp)) { footer() }
            }
        }
    }
}
