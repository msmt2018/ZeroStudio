package com.zerostudio.ai.agent.ui

import com.zerostudio.ai.agent.api.AgentEvent
import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import com.zerostudio.ai.agent.api.AgentRunStatus
import com.zerostudio.ai.agent.api.AgentStepStatus

/**
 * Deterministic projection from the persisted Agent event stream into Workbench UI state.
 *
 * The reducer is pure: callers own collection, persistence, and retry. Sequence gaps fail
 * closed so the UI cannot silently present an incomplete tool/approval history as authoritative.
 */
object AgentWorkbenchEventReducer {

    fun fromSnapshot(snapshot: AgentRunSnapshot): AgentWorkbenchUiState =
        AgentWorkbenchUiState(
            activeRunId = snapshot.runId,
            lastEventSequence = snapshot.sequence,
            runStatus = snapshot.status,
            plan = snapshot.plan,
            isLoading = snapshot.status == AgentRunStatus.CONTEXT_LOADING,
            isSending = !snapshot.status.isTerminal,
            errorMessage = snapshot.failure?.message,
        )

    /**
     * Starts a full durable event replay for a run. AgentRunStore.observe() guarantees ascending
     * complete history followed by live events, so replay begins at sequence zero rather than
     * skipping historical assistant/tool events using the latest snapshot sequence.
     */
    fun replayFromSnapshot(
        snapshot: AgentRunSnapshot,
        current: AgentWorkbenchUiState,
    ): AgentWorkbenchUiState {
        val runKey = snapshot.runId.value
        val retainedMessages = current.messages.filterNot { message ->
            message.id == "assistant-$runKey" ||
                message.id.startsWith("context-$runKey-") ||
                message.id.startsWith("warning-$runKey-") ||
                message.id.startsWith("run-summary-$runKey-")
        }
        return current.copy(
            activeRunId = snapshot.runId,
            lastEventSequence = 0,
            runStatus = null,
            plan = emptyList(),
            pendingApprovals = emptyList(),
            toolActivities = emptyList(),
            inputTokens = null,
            outputTokens = null,
            totalTokens = null,
            estimatedCostMicros = null,
            messages = retainedMessages,
            isLoading = true,
            isSending = true,
            hasSequenceGap = false,
            errorMessage = null,
        )
    }

    fun reduce(
        state: AgentWorkbenchUiState,
        envelope: AgentEventEnvelope,
    ): AgentWorkbenchUiState {
        val activeRunId = state.activeRunId
        if (activeRunId != null && activeRunId != envelope.runId) return state
        if (activeRunId == envelope.runId && envelope.sequence <= state.lastEventSequence) return state

        if (activeRunId != null && envelope.sequence != state.lastEventSequence + 1L) {
            return state.copy(
                hasSequenceGap = true,
                isSending = false,
                errorMessage = "Agent event stream is incomplete. Reload the run snapshot before continuing.",
            )
        }

        if (state.hasSequenceGap) return state

        val base = state.copy(
            activeRunId = envelope.runId,
            lastEventSequence = envelope.sequence,
        )

        return when (val event = envelope.event) {
            is AgentEvent.RunStatusChanged -> base.copy(
                runStatus = event.current,
                isLoading = event.current == AgentRunStatus.CREATED ||
                    event.current == AgentRunStatus.CONTEXT_LOADING ||
                    event.current == AgentRunStatus.PLANNING,
                // RunFinished follows the terminal status event and carries the final summary.
                // Keep the composer locked until that final envelope has been projected.
                isSending = true,
                errorMessage = if (event.current == AgentRunStatus.FAILED) {
                    event.reason ?: base.errorMessage ?: "Agent run failed"
                } else {
                    null
                },
            )

            is AgentEvent.PlanUpdated -> base.copy(plan = event.steps)

            is AgentEvent.StepStatusChanged -> base.copy(
                plan = base.plan.map { step ->
                    if (step.id == event.stepId) {
                        step.copy(status = event.status)
                    } else {
                        step
                    }
                },
            )

            is AgentEvent.AssistantDelta -> appendAssistantDelta(base, event.text)

            is AgentEvent.ToolCallRequested -> base.copy(
                toolActivities = base.toolActivities.upsertTool(
                    AgentWorkbenchToolActivity(
                        invocationId = event.invocationId.value,
                        toolId = event.toolId.value,
                        phase = AgentWorkbenchToolPhase.REQUESTED,
                    ),
                ),
            )

            is AgentEvent.ApprovalRequested -> base.copy(
                pendingApprovals = base.pendingApprovals.filterNot {
                    it.approvalId == event.approvalId
                } + AgentWorkbenchApproval(
                    approvalId = event.approvalId,
                    invocationId = event.invocationId.value,
                    toolId = event.toolId.value,
                    summary = event.summary,
                    expiresAtEpochMillis = event.expiresAtEpochMillis,
                    invocationDigest = event.invocationDigest,
                ),
                plan = base.plan.map { step ->
                    if (step.status == AgentStepStatus.RUNNING) {
                        step.copy(status = AgentStepStatus.AWAITING_APPROVAL)
                    } else {
                        step
                    }
                },
            )

            is AgentEvent.ToolCallStarted -> base.copy(
                pendingApprovals = base.pendingApprovals.filterNot {
                    it.invocationId == event.invocationId.value
                },
                toolActivities = base.toolActivities.upsertTool(
                    AgentWorkbenchToolActivity(
                        invocationId = event.invocationId.value,
                        toolId = event.toolId.value,
                        phase = AgentWorkbenchToolPhase.RUNNING,
                    ),
                ),
            )

            is AgentEvent.ToolCallCompleted -> base.copy(
                pendingApprovals = base.pendingApprovals.filterNot {
                    it.invocationId == event.invocationId.value
                },
                toolActivities = base.toolActivities.upsertTool(
                    AgentWorkbenchToolActivity(
                        invocationId = event.invocationId.value,
                        toolId = base.toolActivities.firstOrNull {
                            it.invocationId == event.invocationId.value
                        }?.toolId.orEmpty(),
                        phase = if (event.result.isError) {
                            AgentWorkbenchToolPhase.FAILED
                        } else {
                            AgentWorkbenchToolPhase.SUCCEEDED
                        },
                        outputSummary = event.result.content.take(MAX_TOOL_SUMMARY_CHARS),
                    ),
                ),
            )

            is AgentEvent.ContextSnapshotCreated -> base.copy(
                messages = base.messages.appendMetadata(
                    id = "context-${envelope.runId.value}-${event.snapshotId}",
                    text = "Context prepared · ${event.itemCount} items · ~${event.estimatedTokens} tokens",
                ),
            )

            is AgentEvent.UsageUpdated -> base.copy(
                inputTokens = event.inputTokens,
                outputTokens = event.outputTokens,
                totalTokens = event.totalTokens,
                estimatedCostMicros = event.estimatedCostMicros,
            )

            is AgentEvent.Warning -> base.copy(
                messages = base.messages.appendMetadata(
                    id = "warning-${envelope.runId.value}-${envelope.sequence}",
                    text = "${event.code}: ${event.message}",
                ),
            )

            is AgentEvent.RunFinished -> base.copy(
                runStatus = event.status,
                isLoading = false,
                isSending = false,
                errorMessage = if (event.status == AgentRunStatus.FAILED) {
                    event.summary ?: base.errorMessage ?: "Agent run failed"
                } else {
                    null
                },
                messages = event.summary
                    ?.takeIf(String::isNotBlank)
                    ?.let { summary ->
                        base.messages.appendMetadata(
                            id = "run-summary-${envelope.runId.value}-${envelope.sequence}",
                            text = summary,
                        )
                    } ?: base.messages,
            )
        }
    }

    private fun appendAssistantDelta(
        state: AgentWorkbenchUiState,
        delta: String,
    ): AgentWorkbenchUiState {
        if (delta.isEmpty()) return state
        val messageId = "assistant-${state.activeRunId?.value ?: "run"}"
        val messages = state.messages.toMutableList()
        val existingIndex = messages.indexOfLast {
            it is AgentWorkbenchMessage.Assistant && it.id == messageId
        }
        if (existingIndex >= 0) {
            val existing = messages[existingIndex] as AgentWorkbenchMessage.Assistant
            messages[existingIndex] = existing.copy(text = existing.text + delta)
        } else {
            messages += AgentWorkbenchMessage.Assistant(id = messageId, text = delta)
        }
        return state.copy(messages = messages)
    }

    private fun List<AgentWorkbenchToolActivity>.upsertTool(
        activity: AgentWorkbenchToolActivity,
    ): List<AgentWorkbenchToolActivity> {
        val index = indexOfFirst { it.invocationId == activity.invocationId }
        return if (index < 0) {
            this + activity
        } else {
            toMutableList().also { it[index] = activity }
        }
    }

    private fun List<AgentWorkbenchMessage>.appendMetadata(
        id: String,
        text: String,
    ): List<AgentWorkbenchMessage> = this + AgentWorkbenchMessage.Assistant(
        id = id,
        text = text,
        modelLabel = "Agent",
        metadataLabel = "Activity",
    )

    private const val MAX_TOOL_SUMMARY_CHARS = 2_000
}
