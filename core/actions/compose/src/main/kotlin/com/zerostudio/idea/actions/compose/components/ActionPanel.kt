package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material 3 action panel with a host-controlled header, action toolbar, body and footer.
 *
 * The panel owns no expansion state, task state, navigation state or action execution. The host
 * supplies the resolved toolbar snapshot and publishes new snapshots after any state transition.
 * A collapsed panel retains its header and toolbar but does not compose body or footer content.
 */
@Composable
fun ActionPanel(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionSnapshot: ActionTreeSnapshot? = null,
    onAction: ((ResolvedActionTreeNode.Action) -> Unit)? = null,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    expandLabel: String = "Expand",
    collapseLabel: String = "Collapse",
    closeLabel: String = "Close",
    iconContent: ActionIconContent? = null,
    headerContent: (@Composable RowScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    shape: Shape? = null,
    tonalElevation: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    require(title.isNotBlank()) { "Action panel title cannot be blank" }
    require(subtitle == null || subtitle.isNotBlank()) {
        "Action panel subtitle must be null or non-blank"
    }
    require((actionSnapshot == null) == (onAction == null)) {
        "Action panel actionSnapshot and onAction must be supplied together"
    }
    require(expandLabel.isNotBlank() && collapseLabel.isNotBlank()) {
        "Action panel expansion labels cannot be blank"
    }
    require(onClose == null || closeLabel.isNotBlank()) {
        "Action panel closeLabel cannot be blank when onClose is supplied"
    }
    require(tonalElevation.value.isFinite() && tonalElevation >= 0.dp) {
        "Action panel tonal elevation must be finite and non-negative"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { paneTitle = title },
        shape = shape ?: MaterialTheme.shapes.large,
        color = containerColor ?: MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = contentColor ?: MaterialTheme.colorScheme.onSurface,
        tonalElevation = tonalElevation,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                headerContent?.invoke(this)
                if (onExpandedChange != null) {
                    TextButton(onClick = { onExpandedChange(!expanded) }) {
                        Text(if (expanded) collapseLabel else expandLabel)
                    }
                }
                if (onClose != null) {
                    TextButton(onClick = onClose) {
                        Text(closeLabel)
                    }
                }
            }

            if (actionSnapshot != null && onAction != null) {
                HorizontalDivider()
                ActionToolbar(
                    snapshot = actionSnapshot,
                    onAction = onAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    iconContent = iconContent,
                    surface = ActionSurface.TOOLBAR,
                    contentDescription = "$title actions",
                )
            }

            if (expanded) {
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(contentPadding),
                    content = content,
                )
                if (footer != null) {
                    HorizontalDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        content = footer,
                    )
                }
            }
        }
    }
}
