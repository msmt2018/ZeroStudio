package com.zerostudio.ai.chat.storage

import com.zerostudio.ai.chat.model.ChatAttachment
import com.zerostudio.ai.chat.model.ChatConversation
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessageId
import com.zerostudio.ai.chat.model.ChatMessagePage
import com.zerostudio.ai.chat.model.ChatSearchResult
import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.coroutines.flow.Flow

data class ConversationQuery(
    val includeArchived: Boolean = false,
    val pinnedOnly: Boolean = false,
    val limit: Int = 50,
    val offset: Int = 0
) {
    init { require(limit in 1..200 && offset >= 0) }
}

data class MessageQuery(val beforeSequence: Long? = null, val limit: Int = 50) {
    init { require((beforeSequence == null || beforeSequence >= 0) && limit in 1..200) }
}

interface ChatRepository {
    fun observeConversation(conversationId: ConversationId): Flow<ChatConversation?>
    fun observeMessages(conversationId: ConversationId): Flow<List<ChatMessage>>
    suspend fun createConversation(conversation: ChatConversation)
    suspend fun updateConversation(conversation: ChatConversation)
    suspend fun deleteConversation(conversationId: ConversationId)
    suspend fun getConversation(conversationId: ConversationId): ChatConversation?
    suspend fun listConversations(query: ConversationQuery = ConversationQuery()): List<ChatConversation>
    suspend fun upsertMessage(message: ChatMessage)
    suspend fun appendTextDelta(messageId: ChatMessageId, delta: String, updatedAtEpochMillis: Long): ChatMessage
    suspend fun getMessage(messageId: ChatMessageId): ChatMessage?
    suspend fun pageMessages(conversationId: ConversationId, query: MessageQuery = MessageQuery()): ChatMessagePage
    suspend fun addAttachment(attachment: ChatAttachment)
    suspend fun getAttachment(attachmentId: String): ChatAttachment?
    suspend fun searchMessages(query: String, limit: Int = 50): List<ChatSearchResult>
}

open class ChatStorageException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class ChatEntityNotFoundException(message: String) : ChatStorageException(message)
