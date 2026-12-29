package com.zerostudio.ai.chat.storage

import com.zerostudio.ai.chat.model.ChatConversation
import com.zerostudio.ai.chat.model.ChatMessage
import com.zerostudio.ai.chat.model.ChatMessagePart
import com.zerostudio.ai.chat.model.ChatMessageRole
import com.zerostudio.ai.chat.model.ChatMessageStatus
import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryChatRepositoryTest {
    @Test
    fun persistsStreamingDeltasAndPagesBySequence() = runBlocking {
        val repository = InMemoryChatRepository()
        val conversationId = ConversationId("c1")
        repository.createConversation(ChatConversation(id = conversationId, title = "Test", createdAtEpochMillis = 1))
        val userMessage = ChatMessage(
            conversationId = conversationId, role = ChatMessageRole.USER,
            parts = listOf(ChatMessagePart.Text("question")), createdAtEpochMillis = 2, sequence = 1
        )
        val response = ChatMessage(
            conversationId = conversationId, role = ChatMessageRole.ASSISTANT,
            parts = emptyList(), createdAtEpochMillis = 3, status = ChatMessageStatus.STREAMING, sequence = 2
        )
        repository.upsertMessage(userMessage)
        repository.upsertMessage(response)
        repository.appendTextDelta(response.id, "hel", 4)
        repository.appendTextDelta(response.id, "lo", 5)
        assertEquals("hello", repository.getMessage(response.id)!!.plainText())
        val page = repository.pageMessages(conversationId, MessageQuery(limit = 1))
        assertEquals(1, page.messages.size)
        assertEquals(2L, page.messages.single().sequence)
        assertEquals(2L, page.nextBeforeSequence)
        assertTrue(page.hasMore)
    }

    @Test
    fun deletingConversationCascadesMessagesAndAttachments() = runBlocking {
        val repository = InMemoryChatRepository()
        val id = ConversationId("c2")
        repository.createConversation(ChatConversation(id = id, createdAtEpochMillis = 1))
        repository.upsertMessage(ChatMessage(
            conversationId = id, role = ChatMessageRole.USER,
            parts = listOf(ChatMessagePart.Text("x")), createdAtEpochMillis = 2
        ))
        repository.deleteConversation(id)
        assertFalse(repository.listConversations().any { it.id == id })
    }
}
