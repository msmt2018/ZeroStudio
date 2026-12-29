package com.zerostudio.ai.agent.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class AgentEventEnvelope(
    val runId: AgentRunId,
    val sequence: Long,
    val occurredAtEpochMillis: Long,
    val event: AgentEvent,
) {
    init {
        require(sequence > 0)
        require(occurredAtEpochMillis > 0)
    }
}

@Serializable
sealed interface AgentEvent {
    @Serializable
    @SerialName("run_status_changed")
    data class RunStatusChanged(
        val previous: AgentRunStatus?,
        val current: AgentRunStatus,
        val reason: String? = null,
    ) : AgentEvent

    @Serializable
    @SerialName("plan_updated")
    data class PlanUpdated(val steps: List<AgentPlanStep>) : AgentEvent

    @Serializable
    @SerialName("step_status_changed")
    data class StepStatusChanged(
        val stepId: AgentStepId,
        val status: AgentStepStatus,
        val message: String? = null,
    ) : AgentEvent

    @Serializable
    @SerialName("assistant_delta")
    data class AssistantDelta(val text: String) : AgentEvent

    @Serializable
    @SerialName("tool_call_requested")
    data class ToolCallRequested(
        val invocationId: AgentInvocationId,
        val toolId: AgentToolId,
        val arguments: JsonObject,
    ) : AgentEvent

    @Serializable
    @SerialName("approval_requested")
    data class ApprovalRequested(
        val approvalId: String,
        val invocationId: AgentInvocationId,
        val toolId: AgentToolId,
        val summary: String,
        val expiresAtEpochMillis: Long,
        val invocationDigest: String = "",
    ) : AgentEvent

    @Serializable
    @SerialName("tool_call_started")
    data class ToolCallStarted(
        val invocationId: AgentInvocationId,
        val toolId: AgentToolId,
    ) : AgentEvent

    @Serializable
    @SerialName("tool_call_completed")
    data class ToolCallCompleted(
        val invocationId: AgentInvocationId,
        val result: AgentToolResult,
    ) : AgentEvent

    @Serializable
    @SerialName("context_snapshot_created")
    data class ContextSnapshotCreated(
        val snapshotId: String,
        val itemCount: Int,
        val estimatedTokens: Int,
    ) : AgentEvent

    @Serializable
    @SerialName("usage_updated")
    data class UsageUpdated(
        val inputTokens: Long?,
        val outputTokens: Long?,
        val totalTokens: Long?,
        val estimatedCostMicros: Long? = null,
    ) : AgentEvent

    @Serializable
    @SerialName("run_warning")
    data class Warning(val code: String, val message: String) : AgentEvent

    @Serializable
    @SerialName("run_finished")
    data class RunFinished(
        val status: AgentRunStatus,
        val summary: String?,
    ) : AgentEvent
}
