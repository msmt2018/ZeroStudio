package com.zerostudio.ai.chat.provider.anthropic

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
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesEvent
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesProvider
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesProviderException
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesRequest
import com.zerostudio.ai.provider.anthropic.AnthropicMessagesResult
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Bridges the native Anthropic Messages protocol into the provider-neutral chat runtime.
 *
 * Anthropic system instructions remain in the top-level system field. Tool execution is
 * deliberately outside this bridge and belongs to Agent Runtime.
 */
class AnthropicChatModelGateway(
    private val profile: ProviderProfile,
    private val provider: AnthropicMessagesProvider
) : ChatModelGateway {

    init {
        require(profile.protocol == ProviderProtocol.ANTHROPIC_MESSAGES) {
            "Anthropic chat gateway requires the Anthropic Messages protocol"
        }
        require(provider.protocol == ProviderProtocol.ANTHROPIC_MESSAGES) {
            "Anthropic provider adapter protocol does not match the profile"
        }
    }

    override fun generate(request: ChatModelRequest): Flow<ChatModelEvent> = channelFlow {
        require(request.providerId == profile.id.value) {
            "Chat request provider does not match configured Anthropic profile"
        }
        require(profile.enabled) { "Anthropic provider is disabled" }
        try {
            val nativeRequest = toMessagesRequest(request)
            val toolCalls = linkedMapOf<Int, MutableToolCall>()
            provider.stream(profile, nativeRequest) { event ->
                when (event) {
                    is AnthropicMessagesEvent.MessageStarted -> Unit
                    is AnthropicMessagesEvent.ContentBlockStarted -> {
                        if (event.block.type == "tool_use") {
                            val state = toolCalls.getOrPut(event.index) { MutableToolCall() }
                            state.id = event.block.id
                            state.name = event.block.name
                            event.block.input?.let { state.input = it }
                        }
                    }
                    is AnthropicMessagesEvent.TextDelta -> send(ChatModelEvent.TextDelta(event.text))
                    is AnthropicMessagesEvent.ThinkingDelta ->
                        send(ChatModelEvent.ReasoningDelta(event.thinking))
                    is AnthropicMessagesEvent.SignatureDelta -> Unit
                    is AnthropicMessagesEvent.InputJsonDelta -> {
                        toolCalls.getOrPut(event.index) { MutableToolCall() }
                            .partialJson.append(event.partialJson)
                    }
                    is AnthropicMessagesEvent.ContentBlockStopped -> Unit
                    is AnthropicMessagesEvent.MessageDelta -> Unit
                    is AnthropicMessagesEvent.ProviderEvent -> Unit
                    is AnthropicMessagesEvent.MessageStopped -> {
                        val result = event.result
                        if (result == null) {
                            send(
                                ChatModelEvent.Failed(
                                    code = "ANTHROPIC_INCOMPLETE_STREAM",
                                    message = "Anthropic stream ended without an explicit message_stop event",
                                    retryable = true
                                )
                            )
                        } else {
                            emitResult(result, toolCalls, request)
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: AnthropicMessagesProviderException) {
            send(failure.toChatFailure())
        } catch (failure: Exception) {
            send(
                ChatModelEvent.Failed(
                    code = "ANTHROPIC_ADAPTER_ERROR",
                    message = failure.message ?: "Anthropic chat adapter failed",
                    retryable = false
                )
            )
        }
    }

    private fun toMessagesRequest(request: ChatModelRequest): AnthropicMessagesRequest {
        val systemParts = buildList {
            request.systemPromptWithContext()?.takeIf(String::isNotBlank)?.let { add(it) }
            request.messages
                .filter { it.role == ChatMessageRole.SYSTEM || it.role == ChatMessageRole.DEVELOPER }
                .mapNotNull { message ->
                    message.parts.filterIsInstance<ChatMessagePart.Text>()
                        .joinToString("") { it.text }
                        .takeIf(String::isNotBlank)
                }
                .forEach { add(it) }
        }
        val system = systemParts.joinToString("\n\n").takeIf(String::isNotBlank)
        val messages = toAnthropicMessages(request)
        require(messages.isNotEmpty()) { "Anthropic Messages requires at least one user or assistant message" }
        return AnthropicMessagesRequest(
            model = request.modelId,
            messages = messages,
            maxTokens = request.options.maxOutputTokens ?: DEFAULT_MAX_OUTPUT_TOKENS,
            system = system?.let { JsonPrimitive(it) },
            stopSequences = request.options.stopSequences,
            temperature = request.options.temperature,
            topP = request.options.topP,
            tools = request.anthropicTools(),
            toolChoice = request.anthropicToolChoice(),
            stream = true
        )
    }

    private fun ChatModelRequest.anthropicTools(): JsonArray? =
        if (tools.isEmpty() || toolChoice == ChatToolChoice.NONE) null else buildJsonArray {
            tools.forEach { definition ->
                add(buildJsonObject {
                    put("name", providerToolName(definition.name))
                    put("description", definition.description)
                    put("input_schema", definition.inputSchema)
                    put("strict", definition.strict)
                })
            }
        }

    private fun ChatModelRequest.anthropicToolChoice(): JsonObject? =
        if (tools.isEmpty() || toolChoice == ChatToolChoice.NONE) null else buildJsonObject {
            put("type", if (toolChoice == ChatToolChoice.REQUIRED) "any" else "auto")
        }

    private fun toAnthropicMessages(request: ChatModelRequest): JsonArray = buildJsonArray {
        val messages = request.messages
        messages.forEach { message ->
            when (message.role) {
                ChatMessageRole.SYSTEM, ChatMessageRole.DEVELOPER -> Unit
                ChatMessageRole.USER -> {
                    requireNoUnresolvedAttachments(message)
                    val blocks = buildJsonArray {
                        message.parts.filterIsInstance<ChatMessagePart.ToolResult>().forEach { result ->
                            add(buildJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", result.callId)
                                put("content", result.content)
                                if (result.isError) put("is_error", true)
                            })
                        }
                        message.parts.filterIsInstance<ChatMessagePart.Text>().forEach { part ->
                            if (part.text.isNotEmpty()) {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", part.text)
                                })
                            }
                        }
                    }
                    if (blocks.isNotEmpty()) {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", blocks)
                        })
                    }
                }
                ChatMessageRole.ASSISTANT -> {
                    requireNoUnresolvedAttachments(message)
                    val blocks = buildJsonArray {
                        message.parts.filterIsInstance<ChatMessagePart.Text>().forEach { part ->
                            if (part.text.isNotEmpty()) {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", part.text)
                                })
                            }
                        }
                        message.parts.filterIsInstance<ChatMessagePart.ToolCall>().forEach { call ->
                            add(buildJsonObject {
                                put("type", "tool_use")
                                put("id", call.callId)
                                put("name", request.providerToolName(call.name))
                                put("input", call.arguments)
                            })
                        }
                    }
                    if (blocks.isNotEmpty()) {
                        add(buildJsonObject {
                            put("role", "assistant")
                            put("content", blocks)
                        })
                    }
                }
                ChatMessageRole.TOOL -> {
                    val results = message.parts.filterIsInstance<ChatMessagePart.ToolResult>()
                    if (results.isNotEmpty()) {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", buildJsonArray {
                                results.forEach { result ->
                                    add(buildJsonObject {
                                        put("type", "tool_result")
                                        put("tool_use_id", result.callId)
                                        put("content", result.content)
                                        if (result.isError) put("is_error", true)
                                    })
                                }
                            })
                        })
                    }
                }
            }
        }
    }

    private fun requireNoUnresolvedAttachments(message: ChatMessage) {
        require(message.parts.none {
            it is ChatMessagePart.ImageReference || it is ChatMessagePart.FileReference
        }) {
            "Anthropic chat bridge requires attachment resolution before sending image or file parts"
        }
    }

    private suspend fun ProducerScope<ChatModelEvent>.emitResult(
        result: AnthropicMessagesResult,
        streamedCalls: Map<Int, MutableToolCall>,
        request: ChatModelRequest
    ) {
        val blocks = result.content
        blocks.filter { it.type == "tool_use" }.forEach { block ->
            val call = streamedCalls[block.index]
            val id = block.id ?: call?.id
                ?: error("Anthropic returned a tool_use block without an ID")
            val name = block.name ?: call?.name
                ?: error("Anthropic returned a tool_use block without a name")
            val arguments = call?.arguments()
                ?: block.input.asJsonObject()
                ?: error("Anthropic tool_use input is not a complete JSON object")
            send(ChatModelEvent.ToolCall(id, request.agentToolName(name), arguments, id))
        }
        result.usage?.let { usage ->
            send(
                ChatModelEvent.Usage(
                    inputTokens = usage.inputTokens,
                    outputTokens = usage.outputTokens,
                    totalTokens = usage.inputTokens + usage.outputTokens,
                    cachedInputTokens = usage.cacheReadInputTokens
                )
            )
        }
        send(ChatModelEvent.Completed(result.stopReason.toChatFinishReason()))
    }

    private fun AnthropicMessagesProviderException.toChatFailure(): ChatModelEvent.Failed {
        val status = statusCode
        return ChatModelEvent.Failed(
            code = status?.let { "HTTP_$it" } ?: errorType ?: "ANTHROPIC_PROVIDER_ERROR",
            message = message,
            retryable = status == 408 || status == 409 || status == 429 || (status ?: 0) >= 500,
            httpStatus = status,
            requestId = requestId
        )
    }

    private fun String?.toChatFinishReason(): String = when (this) {
        "end_turn", "stop_sequence" -> "stop"
        "max_tokens" -> "length"
        "tool_use" -> "tool_calls"
        "refusal" -> "content_filter"
        null -> "unknown"
        else -> this
    }

    private fun JsonElement?.asJsonObject(): JsonObject? = this as? JsonObject

    private class MutableToolCall {
        var id: String? = null
        var name: String? = null
        var input: JsonElement? = null
        val partialJson = StringBuilder()

        fun arguments(): JsonObject? {
            val parsedPartial = partialJson.toString().takeIf(String::isNotBlank)?.let {
                runCatching { Json.parseToJsonElement(it) }.getOrNull()
            }
            return (parsedPartial ?: input) as? JsonObject
        }
    }

    companion object {
        private const val DEFAULT_MAX_OUTPUT_TOKENS = 4096L
    }
}
