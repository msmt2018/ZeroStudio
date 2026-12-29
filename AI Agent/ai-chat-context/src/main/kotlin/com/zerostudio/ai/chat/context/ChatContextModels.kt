package com.zerostudio.ai.chat.context

import kotlinx.serialization.Serializable

@Serializable
enum class ContextSourceKind {
    USER_INPUT, CONVERSATION, WORKSPACE_FILE, SYMBOL, DIAGNOSTIC, BUILD_OUTPUT,
    TERMINAL_OUTPUT, GIT_CHANGE, MEMORY, SKILL, TOOL_OBSERVATION, DOCUMENTATION
}

@Serializable
enum class ContextTrust {
    TRUSTED_APPLICATION, USER_AUTHORED, PROJECT_CONTENT, EXTERNAL_CONTENT, TOOL_OUTPUT, UNKNOWN
}

@Serializable
enum class ContextSensitivity { PUBLIC, WORKSPACE, PRIVATE, SECRET }

@Serializable
enum class ContextPriority { CRITICAL, HIGH, NORMAL, LOW }

@Serializable
data class ContextProvenance(
    val sourceKind: ContextSourceKind,
    val sourceId: String,
    val revision: String? = null,
    val capturedAtEpochMillis: Long,
    val trust: ContextTrust,
    val sensitivity: ContextSensitivity = ContextSensitivity.WORKSPACE
) {
    init {
        require(sourceId.isNotBlank())
        require(capturedAtEpochMillis >= 0)
        require(revision == null || revision.isNotBlank())
    }
}

@Serializable
data class ChatContextItem(
    val id: String,
    val content: String,
    val provenance: ContextProvenance,
    val priority: ContextPriority = ContextPriority.NORMAL,
    val estimatedTokens: Int? = null,
    val allowTruncation: Boolean = true,
    val providerSharingApproved: Boolean = false,
    val selectionOrder: Int? = null,
) {
    init {
        require(id.isNotBlank())
        require(content.isNotBlank())
        require(estimatedTokens == null || estimatedTokens >= 0)
    }
}

@Serializable
data class ChatContextBudget(
    val modelContextTokens: Int,
    val reservedOutputTokens: Int,
    val systemPromptTokens: Int = 0,
    val conversationTokens: Int = 0,
    val safetyMarginTokens: Int = 256,
    val maxItems: Int = 256
) {
    init {
        require(modelContextTokens > 0)
        require(reservedOutputTokens >= 0 && systemPromptTokens >= 0 && conversationTokens >= 0)
        require(safetyMarginTokens >= 0 && maxItems in 1..4096)
        require(reservedOutputTokens + systemPromptTokens + conversationTokens + safetyMarginTokens <= modelContextTokens)
    }

    val availableContextTokens: Int
        get() = modelContextTokens - reservedOutputTokens - systemPromptTokens - conversationTokens - safetyMarginTokens
}

@Serializable
data class SelectedContextItem(
    val id: String,
    val content: String,
    val provenance: ContextProvenance,
    val estimatedTokens: Int,
    val wasTruncated: Boolean,
    val contentSha256: String
)

@Serializable
data class ChatContextResult(
    val items: List<SelectedContextItem>,
    val estimatedTokens: Int,
    val omittedItemIds: List<String>,
    val truncatedItemIds: List<String>,
    val warnings: List<String>
)
