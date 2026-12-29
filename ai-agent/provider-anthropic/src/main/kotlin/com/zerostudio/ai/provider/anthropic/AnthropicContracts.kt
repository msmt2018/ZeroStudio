package com.zerostudio.ai.provider.anthropic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class AnthropicMessagesRequest(
    val model: String,
    val messages: JsonArray,
    val maxTokens: Long,
    val system: JsonElement? = null,
    val metadata: JsonObject? = null,
    val stopSequences: List<String> = emptyList(),
    val temperature: Double? = null,
    val topK: Int? = null,
    val topP: Double? = null,
    val tools: JsonArray? = null,
    val toolChoice: JsonObject? = null,
    val thinking: JsonObject? = null,
    val stream: Boolean = false,
    val customBody: JsonObject = JsonObject(emptyMap())
) {
    init {
        require(model.isNotBlank())
        require(messages.isNotEmpty())
        require(maxTokens > 0)
        require(temperature == null || temperature.isFinite())
        require(topP == null || topP.isFinite())
        require(topK == null || topK > 0)
        require(stopSequences.none(String::isBlank))
    }
}

data class AnthropicUsage(
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheCreationInputTokens: Long? = null,
    val cacheReadInputTokens: Long? = null
)

data class AnthropicContentBlock(
    val index: Int,
    val type: String,
    val text: String? = null,
    val thinking: String? = null,
    val signature: String? = null,
    val id: String? = null,
    val name: String? = null,
    val input: JsonElement? = null,
    val raw: JsonObject
)

data class AnthropicMessagesResult(
    val id: String?,
    val model: String?,
    val role: String?,
    val content: List<AnthropicContentBlock>,
    val stopReason: String?,
    val stopSequence: String?,
    val usage: AnthropicUsage?,
    val raw: JsonObject
)

sealed interface AnthropicMessagesEvent {
    data class MessageStarted(val id: String?, val model: String?, val usage: AnthropicUsage?) : AnthropicMessagesEvent
    data class ContentBlockStarted(val index: Int, val block: AnthropicContentBlock) : AnthropicMessagesEvent
    data class TextDelta(val index: Int, val text: String) : AnthropicMessagesEvent
    data class ThinkingDelta(val index: Int, val thinking: String) : AnthropicMessagesEvent
    data class SignatureDelta(val index: Int, val signature: String) : AnthropicMessagesEvent
    data class InputJsonDelta(val index: Int, val partialJson: String) : AnthropicMessagesEvent
    data class ContentBlockStopped(val index: Int) : AnthropicMessagesEvent
    data class MessageDelta(
        val stopReason: String?,
        val stopSequence: String?,
        val usage: AnthropicUsage?
    ) : AnthropicMessagesEvent
    data class MessageStopped(val result: AnthropicMessagesResult?) : AnthropicMessagesEvent
    data class ProviderEvent(val event: String?, val data: String) : AnthropicMessagesEvent
}
