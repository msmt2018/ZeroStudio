package com.zerostudio.ai.chat.runtime

import com.zerostudio.ai.chat.model.ConversationId
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatToolSpecificationTest {
    private val schema = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("query", buildJsonObject { put("type", "string") })
        })
        put("required", kotlinx.serialization.json.buildJsonArray {
            add(kotlinx.serialization.json.JsonPrimitive("query"))
        })
        put("additionalProperties", false)
    }

    @Test
    fun requestCarriesToolDeclarationsAndChoice() {
        val definition = ChatToolDefinition(
            name = "workspace_search",
            description = "Search files in the current workspace",
            inputSchema = schema
        )
        val request = ChatModelRequest(
            conversationId = ConversationId("conversation"),
            providerId = "provider",
            modelId = "model",
            systemPrompt = null,
            messages = emptyList(),
            context = emptyList(),
            options = ChatGenerationOptions(),
            tools = listOf(definition),
            toolChoice = ChatToolChoice.REQUIRED
        )
        assertEquals(listOf(definition), request.tools)
        assertEquals(ChatToolChoice.REQUIRED, request.toolChoice)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateToolNames() {
        val definition = ChatToolDefinition("lookup", "Lookup", schema)
        ChatModelRequest(
            conversationId = ConversationId("conversation"),
            providerId = "provider",
            modelId = "model",
            systemPrompt = null,
            messages = emptyList(),
            context = emptyList(),
            options = ChatGenerationOptions(),
            tools = listOf(definition, definition)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRequiredChoiceWithoutTools() {
        ChatModelRequest(
            conversationId = ConversationId("conversation"),
            providerId = "provider",
            modelId = "model",
            systemPrompt = null,
            messages = emptyList(),
            context = emptyList(),
            options = ChatGenerationOptions(),
            toolChoice = ChatToolChoice.REQUIRED
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonObjectRootSchema() {
        ChatToolDefinition(
            name = "lookup",
            description = "Lookup",
            inputSchema = buildJsonObject { put("type", "string") }
        )
    }

    @Test
    fun providerNameNormalizationPreservesAgentToolIdentity() {
        val request = ChatModelRequest(
            conversationId = ConversationId("conversation"),
            providerId = "provider",
            modelId = "model",
            systemPrompt = null,
            messages = emptyList(),
            context = emptyList(),
            options = ChatGenerationOptions(),
            tools = listOf(ChatToolDefinition("workspace.read", "Read", schema))
        )
        val providerName = request.providerToolName("workspace.read")
        assertEquals("workspace_read", providerName)
        assertEquals("workspace.read", request.agentToolName(providerName))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNamesThatCollideAfterProviderNormalization() {
        ChatModelRequest(
            conversationId = ConversationId("conversation"),
            providerId = "provider",
            modelId = "model",
            systemPrompt = null,
            messages = emptyList(),
            context = emptyList(),
            options = ChatGenerationOptions(),
            tools = listOf(
                ChatToolDefinition("workspace.read", "Read", schema),
                ChatToolDefinition("workspace_read", "Read alias", schema)
            )
        )
    }

}
