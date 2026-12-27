package com.zerostudio.ai.chat.storage.android

import androidx.room.withTransaction
import com.zerostudio.ai.chat.model.ChatAttachment
import com.zerostudio.ai.chat.model.ChatConversation
import com.zerostudio.ai.chat.model.ChatFinishReason
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessageId
import com.zerostudio.ai.chat.model.ChatMessagePage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageStatus
import com.zerostudio.ai.chat.model.ChatSearchResult
import com.zerostudio.ai.chat.model.ConversationId
import com.zerostudio.ai.chat.storage.ChatEntityNotFoundException
import com.zerostudio.ai.chat.storage.ChatRepository
import com.zerostudio.ai.chat.storage.ChatStorageException
import com.zerostudio.ai.chat.storage.ConversationQuery
import com.zerostudio.ai.chat.storage.MessageQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class RoomChatRepository(
    private val database: ChatDatabase,
    private val json: Json = Json { ignoreUnknownKeys = true; classDiscriminator = "part_type" }
) : ChatRepository {
    private val conversations get() = database.conversations()
    private val messages get() = database.messages()
    private val attachments get() = database.attachments()

    override fun observeConversation(conversationId: ConversationId): Flow<ChatConversation?> =
        conversations.observeById(conversationId.value).map { it?.toDomain() }

    override fun observeMessages(conversationId: ConversationId): Flow<List<ChatMessage>> =
        messages.observeConversation(conversationId.value).map { rows -> rows.map { it.toDomain() } }

    override suspend fun createConversation(conversation: ChatConversation) {
        try {
            conversations.insert(conversation.toEntity())
        } catch (error: android.database.sqlite.SQLiteConstraintException) {
            throw ChatStorageException("Conversation already exists", error)
        }
    }

    override suspend fun updateConversation(conversation: ChatConversation) {
        database.withTransaction {
            if (conversations.getById(conversation.id.value) == null) {
                throw ChatEntityNotFoundException("Conversation not found: ${conversation.id.value}")
            }
            conversations.upsert(conversation.toEntity())
        }
    }

    override suspend fun deleteConversation(conversationId: ConversationId) {
        conversations.delete(conversationId.value)
    }

    override suspend fun getConversation(conversationId: ConversationId): ChatConversation? =
        conversations.getById(conversationId.value)?.toDomain()

    override suspend fun listConversations(query: ConversationQuery): List<ChatConversation> =
        conversations.list(query.includeArchived, query.pinnedOnly, query.limit, query.offset).map { it.toDomain() }

    override suspend fun upsertMessage(message: ChatMessage) {
        database.withTransaction {
            val conversation = conversations.getById(message.conversationId.value)
                ?: throw ChatEntityNotFoundException("Conversation not found: ${message.conversationId.value}")
            val existing = messages.getById(message.id.value)
            if (existing != null && existing.conversationId != message.conversationId.value) {
                throw ChatStorageException("Message cannot move between conversations")
            }
            messages.upsert(message.toEntity())
            conversations.upsert(conversation.copy(
                updatedAtEpochMillis = maxOf(conversation.updatedAtEpochMillis, message.updatedAtEpochMillis),
                lastMessageAtEpochMillis = maxOf(conversation.lastMessageAtEpochMillis ?: 0L, message.createdAtEpochMillis)
            ))
        }
    }

    override suspend fun appendTextDelta(
        messageId: ChatMessageId,
        delta: String,
        updatedAtEpochMillis: Long
    ): ChatMessage = database.withTransaction {
        val entity = messages.getById(messageId.value)
            ?: throw ChatEntityNotFoundException("Message not found: ${messageId.value}")
        val message = entity.toDomain().withTextDelta(delta, updatedAtEpochMillis)
        messages.upsert(message.toEntity())
        val conversation = conversations.getById(message.conversationId.value)
            ?: throw ChatEntityNotFoundException("Conversation not found: ${message.conversationId.value}")
        conversations.upsert(conversation.copy(
            updatedAtEpochMillis = maxOf(conversation.updatedAtEpochMillis, updatedAtEpochMillis)
        ))
        message
    }

    override suspend fun getMessage(messageId: ChatMessageId): ChatMessage? =
        messages.getById(messageId.value)?.toDomain()

    override suspend fun pageMessages(conversationId: ConversationId, query: MessageQuery): ChatMessagePage {
        if (conversations.getById(conversationId.value) == null) {
            throw ChatEntityNotFoundException("Conversation not found: ${conversationId.value}")
        }
        val rows = messages.page(conversationId.value, query.beforeSequence, query.limit + 1)
        val hasMore = rows.size > query.limit
        val page = rows.take(query.limit).asReversed().map { it.toDomain() }
        return ChatMessagePage(
            messages = page,
            nextBeforeSequence = if (hasMore) page.firstOrNull()?.sequence else null,
            hasMore = hasMore
        )
    }

    override suspend fun addAttachment(attachment: ChatAttachment) {
        database.withTransaction {
            if (conversations.getById(attachment.conversationId.value) == null) {
                throw ChatEntityNotFoundException("Conversation not found: ${attachment.conversationId.value}")
            }
            attachments.upsert(attachment.toEntity())
        }
    }

    override suspend fun getAttachment(attachmentId: String): ChatAttachment? =
        attachments.getById(attachmentId)?.toDomain()

    override suspend fun searchMessages(query: String, limit: Int): List<ChatSearchResult> {
        require(limit in 1..200)
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val escaped = needle.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return messages.search(escaped, limit).mapNotNull { row ->
            conversations.getById(row.conversationId)?.let { ChatSearchResult(row.toDomain(), it.title) }
        }
    }

    suspend fun recoverInterruptedMessages(nowEpochMillis: Long): Int = database.withTransaction {
        var recovered = 0
        messages.getUnfinished().forEach { row ->
            val message = row.toDomain().copy(
                status = ChatMessageStatus.INTERRUPTED,
                finishReason = ChatFinishReason.UNKNOWN,
                updatedAtEpochMillis = maxOf(nowEpochMillis, row.updatedAtEpochMillis)
            )
            messages.upsert(message.toEntity())
            recovered += 1
        }
        recovered
    }

    private fun ChatConversation.toEntity() = ConversationEntity(
        id = id.value, title = title, createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis, lastMessageAtEpochMillis = lastMessageAtEpochMillis,
        providerId = providerId, modelId = modelId, payload = json.encodeToString(this),
        isArchived = isArchived, isPinned = isPinned
    )

    private fun ConversationEntity.toDomain() = json.decodeFromString<ChatConversation>(payload)

    private fun ChatMessage.toEntity() = MessageEntity(
        id = id.value, conversationId = conversationId.value, role = role.name, status = status.name,
        sequence = sequence, createdAtEpochMillis = createdAtEpochMillis, updatedAtEpochMillis = updatedAtEpochMillis,
        plainText = parts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text },
        payload = json.encodeToString(this)
    )

    private fun MessageEntity.toDomain() = json.decodeFromString<ChatMessage>(payload)

    private fun ChatAttachment.toEntity() = AttachmentEntity(
        id = id, conversationId = conversationId.value, displayName = displayName, mimeType = mimeType,
        sizeBytes = sizeBytes, contentUri = contentUri, createdAtEpochMillis = createdAtEpochMillis, sha256 = sha256
    )

    private fun AttachmentEntity.toDomain() = ChatAttachment(
        id = id, conversationId = ConversationId(conversationId), displayName = displayName,
        mimeType = mimeType, sizeBytes = sizeBytes, contentUri = contentUri,
        createdAtEpochMillis = createdAtEpochMillis, sha256 = sha256
    )
}
