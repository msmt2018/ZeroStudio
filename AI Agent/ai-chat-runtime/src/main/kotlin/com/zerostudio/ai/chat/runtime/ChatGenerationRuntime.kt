package com.zerostudio.ai.chat.runtime

import com.zerostudio.ai.chat.context.ChatContextBuilder
import com.zerostudio.ai.chat.model.ChatFinishReason
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessageId
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.model.ChatMessageStatus
import com.zerostudio.ai.chat.model.ChatTokenUsage
import com.zerostudio.ai.chat.storage.ChatEntityNotFoundException
import com.zerostudio.ai.chat.storage.ChatRepository
import com.zerostudio.ai.chat.storage.MessageQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ChatGenerationRuntime(
    private val repository: ChatRepository,
    private val gateway: ChatModelGateway,
    private val contextBuilder: ChatContextBuilder = ChatContextBuilder()
) {
    private val activeConversations = mutableSetOf<String>()
    private val activeMutex = Mutex()

    suspend fun generate(request: StartChatGeneration): ChatGenerationOutcome {
        val conversation = repository.getConversation(request.conversationId)
            ?: throw ChatEntityNotFoundException("Conversation not found: ${request.conversationId.value}")
        val assistantId = ChatMessageId(request.assistantMessageId ?: ChatMessageId.generate().value)
        check(repository.getMessage(assistantId) == null) { "Assistant message ID already exists" }
        val initialSequence = nextSequence(request.conversationId)
        val lockAcquired = activeMutex.withLock { activeConversations.add(request.conversationId.value) }
        check(lockAcquired) { "A generation is already active for this conversation" }
        var assistant = ChatMessage(
            id = assistantId,
            conversationId = request.conversationId,
            role = ChatMessageRole.ASSISTANT,
            parts = emptyList(),
            createdAtEpochMillis = request.nowEpochMillis,
            updatedAtEpochMillis = request.nowEpochMillis,
            status = ChatMessageStatus.STREAMING,
            providerId = request.providerId,
            modelId = request.modelId,
            sequence = initialSequence
        )
        try {
            repository.upsertMessage(assistant)
            val history = loadHistory(request.conversationId)
            val selectedContext = contextBuilder.build(request.contextItems, request.contextBudget)
            val modelRequest = ChatModelRequest(
                conversationId = request.conversationId,
                providerId = request.providerId,
                modelId = request.modelId,
                systemPrompt = request.systemPrompt ?: conversation.systemPrompt,
                messages = history.filterNot { it.id == assistantId },
                context = selectedContext.items.map {
                    ChatModelContext(
                        id = it.id,
                        content = contextBuilder.renderUntrusted(it),
                        sourceKind = it.provenance.sourceKind.name,
                        trust = it.provenance.trust.name,
                        sourceId = it.provenance.sourceId,
                        revision = it.provenance.revision,
                        contentSha256 = it.contentSha256
                    )
                },
                options = request.options
            )

            var finishReason: String? = null
            var usage: ChatTokenUsage? = null
            var completed = false
            gateway.generate(modelRequest).collect { event ->
                check(!completed) { "Provider emitted an event after completion" }
                when (event) {
                    is ChatModelEvent.TextDelta -> {
                        require(event.text.isNotEmpty())
                        assistant = repository.appendTextDelta(assistantId, event.text, nextTimestamp(assistant.updatedAtEpochMillis))
                    }
                    is ChatModelEvent.ReasoningDelta -> {
                        if (event.text.isNotEmpty()) {
                            assistant = assistant.copy(
                                parts = appendReasoning(assistant.parts, event.text, event.redacted),
                                updatedAtEpochMillis = nextTimestamp(assistant.updatedAtEpochMillis)
                            )
                            repository.upsertMessage(assistant)
                        }
                    }
                    is ChatModelEvent.ToolCall -> {
                        assistant = assistant.copy(
                            parts = assistant.parts + ChatMessagePart.ToolCall(
                                event.callId, event.name, event.arguments, event.providerCallId
                            ),
                            updatedAtEpochMillis = nextTimestamp(assistant.updatedAtEpochMillis)
                        )
                        repository.upsertMessage(assistant)
                    }
                    is ChatModelEvent.ToolResult -> {
                        assistant = assistant.copy(
                            parts = assistant.parts + ChatMessagePart.ToolResult(
                                event.callId, event.name, event.content, event.isError
                            ),
                            updatedAtEpochMillis = nextTimestamp(assistant.updatedAtEpochMillis)
                        )
                        repository.upsertMessage(assistant)
                    }
                    is ChatModelEvent.Usage -> {
                        require(event.inputTokens >= 0 && event.outputTokens >= 0 && event.totalTokens >= 0)
                        usage = ChatTokenUsage(
                            inputTokens = event.inputTokens,
                            outputTokens = event.outputTokens,
                            totalTokens = event.totalTokens,
                            cachedInputTokens = event.cachedInputTokens,
                            reasoningTokens = event.reasoningTokens
                        )
                        assistant = assistant.copy(usage = usage, updatedAtEpochMillis = nextTimestamp(assistant.updatedAtEpochMillis))
                        repository.upsertMessage(assistant)
                    }
                    is ChatModelEvent.Completed -> {
                        completed = true
                        finishReason = event.finishReason
                    }
                    is ChatModelEvent.Failed -> throw ProviderGenerationException(
                        ChatGenerationFailure(event.code, event.message, event.retryable, event.httpStatus, event.requestId)
                    )
                }
            }

            if (!completed) {
                throw ProviderGenerationException(
                    ChatGenerationFailure("STREAM_ENDED_EARLY", "Provider stream ended without a completion event", true)
                )
            }
            assistant = assistant.copy(
                status = ChatMessageStatus.COMPLETE,
                finishReason = mapFinishReason(finishReason),
                usage = usage,
                updatedAtEpochMillis = nextTimestamp(assistant.updatedAtEpochMillis)
            )
            repository.upsertMessage(assistant)
            return ChatGenerationOutcome.Succeeded(
                assistantId.value, finishReason, usage?.inputTokens, usage?.outputTokens
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                persistTerminalState(assistant, ChatMessageStatus.CANCELLED, ChatFinishReason.CANCELLED)
            }
            throw cancelled
        } catch (failure: ProviderGenerationException) {
            persistTerminalState(assistant, ChatMessageStatus.FAILED, ChatFinishReason.ERROR)
            return ChatGenerationOutcome.Failed(assistantId.value, failure.failure)
        } catch (failure: Exception) {
            persistTerminalState(assistant, ChatMessageStatus.FAILED, ChatFinishReason.ERROR)
            return ChatGenerationOutcome.Failed(
                assistantId.value,
                ChatGenerationFailure("CHAT_RUNTIME_ERROR", failure.message ?: "Chat generation failed", false)
            )
        } finally {
            activeMutex.withLock { activeConversations.remove(request.conversationId.value) }
        }
    }

    private suspend fun loadHistory(conversationId: com.zerostudio.ai.chat.model.ConversationId): List<ChatMessage> {
        val result = mutableListOf<ChatMessage>()
        var before: Long? = null
        while (true) {
            val page = repository.pageMessages(conversationId, MessageQuery(beforeSequence = before, limit = 200))
            result.addAll(0, page.messages)
            if (!page.hasMore) break
            before = page.nextBeforeSequence ?: break
        }
        return result
    }

    private suspend fun nextSequence(conversationId: com.zerostudio.ai.chat.model.ConversationId): Long {
        val latest = repository.pageMessages(conversationId, MessageQuery(limit = 1)).messages.lastOrNull()
        return (latest?.sequence ?: -1L) + 1L
    }

    private fun appendReasoning(
        parts: List<ChatMessagePart>,
        delta: String,
        redacted: Boolean
    ): List<ChatMessagePart> {
        val index = parts.indexOfLast { it is ChatMessagePart.Reasoning && it.isRedacted == redacted }
        if (index < 0) return parts + ChatMessagePart.Reasoning(delta, redacted)
        return parts.toMutableList().also { current ->
            val previous = current[index] as ChatMessagePart.Reasoning
            current[index] = previous.copy(text = previous.text + delta)
        }
    }

    private suspend fun persistTerminalState(
        message: ChatMessage,
        status: ChatMessageStatus,
        finishReason: ChatFinishReason
    ) {
        try {
            val current = repository.getMessage(message.id) ?: message
            if (current.status == ChatMessageStatus.STREAMING || current.status == ChatMessageStatus.DRAFT) {
                repository.upsertMessage(
                    current.copy(
                        status = status,
                        finishReason = finishReason,
                        updatedAtEpochMillis = nextTimestamp(current.updatedAtEpochMillis)
                    )
                )
            }
        } catch (_: Exception) {
            // Preserve the original generation failure or cancellation; startup recovery handles a stale stream.
        }
    }

    private fun nextTimestamp(previous: Long): Long = if (previous == Long.MAX_VALUE) previous else previous + 1

    private fun mapFinishReason(reason: String?): ChatFinishReason = when (reason?.lowercase()) {
        "stop", "end_turn", "completed" -> ChatFinishReason.STOP
        "length", "max_tokens" -> ChatFinishReason.LENGTH
        "tool_calls", "tool_use" -> ChatFinishReason.TOOL_CALLS
        "content_filter", "safety" -> ChatFinishReason.CONTENT_FILTER
        else -> ChatFinishReason.UNKNOWN
    }

    private class ProviderGenerationException(val failure: ChatGenerationFailure) : RuntimeException(failure.message)
}
