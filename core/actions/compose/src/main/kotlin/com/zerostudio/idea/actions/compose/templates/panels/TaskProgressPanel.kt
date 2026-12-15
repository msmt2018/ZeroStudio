package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicator
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicatorStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateSummary
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.task.ActionTask
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect

/**
 * Material 3 projection of the bounded task history owned by [ActionTaskRegistry].
 *
 * The panel observes task handles and their individual StateFlows; it does not create, own, or
 * cancel an ActionTask merely because the composable leaves composition. Tasks remain owned by
 * the Application/Project/Editor/Host ActionTaskOwner. The default cancel operation is an explicit
 * cooperative USER_REQUEST cancellation; hosts may intercept it to apply confirmation or policy.
 *
 * All task state is read from immutable [ActionTaskSnapshot] values. The optional actionTitle
 * resolver is presentation-only and must not perform I/O or retain UI objects.
 */
@Composable
fun TaskProgressPanel(
    taskRegistry: ActionTaskRegistry,
    modifier: Modifier = Modifier,
    title: String = "Background tasks",
    ownerId: String? = null,
    includeTerminal: Boolean = true,
    maxVisibleTasks: Int = DEFAULT_MAX_VISIBLE_TASKS,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    showAggregateSummary: Boolean = true,
    aggregateStyle: ActionTaskAggregateStyle = ActionTaskAggregateStyle.COMPACT,
    actionTitle: (ActionId) -> String = { it.value },
    onCancelTask: ((ActionTask) -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable (ActionTaskSnapshot) -> Unit)? = null,
) {
    require(title.isNotBlank()) { "Task panel title cannot be blank" }
    require(ownerId == null || ownerId.isNotBlank()) { "Task owner ID cannot be blank" }
    require(maxVisibleTasks in 1..MAX_VISIBLE_TASKS) {
        "maxVisibleTasks must be between 1 and $MAX_VISIBLE_TASKS"
    }

    val taskHandles by taskRegistry.tasks.collectAsState()
    val taskSnapshots by produceState(
        initialValue = emptyList<ActionTaskSnapshot>(),
        key1 = taskHandles,
    ) {
        if (taskHandles.isEmpty()) {
            value = emptyList()
        } else {
            combine(taskHandles.map { it.state }) { snapshots -> snapshots.toList() }
                .collect { value = it }
        }
    }

    val scopedSnapshots = remember(taskSnapshots, ownerId) {
        taskSnapshots.filter { ownerId == null || it.ownerId == ownerId }
    }
    val aggregate = remember(scopedSnapshots) { ActionTaskAggregate.from(scopedSnapshots) }

    val visibleTasks = remember(
        taskHandles,
        scopedSnapshots,
        includeTerminal,
        maxVisibleTasks,
    ) {
        val handlesById = taskHandles.associateBy { it.taskId }
        scopedSnapshots.asSequence()
            .filter { includeTerminal || it.status.isActive() }
            .sortedWith(
                compareBy<ActionTaskSnapshot> { it.status.displayOrder() }
                    .thenByDescending { it.updatedAt }
                    .thenBy { it.taskId.value },
            )
            .take(maxVisibleTasks)
            .mapNotNull { snapshot ->
                handlesById[snapshot.taskId]?.let { handle -> handle to snapshot }
            }
            .toList()
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "task-progress-panel-header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = visibleTasks.size.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (showAggregateSummary && scopedSnapshots.isNotEmpty()) {
            item(key = "task-progress-panel-aggregate") {
                ActionTaskAggregateSummary(
                    aggregate = aggregate,
                    title = "Overall task progress",
                    style = aggregateStyle,
                    progressStyle = progressStyle,
                    feedbackColors = feedbackColors,
                )
            }
        }

        if (visibleTasks.isEmpty()) {
            item(key = "task-progress-panel-empty") {
                if (emptyContent != null) {
                    emptyContent()
                } else {
                    Text(
                        text = "No background tasks",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        } else {
            items(
                items = visibleTasks,
                key = { (task, _) -> task.taskId.value },
                contentType = { "action-task" },
            ) { (task, snapshot) ->
                TaskProgressCard(
                    task = task,
                    snapshot = snapshot,
                    title = actionTitle(snapshot.actionId).ifBlank { snapshot.actionId.value },
                    onCancelTask = onCancelTask,
                    detailsContent = detailsContent,
                    progressStyle = progressStyle,
                    feedbackColors = feedbackColors,
                )
            }
        }
    }
}

@Composable
private fun TaskProgressCard(
    task: ActionTask,
    snapshot: ActionTaskSnapshot,
    title: String,
    onCancelTask: ((ActionTask) -> Unit)?,
    detailsContent: (@Composable (ActionTaskSnapshot) -> Unit)?,
    progressStyle: ActionProgressStyle,
    feedbackColors: ActionFeedbackColors?,
) {
    val statusLabel = snapshot.status.displayLabel()
    val feedbackStatus = snapshot.status.toFeedbackStatus()
    val canCancel = snapshot.status.isActive()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { stateDescription = statusLabel },
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    ActionStatusIndicator(
                        status = feedbackStatus,
                        style = ActionStatusIndicatorStyle.INLINE,
                        label = statusLabel,
                        colors = feedbackColors,
                    )
                }
                if (canCancel) {
                    TextButton(
                        onClick = {
                            if (onCancelTask != null) {
                                onCancelTask(task)
                            } else {
                                task.cancel(ActionCancellation.USER_REQUEST)
                            }
                        },
                    ) {
                        Text("Cancel")
                    }
                }
            }

            if (snapshot.status == ActionTaskStatus.RUNNING) {
                ActionProgressIndicator(
                    progress = snapshot.progress,
                    style = progressStyle,
                    status = feedbackStatus,
                    feedbackColors = feedbackColors,
                    showPercentage = true,
                )
            }

            val supportingText = snapshot.progressText ?: snapshot.result.supportingMessage()
            if (!supportingText.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (detailsContent != null) {
                Spacer(Modifier.height(8.dp))
                detailsContent(snapshot)
            }
        }
    }
}

private fun ActionTaskStatus.toFeedbackStatus(): ActionFeedbackStatus = when (this) {
    ActionTaskStatus.QUEUED -> ActionFeedbackStatus.QUEUED
    ActionTaskStatus.RUNNING -> ActionFeedbackStatus.RUNNING
    ActionTaskStatus.SUCCEEDED -> ActionFeedbackStatus.SUCCESS
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> ActionFeedbackStatus.PARTIAL_SUCCESS
    ActionTaskStatus.FAILED -> ActionFeedbackStatus.ERROR
    ActionTaskStatus.CANCELLED -> ActionFeedbackStatus.CANCELLED
}

private fun ActionTaskStatus.isActive(): Boolean =
    this == ActionTaskStatus.QUEUED || this == ActionTaskStatus.RUNNING

private fun ActionTaskStatus.displayOrder(): Int = when (this) {
    ActionTaskStatus.RUNNING -> 0
    ActionTaskStatus.QUEUED -> 1
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> 2
    ActionTaskStatus.FAILED -> 3
    ActionTaskStatus.SUCCEEDED -> 4
    ActionTaskStatus.CANCELLED -> 5
}

private fun ActionTaskStatus.displayLabel(): String = when (this) {
    ActionTaskStatus.QUEUED -> "Queued"
    ActionTaskStatus.RUNNING -> "Running"
    ActionTaskStatus.SUCCEEDED -> "Completed"
    ActionTaskStatus.PARTIALLY_SUCCEEDED -> "Partially completed"
    ActionTaskStatus.FAILED -> "Failed"
    ActionTaskStatus.CANCELLED -> "Cancelled"
}

private fun ActionResult?.supportingMessage(): String? = when (this) {
    is ActionResult.Failure -> failure.message
    is ActionResult.PartialSuccess -> failure?.message
        ?: (succeeded.toString() + " completed, " + failed.toString() + " failed")
    is ActionResult.Cancelled -> "Cancelled: " + reason.name.lowercase().replace('_', ' ')
    is ActionResult.Message -> message.text
    is ActionResult.Deferred -> "Continued as task " + taskId
    else -> null
}

private const val DEFAULT_MAX_VISIBLE_TASKS = 100
private const val MAX_VISIBLE_TASKS = 512
