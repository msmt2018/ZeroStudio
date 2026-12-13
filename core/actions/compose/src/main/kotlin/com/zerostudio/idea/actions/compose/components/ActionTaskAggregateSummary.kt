package com.zerostudio.idea.actions.compose.components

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate

/** Visual treatment for an aggregate task-state surface. */
enum class ActionTaskAggregateStyle { INLINE, COMPACT, BANNER, CARD, OUTLINED_CARD }

/**
 * Accessible aggregate projection for a host-published task snapshot collection.
 *
 * The aggregate is immutable input. This component never subscribes to task owners, infers task
 * lifecycle, dispatches commands, or clears task history. Progress represents completed work;
 * success/failure/cancellation remain independent outcome counters.
 */
@Composable
fun ActionTaskAggregateSummary(
    aggregate: ActionTaskAggregate,
    modifier: Modifier = Modifier,
    title: String = "Task summary",
    emptyLabel: String = "No tasks",
    queuedLabel: String = "Queued",
    runningLabel: String = "Running",
    succeededLabel: String = "Completed",
    partialLabel: String = "Partially completed",
    failedLabel: String = "Failed",
    cancelledLabel: String = "Cancelled",
    statusLabel: String? = null,
    style: ActionTaskAggregateStyle = ActionTaskAggregateStyle.CARD,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    showBreakdown: Boolean = true,
    showPercentage: Boolean = true,
) {
    require(title.isNotBlank() && emptyLabel.isNotBlank()) {
        "Aggregate summary title and empty label cannot be blank"
    }
    require(
        listOf(queuedLabel, runningLabel, succeededLabel, partialLabel, failedLabel, cancelledLabel)
            .all(String::isNotBlank)
    ) { "Aggregate status labels cannot be blank" }
    require(statusLabel == null || statusLabel.isNotBlank()) {
        "Aggregate status label cannot be blank"
    }

    val palette = feedbackColors ?: actionFeedbackColors()
    val status = aggregate.toFeedbackStatus()
    val label = statusLabel ?: when {
        aggregate.totalCount == 0 -> emptyLabel
        else -> status.toDisplayLabel(
            queuedLabel, runningLabel, succeededLabel, partialLabel, failedLabel, cancelledLabel,
        )
    }
    val statusColor = palette.colorFor(status)
    val containerColor = when (style) {
        ActionTaskAggregateStyle.INLINE -> Color.Transparent
        ActionTaskAggregateStyle.COMPACT,
        ActionTaskAggregateStyle.BANNER -> palette.containerColorFor(status)
        ActionTaskAggregateStyle.CARD,
        ActionTaskAggregateStyle.OUTLINED_CARD -> MaterialTheme.colorScheme.surface
    }
    val border = when (style) {
        ActionTaskAggregateStyle.INLINE -> null
        ActionTaskAggregateStyle.COMPACT,
        ActionTaskAggregateStyle.BANNER -> BorderStroke(1.dp, statusColor.copy(alpha = 0.32f))
        ActionTaskAggregateStyle.CARD ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ActionTaskAggregateStyle.OUTLINED_CARD ->
            BorderStroke(1.dp, statusColor.copy(alpha = 0.58f))
    }
    val counts = buildList {
        if (aggregate.queuedCount > 0) add("${aggregate.queuedCount} $queuedLabel")
        if (aggregate.runningCount > 0) add("${aggregate.runningCount} $runningLabel")
        if (aggregate.succeededCount > 0) add("${aggregate.succeededCount} $succeededLabel")
        if (aggregate.partiallySucceededCount > 0) add(
            "${aggregate.partiallySucceededCount} $partialLabel",
        )
        if (aggregate.failedCount > 0) add("${aggregate.failedCount} $failedLabel")
        if (aggregate.cancelledCount > 0) add("${aggregate.cancelledCount} $cancelledLabel")
    }.joinToString(" · ")

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = title
                stateDescription = buildString {
                    append(label)
                    append(". ")
                    append(aggregate.activeCount)
                    append(" active of ")
                    append(aggregate.totalCount)
                    append(" total")
                    aggregate.completionPercent?.let {
                        append(". ")
                        append(it)
                        append(" percent work completed")
                    }
                }
            },
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(if (style == ActionTaskAggregateStyle.COMPACT) 8.dp else 12.dp),
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (style == ActionTaskAggregateStyle.INLINE) 0.dp else 14.dp,
                vertical = if (style == ActionTaskAggregateStyle.INLINE) 0.dp else 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (aggregate.totalCount == 0) emptyLabel else
                            "${aggregate.activeCount} active · ${aggregate.totalCount} total",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ActionStatusIndicator(
                    status = status,
                    label = label,
                    colors = palette,
                )
            }
            if (aggregate.totalCount > 0) {
                ActionProgressIndicator(
                    progress = aggregate.progress,
                    style = progressStyle,
                    status = status,
                    feedbackColors = palette,
                    showPercentage = showPercentage,
                    label = if (aggregate.progress == null) "Overall progress" else
                        if (showPercentage) "Overall progress · ${aggregate.completionPercent}%"
                        else "Overall progress",
                )
            }
            if (showBreakdown && counts.isNotEmpty()) {
                Text(
                    text = counts,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun ActionTaskAggregate.toFeedbackStatus(): ActionFeedbackStatus = when {
    totalCount == 0 -> ActionFeedbackStatus.IDLE
    runningCount > 0 -> ActionFeedbackStatus.RUNNING
    queuedCount > 0 -> ActionFeedbackStatus.QUEUED
    failedCount > 0 -> ActionFeedbackStatus.ERROR
    partiallySucceededCount > 0 -> ActionFeedbackStatus.PARTIAL_SUCCESS
    cancelledCount > 0 -> ActionFeedbackStatus.CANCELLED
    else -> ActionFeedbackStatus.SUCCESS
}

private fun ActionFeedbackStatus.toDisplayLabel(
    queued: String,
    running: String,
    succeeded: String,
    partial: String,
    failed: String,
    cancelled: String,
): String = when (this) {
    ActionFeedbackStatus.QUEUED -> queued
    ActionFeedbackStatus.RUNNING -> running
    ActionFeedbackStatus.SUCCESS -> succeeded
    ActionFeedbackStatus.PARTIAL_SUCCESS -> partial
    ActionFeedbackStatus.ERROR -> failed
    ActionFeedbackStatus.CANCELLED -> cancelled
    ActionFeedbackStatus.IDLE -> "Idle"
    ActionFeedbackStatus.INFO -> "Information"
    ActionFeedbackStatus.WARNING -> "Warning"
}
