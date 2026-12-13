package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeColor
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.compose.theme.toShape
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Action row dedicated to long-running work.
 *
 * A row is valid only while its resolved state is loading or carries progress. The host publishes
 * progress and completion snapshots and owns cancellation; this renderer never starts or cancels
 * work. Linear/Dots render below the title while Circular/Ring use a compact trailing indicator.
 */
@Composable
fun ActionProgressItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.OVERFLOW_MENU,
    iconContent: ActionIconContent? = null,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackStatus: ActionFeedbackStatus = ActionFeedbackStatus.RUNNING,
    feedbackColors: ActionFeedbackColors? = null,
    showPercentage: Boolean = true,
    indicatorSize: Dp = 24.dp,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = "Cancel",
) {
    val definition = node.definition
    val state = node.state
    if (!state.visible) return
    require(state.loading || state.progress != null) {
        "ActionProgressItem requires a loading or determinate progress state"
    }
    require(indicatorSize > 0.dp) { "Progress item indicator size must be positive" }
    require(cancelLabel.isNotBlank()) { "Progress item cancel label cannot be blank" }

    val style = actionStyle(definition, surface)
    val enabled = ancestorsEnabled && state.isInteractable
    val supporting = state.progressText ?: state.subtitle ?: definition.subtitle
    val progress = state.progress
    val compactIndicator = progressStyle == ActionProgressStyle.CIRCULAR ||
        progressStyle == ActionProgressStyle.RING

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (state.loading) Modifier
                else Modifier.clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
            )
            .semantics {
                contentDescription = definition.accessibilityLabel ?: definition.title
                stateDescription = supporting ?: if (progress == null) "In progress"
                    else (progress * 100f).toInt().toString() + " percent"
                state.disabledReason?.let { this.stateDescription = it }
            },
        shape = style.toShape(),
        color = style.colors.container.toComposeColor(),
        contentColor = if (enabled) style.colors.content.toComposeColor()
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        tonalElevation = style.shape.elevationDp.dp,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = style.layout.horizontalPaddingDp.dp,
                vertical = style.layout.verticalPaddingDp.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = definition.icon
                if (icon != null && iconContent != null) {
                    iconContent.Content(icon, Modifier.size(style.layout.iconSizeDp.dp), null)
                    Spacer(Modifier.width(style.layout.contentSpacingDp.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = definition.title,
                        style = style.toTextStyle(),
                        maxLines = style.typography.maxLines,
                        overflow = style.typography.overflow.toComposeOverflow(),
                    )
                    if (!supporting.isNullOrBlank()) {
                        Text(
                            text = supporting,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (onCancel != null && state.loading) {
                    TextButton(
                        onClick = onCancel,
                        enabled = ancestorsEnabled && state.enabled,
                    ) {
                        Text(cancelLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (compactIndicator) {
                    ActionProgressIndicator(
                        progress = progress,
                        modifier = Modifier.width(indicatorSize),
                        style = progressStyle,
                        status = feedbackStatus,
                        feedbackColors = feedbackColors,
                        showPercentage = showPercentage,
                        indicatorSize = indicatorSize,
                        strokeWidth = 2.dp,
                    )
                }
            }
            if (!compactIndicator) {
                ActionProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                    style = progressStyle,
                    status = feedbackStatus,
                    feedbackColors = feedbackColors,
                    showPercentage = showPercentage,
                    indicatorSize = indicatorSize,
                )
            }
        }
    }
}
