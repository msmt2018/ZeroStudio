package com.zerostudio.ai.chat.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@JvmInline
@Serializable
value class ConversationId(val value: String) {
    init { require(value.isNotBlank()) { "Conversation ID must not be blank" } }
    companion object { fun generate() = ConversationId(java.util.UUID.randomUUID().toString()) }
}

@JvmInline
@Serializable
value class ChatMessageId(val value: String) {
    init { require(value.isNotBlank()) { "Message ID must not be blank" } }
    companion object { fun generate() = ChatMessageId(java.util.UUID.randomUUID().toString()) }
}

@Serializable
enum class ChatMessageRole { SYSTEM, DEVELOPER, USER, ASSISTANT, TOOL }

@Serializable
enum class ChatMessageStatus { DRAFT, STREAMING, COMPLETE, INTERRUPTED, FAILED, CANCELLED }

@Serializable
enum class ChatFinishReason { STOP, LENGTH, TOOL_CALLS, CONTENT_FILTER, ERROR, CANCELLED, UNKNOWN }

@Serializable
data class ChatTokenUsage(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val totalTokens: Long = inputTokens + outputTokens,
    val cachedInputTokens: Long? = null,
    val reasoningTokens: Long? = null
) {
    init {
        require(inputTokens >= 0 && outputTokens >= 0 && totalTokens >= 0)
        require(cachedInputTokens == null || cachedInputTokens >= 0)
        require(reasoningTokens == null || reasoningTokens >= 0)
    }
}

@Serializable
sealed interface ChatMessagePart {
    @Serializable @SerialName("text")
    data class Text(val text: String) : ChatMessagePart

    @Serializable @SerialName("reasoning")
    data class Reasoning(val text: String, val isRedacted: Boolean = false) : ChatMessagePart

    @Serializable @SerialName("image")
    data class ImageReference(val attachmentId: String, val mimeType: String? = null, val detail: String? = null) : ChatMessagePart {
        init { require(attachmentId.isNotBlank()); require(mimeType == null || mimeType.contains('/')) }
    }

    @Serializable @SerialName("file")
    data class FileReference(
        val attachmentId: String,
        val fileName: String,
        val mimeType: String? = null,
        val sizeBytes: Long? = null
    ) : ChatMessagePart {
        init {
            require(attachmentId.isNotBlank() && fileName.isNotBlank())
            require(sizeBytes == null || sizeBytes >= 0)
        }
    }

    @Serializable @SerialName("tool_call")
    data class ToolCall(
        val callId: String,
        val name: String,
        val arguments: JsonObject,
        val providerCallId: String? = null
    ) : ChatMessagePart {
        init { require(callId.isNotBlank() && name.isNotBlank()) }
    }

    @Serializable @SerialName("tool_result")
    data class ToolResult(
        val callId: String,
        val name: String,
        val content: String,
        val isError: Boolean = false
    ) : ChatMessagePart {
        init { require(callId.isNotBlank() && name.isNotBlank()) }
    }
}

@Serializable
data class ChatMessage(
    val id: ChatMessageId = ChatMessageId.generate(),
    val conversationId: ConversationId,
    val role: ChatMessageRole,
    val parts: List<ChatMessagePart>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val status: ChatMessageStatus = ChatMessageStatus.COMPLETE,
    val finishReason: ChatFinishReason? = null,
    val usage: ChatTokenUsage? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val parentMessageId: ChatMessageId? = null,
    val sequence: Long = 0,
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(createdAtEpochMillis >= 0 && updatedAtEpochMillis >= createdAtEpochMillis)
        require(sequence >= 0)
        require(providerId == null || providerId.isNotBlank())
        require(modelId == null || modelId.isNotBlank())
        require(metadata.keys.none { it.isBlank() })
    }

    fun plainText(): String = parts.filterIsInstance<ChatMessagePart.Text>().joinToString("") { it.text }

    fun withTextDelta(delta: String, nowEpochMillis: Long): ChatMessage {
        require(status == ChatMessageStatus.STREAMING || status == ChatMessageStatus.DRAFT) {
            "Text can only be appended to a draft or streaming message"
        }
        require(nowEpochMillis >= updatedAtEpochMillis)
        val textIndex = parts.indexOfLast { it is ChatMessagePart.Text }
        val updatedParts = if (textIndex >= 0) {
            parts.toMutableList().also { current ->
                val existing = current[textIndex] as ChatMessagePart.Text
                current[textIndex] = existing.copy(text = existing.text + delta)
            }
        } else parts + ChatMessagePart.Text(delta)
        return copy(parts = updatedParts, updatedAtEpochMillis = nowEpochMillis, status = ChatMessageStatus.STREAMING)
    }
}

@Serializable
data class ChatConversation(
    val id: ConversationId = ConversationId.generate(),
    val title: String = "",
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val lastMessageAtEpochMillis: Long? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val systemPrompt: String? = null,
    val isArchived: Boolean = false,
    val isPinned: Boolean = false,
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(title.length <= 512)
        require(createdAtEpochMillis >= 0 && updatedAtEpochMillis >= createdAtEpochMillis)
        require(lastMessageAtEpochMillis == null || lastMessageAtEpochMillis >= createdAtEpochMillis)
        require(providerId == null || providerId.isNotBlank())
        require(modelId == null || modelId.isNotBlank())
        require(metadata.keys.none { it.isBlank() })
    }
}

@Serializable
data class ChatAttachment(
    val id: String,
    val conversationId: ConversationId,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val contentUri: String,
    val createdAtEpochMillis: Long,
    val sha256: String? = null
) {
    init {
        require(id.isNotBlank() && displayName.isNotBlank())
        require(sizeBytes >= 0 && contentUri.isNotBlank() && createdAtEpochMillis >= 0)
        require(sha256 == null || sha256.matches(Regex("[a-fA-F0-9]{64}")))
    }
}

@Serializable
data class ChatMessagePage(val messages: List<ChatMessage>, val nextBeforeSequence: Long?, val hasMore: Boolean) {
    init { require(!hasMore || nextBeforeSequence != null) }
}

@Serializable
data class ChatSearchResult(val message: ChatMessage, val conversationTitle: String)
