package com.zerostudio.ai.provider.openai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Serializable
data class OpenAiChatRequest(
    val model: String,
    val messages: JsonArray,
    val temperature: Double? = null,
    val topP: Double? = null,
    val maxOutputTokens: Long? = null,
    val tokenLimitField: String = "max_completion_tokens",
    val reasoningEffort: String? = null,
    val tools: JsonArray? = null,
    val toolChoice: kotlinx.serialization.json.JsonElement? = null,
    val responseFormat: JsonObject? = null,
    val stream: Boolean = false,
    val includeUsage: Boolean = true,
    val customBody: JsonObject = JsonObject(emptyMap())
) {
    init {
        require(model.isNotBlank())
        require(messages.isNotEmpty())
        require(temperature == null || temperature.isFinite())
        require(topP == null || topP.isFinite())
        require(maxOutputTokens == null || maxOutputTokens > 0)
        require(tokenLimitField.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")))
        require(reasoningEffort == null || reasoningEffort.isNotBlank())
    }
}

data class OpenAiToolCall(
    val id: String,
    val name: String,
    val arguments: String
)

data class OpenAiTokenUsage(
    val promptTokens: Long,
    val completionTokens: Long,
    val totalTokens: Long,
    val cachedPromptTokens: Long? = null,
    val reasoningTokens: Long? = null
)

data class OpenAiChatCompletion(
    val id: String?,
    val model: String?,
    val content: String,
    val reasoning: String?,
    val finishReason: String?,
    val toolCalls: List<OpenAiToolCall>,
    val usage: OpenAiTokenUsage?,
    val raw: JsonObject
)

sealed interface OpenAiStreamEvent {
    data class TextDelta(val text: String) : OpenAiStreamEvent
    data class ReasoningDelta(val text: String) : OpenAiStreamEvent
    data class ToolCallDelta(
        val index: Int,
        val id: String?,
        val name: String?,
        val arguments: String?
    ) : OpenAiStreamEvent
    data class Finished(val reason: String?, val usage: OpenAiTokenUsage?) : OpenAiStreamEvent
    data class ProviderEvent(val event: String?, val data: String) : OpenAiStreamEvent
    data object Completed : OpenAiStreamEvent
}
