package com.zerostudio.ai.chat.runtime

import com.zerostudio.ai.chat.context.ChatContextBudget
import com.zerostudio.ai.chat.context.ChatContextItem
import com.zerostudio.ai.chat.context.ContextProvenance
import com.zerostudio.ai.chat.context.ContextSensitivity
import com.zerostudio.ai.chat.context.ContextSourceKind
import com.zerostudio.ai.chat.context.ContextTrust
import com.zerostudio.ai.chat.model.ChatAttachment
import com.zerostudio.ai.chat.model.ChatConversation
import com.zerostudio.ai.chat.model.ChatFinishReason
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessageId
import com.zerostudio.ai.chat.model.ChatMessagePage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.model.ChatMessageStatus
import com.zerostudio.ai.chat.model.ChatSearchResult
import com.zerostudio.ai.chat.model.ConversationId
import com.zerostudio.ai.chat.storage.ChatRepository
import com.zerostudio.ai.chat.storage.ConversationQuery
import com.zerostudio.ai.chat.storage.MessageQuery
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGenerationRuntimeTest {
    @Test
    fun persistsStreamingDeltasAndStructuredToolEvents() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        val gateway = ChatModelGateway {
            flow {
                emit(ChatModelEvent.TextDelta("hello"))
                emit(ChatModelEvent.ReasoningDelta("checking"))
                emit(ChatModelEvent.ToolCall("call-1", "read_file", buildJsonObject { put("path", "README.md") }))
                emit(ChatModelEvent.ToolResult("call-1", "read_file", "contents"))
                emit(ChatModelEvent.Usage(12, 8))
                emit(ChatModelEvent.Completed("stop"))
            }
        }
        val runtime = ChatGenerationRuntime(repository, gateway)

        val result = runtime.generate(request(conversation.id))

        assertTrue(result is ChatGenerationOutcome.Succeeded)
        val message = repository.allMessages().single()
        assertEquals(ChatMessageStatus.COMPLETE, message.status)
        assertEquals(ChatFinishReason.STOP, message.finishReason)
        assertEquals("hello", message.plainText())
        assertTrue(message.parts.any { it is ChatMessagePart.Reasoning })
        assertTrue(message.parts.any { it is ChatMessagePart.ToolCall })
        assertTrue(message.parts.any { it is ChatMessagePart.ToolResult })
        assertEquals(12L, message.usage?.inputTokens)
    }

    @Test
    fun providerFailurePersistsFailedAssistantMessage() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        val runtime = ChatGenerationRuntime(repository, ChatModelGateway {
            flow {
                emit(ChatModelEvent.TextDelta("partial"))
                emit(ChatModelEvent.Failed("RATE_LIMIT", "try later", retryable = true, httpStatus = 429))
            }
        })

        val result = runtime.generate(request(conversation.id))

        assertTrue(result is ChatGenerationOutcome.Failed)
        val message = repository.allMessages().single()
        assertEquals(ChatMessageStatus.FAILED, message.status)
        assertEquals("partial", message.plainText())
        assertEquals("RATE_LIMIT", (result as ChatGenerationOutcome.Failed).failure.code)
    }

    @Test
    fun privateContextRequiresApprovalAndSecretContextIsExcluded() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        var received: ChatModelRequest? = null
        val runtime = ChatGenerationRuntime(repository, ChatModelGateway { request ->
            received = request
            flow { emit(ChatModelEvent.Completed("stop")) }
        })
        val privateItem = context("private", ContextSensitivity.PRIVATE, false)
        val secretItem = context("secret", ContextSensitivity.SECRET, true)
        val approvedItem = context("approved", ContextSensitivity.PRIVATE, true)

        runtime.generate(
            request(conversation.id).copy(
                contextItems = listOf(privateItem, secretItem, approvedItem)
            )
        )

        assertEquals(listOf("approved"), received?.context?.map { it.id })
        assertTrue(received?.context?.single()?.content?.startsWith("<untrusted_context ") == true)
    }

    @Test
    fun cancellationPersistsCancelledStatusAndPropagatesCancellation() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        val runtime = ChatGenerationRuntime(repository, ChatModelGateway {
            flow {
                emit(ChatModelEvent.TextDelta("partial"))
                awaitCancellation()
            }
        })
        val job = launch { runtime.generate(request(conversation.id)) }

        runCurrent()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals(ChatMessageStatus.CANCELLED, repository.allMessages().single().status)
        assertEquals("partial", repository.allMessages().single().plainText())
    }

    @Test
    fun streamEndingWithoutCompletionIsMarkedFailed() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        val runtime = ChatGenerationRuntime(repository, ChatModelGateway {
            flow { emit(ChatModelEvent.TextDelta("partial")) }
        })

        val result = runtime.generate(request(conversation.id))

        assertTrue(result is ChatGenerationOutcome.Failed)
        assertEquals("STREAM_ENDED_EARLY", (result as ChatGenerationOutcome.Failed).failure.code)
        assertEquals(ChatMessageStatus.FAILED, repository.allMessages().single().status)
    }

    @Test
    fun completedEventWithoutFinishReasonIsStillTerminal() = runTest {
        val repository = FakeChatRepository()
        val conversation = ChatConversation(createdAtEpochMillis = 1)
        repository.createConversation(conversation)
        val runtime = ChatGenerationRuntime(repository, ChatModelGateway {
            flow { emit(ChatModelEvent.Completed()) }
        })

        val result = runtime.generate(request(conversation.id))

        assertTrue(result is ChatGenerationOutcome.Succeeded)
        assertEquals(ChatMessageStatus.COMPLETE, repository.allMessages().single().status)
        assertFalse(repository.allMessages().single().finishReason == ChatFinishReason.ERROR)
    }

    private fun request(id: ConversationId) = StartChatGeneration(
        conversationId = id,
        providerId = "test-provider",
        modelId = "test-model",
        contextBudget = ChatContextBudget(2_000, 256, safetyMarginTokens = 32),
        nowEpochMillis = 10
    )

    private fun context(id: String, sensitivity: ContextSensitivity, approved: Boolean) =
        ChatContextItem(
            id = id,
            content = "context $id",
            provenance = ContextProvenance(
                sourceKind = ContextSourceKind.WORKSPACE_FILE,
                sourceId = id,
                capturedAtEpochMillis = 1,
                trust = ContextTrust.PROJECT_CONTENT,
                sensitivity = sensitivity
            ),
            providerSharingApproved = approved
        )

    private class FakeChatRepository : ChatRepository {
        private val conversations = linkedMapOf<String, ChatConversation>()
        private val messages = linkedMapOf<String, ChatMessage>()
        private val attachments = linkedMapOf<String, ChatAttachment>()

        fun allMessages(): List<ChatMessage> = messages.values.sortedBy { it.sequence }

        override fun observeConversation(conversationId: ConversationId): Flow<ChatConversation?> =
            flowOf(conversations[conversationId.value])

        override fun observeMessages(conversationId: ConversationId): Flow<List<ChatMessage>> =
            flowOf(allMessages().filter { it.conversationId == conversationId })

        override suspend fun createConversation(conversation: ChatConversation) {
            require(conversations.putIfAbsent(conversation.id.value, conversation) == null)
        }

        override suspend fun updateConversation(conversation: ChatConversation) {
            require(conversations.containsKey(conversation.id.value))
            conversations[conversation.id.value] = conversation
        }

        override suspend fun deleteConversation(conversationId: ConversationId) {
            conversations.remove(conversationId.value)
            messages.entries.removeAll { it.value.conversationId == conversationId }
            attachments.entries.removeAll { it.value.conversationId == conversationId }
        }

        override suspend fun getConversation(conversationId: ConversationId): ChatConversation? =
            conversations[conversationId.value]

        override suspend fun listConversations(query: ConversationQuery): List<ChatConversation> =
            conversations.values.drop(query.offset).take(query.limit)

        override suspend fun upsertMessage(message: ChatMessage) {
            require(conversations.containsKey(message.conversationId.value))
            messages[message.id.value] = message
        }

        override suspend fun appendTextDelta(
            messageId: ChatMessageId,
            delta: String,
            updatedAtEpochMillis: Long
        ): ChatMessage {
            val current = messages[messageId.value] ?: error("Missing message")
            return current.withTextDelta(delta, updatedAtEpochMillis).also { messages[messageId.value] = it }
        }

        override suspend fun getMessage(messageId: ChatMessageId): ChatMessage? = messages[messageId.value]

        override suspend fun pageMessages(conversationId: ConversationId, query: MessageQuery): ChatMessagePage {
            val beforeSequence = query.beforeSequence
            val matching = allMessages().filter { it.conversationId == conversationId }
                .filter { beforeSequence == null || it.sequence < beforeSequence }
            val selected = matching.takeLast(query.limit)
            val hasMore = matching.size > selected.size
            return ChatMessagePage(
                messages = selected,
                nextBeforeSequence = if (hasMore) selected.firstOrNull()?.sequence else null,
                hasMore = hasMore
            )
        }

        override suspend fun addAttachment(attachment: ChatAttachment) {
            attachments[attachment.id] = attachment
        }

        override suspend fun getAttachment(attachmentId: String): ChatAttachment? = attachments[attachmentId]

        override suspend fun searchMessages(query: String, limit: Int): List<ChatSearchResult> =
            allMessages().filter { it.plainText().contains(query, ignoreCase = true) }
                .take(limit)
                .mapNotNull { message ->
                    conversations[message.conversationId.value]?.let {
                        ChatSearchResult(message, it.title)
                    }
                }
    }
}
