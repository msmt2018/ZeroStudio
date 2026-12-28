package com.zerostudio.ai.chat.provider.openai

import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.runtime.ChatGenerationFailure
import com.zerostudio.ai.chat.runtime.ChatGenerationOptions
import com.zerostudio.ai.chat.runtime.ChatToolChoice
import com.zerostudio.ai.chat.runtime.providerToolName
import com.zerostudio.ai.chat.runtime.agentToolName
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.chat.runtime.ChatModelRequest
import com.zerostudio.ai.chat.runtime.systemPromptWithContext
import com.zerostudio.ai.provider.api.ProviderProfile
import com.zerostudio.ai.provider.api.ProviderProtocol
import com.zerostudio.ai.provider.openai.OpenAiChatCompletionsProvider
import com.zerostudio.ai.provider.openai.OpenAiChatRequest
import com.zerostudio.ai.provider.openai.OpenAiProviderException
import com.zerostudio.ai.provider.openai.OpenAiResponsesEvent
import com.zerostudio.ai.provider.openai.OpenAiResponsesProvider
import com.zerostudio.ai.provider.openai.OpenAiResponsesProviderException
import com.zerostudio.ai.provider.openai.OpenAiResponsesRequest
import com.zerostudio.ai.provider.openai.OpenAiStreamEvent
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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Bridges the existing native OpenAI protocol implementations into the chat runtime.
 * Chat Completions and Responses remain separate paths because their message/event models differ.
 */
class OpenAiChatModelGateway private constructor(
    private val profile: ProviderProfile,
    private val chatCompletions: OpenAiChatCompletionsProvider?,
    private val responses: OpenAiResponsesProvider?
) : ChatModelGateway {

    init {
        require(profile.protocol == ProviderProtocol.OPENAI_CHAT_COMPLETIONS ||
            profile.protocol == ProviderProtocol.OPENAI_COMPATIBLE ||
            profile.protocol == ProviderProtocol.OPENAI_RESPONSES)
        require((profile.protocol == ProviderProtocol.OPENAI_RESPONSES) == (responses != null))
        require((profile.protocol != ProviderProtocol.OPENAI_RESPONSES) == (chatCompletions != null))
    }

    override fun generate(request: ChatModelRequest): Flow<ChatModelEvent> = channelFlow {
        require(request.providerId == profile.id.value) { "Chat request provider does not match configured OpenAI profile" }
        require(profile.enabled) { "OpenAI provider is disabled" }
        try {
            when (profile.protocol) {
                ProviderProtocol.OPENAI_CHAT_COMPLETIONS,
                ProviderProtocol.OPENAI_COMPATIBLE -> streamChatCompletions(request)
                ProviderProtocol.OPENAI_RESPONSES -> streamResponses(request)
                else -> error("Unsupported OpenAI protocol: ${profile.protocol}")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: OpenAiProviderException) {
            send(failure.toChatFailure("OPENAI_CHAT_COMPLETIONS"))
        } catch (failure: OpenAiResponsesProviderException) {
            send(failure.toChatFailure("OPENAI_RESPONSES"))
        } catch (failure: Exception) {
            send(
                ChatModelEvent.Failed(
                    code = "OPENAI_ADAPTER_ERROR",
                    message = failure.message ?: "OpenAI adapter failed",
                    retryable = false
                )
            )
        }
    }

    private suspend fun ProducerScope<ChatModelEvent>.streamChatCompletions(
        request: ChatModelRequest
    ) {
        val provider = checkNotNull(chatCompletions)
        val calls = linkedMapOf<Int, MutableToolCall>()
        var finishReason: String? = null
        var usage: com.zerostudio.ai.provider.openai.OpenAiTokenUsage? = null
        val nativeRequest = OpenAiChatRequest(
            model = request.modelId,
            messages = chatMessages(request.messages, request.systemPromptWithContext(), request),
            temperature = request.options.temperature,
            topP = request.options.topP,
            maxOutputTokens = request.options.maxOutputTokens,
            tokenLimitField = profile.protocolOptions["tokenLimitField"]
                ?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: "max_completion_tokens",
            reasoningEffort = profile.protocolOptions["reasoningEffort"]
                ?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank),
            stream = true,
            tools = request.openAiChatTools(),
            toolChoice = request.openAiToolChoice(),
            includeUsage = true
        )
        provider.stream(profile, nativeRequest) { event ->
            when (event) {
                is OpenAiStreamEvent.TextDelta -> send(ChatModelEvent.TextDelta(event.text))
                is OpenAiStreamEvent.ReasoningDelta -> send(ChatModelEvent.ReasoningDelta(event.text))
                is OpenAiStreamEvent.ToolCallDelta -> {
                    val state = calls.getOrPut(event.index) { MutableToolCall() }
                    event.id?.let { state.id = it }
                    event.name?.let { state.name.append(it) }
                    event.arguments?.let(state.arguments::append)
                }
                is OpenAiStreamEvent.Finished -> {
                    event.reason?.let { finishReason = it }
                    event.usage?.let { usage = it }
                }
                is OpenAiStreamEvent.ProviderEvent -> Unit
                OpenAiStreamEvent.Completed -> {
                    calls.toSortedMap().values.forEach { call ->
                        val callId = call.id ?: error("OpenAI streamed a tool call without an ID")
                        val name = call.name.toString()
                        require(name.isNotBlank()) { "OpenAI streamed a tool call without a function name" }
                        val arguments = parseArguments(call.arguments.toString())
                        send(ChatModelEvent.ToolCall(callId, request.agentToolName(name), arguments, callId))
                    }
                    usage?.let {
                        send(
                            ChatModelEvent.Usage(
                                inputTokens = it.promptTokens,
                                outputTokens = it.completionTokens,
                                totalTokens = it.totalTokens,
                                cachedInputTokens = it.cachedPromptTokens,
                                reasoningTokens = it.reasoningTokens
                            )
                        )
                    }
                    send(ChatModelEvent.Completed(finishReason))
                }
            }
        }
    }

    private suspend fun ProducerScope<ChatModelEvent>.streamResponses(
        request: ChatModelRequest
    ) {
        val provider = checkNotNull(responses)
        val completedCalls = linkedMapOf<String, com.zerostudio.ai.provider.openai.OpenAiResponseFunctionCall>()
        val nativeRequest = OpenAiResponsesRequest(
            model = request.modelId,
            input = responsesInput(request),
            instructions = request.systemPromptWithContext(),
            maxOutputTokens = request.options.maxOutputTokens,
            temperature = request.options.temperature,
            topP = request.options.topP,
            stream = true,
            tools = request.openAiResponsesTools(),
            toolChoice = request.openAiToolChoice(),
            store = false
        )
        provider.stream(profile, nativeRequest) { event ->
            when (event) {
                is OpenAiResponsesEvent.TextDelta -> send(ChatModelEvent.TextDelta(event.text))
                is OpenAiResponsesEvent.ReasoningDelta -> send(ChatModelEvent.ReasoningDelta(event.text))
                is OpenAiResponsesEvent.FunctionCallCompleted -> {
                    completedCalls[event.call.callId] = event.call
                }
                is OpenAiResponsesEvent.Completed -> {
                    val result = event.result
                    val calls = result?.functionCalls.orEmpty().ifEmpty { completedCalls.values.toList() }
                    calls.forEach { call ->
                        require(call.callId.isNotBlank() && call.name.isNotBlank()) {
                            "OpenAI Responses returned an incomplete function call"
                        }
                        send(ChatModelEvent.ToolCall(call.callId, request.agentToolName(call.name), parseArguments(call.arguments), call.id))
                    }
                    result?.usage?.let {
                        send(
                            ChatModelEvent.Usage(
                                inputTokens = it.inputTokens,
                                outputTokens = it.outputTokens,
                                totalTokens = it.totalTokens,
                                cachedInputTokens = it.cachedInputTokens,
                                reasoningTokens = it.reasoningTokens
                            )
                        )
                    }
                    send(ChatModelEvent.Completed(result?.let(::responsesFinishReason)))
                }
                is OpenAiResponsesEvent.FunctionCallStarted,
                is OpenAiResponsesEvent.FunctionArgumentsDelta,
                is OpenAiResponsesEvent.Lifecycle,
                is OpenAiResponsesEvent.ProviderEvent -> Unit
            }
        }
    }

    private fun ChatModelRequest.openAiChatTools(): JsonArray? =
        tools.takeIf { it.isNotEmpty() }?.let { definitions ->
            buildJsonArray {
                definitions.forEach { definition ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", providerToolName(definition.name))
                            put("description", definition.description)
                            put("parameters", definition.inputSchema)
                            put("strict", definition.strict && profile.protocol != ProviderProtocol.OPENAI_COMPATIBLE)
                        })
                    })
                }
            }
        }

    private fun ChatModelRequest.openAiResponsesTools(): JsonArray? =
        tools.takeIf(List<*>::isNotEmpty)?.let { definitions ->
            buildJsonArray {
                definitions.forEach { definition ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("name", providerToolName(definition.name))
                        put("description", definition.description)
                        put("parameters", definition.inputSchema)
                        put("strict", definition.strict)
                    })
                }
            }
        }

    private fun ChatModelRequest.openAiToolChoice(): JsonElement? =
        if (tools.isEmpty()) null else when (toolChoice) {
            ChatToolChoice.NONE -> JsonPrimitive("none")
            ChatToolChoice.AUTO -> JsonPrimitive("auto")
            ChatToolChoice.REQUIRED -> JsonPrimitive("required")
        }

    private fun chatMessages(messages: List<ChatMessage>, systemPrompt: String?, request: ChatModelRequest): JsonArray = buildJsonArray {
        systemPrompt?.takeIf(String::isNotBlank)?.let { prompt ->
            add(buildJsonObject {
                put("role", "system")
                put("content", prompt)
            })
        }
        messages.forEach { message ->
            if (message.role == ChatMessageRole.SYSTEM) return@forEach
            require(message.parts.none {
                it is ChatMessagePart.ImageReference || it is ChatMessagePart.FileReference
            }) { "OpenAI chat bridge requires attachment resolution before sending image or file parts" }
            val role = when (message.role) {
                ChatMessageRole.SYSTEM -> "system"
                ChatMessageRole.DEVELOPER -> "developer"
                ChatMessageRole.USER -> "user"
                ChatMessageRole.ASSISTANT -> "assistant"
                ChatMessageRole.TOOL -> "tool"
            }
            val toolResults = message.parts.filterIsInstance<ChatMessagePart.ToolResult>()
            if (message.role == ChatMessageRole.TOOL || toolResults.isNotEmpty()) {
                toolResults.forEach { result ->
                    add(buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", result.callId)
                        put("content", result.content)
                    })
                }
                return@forEach
            }
            add(buildJsonObject {
                put("role", role)
                val text = message.parts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text }
                put("content", text)
                val calls = message.parts.filterIsInstance<ChatMessagePart.ToolCall>()
                if (calls.isNotEmpty()) {
                    put("tool_calls", buildJsonArray {
                        calls.forEach { call ->
                            add(buildJsonObject {
                                put("id", call.callId)
                                put("type", "function")
                                put("function", buildJsonObject {
                                    put("name", request.providerToolName(call.name))
                                    put("arguments", call.arguments.toString())
                                })
                            })
                        }
                    })
                }
            })
        }
    }

    private fun responsesInput(request: ChatModelRequest): JsonArray = buildJsonArray {
        val messages = request.messages
        messages.forEach { message ->
            when (message.role) {
                ChatMessageRole.SYSTEM -> Unit
                ChatMessageRole.TOOL -> {
                    message.parts.filterIsInstance<ChatMessagePart.ToolResult>().forEach { result ->
                        add(buildJsonObject {
                            put("type", "function_call_output")
                            put("call_id", result.callId)
                            put("output", result.content)
                        })
                    }
                }
                else -> {
                    require(message.parts.none {
                        it is ChatMessagePart.ImageReference || it is ChatMessagePart.FileReference
                    }) { "OpenAI Responses bridge requires attachment resolution before sending image or file parts" }
                    val role = when (message.role) {
                        ChatMessageRole.DEVELOPER -> "developer"
                        ChatMessageRole.USER -> "user"
                        ChatMessageRole.ASSISTANT -> "assistant"
                        ChatMessageRole.SYSTEM, ChatMessageRole.TOOL -> "user"
                    }
                    val text = message.parts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text }
                    if (text.isNotEmpty()) {
                        add(buildJsonObject {
                            put("role", role)
                            put("content", text)
                        })
                    }
                    message.parts.filterIsInstance<ChatMessagePart.ToolCall>().forEach { call ->
                        add(buildJsonObject {
                            put("type", "function_call")
                            put("call_id", call.callId)
                            put("name", request.providerToolName(call.name))
                            put("arguments", call.arguments.toString())
                        })
                    }
                    message.parts.filterIsInstance<ChatMessagePart.ToolResult>().forEach { result ->
                        add(buildJsonObject {
                            put("type", "function_call_output")
                            put("call_id", result.callId)
                            put("output", result.content)
                        })
                    }
                }
            }
        }
    }

    private fun parseArguments(raw: String): JsonObject {
        if (raw.isBlank()) return JsonObject(emptyMap())
        val element = Json.parseToJsonElement(raw)
        require(element is JsonObject) { "OpenAI tool arguments must be a JSON object" }
        return element
    }

    private fun responsesFinishReason(result: com.zerostudio.ai.provider.openai.OpenAiResponsesResult): String =
        when (result.status?.lowercase()) {
            "completed" -> if (result.functionCalls.isNotEmpty()) "tool_calls" else "stop"
            "incomplete" -> "length"
            else -> result.status ?: "unknown"
        }

    private fun OpenAiProviderException.toChatFailure(defaultCode: String) = ChatModelEvent.Failed(
        code = statusCode?.let { "HTTP_$it" } ?: defaultCode,
        message = message,
        retryable = statusCode == 408 || statusCode == 409 || statusCode == 429 || (statusCode ?: 0) >= 500,
        httpStatus = statusCode,
        requestId = requestId
    )

    private fun OpenAiResponsesProviderException.toChatFailure(defaultCode: String) = ChatModelEvent.Failed(
        code = statusCode?.let { "HTTP_$it" } ?: defaultCode,
        message = message,
        retryable = statusCode == 408 || statusCode == 409 || statusCode == 429 || (statusCode ?: 0) >= 500,
        httpStatus = statusCode,
        requestId = requestId
    )

    private class MutableToolCall {
        var id: String? = null
        val name = StringBuilder()
        val arguments = StringBuilder()
    }

    companion object {
        fun chatCompletions(
            profile: ProviderProfile,
            provider: OpenAiChatCompletionsProvider
        ): OpenAiChatModelGateway {
            require(profile.protocol == ProviderProtocol.OPENAI_CHAT_COMPLETIONS ||
                profile.protocol == ProviderProtocol.OPENAI_COMPATIBLE)
            require(provider.protocol == profile.protocol) {
                "OpenAI Chat Completions provider adapter protocol must match the profile"
            }
            return OpenAiChatModelGateway(profile, provider, null)
        }

        fun responses(
            profile: ProviderProfile,
            provider: OpenAiResponsesProvider
        ): OpenAiChatModelGateway {
            require(profile.protocol == ProviderProtocol.OPENAI_RESPONSES)
            return OpenAiChatModelGateway(profile, null, provider)
        }
    }
}
