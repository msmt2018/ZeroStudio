package com.zerostudio.ai.chat.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatModelsTest {
    private val json = Json { classDiscriminator = "part_type" }

    @Test
    fun messagePartsRoundTripWithStableDiscriminator() {
        val message = ChatMessage(
            conversationId = ConversationId("conversation-1"),
            role = ChatMessageRole.ASSISTANT,
            parts = listOf(
                ChatMessagePart.Text("hello"),
                ChatMessagePart.ToolCall("call-1", "lookup", buildJsonObject { put("q", "x") })
            ),
            createdAtEpochMillis = 10
        )
        assertEquals(message, json.decodeFromString<ChatMessage>(json.encodeToString(message)))
    }

    @Test
    fun textDeltaUpdatesLastTextPartAndTimestamp() {
        val message = ChatMessage(
            conversationId = ConversationId("conversation-1"),
            role = ChatMessageRole.ASSISTANT,
            parts = listOf(ChatMessagePart.Text("A"), ChatMessagePart.ToolCall("c", "tool", buildJsonObject {})),
            createdAtEpochMillis = 10,
            status = ChatMessageStatus.STREAMING
        )
        val updated = message.withTextDelta("B", 11)
        assertEquals("AB", updated.plainText())
        assertEquals(11L, updated.updatedAtEpochMillis)
        assertTrue(updated.parts.last() is ChatMessagePart.ToolCall)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeTokenCounts() { ChatTokenUsage(inputTokens = -1) }
}
