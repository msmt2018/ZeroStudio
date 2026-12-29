package com.zerostudio.ai.agent.application

import com.zerostudio.ai.agent.mcp.McpClientManager
import com.zerostudio.ai.agent.mcp.McpConnectionPhase
import com.zerostudio.ai.agent.runtime.AgentContextSource
import com.zerostudio.ai.agent.runtime.AgentContextSourceKind
import com.zerostudio.ai.agent.runtime.AgentContextTrust
import com.zerostudio.ai.chat.context.ContextSensitivity
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class McpResourceContextSelection(
    val serverId: String,
    val uri: String,
    val priority: Int = 0,
    val sensitivity: ContextSensitivity = ContextSensitivity.WORKSPACE,
    val providerSharingApproved: Boolean = false,
) {
    init {
        require(serverId.isNotBlank())
        require(uri.isNotBlank())
    }
}

data class McpPromptContextSelection(
    val serverId: String,
    val promptName: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val priority: Int = 0,
    val sensitivity: ContextSensitivity = ContextSensitivity.PRIVATE,
    val providerSharingApproved: Boolean = false,
) {
    init {
        require(serverId.isNotBlank())
        require(promptName.isNotBlank())
    }
}

/**
 * Loads only host-selected MCP Resources and Prompts. All returned content is marked as
 * tool-untrusted and passed through the shared privacy/token context pipeline.
 */
class McpAgentContextSourceProvider(
    private val manager: McpClientManager,
    private val resources: List<McpResourceContextSelection>,
    private val prompts: List<McpPromptContextSelection>,
    private val maxCharactersPerSource: Int = 64_000,
) {
    init {
        require(maxCharactersPerSource > 0)
        require(resources.map { it.serverId to it.uri }.distinct().size == resources.size)
        require(prompts.map { it.serverId to it.promptName }.distinct().size == prompts.size)
    }

    suspend fun load(): List<AgentContextSource> = buildList {
        resources.forEach { selection ->
            val snapshot = manager.state.value[selection.serverId]
                ?: error("MCP server is not configured: " + selection.serverId)
            check(snapshot.phase == McpConnectionPhase.READY) {
                "MCP server is not ready: " + selection.serverId
            }
            check(snapshot.resources.any { it.uri == selection.uri }) {
                "MCP resource is not advertised by the selected server: " + selection.uri
            }
            val result = manager.readResource(selection.serverId, selection.uri)
            val text = result.contents.mapNotNull(::extractText)
                .joinToString("\n")
                .takeCodePoints(maxCharactersPerSource)
            if (text.isNotBlank()) {
                add(
                    AgentContextSource(
                        sourceId = "mcp-resource:" + selection.serverId + ":" + selection.uri,
                        content = text,
                        kind = AgentContextSourceKind.TOOL_OBSERVATION,
                        trust = AgentContextTrust.TOOL_UNTRUSTED,
                        revision = snapshot.updatedAtEpochMillis.toString(),
                        priority = selection.priority,
                        sensitivity = selection.sensitivity,
                        providerSharingApproved = selection.providerSharingApproved,
                        capturedAtEpochMillis = System.currentTimeMillis().coerceAtLeast(1L),
                    ),
                )
            }
        }
        prompts.forEach { selection ->
            val snapshot = manager.state.value[selection.serverId]
                ?: error("MCP server is not configured: " + selection.serverId)
            check(snapshot.phase.name == "READY") {
                "MCP server is not ready: " + selection.serverId
            }
            check(snapshot.prompts.any { it.name == selection.promptName }) {
                "MCP prompt is not advertised by the selected server: " + selection.promptName
            }
            val result = manager.getPrompt(
                serverId = selection.serverId,
                promptName = selection.promptName,
                arguments = selection.arguments,
            )
            val text = result.messages.mapNotNull { message ->
                val content = extractText(message.content) ?: return@mapNotNull null
                message.role + ": " + content
            }.joinToString("\n")
                .takeCodePoints(maxCharactersPerSource)
            if (text.isNotBlank()) {
                add(
                    AgentContextSource(
                        sourceId = "mcp-prompt:" + selection.serverId + ":" + selection.promptName,
                        content = text,
                        kind = AgentContextSourceKind.TOOL_OBSERVATION,
                        trust = AgentContextTrust.TOOL_UNTRUSTED,
                        revision = snapshot.updatedAtEpochMillis.toString(),
                        priority = selection.priority,
                        sensitivity = selection.sensitivity,
                        providerSharingApproved = selection.providerSharingApproved,
                        capturedAtEpochMillis = System.currentTimeMillis().coerceAtLeast(1L),
                    ),
                )
            }
        }
    }

    private fun extractText(element: JsonElement): String? = when (element) {
        is JsonObject -> {
            val type = element["type"]?.jsonPrimitive?.contentOrNull
            if (type == "text") element["text"]?.jsonPrimitive?.contentOrNull else null
        }
        is JsonPrimitive -> element.content.takeIf { element.isString }
        else -> null
    }

    private fun String.takeCodePoints(maximum: Int): String {
        val count = codePointCount(0, length)
        val end = offsetByCodePoints(0, minOf(count, maximum))
        return substring(0, end)
    }
}
