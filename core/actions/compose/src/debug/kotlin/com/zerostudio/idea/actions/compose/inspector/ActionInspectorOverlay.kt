package com.zerostudio.idea.actions.compose.inspector

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionEvent
import com.zerostudio.idea.actions.core.task.ActionTask
import kotlinx.coroutines.flow.StateFlow
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import java.time.Duration
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private enum class InspectorTab { CONTEXT, TREE, TASKS, EVENTS }

/** Debug-variant-only, read-only inspector for one active Action host. */
@Composable
fun ActionInspectorOverlay(
    context: ActionContext,
    treeSnapshot: ActionTreeSnapshot,
    dispatcher: ActionDispatcher,
    taskSnapshots: StateFlow<List<ActionTask>>,
    maxActiveTasks: Int? = null,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    var tab by remember { mutableStateOf(InspectorTab.CONTEXT) }
    val tasks by taskSnapshots.collectAsState()
    val taskStates = remember { mutableStateMapOf<String, ActionTaskSnapshot>() }
    val events = remember { mutableStateListOf<ActionExecutionEvent>() }

    LaunchedEffect(dispatcher) {
        dispatcher.events.collect { event ->
            events.add(event)
            while (events.size > 200) events.removeAt(0)
        }
    }
    LaunchedEffect(taskSnapshots, tasks) {
        val ids = tasks.mapTo(HashSet()) { it.taskId.value }
        taskStates.keys.toList().filterNot(ids::contains).forEach(taskStates::remove)
        coroutineScope {
            tasks.forEach { task ->
                launch { task.state.collect { taskStates[task.taskId.value] = it } }
            }
        }
    }

    val queued = taskStates.values.count { it.status == ActionTaskStatus.QUEUED }
    val running = taskStates.values.count { it.status == ActionTaskStatus.RUNNING }
    val activeCount = queued + running

    Box(modifier.fillMaxSize()) {
        if (!expanded) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).clickable { expanded = true },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shadowElevation = 6.dp,
            ) {
                Text(
                    "Actions · " + running + " running · " + queued + " queued",
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        ) {
            Card(
                Modifier.widthIn(min = 300.dp, max = 520.dp).heightIn(max = 680.dp),
                shape = MaterialTheme.shapes.extraLarge,
                elevation = CardDefaults.cardElevation(8.dp),
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Action Inspector", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Active " + activeCount + (maxActiveTasks?.let { "/" + it } ?: "") + " · Running " + running + " · Queued " + queued,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { expanded = false }) { Text("Close") }
                    }
                    TabRow(selectedTabIndex = tab.ordinal) {
                        InspectorTab.entries.forEach { item ->
                            Tab(
                                selected = tab == item,
                                onClick = { tab = item },
                                text = { Text(item.name) },
                            )
                        }
                    }
                    when (tab) {
                        InspectorTab.CONTEXT -> ContextContent(context)
                        InspectorTab.TREE -> TreeContent(treeSnapshot)
                        InspectorTab.TASKS -> TasksContent(taskStates.values.toList())
                        InspectorTab.EVENTS -> EventsContent(events.toList())
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextContent(context: ActionContext) {
    LazyColumn(Modifier.heightIn(max = 560.dp).padding(12.dp)) {
        item { Section("Context") }
        item { ValueRow("ID", context.id.value) }
        item { ValueRow("Revision", context.revision.value.toString()) }
        item { ValueRow("Project", context.projectId ?: "—") }
        item { ValueRow("Session", context.editorSessionId ?: "—") }
        item { ValueRow("Language", context.languageId ?: "—") }
        item { ValueRow("File", context.currentFileUri?.toString() ?: "—") }
        item { Section("Document") }
        item { ValueRow("Document ID", context.document?.documentId ?: "—") }
        item { ValueRow("Version", context.document?.version?.toString() ?: "—") }
        item { ValueRow("Bytes", context.document?.byteLength?.toString() ?: "—") }
        item { ValueRow("Lines", context.document?.lineCount?.toString() ?: "—") }
        item { ValueRow("Read only", context.document?.isReadOnly?.toString() ?: "—") }
        item { Section("Selection") }
        item {
            ValueRow(
                "Byte range",
                context.selection?.let { it.startByteOffset.toString() + "…" + it.endByteOffset } ?: "—",
            )
        }
        item { Section("Attributes") }
        if (context.attributes.isEmpty()) item { ValueRow("Attributes", "None") }
        items(context.attributes.entries.toList(), key = { it.key }) { (key, value) ->
            ValueRow(key, value.toString())
        }
        item { Section("Semantic slots") }
        if (context.semantic.slots.isEmpty()) item { ValueRow("Slots", "None") }
        items(context.semantic.slots, key = { it.key.name }) { slot ->
            ValueRow(slot.key.name, slot.toString())
        }
    }
}

private data class VisibleTreeRow(
    val id: String,
    val label: String,
    val depth: Int,
    val enabled: Boolean?,
)

private fun visibleTreeRows(nodes: List<ResolvedActionTreeNode>): List<VisibleTreeRow> = buildList {
    fun visit(node: ResolvedActionTreeNode, depth: Int) {
        when (node) {
            is ResolvedActionTreeNode.Action ->
                add(VisibleTreeRow(node.id.value, node.definition.title, depth, node.state.isInteractable))
            is ResolvedActionTreeNode.Group -> {
                add(VisibleTreeRow(node.id.value, node.title ?: "Group", depth, node.enabled))
                node.children.forEach { visit(it, depth + 1) }
            }
            is ResolvedActionTreeNode.Submenu -> {
                add(VisibleTreeRow(node.id.value, node.title, depth, node.enabled))
                node.children.forEach { visit(it, depth + 1) }
            }
            is ResolvedActionTreeNode.Separator ->
                add(VisibleTreeRow(node.id.value, "Separator", depth, null))
            is ResolvedActionTreeNode.Header ->
                add(VisibleTreeRow(node.id.value, node.title, depth, null))
        }
    }
    nodes.forEach { visit(it, 0) }
}

@Composable
private fun TreeContent(snapshot: ActionTreeSnapshot) {
    val renderedNodes = remember(snapshot) { visibleTreeRows(snapshot.nodes) }
    LazyColumn(Modifier.heightIn(max = 560.dp).padding(12.dp)) {
        item { Section("Resolved snapshot") }
        item { ValueRow("Tree", snapshot.treeId.value) }
        item { ValueRow("Tree revision", snapshot.treeRevision.toString()) }
        item { ValueRow("Context revision", snapshot.contextRevision.value.toString()) }
        item { ValueRow("Registry version", snapshot.registryVersion.toString()) }
        item { ValueRow("Visible roots", snapshot.nodes.size.toString()) }
        item { Section("Rendered ActionTreeSnapshot nodes") }
        if (renderedNodes.isEmpty()) item { ValueRow("Rendered nodes", "None") }
        items(renderedNodes, key = { it.id }) { node ->
            ValueRow(
                "  ".repeat(node.depth) + node.label,
                when (node.enabled) {
                    true -> "Enabled"
                    false -> "Disabled"
                    null -> "—"
                },
            )
        }
        item { Section("Source-node visibility / Disabled diagnostics") }
        if (snapshot.diagnostics.isEmpty()) {
            item { ValueRow("Diagnostics", "Not captured; enable captureDiagnostics on ComposeActionHost") }
        }
        items(snapshot.diagnostics, key = { it.nodeId.value }) { node ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "  ".repeat(node.depth) + (node.title ?: node.actionId?.value ?: node.nodeId.value),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AssistChip(
                        onClick = {},
                        label = { Text(if (!node.visible) "Hidden" else if (node.enabled == false) "Disabled" else "Visible") },
                    )
                }
                node.reasons.forEach { reason ->
                    Text(
                        reason.code.name + ": " + reason.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        item { Section("Evaluation failures") }
        if (snapshot.failures.isEmpty()) item { ValueRow("Failures", "None") }
        items(snapshot.failures, key = { it.actionId.value }) {
            ValueRow(it.actionId.value, it.message)
        }
        item { Section("Dynamic group failures") }
        if (snapshot.dynamicFailures.isEmpty()) item { ValueRow("Dynamic groups", "None") }
        items(snapshot.dynamicFailures, key = { it.nodeId.value }) {
            ValueRow(it.nodeId.value, it.message)
        }
    }
}

@Composable
private fun TasksContent(tasks: List<ActionTaskSnapshot>) {
    val ordered = tasks.sortedByDescending { it.createdAt }
    val chartTasks = ordered.take(40)
    val now = java.time.Instant.now()
    val earliest = chartTasks.minOfOrNull { it.createdAt } ?: now
    val latest = chartTasks.maxOfOrNull { it.completedAt ?: now } ?: now
    val totalMillis = maxOf(1L, Duration.between(earliest, latest).toMillis())
    val queuedColor = MaterialTheme.colorScheme.tertiary
    val runningColor = MaterialTheme.colorScheme.primary
    LazyColumn(Modifier.heightIn(max = 560.dp).padding(12.dp)) {
        item { Section("Task queue") }
        item { ValueRow("Queued", ordered.count { it.status == ActionTaskStatus.QUEUED }.toString()) }
        item { ValueRow("Running", ordered.count { it.status == ActionTaskStatus.RUNNING }.toString()) }
        item { ValueRow("Retained", ordered.size.toString()) }
        item { Section("Execution waterfall · last 40 tasks") }
        if (chartTasks.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(queuedColor))
                        Text("Queue wait", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(runningColor))
                        Text("Execution", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            item {
                Canvas(Modifier.fillMaxWidth().height((chartTasks.size * 18).dp)) {
                    val rowHeight = size.height / chartTasks.size
                    val scale = size.width / totalMillis.toFloat()
                    chartTasks.forEachIndexed { index, task ->
                        val top = index * rowHeight + rowHeight * 0.2f
                        val barHeight = rowHeight * 0.62f
                        val startMillis = Duration.between(earliest, task.createdAt).toMillis().coerceAtLeast(0L)
                        val queueEnd = task.startedAt ?: if (task.status == ActionTaskStatus.QUEUED) now else task.createdAt
                        val queueEndMillis = Duration.between(earliest, queueEnd).toMillis().coerceAtLeast(startMillis)
                        val queueWidth = (queueEndMillis - startMillis) * scale
                        if (queueWidth > 0f) {
                            drawRect(
                                color = queuedColor,
                                topLeft = Offset(startMillis * scale, top),
                                size = Size(queueWidth, barHeight),
                            )
                        }
                        task.startedAt?.let { started ->
                            val runEnd = task.completedAt ?: now
                            val runStartMillis = Duration.between(earliest, started).toMillis().coerceAtLeast(0L)
                            val runEndMillis = Duration.between(earliest, runEnd).toMillis().coerceAtLeast(runStartMillis)
                            val runWidth = (runEndMillis - runStartMillis) * scale
                            if (runWidth > 0f) {
                                drawRect(
                                    color = runningColor,
                                    topLeft = Offset(runStartMillis * scale, top),
                                    size = Size(runWidth, barHeight),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (ordered.isEmpty()) item { ValueRow("Tasks", "No retained tasks") }
        items(ordered, key = { it.taskId.value }) { task ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(task.actionId.value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Text(task.status.name, style = MaterialTheme.typography.labelSmall)
                }
                Text("Task " + task.taskId.value + " · Owner " + task.ownerId, style = MaterialTheme.typography.bodySmall)
                val queueWait = task.startedAt?.let { Duration.between(task.createdAt, it).toMillis() }
                val execution = if (task.startedAt != null && task.completedAt != null) {
                    Duration.between(task.startedAt, task.completedAt).toMillis()
                } else null
                ValueRow("Queue wait", queueWait?.let { it.toString() + " ms" } ?: if (task.status == ActionTaskStatus.QUEUED) "waiting" else "—")
                ValueRow("Execution", execution?.let { it.toString() + " ms" } ?: if (task.status == ActionTaskStatus.RUNNING) "running" else "—")
                task.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                task.progressText?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun EventsContent(events: List<ActionExecutionEvent>) {
    LazyColumn(Modifier.heightIn(max = 560.dp).padding(12.dp)) {
        item { ValueRow("Retained events", events.size.toString()) }
        if (events.isEmpty()) item { ValueRow("Events", "Waiting for dispatcher events") }
        items(events.asReversed()) { event ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(event.javaClass.simpleName, style = MaterialTheme.typography.labelLarge)
                Text(
                    event.actionId.value + " · task " + event.taskId.value + " · " + event.occurredAt,
                    style = MaterialTheme.typography.bodySmall,
                )
                when (event) {
                    is ActionExecutionEvent.Rejected ->
                        Text(event.reason, color = MaterialTheme.colorScheme.error)
                    is ActionExecutionEvent.Joined ->
                        Text("Joined existing task " + event.existingTaskId.value)
                    is ActionExecutionEvent.Dropped ->
                        Text("Dropped by concurrency policy; existing task " + event.existingTaskId.value)
                    is ActionExecutionEvent.Replaced ->
                        Text("Replaced tasks: " + event.replacedTaskIds.joinToString { it.value })
                    else -> Unit
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        Modifier.padding(top = 12.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, Modifier.weight(0.38f), style = MaterialTheme.typography.bodySmall)
        Text(value, Modifier.weight(0.62f), style = MaterialTheme.typography.bodySmall)
    }
}
