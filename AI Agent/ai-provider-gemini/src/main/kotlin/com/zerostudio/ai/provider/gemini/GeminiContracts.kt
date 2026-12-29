package com.zerostudio.ai.provider.gemini

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Native Gemini Developer API request.
 *
 * Content parts are intentionally represented by JsonElement so callers can use the
 * complete Gemini Part union (text, inlineData, fileData, functionCall, functionResponse,
 * executableCode, codeExecutionResult, videoMetadata and future additions) without
 * translating them into an OpenAI message schema.
 */
data class GeminiGenerateContentRequest(
    val model: String,
    val contents: JsonArray,
    val systemInstruction: JsonObject? = null,
    val generationConfig: JsonObject? = null,
    val safetySettings: JsonArray? = null,
    val tools: JsonArray? = null,
    val toolConfig: JsonObject? = null,
    val cachedContent: String? = null,
    val labels: JsonObject? = null,
    val customBody: JsonObject = JsonObject(emptyMap())
) {
    init {
        require(model.isNotBlank())
        require(!model.contains('/')) { "Model must be a model ID, not a resource path" }
        require(contents.isNotEmpty())
        require(cachedContent == null || cachedContent.isNotBlank())
    }
}

data class GeminiUsageMetadata(
    val promptTokenCount: Long? = null,
    val candidatesTokenCount: Long? = null,
    val totalTokenCount: Long? = null,
    val cachedContentTokenCount: Long? = null,
    val thoughtsTokenCount: Long? = null,
    val toolUsePromptTokenCount: Long? = null,
    val raw: JsonObject
)

data class GeminiFunctionCall(
    val name: String,
    val args: JsonElement?,
    val thoughtSignature: String? = null,
    val raw: JsonObject
)

data class GeminiCandidate(
    val index: Int,
    val role: String?,
    val parts: List<JsonElement>,
    val text: String,
    val functionCalls: List<GeminiFunctionCall>,
    val finishReason: String?,
    val finishMessage: String?,
    val safetyRatings: JsonArray?,
    val raw: JsonObject
)

data class GeminiGenerateContentResult(
    val candidates: List<GeminiCandidate>,
    val promptFeedback: JsonObject?,
    val usage: GeminiUsageMetadata?,
    val modelVersion: String?,
    val responseId: String?,
    val raw: JsonObject
)

sealed interface GeminiStreamEvent {
    data class CandidateChunk(val candidate: GeminiCandidate) : GeminiStreamEvent
    data class TextDelta(val candidateIndex: Int, val text: String) : GeminiStreamEvent
    data class FunctionCall(val candidateIndex: Int, val call: GeminiFunctionCall) : GeminiStreamEvent
    data class Usage(val metadata: GeminiUsageMetadata) : GeminiStreamEvent
    data class ProviderEvent(val data: String) : GeminiStreamEvent
    data class Completed(val result: GeminiGenerateContentResult) : GeminiStreamEvent
}
