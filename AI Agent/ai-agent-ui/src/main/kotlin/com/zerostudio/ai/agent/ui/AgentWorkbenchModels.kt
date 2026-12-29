package com.zerostudio.ai.agent.ui

import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunStatus
import com.zerostudio.ai.agent.api.AgentStepStatus

/**
 * Presentation-only mode selection. Runtime policy must still be enforced by the host and
 * AgentPermissionGate; selecting a mode here never grants tool capabilities.
 */
enum class AgentWorkbenchMode(val label: String) {
    AGENT("Agent"),
    PLAN("Plan"),
    ASK("Ask"),
    DEBUG("Debug"),
}

enum class AgentThinkingDepth(val label: String, val tokenBudget: Int) {
    OFF("Off · 0", 0),
    LOW("Low · 2k", 2_000),
    MEDIUM("Med · 4k", 4_000),
    HIGH("High · 8k", 8_000),
}

sealed interface AgentWorkbenchMessage {
    val id: String

    data class User(
        override val id: String,
        val text: String,
        val contextReferences: List<String> = emptyList(),
    ) : AgentWorkbenchMessage

    data class Assistant(
        override val id: String,
        val text: String,
        val modelLabel: String? = null,
        val metadataLabel: String? = null,
    ) : AgentWorkbenchMessage
}

data class AgentWorkbenchApproval(
    val approvalId: String,
    val invocationId: String,
    val toolId: String,
    val summary: String,
    val expiresAtEpochMillis: Long,
    val invocationDigest: String = "",
)

enum class AgentWorkbenchToolPhase {
    REQUESTED,
    RUNNING,
    SUCCEEDED,
    FAILED,
}

data class AgentWorkbenchToolActivity(
    val invocationId: String,
    val toolId: String,
    val phase: AgentWorkbenchToolPhase,
    val outputSummary: String? = null,
)

/**
 * Immutable presentation state. It deliberately contains no provider credentials, runtime
 * instances, workspace services, or permission grants.
 */
data class AgentWorkbenchUiState(
    val activeFileLabel: String? = null,
    val cursorLine: Int? = null,
    val worktreeLabel: String? = null,
    val modelSubtitle: String = "No model selected",
    val activeRunId: AgentRunId? = null,
    val lastEventSequence: Long = 0,
    val runStatus: AgentRunStatus? = null,
    val plan: List<AgentPlanStep> = emptyList(),
    val pendingApprovals: List<AgentWorkbenchApproval> = emptyList(),
    val toolActivities: List<AgentWorkbenchToolActivity> = emptyList(),
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val totalTokens: Long? = null,
    val estimatedCostMicros: Long? = null,
    val messages: List<AgentWorkbenchMessage> = emptyList(),
    val draft: String = "",
    val mode: AgentWorkbenchMode = AgentWorkbenchMode.AGENT,
    val thinkingDepth: AgentThinkingDepth = AgentThinkingDepth.HIGH,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val hasSequenceGap: Boolean = false,
    val errorMessage: String? = null,
) {
    val canSend: Boolean
        get() = draft.isNotBlank() && !isSending && !isLoading && !hasSequenceGap
}
