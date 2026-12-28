package com.zerostudio.ai.agent.application.editor

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class AgentEditorDocumentInfo(
    val documentId: AgentEditorDocumentId,
    val displayName: String,
    val version: Long,
    val modifiedAtEpochMillis: Long,
) {
    init {
        require(displayName.isNotBlank())
        require(version >= 0L)
        require(modifiedAtEpochMillis >= 0L)
    }
}

/** Additional enumeration contract; EditorDocumentResolver remains a SAM for existing hosts. */
interface OpenEditorDocumentsResolver : EditorDocumentResolver {
    fun listOpenDocuments(workspaceId: String): List<AgentEditorDocumentInfo>
}

class ListOpenEditorDocumentsTool(
    private val resolver: OpenEditorDocumentsResolver,
) : AgentTool {
    override val descriptor = AgentToolDescriptor(
        id = AgentToolId("editor.list_open_documents"),
        version = "1.0.0",
        title = "List open editor documents",
        description = "List bounded metadata for documents already open in the active workspace.",
        inputSchema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("maxResults", buildJsonObject {
                    put("type", "integer")
                    put("minimum", 1)
                    put("maximum", MAX_RESULTS)
                })
            })
            put("additionalProperties", false)
        },
        requiredCapabilities = setOf(CAPABILITY_READ),
        risk = AgentToolRisk.READ_ONLY,
        executionMode = AgentToolExecutionMode.INLINE,
        timeoutMillis = 5_000L,
        maxOutputBytes = 512L * 1024L,
        requiresApproval = false,
    )

    override suspend fun execute(
        invocation: AgentToolInvocation,
        context: AgentToolExecutionContext,
    ): AgentToolResult {
        if (invocation.toolId != descriptor.id) return failure("TOOL_ID_MISMATCH")
        if (invocation.workspaceId != context.workspaceId) return failure("WORKSPACE_ID_MISMATCH")
        if (CAPABILITY_READ !in context.grantedCapabilities) return failure("CAPABILITY_NOT_GRANTED")
        if (System.currentTimeMillis() > context.deadlineEpochMillis) return failure("DEADLINE_EXCEEDED")

        val maxResults = (invocation.arguments["maxResults"]?.jsonPrimitive?.intOrNull ?: DEFAULT_RESULTS).coerceIn(1, MAX_RESULTS)

        return try {
            currentCoroutineContext().ensureActive()
            val documents = withContext(Dispatchers.IO) {
                resolver.listOpenDocuments(context.workspaceId)
            }
            val selected = documents
                .distinctBy { it.documentId }
                .sortedBy { it.documentId.value }
                .take(maxResults)
            val truncated = documents.size > selected.size
            val entries = JsonArray(selected.map { document ->
                kotlinx.serialization.json.buildJsonObject {
                    put("documentId", document.documentId.value)
                    put("name", document.displayName)
                    put("version", document.version)
                    put("modifiedAtEpochMillis", document.modifiedAtEpochMillis)
                }
            })
            val structured = buildJsonObject {
                put("documents", entries)
                put("count", selected.size)
                put("truncated", truncated)
            }
            AgentToolResult(
                isError = false,
                content = structured.toString(),
                structuredContent = structured,
                truncated = truncated,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            failure("WORKSPACE_ACCESS_DENIED")
        } catch (_: IllegalStateException) {
            failure("WORKSPACE_NOT_AVAILABLE")
        }
    }

    private fun failure(code: String) = AgentToolResult(
        isError = true,
        content = code,
        structuredContent = buildJsonObject { put("code", code) },
    )

    private companion object {
        const val CAPABILITY_READ = "editor.read"
        const val DEFAULT_RESULTS = 50
        const val MAX_RESULTS = 100
    }
}
