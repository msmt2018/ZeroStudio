package com.zerostudio.ai.chat.provider.vertex

import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.chat.runtime.ChatToolChoice
import com.zerostudio.ai.chat.runtime.providerToolName
import com.zerostudio.ai.chat.runtime.agentToolName
import com.zerostudio.ai.chat.runtime.ChatModelRequest
import com.zerostudio.ai.chat.runtime.systemPromptWithContext
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.gemini.GeminiGenerateContentRequest
import com.zerostudio.ai.provider.vertex.VertexAiGeminiProvider
import com.zerostudio.ai.provider.vertex.VertexAiProviderException
import com.zerostudio.ai.provider.gemini.GeminiStreamEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Bridges the Google Cloud Vertex AI publisher-model GenerateContent protocol into
 * the provider-neutral chat runtime. It intentionally does not use the Gemini
 * Developer API provider or its endpoint/authentication implementation.
 */
class VertexGeminiChatModelGateway(
    private val profile: ProviderProfile,
    private val provider: VertexAiGeminiProvider
) : ChatModelGateway {

    init {
        require(profile.protocol == ProviderProtocol.VERTEX_AI_GEMINI) {
            "Vertex AI chat gateway requires the VERTEX_AI_GEMINI protocol"
        }
        require(provider.protocol == ProviderProtocol.VERTEX_AI_GEMINI) {
            "Vertex provider adapter protocol does not match the profile"
        }
    }

    override fun generate(request: ChatModelRequest): Flow<ChatModelEvent> = channelFlow {
        require(request.providerId == profile.id.value) {
            "Chat request provider does not match configured Vertex AI profile"
        }
        require(profile.enabled) { "Vertex AI provider is disabled" }

        try {
            val thoughtFragments = ArrayDeque<String>()
            provider.stream(profile, toGenerateContentRequest(request)) { event ->
                when (event) {
                    is GeminiStreamEvent.CandidateChunk -> {
                        if (event.candidate.index == PRIMARY_CANDIDATE_INDEX) {
                            event.candidate.parts.forEach { part ->
                                val value = part as? JsonObject ?: return@forEach
                                if (value.booleanValue("thought") == true) {
                                    value.stringValue("text")?.takeIf(String::isNotEmpty)?.let {
                                        thoughtFragments.addLast(it)
                                        send(ChatModelEvent.ReasoningDelta(it))
                                    }
                                }
                            }
                        }
                    }
                    is GeminiStreamEvent.TextDelta -> {
                        if (event.candidateIndex == PRIMARY_CANDIDATE_INDEX) {
                            if (thoughtFragments.firstOrNull() == event.text) {
                                thoughtFragments.removeFirst()
                            } else {
                                send(ChatModelEvent.TextDelta(event.text))
                            }
                        }
                    }
                    is GeminiStreamEvent.FunctionCall -> Unit
                    is GeminiStreamEvent.Usage -> Unit
                    is GeminiStreamEvent.ProviderEvent -> Unit
                    is GeminiStreamEvent.Completed -> emitCompleted(request, event)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: VertexAiProviderException) {
            send(failure.toChatFailure())
        } catch (failure: Exception) {
            send(
                ChatModelEvent.Failed(
                    code = "VERTEX_ADAPTER_ERROR",
                    message = failure.message ?: "Vertex AI chat adapter failed",
                    retryable = false
                )
            )
        }
    }

    private suspend fun ProducerScope<ChatModelEvent>.emitCompleted(
        request: ChatModelRequest,
        event: GeminiStreamEvent.Completed,
    ) {
        val candidate = event.result.candidates.firstOrNull {
            it.index == PRIMARY_CANDIDATE_INDEX
        }
        val promptBlockReason = event.result.promptFeedback?.stringValue("blockReason")
        if (candidate == null || candidate.finishReason.isNullOrBlank()) {
            if (!promptBlockReason.isNullOrBlank()) {
                event.result.usage?.let { usage ->
                    send(
                        ChatModelEvent.Usage(
                            inputTokens = usage.promptTokenCount ?: 0L,
                            outputTokens = usage.candidatesTokenCount ?: 0L,
                            totalTokens = usage.totalTokenCount
                                ?: ((usage.promptTokenCount ?: 0L) + (usage.candidatesTokenCount ?: 0L)),
                            cachedInputTokens = usage.cachedContentTokenCount,
                            reasoningTokens = usage.thoughtsTokenCount
                        )
                    )
                }
                send(ChatModelEvent.Completed("content_filter"))
            } else {
                send(
                    ChatModelEvent.Failed(
                        code = "VERTEX_INCOMPLETE_STREAM",
                        message = "Vertex AI stream completed without a finishReason for the primary candidate",
                        retryable = true
                    )
                )
            }
            return
        }

        candidate.functionCalls.forEachIndexed { index, call ->
            val arguments = call.args as? JsonObject
                ?: throw IllegalStateException(
                    "Vertex functionCall '${call.name}' did not contain a JSON object"
                )
            val callId = "vertex-${candidate.index}-$index"
            send(
                ChatModelEvent.ToolCall(
                    callId = callId,
                    name = request.agentToolName(call.name),
                    arguments = arguments,
                    providerCallId = callId
                )
            )
        }
        event.result.usage?.let { usage ->
            send(
                ChatModelEvent.Usage(
                    inputTokens = usage.promptTokenCount ?: 0L,
                    outputTokens = usage.candidatesTokenCount ?: 0L,
                    totalTokens = usage.totalTokenCount
                        ?: ((usage.promptTokenCount ?: 0L) + (usage.candidatesTokenCount ?: 0L)),
                    cachedInputTokens = usage.cachedContentTokenCount,
                    reasoningTokens = usage.thoughtsTokenCount
                )
            )
        }
        send(ChatModelEvent.Completed(candidate.finishReason.toChatFinishReason()))
    }

    private fun toGenerateContentRequest(request: ChatModelRequest): GeminiGenerateContentRequest {
        val systemInstructions = buildList {
            request.systemPromptWithContext()?.takeIf(String::isNotBlank)?.let(::add)
            request.messages.filter {
                it.role == ChatMessageRole.SYSTEM || it.role == ChatMessageRole.DEVELOPER
            }.forEach { message ->
                message.parts.filterIsInstance<ChatMessagePart.Text>()
                    .map(ChatMessagePart.Text::text)
                    .filter(String::isNotBlank)
                    .forEach(::add)
            }
        }
        val contents = toVertexContents(request)
        require(contents.isNotEmpty()) {
            "Vertex AI GenerateContent requires at least one user or model content"
        }
        val generationConfig = buildJsonObject {
            request.options.temperature?.let { put("temperature", it) }
            request.options.topP?.let { put("topP", it) }
            request.options.maxOutputTokens?.let { put("maxOutputTokens", it) }
            if (request.options.stopSequences.isNotEmpty()) {
                put("stopSequences", buildJsonArray {
                    request.options.stopSequences.forEach { add(JsonPrimitive(it)) }
                })
            }
        }
        return GeminiGenerateContentRequest(
            model = request.modelId,
            contents = contents,
            systemInstruction = systemInstructions.joinToString("\n\n")
                .takeIf(String::isNotBlank)
                ?.let { instruction ->
                    buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", instruction) })
                        })
                    }
                },
            generationConfig = generationConfig.takeIf { it.isNotEmpty() },
            tools = request.geminiTools(),
            toolConfig = request.geminiToolConfig()
        )
    }

    private fun ChatModelRequest.geminiTools(): JsonArray? =
        if (tools.isEmpty() || toolChoice == ChatToolChoice.NONE) null else buildJsonArray {
            add(buildJsonObject {
                put("functionDeclarations", buildJsonArray {
                    tools.forEach { definition ->
                        add(buildJsonObject {
                            put("name", providerToolName(definition.name))
                            put("description", definition.description)
                            put("parameters", definition.inputSchema)
                        })
                    }
                })
            })
        }

    private fun ChatModelRequest.geminiToolConfig(): JsonObject? =
        if (tools.isEmpty() || toolChoice == ChatToolChoice.NONE) null else buildJsonObject {
            put("functionCallingConfig", buildJsonObject {
                put("mode", if (toolChoice == ChatToolChoice.REQUIRED) "ANY" else "AUTO")
            })
        }

    private fun toVertexContents(request: ChatModelRequest): JsonArray = buildJsonArray {
        val messages = request.messages
        messages.forEach { message ->
            when (message.role) {
                ChatMessageRole.SYSTEM, ChatMessageRole.DEVELOPER -> Unit
                ChatMessageRole.USER -> {
                    requireNoUnresolvedAttachments(message)
                    val parts = buildJsonArray {
                        message.parts.filterIsInstance<ChatMessagePart.Text>().forEach { text ->
                            if (text.text.isNotEmpty()) add(buildJsonObject { put("text", text.text) })
                        }
                        message.parts.filterIsInstance<ChatMessagePart.ToolResult>().forEach { result ->
                            add(functionResponsePart(request.providerToolName(result.name), result.content, result.isError))
                        }
                    }
                    if (parts.isNotEmpty()) add(content("user", parts))
                }
                ChatMessageRole.ASSISTANT -> {
                    requireNoUnresolvedAttachments(message)
                    val parts = buildJsonArray {
                        message.parts.filterIsInstance<ChatMessagePart.Text>().forEach { text ->
                            if (text.text.isNotEmpty()) add(buildJsonObject { put("text", text.text) })
                        }
                        message.parts.filterIsInstance<ChatMessagePart.ToolCall>().forEach { call ->
                            add(buildJsonObject {
                                put("functionCall", buildJsonObject {
                                    put("name", request.providerToolName(call.name))
                                    put("args", call.arguments)
                                })
                            })
                        }
                    }
                    if (parts.isNotEmpty()) add(content("model", parts))
                }
                ChatMessageRole.TOOL -> {
                    val results = message.parts.filterIsInstance<ChatMessagePart.ToolResult>()
                    if (results.isNotEmpty()) {
                        add(content("user", buildJsonArray {
                            results.forEach { add(functionResponsePart(request.providerToolName(it.name), it.content, it.isError)) }
                        }))
                    }
                }
            }
        }
    }

    private fun functionResponsePart(name: String, result: String, isError: Boolean) =
        buildJsonObject {
            put("functionResponse", buildJsonObject {
                put("name", name)
                put("response", buildJsonObject {
                    put("content", result)
                    put("isError", isError)
                })
            })
        }

    private fun content(role: String, parts: JsonArray) = buildJsonObject {
        put("role", role)
        put("parts", parts)
    }

    private fun requireNoUnresolvedAttachments(message: ChatMessage) {
        require(message.parts.none {
            it is ChatMessagePart.ImageReference || it is ChatMessagePart.FileReference
        }) {
            "Vertex AI chat bridge requires attachment resolution before sending image or file parts"
        }
    }

    private fun VertexAiProviderException.toChatFailure(): ChatModelEvent.Failed {
        val status = statusCode
        val providerStatus = googleStatus
        val incomplete = status == null &&
            message.contains("without an explicit candidate finishReason")
        return ChatModelEvent.Failed(
            code = when {
                incomplete -> "VERTEX_INCOMPLETE_STREAM"
                !providerStatus.isNullOrBlank() -> providerStatus
                status != null -> "HTTP_$status"
                else -> "VERTEX_PROVIDER_ERROR"
            },
            message = message,
            retryable = status == 408 || status == 409 || status == 429 ||
                (status ?: 0) >= 500 || incomplete,
            httpStatus = status,
            requestId = requestId
        )
    }

    private fun String?.toChatFinishReason(): String = when (this) {
        "STOP" -> "stop"
        "MAX_TOKENS" -> "length"
        "SAFETY", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> "content_filter"
        "RECITATION" -> "recitation"
        "OTHER", null -> "unknown"
        else -> this.lowercase()
    }

    private fun JsonObject.stringValue(key: String): String? =
        this[key]?.let { runCatching { it.toString().removeSurrounding("\"") }.getOrNull() }

    private fun JsonObject.booleanValue(key: String): Boolean? =
        this[key]?.let { runCatching { it.toString().toBooleanStrict() }.getOrNull() }

    companion object {
        private const val PRIMARY_CANDIDATE_INDEX = 0
    }
}
