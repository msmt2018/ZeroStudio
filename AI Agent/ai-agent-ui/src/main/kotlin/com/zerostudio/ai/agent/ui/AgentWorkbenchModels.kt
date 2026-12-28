package com.zerostudio.ai.agent.ui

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

/**
 * Immutable state contract for the embedded Agent panel.
 *
 * Provider credentials, workspace access, tool permissions, and runtime instances are
 * intentionally absent. The host maps Agent API events into this presentation model.
 */
data class AgentWorkbenchUiState(
    val activeFileLabel: String? = null,
    val cursorLine: Int? = null,
    val worktreeLabel: String? = null,
    val modelSubtitle: String = "No model selected",
    val messages: List<AgentWorkbenchMessage> = emptyList(),
    val draft: String = "",
    val mode: AgentWorkbenchMode = AgentWorkbenchMode.AGENT,
    val thinkingDepth: AgentThinkingDepth = AgentThinkingDepth.HIGH,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val errorMessage: String? = null,
) {
    val canSend: Boolean
        get() = draft.isNotBlank() && !isSending && !isLoading
}
