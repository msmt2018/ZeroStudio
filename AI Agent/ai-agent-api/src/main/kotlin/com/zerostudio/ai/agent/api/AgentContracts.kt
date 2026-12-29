package com.zerostudio.ai.agent.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@JvmInline
@Serializable
value class AgentId(val value: String)

@JvmInline
@Serializable
value class AgentRunId(val value: String)

@JvmInline
@Serializable
value class AgentStepId(val value: String)

@JvmInline
@Serializable
value class AgentToolId(val value: String)

@JvmInline
@Serializable
value class AgentInvocationId(val value: String)

@Serializable
data class AgentRunRequest(
    val goal: String,
    val workspaceId: String,
    val agentId: AgentId,
    val modelId: String,
    val providerId: String,
    val permissionProfileId: String,
    val maxSteps: Int = 32,
    val maxToolCalls: Int = 64,
    val maxDurationMillis: Long = 30 * 60 * 1_000L,
    val metadata: JsonObject = JsonObject(emptyMap()),
) {
    init {
        require(goal.isNotBlank()) { "Agent goal must not be blank" }
        require(workspaceId.isNotBlank()) { "Workspace ID must not be blank" }
        require(modelId.isNotBlank()) { "Model ID must not be blank" }
        require(providerId.isNotBlank()) { "Provider ID must not be blank" }
        require(permissionProfileId.isNotBlank()) { "Permission profile ID must not be blank" }
        require(maxSteps in 1..256) { "maxSteps must be between 1 and 256" }
        require(maxToolCalls in 1..1_024) { "maxToolCalls must be between 1 and 1024" }
        require(maxDurationMillis in 1_000L..24 * 60 * 60 * 1_000L) {
            "maxDurationMillis must be between one second and 24 hours"
        }
    }
}

@Serializable
enum class AgentRunStatus {
    CREATED,
    CONTEXT_LOADING,
    PLANNING,
    AWAITING_APPROVAL,
    EXECUTING,
    OBSERVING,
    EVALUATING,
    PAUSED,
    CANCELLING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    LIMIT_REACHED;

    val isTerminal: Boolean
        get() = this == SUCCEEDED || this == FAILED || this == CANCELLED || this == LIMIT_REACHED
}

@Serializable
enum class AgentStepStatus {
    PENDING,
    READY,
    RUNNING,
    AWAITING_APPROVAL,
    SUCCEEDED,
    FAILED,
    SKIPPED,
    CANCELLED
}

@Serializable
data class AgentPlanStep(
    val id: AgentStepId,
    val title: String,
    val description: String,
    val dependsOn: List<AgentStepId> = emptyList(),
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val requiredCapabilities: Set<String> = emptySet(),
) {
    init {
        require(title.isNotBlank())
        require(id !in dependsOn)
    }
}

@Serializable
data class AgentRunSnapshot(
    val runId: AgentRunId,
    val agentId: AgentId,
    val workspaceId: String,
    val status: AgentRunStatus,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val sequence: Long,
    val currentStepId: AgentStepId? = null,
    val plan: List<AgentPlanStep> = emptyList(),
    val completedToolCalls: Int = 0,
    val failure: AgentFailure? = null,
) {
    init {
        require(sequence >= 0)
        require(completedToolCalls >= 0)
        require(updatedAtEpochMillis >= createdAtEpochMillis)
    }
}

@Serializable
data class AgentFailure(
    val code: String,
    val message: String,
    val retryable: Boolean,
    val causeType: String? = null,
)

@Serializable
data class AgentRunOptions(
    val allowParallelReadOnlyTools: Boolean = true,
    val persistIntermediateEvents: Boolean = true,
    val retainTerminalOutput: Boolean = true,
)
