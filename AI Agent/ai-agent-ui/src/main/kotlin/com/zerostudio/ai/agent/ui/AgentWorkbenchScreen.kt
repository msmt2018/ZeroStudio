package com.zerostudio.ai.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import com.zerostudio.ai.agent.api.AgentRunStatus

/**
 * Embedded Agent chat panel. Navigation between IDE tool windows remains the host IDE's
 * responsibility; this component intentionally contains no drawer or tab navigation.
 */
@Composable
fun AgentWorkbenchScreen(
    state: AgentWorkbenchUiState,
    onDraftChange: (String) -> Unit,
    onModeChange: (AgentWorkbenchMode) -> Unit,
    onThinkingDepthChange: (AgentThinkingDepth) -> Unit,
    onSend: () -> Unit,
    onCollapseEditor: () -> Unit,
    onApprovalDecision: ((approvalId: String, approved: Boolean, invocationDigest: String) -> Unit)? = null,
    onPauseRun: (() -> Unit)? = null,
    onResumeRun: (() -> Unit)? = null,
    onCancelRun: (() -> Unit)? = null,
    onReloadSnapshot: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        HostContextBar(state = state, onCollapseEditor = onCollapseEditor)
        PanelHeader(subtitle = state.modelSubtitle)

        when {
            (state.isLoading || state.isSending) && state.messages.isEmpty() && state.plan.isEmpty() -> LoadingState(modifier = Modifier.weight(1f))
            state.errorMessage != null && state.messages.isEmpty() && state.plan.isEmpty() -> ErrorState(
                message = state.errorMessage,
                modifier = Modifier.weight(1f),
            )
            state.messages.isEmpty() && state.plan.isEmpty() && state.pendingApprovals.isEmpty() && state.toolActivities.isEmpty() -> EmptyState(modifier = Modifier.weight(1f))
            else -> LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(AgentWorkbenchDimensions.contentPadding),
                verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.itemSpacing),
            ) {
                if (state.hasSequenceGap || state.runStatus != null) {
                    item(key = "agent-run-status") {
                        RunStatusPanel(
                            state = state,
                            onReloadSnapshot = onReloadSnapshot,
                            onPauseRun = onPauseRun,
                            onResumeRun = onResumeRun,
                            onCancelRun = onCancelRun,
                        )
                    }
                }
                if (state.plan.isNotEmpty()) {
                    item(key = "agent-plan") { PlanPanel(steps = state.plan) }
                }
                if (state.pendingApprovals.isNotEmpty()) {
                    item(key = "agent-approvals") {
                        ApprovalPanel(
                            approvals = state.pendingApprovals,
                            onApprovalDecision = onApprovalDecision,
                        )
                    }
                }
                if (state.toolActivities.isNotEmpty()) {
                    item(key = "agent-tool-activity") { ToolActivityPanel(activities = state.toolActivities) }
                }
                items(state.messages, key = { it.id }) { message ->
                    MessageItem(message = message)
                }
                if (state.isLoading || state.isSending) {
                    item(key = "agent-streaming-indicator") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(AgentWorkbenchDimensions.space16),
                                strokeWidth = AgentWorkbenchDimensions.space2,
                            )
                            Spacer(Modifier.width(AgentWorkbenchDimensions.space8))
                            Text(
                                text = "Agent is working",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                state.errorMessage?.let { messageText ->
                    item(key = "agent-inline-error") {
                        ErrorBanner(message = messageText)
                    }
                }
            }
        }

        Composer(
            state = state,
            onDraftChange = onDraftChange,
            onModeChange = onModeChange,
            onThinkingDepthChange = onThinkingDepthChange,
            onSend = onSend,
        )
    }
}

@Composable
private fun HostContextBar(
    state: AgentWorkbenchUiState,
    onCollapseEditor: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .height(AgentWorkbenchDimensions.hostContextBarHeight),
        tonalElevation = AgentWorkbenchDimensions.zero,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AgentWorkbenchDimensions.contentPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fileLabel = state.activeFileLabel ?: "No active file"
            val lineLabel = state.cursorLine?.let { " :$it" }.orEmpty()
            val worktreeLabel = state.worktreeLabel?.let { " · $it" }.orEmpty()
            Text(
                text = fileLabel + lineLabel + worktreeLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            TextButton(
                onClick = onCollapseEditor,
                contentPadding = PaddingValues(horizontal = AgentWorkbenchDimensions.space8, vertical = AgentWorkbenchDimensions.zero),
            ) {
                Text("v Editor", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun PanelHeader(subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(AgentWorkbenchDimensions.panelHeaderHeight)
            .padding(horizontal = AgentWorkbenchDimensions.contentPadding),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "AI Chat",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun LoadingState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AgentWorkbenchDimensions.contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(AgentWorkbenchDimensions.itemSpacing))
        Text(
            text = "Loading Agent session",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AgentWorkbenchDimensions.contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Start a task",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(AgentWorkbenchDimensions.space4))
        Text(
            text = "Describe the change or question for your Agent.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorState(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AgentWorkbenchDimensions.contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Agent unavailable",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(AgentWorkbenchDimensions.space4))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(AgentWorkbenchDimensions.compactCorner),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(AgentWorkbenchDimensions.contentPadding),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun MessageItem(message: AgentWorkbenchMessage) {
    when (message) {
        is AgentWorkbenchMessage.User -> Card(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(AgentWorkbenchDimensions.standardCorner),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(AgentWorkbenchDimensions.contentPadding)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (message.contextReferences.isNotEmpty()) {
                    Spacer(Modifier.height(AgentWorkbenchDimensions.itemSpacing))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space6),
                    ) {
                        message.contextReferences.take(4).forEach { reference ->
                            AssistChip(
                                onClick = {},
                                label = { Text(reference, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }

        is AgentWorkbenchMessage.Assistant -> Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AgentWorkbenchDimensions.standardCorner),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Column(Modifier.padding(AgentWorkbenchDimensions.contentPadding)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message.modelLabel ?: "Agent",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    message.metadataLabel?.let {
                        Spacer(Modifier.width(AgentWorkbenchDimensions.space8))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(AgentWorkbenchDimensions.itemSpacing))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}


@Composable
private fun RunStatusPanel(
    state: AgentWorkbenchUiState,
    onReloadSnapshot: (() -> Unit)?,
    onPauseRun: (() -> Unit)?,
    onResumeRun: (() -> Unit)?,
    onCancelRun: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AgentWorkbenchDimensions.contentPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.hasSequenceGap) "Run history needs refresh"
                    else "Run · ${state.runStatus?.name?.lowercase()?.replace('_', ' ') ?: "starting"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.hasSequenceGap) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = state.errorMessage ?: "Event #${state.lastEventSequence}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.hasSequenceGap && onReloadSnapshot != null) {
                TextButton(onClick = onReloadSnapshot) {
                    Text("Reload")
                }
            } else if (!state.hasSequenceGap && state.runStatus != null && !state.runStatus.isTerminal) {
                if (state.runStatus == AgentRunStatus.PAUSED) {
                    if (onResumeRun != null) TextButton(onClick = onResumeRun) { Text("Resume") }
                } else {
                    if (onPauseRun != null) TextButton(onClick = onPauseRun) { Text("Pause") }
                }
                if (onCancelRun != null) TextButton(onClick = onCancelRun) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun PlanPanel(steps: List<com.zerostudio.ai.agent.api.AgentPlanStep>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(AgentWorkbenchDimensions.contentPadding),
            verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space8),
        ) {
            Text("Execution plan · ${steps.size}", style = MaterialTheme.typography.labelLarge)
            steps.forEachIndexed { index, step ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "${index + 1}.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(AgentWorkbenchDimensions.space8))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(step.title, style = MaterialTheme.typography.bodyMedium)
                        if (step.description.isNotBlank()) {
                            Text(
                                step.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        step.status.name.lowercase().replace('_', ' '),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovalPanel(
    approvals: List<AgentWorkbenchApproval>,
    onApprovalDecision: ((approvalId: String, approved: Boolean, invocationDigest: String) -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space8)) {
        Text("Approval required · ${approvals.size}", style = MaterialTheme.typography.labelLarge)
        approvals.forEach { approval ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(
                    modifier = Modifier.padding(AgentWorkbenchDimensions.contentPadding),
                    verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space8),
                ) {
                    Text(approval.summary, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Approval digest: " + approval.invocationDigest,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        approval.toolId,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onApprovalDecision != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space8)) {
                            TextButton(onClick = { onApprovalDecision(approval.approvalId, false, approval.invocationDigest) }) {
                                Text("Deny")
                            }
                            Button(onClick = { onApprovalDecision(approval.approvalId, true, approval.invocationDigest) }) {
                                Text("Approve")
                            }
                        }
                    } else {
                        Text(
                            "Approval is waiting for the IDE host handler.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolActivityPanel(activities: List<AgentWorkbenchToolActivity>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(AgentWorkbenchDimensions.contentPadding),
            verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space8),
        ) {
            Text("Tool activity", style = MaterialTheme.typography.labelLarge)
            activities.takeLast(5).forEach { activity ->
                Column(verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            activity.toolId,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                        Text(
                            activity.phase.name.lowercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = when (activity.phase) {
                                AgentWorkbenchToolPhase.FAILED -> MaterialTheme.colorScheme.error
                                AgentWorkbenchToolPhase.SUCCEEDED -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    activity.outputSummary?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Composer(
    state: AgentWorkbenchUiState,
    onDraftChange: (String) -> Unit,
    onModeChange: (AgentWorkbenchMode) -> Unit,
    onThinkingDepthChange: (AgentThinkingDepth) -> Unit,
    onSend: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = AgentWorkbenchDimensions.raisedElevation,
    ) {
        Column(
            modifier = Modifier.padding(AgentWorkbenchDimensions.contentPadding),
            verticalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.itemSpacing),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space6),
            ) {
                listOf("@Files", "@Past Chats", "@Linter", "@Docs", "@Git").forEach { reference ->
                    AssistChip(
                        onClick = { onDraftChange(state.draft + " " + reference + " ") },
                        label = { Text(reference, maxLines = 1) },
                    )
                }
            }
            OutlinedTextField(
                value = state.draft,
                onValueChange = onDraftChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text("Ask Agent... @file, @linter, /multitask, /automate")
                },
                minLines = 1,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (state.canSend) onSend() }),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AgentWorkbenchDimensions.space6),
            ) {
                ModePicker(selected = state.mode, onSelected = onModeChange)
                ThinkingPicker(
                    selected = state.thinkingDepth,
                    onSelected = onThinkingDepthChange,
                )
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onSend,
                    enabled = state.canSend,
                    contentPadding = PaddingValues(horizontal = AgentWorkbenchDimensions.space14, vertical = AgentWorkbenchDimensions.space8),
                ) {
                    Text("Send")
                }
            }
        }
    }
}

@Composable
private fun ModePicker(
    selected: AgentWorkbenchMode,
    onSelected: (AgentWorkbenchMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = true }) {
            Text(selected.label, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AgentWorkbenchMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    onClick = {
                        expanded = false
                        onSelected(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun ThinkingPicker(
    selected: AgentThinkingDepth,
    onSelected: (AgentThinkingDepth) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = true }) {
            Text(
                selected.label,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = FontFamily.Monospace,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AgentThinkingDepth.entries.forEach { depth ->
                DropdownMenuItem(
                    text = { Text(depth.label) },
                    onClick = {
                        expanded = false
                        onSelected(depth)
                    },
                )
            }
        }
    }
}
