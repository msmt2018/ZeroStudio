package com.zerostudio.ai.provider.openai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class OpenAiResponsesRequest(
    val model: String,
    val input: JsonArray,
    val instructions: String? = null,
    val maxOutputTokens: Long? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
    val tools: JsonArray? = null,
    val toolChoice: kotlinx.serialization.json.JsonElement? = null,
    val reasoning: JsonObject? = null,
    val include: List<String> = emptyList(),
    val metadata: JsonObject? = null,
    val stream: Boolean = false,
    val store: Boolean = false,
    val customBody: JsonObject = JsonObject(emptyMap())
) {
    init {
        require(model.isNotBlank())
        require(input.isNotEmpty())
        require(maxOutputTokens == null || maxOutputTokens > 0)
        require(temperature == null || temperature.isFinite())
        require(topP == null || topP.isFinite())
    }
}

data class OpenAiResponseFunctionCall(
    val id: String?,
    val callId: String,
    val name: String,
    val arguments: String
)

data class OpenAiResponsesUsage(
    val inputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val cachedInputTokens: Long? = null,
    val reasoningTokens: Long? = null
)

data class OpenAiResponsesResult(
    val id: String?,
    val model: String?,
    val status: String?,
    val outputText: String,
    val reasoningSummary: String?,
    val functionCalls: List<OpenAiResponseFunctionCall>,
    val usage: OpenAiResponsesUsage?,
    val raw: JsonObject
)

sealed interface OpenAiResponsesEvent {
    data class TextDelta(val itemId: String?, val outputIndex: Int?, val text: String) : OpenAiResponsesEvent
    data class ReasoningDelta(val itemId: String?, val summaryIndex: Int?, val text: String) : OpenAiResponsesEvent
    data class FunctionCallStarted(
        val itemId: String?,
        val outputIndex: Int?,
        val callId: String?,
        val name: String?
    ) : OpenAiResponsesEvent
    data class FunctionArgumentsDelta(val itemId: String?, val outputIndex: Int?, val delta: String) : OpenAiResponsesEvent
    data class FunctionCallCompleted(val call: OpenAiResponseFunctionCall) : OpenAiResponsesEvent
    data class Lifecycle(val event: String, val responseId: String?, val status: String?) : OpenAiResponsesEvent
    data class Completed(val result: OpenAiResponsesResult?) : OpenAiResponsesEvent
    data class ProviderEvent(val event: String?, val data: String) : OpenAiResponsesEvent
}
