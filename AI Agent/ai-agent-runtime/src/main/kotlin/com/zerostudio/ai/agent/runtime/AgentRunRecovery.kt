package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentToolId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Versioned, runtime-owned checkpoint data. [conversationState] is a JSON object whose schema
 * is identified by [conversationStateSchema]; it must contain only fully committed model-turn
 * history, never partial provider-stream data.
 */
@Serializable
data class AgentRunRecoveryCheckpoint(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val runId: AgentRunId,
    val request: AgentRunRequest,
    val checkpointVersion: Long,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val deadlineEpochMillis: Long,
    val completedSteps: Int,
    val completedToolCalls: Int,
    val modelTurnIndex: Int,
    val conversationStateSchema: String,
    val conversationState: JsonObject,
    val safePoint: AgentRecoverySafePoint,
) {
    init {
        require(schemaVersion == CURRENT_SCHEMA_VERSION)
        require(checkpointVersion > 0)
        require(createdAtEpochMillis > 0)
        require(updatedAtEpochMillis >= createdAtEpochMillis)
        require(deadlineEpochMillis > createdAtEpochMillis)
        require(completedSteps >= 0)
        require(completedToolCalls >= 0)
        require(modelTurnIndex >= 0)
        require(conversationStateSchema.isNotBlank())
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

@Serializable
enum class AgentRecoverySafePoint {
    MODEL_TURN_COMMITTED,
    TOOL_BATCH_PENDING,
    TOOL_RESULT_COMMITTED,
}

@Serializable
enum class AgentToolInvocationRecoveryState {
    PREPARED,
    STARTED,
    COMPLETED,
    FAILED,
    UNKNOWN_AFTER_CRASH,
}

@Serializable
data class AgentToolInvocationRecoveryRecord(
    val runId: AgentRunId,
    val invocationId: String,
    val toolId: AgentToolId,
    val toolDescriptorVersion: String,
    val state: AgentToolInvocationRecoveryState,
    val arguments: JsonObject,
    val idempotencyKey: String? = null,
    val result: JsonObject? = null,
    val updatedAtEpochMillis: Long,
) {
    init {
        require(invocationId.isNotBlank())
        require(toolDescriptorVersion.isNotBlank())
        require(updatedAtEpochMillis > 0)
        require(state != AgentToolInvocationRecoveryState.COMPLETED || result != null)
    }
}

enum class AgentRunRecoveryDisposition {
    RESUMABLE,
    BLOCKED_UNKNOWN_TOOL_OUTCOME,
    BLOCKED_TOOL_VERSION_MISMATCH,
    BLOCKED_INVALID_CHECKPOINT,
    BLOCKED_EXPIRED_DEADLINE,
}

data class AgentRunRecoveryAssessment(
    val disposition: AgentRunRecoveryDisposition,
    val reason: String,
    val unresolvedInvocationIds: List<String> = emptyList(),
)

/**
 * Conservative recovery policy. It never replays an invocation whose side-effect outcome
 * cannot be proven. A PREPARED invocation has not crossed the execution boundary; STARTED
 * without a durable result is ambiguous and requires reconciliation.
 */
object AgentRunRecoveryPolicy {
    fun assess(
        checkpoint: AgentRunRecoveryCheckpoint,
        invocations: List<AgentToolInvocationRecoveryRecord>,
        installedToolVersions: Map<AgentToolId, String>,
        nowEpochMillis: Long,
    ): AgentRunRecoveryAssessment {
        if (checkpoint.schemaVersion != AgentRunRecoveryCheckpoint.CURRENT_SCHEMA_VERSION) {
            return blocked(
                AgentRunRecoveryDisposition.BLOCKED_INVALID_CHECKPOINT,
                "Checkpoint schema version is not supported"
            )
        }
        if (nowEpochMillis >= checkpoint.deadlineEpochMillis) {
            return blocked(
                AgentRunRecoveryDisposition.BLOCKED_EXPIRED_DEADLINE,
                "The original Agent run deadline has expired"
            )
        }
        if (invocations.any { it.runId != checkpoint.runId }) {
            return blocked(
                AgentRunRecoveryDisposition.BLOCKED_INVALID_CHECKPOINT,
                "Invocation ledger contains a record for a different run"
            )
        }

        val unknown = invocations.filter {
            it.state == AgentToolInvocationRecoveryState.STARTED ||
                it.state == AgentToolInvocationRecoveryState.UNKNOWN_AFTER_CRASH
        }
        if (unknown.isNotEmpty()) {
            return AgentRunRecoveryAssessment(
                disposition = AgentRunRecoveryDisposition.BLOCKED_UNKNOWN_TOOL_OUTCOME,
                reason = "At least one tool may have performed a side effect before the process stopped",
                unresolvedInvocationIds = unknown.map { it.invocationId }
            )
        }

        val mismatched = invocations.filter { record ->
            val installedVersion = installedToolVersions[record.toolId]
            installedVersion == null || installedVersion != record.toolDescriptorVersion
        }
        if (mismatched.isNotEmpty()) {
            return AgentRunRecoveryAssessment(
                disposition = AgentRunRecoveryDisposition.BLOCKED_TOOL_VERSION_MISMATCH,
                reason = "A tool used by this run is missing or has a different descriptor version",
                unresolvedInvocationIds = mismatched.map { it.invocationId }
            )
        }

        return AgentRunRecoveryAssessment(
            disposition = AgentRunRecoveryDisposition.RESUMABLE,
            reason = "Checkpoint and completed invocation ledger are compatible; pending approvals must be requested again"
        )
    }

    private fun blocked(
        disposition: AgentRunRecoveryDisposition,
        reason: String,
    ) = AgentRunRecoveryAssessment(disposition, reason)
}
