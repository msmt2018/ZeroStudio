package com.zerostudio.ai.chat.storage.android

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chat_conversations",
    indices = [Index(value = ["updatedAtEpochMillis"]), Index(value = ["isArchived", "isPinned"])]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastMessageAtEpochMillis: Long?,
    val providerId: String?,
    val modelId: String?,
    val payload: String,
    val isArchived: Boolean,
    val isPinned: Boolean
)

@Entity(
    tableName = "chat_messages",
    primaryKeys = ["id"],
    indices = [
        Index(value = ["conversationId", "sequence"]),
        Index(value = ["conversationId", "createdAtEpochMillis"]),
        Index(value = ["status"])
    ],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ]
)
data class MessageEntity(
    val id: String,
    val conversationId: String,
    val role: String,
    val status: String,
    val sequence: Long,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val plainText: String,
    val payload: String
)

@Entity(
    tableName = "chat_attachments",
    primaryKeys = ["id"],
    indices = [Index(value = ["conversationId"])],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = androidx.room.ForeignKey.CASCADE
        )
    ]
)
data class AttachmentEntity(
    val id: String,
    val conversationId: String,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val contentUri: String,
    val createdAtEpochMillis: Long,
    val sha256: String?
)
