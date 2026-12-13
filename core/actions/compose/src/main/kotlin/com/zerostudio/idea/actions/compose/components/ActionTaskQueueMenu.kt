package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus

/**
 * Bounded Material 3 task-queue menu. All state and effects are host-owned:
 * [expanded], task snapshots, task navigation, cancellation and clearing terminal history.
 *
 * Aggregate progress measures completed work, not successful work. It is indeterminate while any
 * running task has not published progress, and failed/cancelled tasks remain visible in status
 * counts even though they count as completed work.
 */
@Composable
fun ActionTaskQueueMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    tasks: List<ActionTaskSnapshot>,
    modifier: Modifier = Modifier,
    title: String = "Tasks",
    emptyLabel: String = "No tasks",
    queuedLabel: String = "Queued",
    runningLabel: String = "Running",
    succeededLabel: String = "Completed",
    partialLabel: String = "Partially completed",
    failedLabel: String = "Failed",
    cancelledLabel: String = "Cancelled",
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    maxVisibleTasks: Int = DEFAULT_MAX_VISIBLE_TASKS,
    taskTitle: (ActionTaskSnapshot) -> String = { it.actionId.value },
    onOpenTask: ((ActionTaskId) -> Unit)? = null,
    onCancelTask: ((ActionTaskId) -> Unit)? = null,
    onClearCompleted: (() -> Unit)? = null,
) {
    require(title.isNotBlank() && emptyLabel.isNotBlank())
    require(listOf(queuedLabel, runningLabel, succeededLabel, partialLabel, failedLabel, cancelledLabel)
        .all(String::isNotBlank)) { "Task status labels cannot be blank" }
    require(maxVisibleTasks in 1..MAX_VISIBLE_TASKS) {
        "maxVisibleTasks must be between 1 and $MAX_VISIBLE_TASKS"
    }
    require(tasks.map(ActionTaskSnapshot::taskId).distinct().size == tasks.size) {
        "Task queue menu requires unique task IDs"
    }
    require(tasks.all { taskTitle(it).isNotBlank() }) { "Task titles cannot be blank" }

    val aggregate = remember(tasks) { ActionTaskAggregate.from(tasks) }
    val visibleTasks = remember(tasks, maxVisibleTasks) {
        tasks.sortedWith(
            compareBy<ActionTaskSnapshot> { it.status.queueDisplayOrder() }
                .thenByDescending { it.updatedAt }
                .thenBy { it.taskId.value },
        ).take(maxVisibleTasks)
    }
    val palette = feedbackColors ?: actionFeedbackColors()
    val aggregateStatus = aggregate.toFeedbackStatus()

    Column(modifier = modifier) {
        Button(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.semantics {
                contentDescription = title
                stateDescription = "${aggregate.activeCount} active, ${aggregate.totalCount} total"
            },
        ) {
            Text("$title (${aggregate.activeCount}/${aggregate.totalCount})")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.widthIn(min = 280.dp, max = 420.dp),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    modifier = Modifier.semantics {
                        contentDescription = "Task queue summary"
                        stateDescription = "${aggregate.activeCount} active of ${aggregate.totalCount}"
                    },
                ) {
                    Text(
                        text = "${aggregate.totalCount} total · ${aggregate.activeCount} active",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ActionStatusIndicator(
                            status = aggregateStatus,
                            label = aggregateStatus.queueLabel(
                                queuedLabel, runningLabel, succeededLabel, partialLabel, failedLabel, cancelledLabel,
                            ),
                            colors = palette,
                        )
                        if (aggregate.hasFailures) {
                            Text(
                                text = " · ${aggregate.failedCount} failed",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.colorFor(ActionFeedbackStatus.ERROR),
                            )
                        }
                        if (aggregate.hasPartialSuccess) {
                            Text(
                                text = " · ${aggregate.partiallySucceededCount} partial",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.colorFor(ActionFeedbackStatus.PARTIAL_SUCCESS),
                            )
                        }
                    }
                    if (aggregate.totalCount > 0) {
                        ActionProgressIndicator(
                            progress = aggregate.progress,
                            style = progressStyle,
                            status = aggregateStatus,
                            feedbackColors = palette,
                            showPercentage = true,
                            label = if (aggregate.progress == null) "Overall progress" else
                                "Overall progress · ${aggregate.completionPercent}%",
                        )
                    }
                }
                Divider()
                if (visibleTasks.isEmpty()) {
                    Text(
                        text = emptyLabel,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    visibleTasks.forEach { task ->
                        val status = task.status.toFeedbackStatus()
                        val label = task.status.queueLabel(
                            queuedLabel, runningLabel, succeededLabel, partialLabel, failedLabel, cancelledLabel,
                        )
                        DropdownMenuItem(
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(taskTitle(task), style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        task.progressText ?: label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (task.status == ActionTaskStatus.RUNNING) {
                                        ActionProgressIndicator(
                                            progress = task.progress,
                                            style = progressStyle,
                                            status = status,
                                            feedbackColors = palette,
                                            showPercentage = true,
                                        )
                                    }
                                }
                            },
                            leadingIcon = {
                                ActionStatusIndicator(status = status, label = label, colors = palette)
                            },
                            trailingIcon = if (task.status.isQueueActive() && onCancelTask != null) {
                                {
                                    TextButton(onClick = { onCancelTask(task.taskId) }) {
                                        Text("Cancel")
                                    }
                                }
                            } else null,
                            enabled = onOpenTask != null ||
                                (task.status.isQueueActive() && onCancelTask != null),
                            onClick = {
                                if (onOpenTask != null) {
                                    onOpenTask(task.taskId)
                                    onExpandedChange(false)
                                }
                            },
                        )
                    }
                }
                if (onClearCompleted != null && aggregate.terminalCount > 0) {
                    Divider()
                    DropdownMenuItem(
                        text = { Text("Clear completed") },
                        onClick = {
                            onClearCompleted()
                            onExpandedChange(false)
                        },
                    )
                }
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

private fun ActionTaskStatus.toFeedbackStatus(): ActionFeedbackStatus = when (this) {
    ActionTaskStatus.QUEUED -> ActionFeedbackStatus.QUEUED
    ActionTaskStatus.RUNNING -> ActionFeedbackStatus.RUNNING
    ActionTaskStatus.SUCCEEDED -> ActionFeedbackStatus.SUCCESS
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> ActionFeedbackStatus.PARTIAL_SUCCESS
    ActionTaskStatus.FAILED -> ActionFeedbackStatus.ERROR
    ActionTaskStatus.CANCELLED -> ActionFeedbackStatus.CANCELLED
}

private fun ActionTaskStatus.isQueueActive(): Boolean =
    this == ActionTaskStatus.QUEUED || this == ActionTaskStatus.RUNNING

private fun ActionTaskStatus.queueDisplayOrder(): Int = when (this) {
    ActionTaskStatus.RUNNING -> 0
    ActionTaskStatus.QUEUED -> 1
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> 2
    ActionTaskStatus.FAILED -> 3
    ActionTaskStatus.SUCCEEDED -> 4
    ActionTaskStatus.CANCELLED -> 5
}

private fun ActionTaskStatus.queueLabel(
    queued: String,
    running: String,
    succeeded: String,
    partial: String,
    failed: String,
    cancelled: String,
): String = when (this) {
    ActionTaskStatus.QUEUED -> queued
    ActionTaskStatus.RUNNING -> running
    ActionTaskStatus.SUCCEEDED -> succeeded
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> partial
    ActionTaskStatus.FAILED -> failed
    ActionTaskStatus.CANCELLED -> cancelled
}

private fun ActionFeedbackStatus.queueLabel(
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

private const val DEFAULT_MAX_VISIBLE_TASKS = 20
private const val MAX_VISIBLE_TASKS = 100
