package com.zerostudio.ai.chat.storage.android

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class, AttachmentEntity::class],
    version = 1,
    exportSchema = true
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun conversations(): ChatConversationDao
    abstract fun messages(): ChatMessageDao
    abstract fun attachments(): ChatAttachmentDao
}
