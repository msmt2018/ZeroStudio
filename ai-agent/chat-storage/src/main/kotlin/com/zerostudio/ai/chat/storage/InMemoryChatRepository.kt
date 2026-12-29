package com.zerostudio.ai.chat.storage

import com.zerostudio.ai.chat.model.ChatAttachment
import com.zerostudio.ai.chat.model.ChatConversation
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessageId
import com.zerostudio.ai.chat.model.ChatMessagePage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatSearchResult
import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Process-local repository for tests and previews; production persistence belongs to an Android adapter. */
class InMemoryChatRepository : ChatRepository {
    private val mutex = Mutex()
    private val conversations = linkedMapOf<ConversationId, ChatConversation>()
    private val messages = linkedMapOf<ChatMessageId, ChatMessage>()
    private val attachments = linkedMapOf<String, ChatAttachment>()
    private val conversationState = MutableStateFlow<Map<ConversationId, ChatConversation>>(emptyMap())
    private val messageState = MutableStateFlow<Map<ChatMessageId, ChatMessage>>(emptyMap())

    override fun observeConversation(conversationId: ConversationId): Flow<ChatConversation?> =
        conversationState.map { it[conversationId] }

    override fun observeMessages(conversationId: ConversationId): Flow<List<ChatMessage>> =
        messageState.map { snapshot ->
            snapshot.values.asSequence().filter { it.conversationId == conversationId }
                .sortedWith(compareBy<ChatMessage> { it.sequence }.thenBy { it.createdAtEpochMillis }.thenBy { it.id.value })
                .toList()
        }

    override suspend fun createConversation(conversation: ChatConversation) {
        mutex.withLock {
            if (conversations.containsKey(conversation.id)) throw ChatStorageException("Conversation already exists: ${conversation.id.value}")
            conversations[conversation.id] = conversation
            publishConversations()
        }
    }

    override suspend fun updateConversation(conversation: ChatConversation) {
        mutex.withLock {
            if (!conversations.containsKey(conversation.id)) throw ChatEntityNotFoundException("Conversation not found: ${conversation.id.value}")
            conversations[conversation.id] = conversation
            publishConversations()
        }
    }

    override suspend fun deleteConversation(conversationId: ConversationId) {
        mutex.withLock {
            conversations.remove(conversationId)
            messages.entries.removeAll { it.value.conversationId == conversationId }
            attachments.entries.removeAll { it.value.conversationId == conversationId }
            publishConversations()
            publishMessages()
        }
    }

    override suspend fun getConversation(conversationId: ConversationId): ChatConversation? =
        mutex.withLock { conversations[conversationId] }

    override suspend fun listConversations(query: ConversationQuery): List<ChatConversation> = mutex.withLock {
        conversations.values.asSequence()
            .filter { query.includeArchived || !it.isArchived }
            .filter { !query.pinnedOnly || it.isPinned }
            .sortedWith(compareByDescending<ChatConversation> { it.isPinned }
                .thenByDescending { it.lastMessageAtEpochMillis ?: it.updatedAtEpochMillis }
                .thenBy { it.id.value })
            .drop(query.offset).take(query.limit).toList()
    }

    override suspend fun upsertMessage(message: ChatMessage) {
        mutex.withLock {
            if (!conversations.containsKey(message.conversationId)) throw ChatEntityNotFoundException("Conversation not found: ${message.conversationId.value}")
            val previous = messages[message.id]
            if (previous != null && previous.conversationId != message.conversationId) throw ChatStorageException("Message cannot move between conversations")
            messages[message.id] = message
            val conversation = conversations.getValue(message.conversationId)
            conversations[message.conversationId] = conversation.copy(
                updatedAtEpochMillis = maxOf(conversation.updatedAtEpochMillis, message.updatedAtEpochMillis),
                lastMessageAtEpochMillis = maxOf(conversation.lastMessageAtEpochMillis ?: 0L, message.createdAtEpochMillis)
            )
            publishConversations()
            publishMessages()
        }
    }

    override suspend fun appendTextDelta(messageId: ChatMessageId, delta: String, updatedAtEpochMillis: Long): ChatMessage =
        mutex.withLock {
            val message = messages[messageId] ?: throw ChatEntityNotFoundException("Message not found: ${messageId.value}")
            val updated = message.withTextDelta(delta, updatedAtEpochMillis)
            messages[messageId] = updated
            val conversation = conversations.getValue(message.conversationId)
            conversations[message.conversationId] = conversation.copy(updatedAtEpochMillis = maxOf(conversation.updatedAtEpochMillis, updatedAtEpochMillis))
            publishConversations()
            publishMessages()
            updated
        }

    override suspend fun getMessage(messageId: ChatMessageId): ChatMessage? = mutex.withLock { messages[messageId] }

    override suspend fun pageMessages(conversationId: ConversationId, query: MessageQuery): ChatMessagePage =
        mutex.withLock {
            if (!conversations.containsKey(conversationId)) throw ChatEntityNotFoundException("Conversation not found: ${conversationId.value}")
            val ordered = messages.values.asSequence().filter { it.conversationId == conversationId }
                .filter { query.beforeSequence == null || it.sequence < query.beforeSequence }
                .sortedWith(compareByDescending<ChatMessage> { it.sequence }.thenByDescending { it.createdAtEpochMillis })
                .take(query.limit + 1).toList()
            val hasMore = ordered.size > query.limit
            val page = ordered.take(query.limit).asReversed()
            ChatMessagePage(page, if (hasMore) page.firstOrNull()?.sequence else null, hasMore)
        }

    override suspend fun addAttachment(attachment: ChatAttachment) {
        mutex.withLock {
            if (!conversations.containsKey(attachment.conversationId)) throw ChatEntityNotFoundException("Conversation not found: ${attachment.conversationId.value}")
            val existing = attachments[attachment.id]
            if (existing != null && existing.conversationId != attachment.conversationId) throw ChatStorageException("Attachment ID already belongs to another conversation")
            attachments[attachment.id] = attachment
        }
    }

    override suspend fun getAttachment(attachmentId: String): ChatAttachment? = mutex.withLock { attachments[attachmentId] }

    override suspend fun searchMessages(query: String, limit: Int): List<ChatSearchResult> {
        require(limit in 1..200)
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        return mutex.withLock {
            messages.values.asSequence().filter { message ->
                message.parts.any { part -> part is ChatMessagePart.Text && part.text.contains(needle, ignoreCase = true) }
            }.sortedByDescending { it.createdAtEpochMillis }.take(limit).mapNotNull { message ->
                conversations[message.conversationId]?.let { ChatSearchResult(message, it.title) }
            }.toList()
        }
    }

    private fun publishConversations() { conversationState.value = conversations.toMap() }
    private fun publishMessages() { messageState.value = messages.toMap() }
}
