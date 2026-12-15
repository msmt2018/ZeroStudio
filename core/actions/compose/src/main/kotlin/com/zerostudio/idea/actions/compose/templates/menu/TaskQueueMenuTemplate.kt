package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskQueueMenu
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot

/**
 * Canonical menu.task.queue template. Queue data, expansion, task opening, cancellation and
 * terminal-history cleanup remain owned by the host/runtime.
 */
@Composable
fun TaskQueueMenuTemplate(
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
    maxVisibleTasks: Int = 20,
    taskTitle: (ActionTaskSnapshot) -> String = { it.actionId.value },
    onOpenTask: ((ActionTaskId) -> Unit)? = null,
    onCancelTask: ((ActionTaskId) -> Unit)? = null,
    onClearCompleted: (() -> Unit)? = null,
) {
    ActionTaskQueueMenu(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        tasks = tasks,
        modifier = modifier,
        title = title,
        emptyLabel = emptyLabel,
        queuedLabel = queuedLabel,
        runningLabel = runningLabel,
        succeededLabel = succeededLabel,
        partialLabel = partialLabel,
        failedLabel = failedLabel,
        cancelledLabel = cancelledLabel,
        progressStyle = progressStyle,
        feedbackColors = feedbackColors,
        maxVisibleTasks = maxVisibleTasks,
        taskTitle = taskTitle,
        onOpenTask = onOpenTask,
        onCancelTask = onCancelTask,
        onClearCompleted = onClearCompleted,
    )
}
