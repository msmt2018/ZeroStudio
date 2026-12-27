package com.zerostudio.ai.chat.storage.android

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatConversationDao {
    @Query("SELECT * FROM chat_conversations WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM chat_conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Query("""
        SELECT * FROM chat_conversations
        WHERE (:includeArchived = 1 OR isArchived = 0)
          AND (:pinnedOnly = 0 OR isPinned = 1)
        ORDER BY isPinned DESC, COALESCE(lastMessageAtEpochMillis, updatedAtEpochMillis) DESC, id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun list(includeArchived: Boolean, pinnedOnly: Boolean, limit: Int, offset: Int): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversationEntity)

    @Query("DELETE FROM chat_conversations WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY sequence ASC, createdAtEpochMillis ASC, id ASC")
    fun observeConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Query("""
        SELECT * FROM chat_messages
        WHERE conversationId = :conversationId
          AND (:beforeSequence IS NULL OR sequence < :beforeSequence)
        ORDER BY sequence DESC, createdAtEpochMillis DESC
        LIMIT :limit
    """)
    suspend fun page(conversationId: String, beforeSequence: Long?, limit: Int): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MessageEntity)

    @Query("""
        SELECT * FROM chat_messages
        WHERE plainText LIKE '%' || :query || '%'
        ORDER BY createdAtEpochMillis DESC
        LIMIT :limit
    """)
    suspend fun search(query: String, limit: Int): List<MessageEntity>

    @Query("UPDATE chat_messages SET status = 'INTERRUPTED', updatedAtEpochMillis = :now WHERE status IN ('DRAFT', 'STREAMING')")
    suspend fun markUnfinishedInterrupted(now: Long): Int
}

@Dao
interface ChatAttachmentDao {
    @Query("SELECT * FROM chat_attachments WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AttachmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AttachmentEntity)
}
