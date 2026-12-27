package com.zerostudio.ai.chat.runtime

import com.zerostudio.ai.chat.context.ChatContextBudget
import com.zerostudio.ai.chat.context.ChatContextItem
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ChatGenerationOptions(
    val temperature: Double? = null,
    val topP: Double? = null,
    val maxOutputTokens: Long? = null,
    val stopSequences: List<String> = emptyList(),
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(temperature == null || temperature in 0.0..2.0)
        require(topP == null || topP in 0.0..1.0)
        require(maxOutputTokens == null || maxOutputTokens > 0)
    }
}

data class ChatModelRequest(
    val conversationId: ConversationId,
    val providerId: String,
    val modelId: String,
    val systemPrompt: String?,
    val messages: List<ChatMessage>,
    val context: List<ChatModelContext>,
    val options: ChatGenerationOptions,
    val tools: List<ChatToolDefinition> = emptyList(),
    val toolChoice: ChatToolChoice = ChatToolChoice.AUTO
) {
    init {
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(tools.size <= 128) { "A chat request cannot advertise more than 128 tools" }
        require(tools.map { it.name.toProviderToolName() }.distinct().size == tools.size) {
            "Tool names collide after provider-safe normalization"
        }
        require(toolChoice != ChatToolChoice.REQUIRED || tools.isNotEmpty()) {
            "Required tool choice needs at least one advertised tool"
        }
    }
}

/** Provider-neutral declaration. The schema is sent to the model, never executed by Chat Runtime. */
@Serializable
data class ChatToolDefinition(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val strict: Boolean = false
) {
    init {
        require(name.isNotBlank() && name.length <= 256) {
            "Tool name must contain 1-256 characters"
        }
        require(description.length <= 8_192) { "Tool description is too long" }
        require(inputSchema["type"]?.toString()?.trim('"') == "object") {
            "Tool input schema root must declare type=object"
        }
    }
}

/**
 * Maps stable Agent tool IDs to the conservative function-name alphabet accepted by
 * mainstream provider APIs. Request construction rejects collisions after normalization.
 */
private fun String.toProviderToolName(): String {
    val normalized = replace(Regex("[^A-Za-z0-9_-]"), "_")
        .take(64)
        .let { value ->
            if (value.firstOrNull()?.let { it.isLetter() || it == '_' } == true) value
            else "tool_$value"
        }
    require(normalized.isNotBlank()) { "Tool name cannot be normalized for provider APIs" }
    return normalized
}

fun ChatModelRequest.providerToolName(name: String): String {
    val normalized = name.toProviderToolName()
    val matches = tools.filter { it.name.toProviderToolName() == normalized }
    require(matches.size <= 1) { "Multiple Agent tools map to provider function name '$normalized'" }
    return normalized
}

fun ChatModelRequest.agentToolName(providerName: String): String =
    tools.singleOrNull { it.name.toProviderToolName() == providerName }?.name ?: providerName

@Serializable
enum class ChatToolChoice {
    NONE,
    AUTO,
    REQUIRED
}

data class ChatModelContext(
    val id: String,
    val content: String,
    val sourceKind: String,
    val trust: String,
    val sourceId: String,
    val revision: String?,
    val contentSha256: String
)

sealed interface ChatModelEvent {
    data class TextDelta(val text: String) : ChatModelEvent
    data class ReasoningDelta(val text: String, val redacted: Boolean = false) : ChatModelEvent
    data class ToolCall(
        val callId: String,
        val name: String,
        val arguments: JsonObject,
        val providerCallId: String? = null
    ) : ChatModelEvent
    data class ToolResult(
        val callId: String,
        val name: String,
        val content: String,
        val isError: Boolean = false
    ) : ChatModelEvent
    data class Usage(
        val inputTokens: Long,
        val outputTokens: Long,
        val totalTokens: Long = inputTokens + outputTokens,
        val cachedInputTokens: Long? = null,
        val reasoningTokens: Long? = null
    ) : ChatModelEvent
    data class Completed(val finishReason: String? = null) : ChatModelEvent
    data class Failed(
        val code: String,
        val message: String,
        val retryable: Boolean = false,
        val httpStatus: Int? = null,
        val requestId: String? = null
    ) : ChatModelEvent
}

/** Provider adapters implement this SPI and preserve protocol-specific semantics before emitting events. */
fun interface ChatModelGateway {
    fun generate(request: ChatModelRequest): Flow<ChatModelEvent>
}

@Serializable
data class ChatGenerationFailure(
    val code: String,
    val message: String,
    val retryable: Boolean,
    val httpStatus: Int? = null,
    val requestId: String? = null
)

sealed interface ChatGenerationOutcome {
    val assistantMessageId: String

    data class Succeeded(
        override val assistantMessageId: String,
        val finishReason: String?,
        val inputTokens: Long?,
        val outputTokens: Long?
    ) : ChatGenerationOutcome

    data class Failed(
        override val assistantMessageId: String,
        val failure: ChatGenerationFailure
    ) : ChatGenerationOutcome

    data class Cancelled(override val assistantMessageId: String) : ChatGenerationOutcome
}

data class StartChatGeneration(
    val conversationId: ConversationId,
    val providerId: String,
    val modelId: String,
    val systemPrompt: String? = null,
    val contextItems: List<ChatContextItem> = emptyList(),
    val contextBudget: ChatContextBudget,
    val options: ChatGenerationOptions = ChatGenerationOptions(),
    val nowEpochMillis: Long,
    val assistantMessageId: String? = null
) {
    init {
        require(providerId.isNotBlank() && modelId.isNotBlank())
        require(nowEpochMillis >= 0)
        require(assistantMessageId == null || assistantMessageId.isNotBlank())
    }
}


/** Combines the trusted system instruction with already-sanitized, provenance-delimited context. */
fun ChatModelRequest.systemPromptWithContext(): String? {
    val contextBlock = context.joinToString("\n\n") { it.content }.takeIf(String::isNotBlank)
    return listOfNotNull(systemPrompt?.takeIf(String::isNotBlank), contextBlock)
        .joinToString("\n\n")
        .takeIf(String::isNotBlank)
}
