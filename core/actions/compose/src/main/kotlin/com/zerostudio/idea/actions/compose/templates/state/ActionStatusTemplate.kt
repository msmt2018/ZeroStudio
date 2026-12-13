package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicator
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicatorStyle

/** Container styles for operation status surfaces. */
enum class ActionStatusTemplateStyle { INLINE, COMPACT, BANNER, CARD, OUTLINED_CARD }

/**
 * Production operation-state template for tasks, builds, indexing, downloads and synchronization.
 *
 * Status and progress are independent host-published values. A progress value of 1.0 never
 * changes the status to SUCCESS. All cancellation, details navigation and task lifecycle effects
 * are explicit callbacks owned by the host.
 */
@Composable
fun ActionStatusTemplate(
    status: ActionFeedbackStatus,
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    statusLabel: String? = null,
    style: ActionStatusTemplateStyle = ActionStatusTemplateStyle.CARD,
    progress: Float? = null,
    showProgress: Boolean = status == ActionFeedbackStatus.RUNNING ||
        status == ActionFeedbackStatus.QUEUED,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    showPercentage: Boolean = true,
    progressLabel: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
    cancelLabel: String = "Cancel",
    onCancel: (() -> Unit)? = null,
    detailsLabel: String = "Details",
    onDetails: (() -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    actionsContent: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank()) { "Status title cannot be blank" }
    require(supportingText == null || supportingText.isNotBlank()) {
        "Status supporting text cannot be blank"
    }
    require(statusLabel == null || statusLabel.isNotBlank()) { "Status label cannot be blank" }
    require(progressLabel == null || progressLabel.isNotBlank()) { "Progress label cannot be blank" }
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
        "Status progress must be finite and between 0 and 1"
    }
    require(showProgress || progress == null) {
        "A progress value cannot be supplied when showProgress is false"
    }
    require(cancelLabel.isNotBlank() && detailsLabel.isNotBlank()) {
        "Status action labels cannot be blank"
    }

    val palette = feedbackColors ?: com.zerostudio.idea.actions.compose.components.actionFeedbackColors()
    val statusColor = palette.colorFor(status)
    val containerColor = when (style) {
        ActionStatusTemplateStyle.INLINE -> Color.Transparent
        ActionStatusTemplateStyle.COMPACT, ActionStatusTemplateStyle.BANNER ->
            palette.containerColorFor(status)
        ActionStatusTemplateStyle.CARD, ActionStatusTemplateStyle.OUTLINED_CARD ->
            MaterialTheme.colorScheme.surface
    }
    val border = when (style) {
        ActionStatusTemplateStyle.INLINE -> null
        ActionStatusTemplateStyle.COMPACT, ActionStatusTemplateStyle.BANNER ->
            BorderStroke(1.dp, statusColor.copy(alpha = 0.30f))
        ActionStatusTemplateStyle.CARD ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ActionStatusTemplateStyle.OUTLINED_CARD ->
            BorderStroke(1.dp, statusColor.copy(alpha = 0.58f))
    }
    Surface(
        modifier = modifier.fillMaxWidth().semantics {
            contentDescription = title + ", " + (statusLabel ?: status.statusTemplateLabel())
            stateDescription = status.statusTemplateLabel()
        },
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(if (style == ActionStatusTemplateStyle.COMPACT) 8.dp else 12.dp),
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (style == ActionStatusTemplateStyle.INLINE) 0.dp else 16.dp,
                vertical = if (style == ActionStatusTemplateStyle.INLINE) 0.dp else 14.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (supportingText != null) Text(
                        supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ActionStatusIndicator(
                    status = status,
                    style = ActionStatusIndicatorStyle.BADGE,
                    label = statusLabel ?: status.statusTemplateLabel(),
                    colors = palette,
                )
            }
            if (showProgress) ActionProgressIndicator(
                progress = progress,
                modifier = Modifier.fillMaxWidth(),
                label = progressLabel,
                style = progressStyle,
                status = status,
                feedbackColors = palette,
                showPercentage = showPercentage,
            )
            detailsContent?.invoke()
            if (onCancel != null || onDetails != null || actionsContent != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actionsContent?.invoke()
                    if (onDetails != null) TextButton(onClick = onDetails) { Text(detailsLabel) }
                    if (onCancel != null) TextButton(onClick = onCancel) { Text(cancelLabel) }
                }
            }
        }
    }
}

private fun ActionFeedbackStatus.statusTemplateLabel(): String = when (this) {
    ActionFeedbackStatus.IDLE -> "Idle"
    ActionFeedbackStatus.QUEUED -> "Queued"
    ActionFeedbackStatus.RUNNING -> "Running"
    ActionFeedbackStatus.INFO -> "Information"
    ActionFeedbackStatus.SUCCESS -> "Completed"
    ActionFeedbackStatus.PARTIAL_SUCCESS -> "Partially completed"
    ActionFeedbackStatus.WARNING -> "Warning"
    ActionFeedbackStatus.ERROR -> "Failed"
    ActionFeedbackStatus.CANCELLED -> "Cancelled"
}
