package com.zerostudio.ai.agent.application.editor

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@JvmInline
value class AgentEditorDocumentId(val value: String) {
    init {
        require(value.isNotBlank() && value.length <= 4_096)
    }
}

data class AgentEditorTextRange(
    val startByte: Long,
    val endByte: Long,
) {
    init {
        require(startByte >= 0L)
        require(endByte >= startByte)
    }
}

data class AgentEditorTextChunk(
    val range: AgentEditorTextRange,
    val text: String,
    val isComplete: Boolean,
)

data class AgentEditorByteEdit(
    val range: AgentEditorTextRange,
    val replacement: String,
)

interface AgentEditorDocumentSnapshot : Closeable {
    val documentId: AgentEditorDocumentId
    val version: Long
    val byteLength: Long

    /**
     * Reads UTF-8 content without splitting a UTF-8 code point. Implementations must return
     * a range contained in [range], no larger than [maxBytes], and report truncation via
     * [AgentEditorTextChunk.isComplete].
     */
    fun readUtf8(range: AgentEditorTextRange, maxBytes: Int): AgentEditorTextChunk
}

sealed interface AgentEditorEditResult {
    data class Applied(
        val documentId: AgentEditorDocumentId,
        val previousVersion: Long,
        val newVersion: Long,
        val changedRangeCount: Int,
    ) : AgentEditorEditResult

    data class VersionConflict(val currentVersion: Long) : AgentEditorEditResult
    data class Rejected(val reason: String) : AgentEditorEditResult
    data class Failed(val reason: String) : AgentEditorEditResult
}

/**
 * Host-neutral editor boundary. The IDE host owns the concrete editor implementation and must
 * provide atomic, version-checked edits. The Agent module does not depend on a particular widget.
 */
interface AgentEditorDocument {
    val id: AgentEditorDocumentId
    val isReadOnly: Boolean
    val version: Long

    fun snapshot(): AgentEditorDocumentSnapshot

    fun applyEdits(
        expectedVersion: Long,
        edits: List<AgentEditorByteEdit>,
        operationId: String,
    ): AgentEditorEditResult
}

/**
 * Resolves only an already-open document belonging to the exact workspace.
 * Implementations must not open arbitrary paths or create documents as a side effect.
 */
fun interface EditorDocumentResolver {
    fun resolve(workspaceId: String, documentId: AgentEditorDocumentId): AgentEditorDocument?
}

class EditorAgentTools(
    private val documentResolver: EditorDocumentResolver,
) {
    fun all(): List<AgentTool> = buildList {
        add(ReadEditorDocumentTool(documentResolver))
        add(ApplyEditorEditsTool(documentResolver))
        (documentResolver as? OpenEditorDocumentsResolver)?.let { add(ListOpenEditorDocumentsTool(it)) }
    }

    private abstract class EditorDocumentTool(
        private val resolver: EditorDocumentResolver,
        toolName: String,
        title: String,
        description: String,
        schema: JsonObject,
        capability: String,
        risk: AgentToolRisk,
        requiresApproval: Boolean,
        timeoutMillis: Long,
        maxOutputBytes: Long,
    ) : AgentTool {
        protected val requiredCapability = capability

        final override val descriptor = AgentToolDescriptor(
            id = AgentToolId("editor.$toolName"),
            version = "1.0.0",
            title = title,
            description = description,
            inputSchema = schema,
            requiredCapabilities = setOf(capability),
            risk = risk,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = timeoutMillis,
            maxOutputBytes = maxOutputBytes,
            requiresApproval = requiresApproval,
        )

        final override suspend fun execute(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
        ): AgentToolResult {
            if (invocation.toolId != descriptor.id) return failure("TOOL_ID_MISMATCH")
            if (invocation.workspaceId != context.workspaceId) return failure("WORKSPACE_ID_MISMATCH")
            if (requiredCapability !in context.grantedCapabilities) return failure("CAPABILITY_NOT_GRANTED")
            if (System.currentTimeMillis() > context.deadlineEpochMillis) return failure("DEADLINE_EXCEEDED")

            val rawId = invocation.arguments["documentId"]?.jsonPrimitive?.contentOrNull
                ?: return failure("MISSING_ARGUMENT_documentId")
            val documentId = try {
                AgentEditorDocumentId(rawId)
            } catch (_: IllegalArgumentException) {
                return failure("INVALID_DOCUMENT_ID")
            }
            val document = withContext(Dispatchers.IO) {
                resolver.resolve(context.workspaceId, documentId)
            } ?: return failure("DOCUMENT_NOT_OPEN_OR_NOT_IN_WORKSPACE")
            return try {
                currentCoroutineContext().ensureActive()
                executeForDocument(invocation, document)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                failure(invalid.message?.takeIf(String::isNotBlank) ?: "INVALID_ARGUMENT")
            } catch (denied: SecurityException) {
                failure("DOCUMENT_ACCESS_DENIED")
            } catch (unexpected: IllegalStateException) {
                failure("DOCUMENT_STATE_UNAVAILABLE")
            } catch (arithmetic: ArithmeticException) {
                failure("NUMERIC_OVERFLOW")
            }
        }

        protected abstract suspend fun executeForDocument(
            invocation: AgentToolInvocation,
            document: AgentEditorDocument,
        ): AgentToolResult

        protected fun failure(code: String, detail: String? = null): AgentToolResult {
            val structured = buildJsonObject {
                put("code", code)
                detail?.let { put("detail", it.take(512)) }
            }
            return AgentToolResult(isError = true, content = code, structuredContent = structured)
        }

        protected fun success(content: String, structured: JsonObject) =
            AgentToolResult(isError = false, content = content, structuredContent = structured)

        protected fun requiredLong(arguments: JsonObject, name: String): Long =
            arguments[name]?.jsonPrimitive?.longOrNull
                ?: throw IllegalArgumentException("INVALID_ARGUMENT_$name")
    }

    private class ReadEditorDocumentTool(resolver: EditorDocumentResolver) : EditorDocumentTool(
        resolver = resolver,
        toolName = "read_document",
        title = "Read open editor document",
        description = "Read a bounded UTF-8 byte range from an open editor document snapshot.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("documentId", stringSchema("Workspace-relative file path or canonical ID of an open document."))
                put("startByte", integerSchema(0))
                put("endByte", integerSchema(0))
                put("maxBytes", integerSchema(1, MAX_READ_BYTES))
            },
            required = listOf("documentId", "startByte", "endByte"),
        ),
        capability = CAPABILITY_READ,
        risk = AgentToolRisk.READ_ONLY,
        requiresApproval = false,
        timeoutMillis = 10_000L,
        maxOutputBytes = MAX_READ_BYTES.toLong() + 2_048L,
    ) {
        override suspend fun executeForDocument(
            invocation: AgentToolInvocation,
            document: AgentEditorDocument,
        ): AgentToolResult {
            val start = requiredLong(invocation.arguments, "startByte")
            val end = requiredLong(invocation.arguments, "endByte")
            require(start >= 0L && end >= start) { "INVALID_RANGE" }
            val maxBytes = invocation.arguments["maxBytes"]?.jsonPrimitive?.intOrNull
                ?: DEFAULT_READ_BYTES
            require(maxBytes in 1..MAX_READ_BYTES) { "INVALID_MAX_BYTES" }

            val snapshot = document.snapshot()
            try {
                require(snapshot.documentId == document.id) { "DOCUMENT_ID_CHANGED" }
                require(end <= snapshot.byteLength) { "RANGE_OUT_OF_BOUNDS" }
                val chunk = snapshot.readUtf8(AgentEditorTextRange(start, end), maxBytes)
                require(chunk.range.startByte >= start && chunk.range.endByte <= end) {
                    "INVALID_SNAPSHOT_RANGE"
                }
                require(chunk.text.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                    "SNAPSHOT_READ_BUDGET_EXCEEDED"
                }
                val structured = buildJsonObject {
                    put("documentId", snapshot.documentId.value)
                    put("version", snapshot.version)
                    put("startByte", chunk.range.startByte)
                    put("endByte", chunk.range.endByte)
                    put("byteLength", chunk.range.endByte - chunk.range.startByte)
                    put("complete", chunk.isComplete)
                    put("text", chunk.text)
                }
                return success(chunk.text, structured)
            } finally {
                snapshot.close()
            }
        }
    }

    private class ApplyEditorEditsTool(resolver: EditorDocumentResolver) : EditorDocumentTool(
        resolver = resolver,
        toolName = "apply_edits",
        title = "Apply editor document edits",
        description = "Apply a bounded set of non-overlapping UTF-8 byte-range edits using an expected document version.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("documentId", stringSchema("Workspace-relative file path or canonical ID of an open document."))
                put("expectedVersion", integerSchema(0))
                put("edits", buildJsonObject {
                    put("type", "array")
                    put("minItems", 1)
                    put("maxItems", MAX_EDITS)
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("startByte", integerSchema(0))
                            put("endByte", integerSchema(0))
                            put("replacement", stringSchema("Replacement text."))
                        })
                        put("required", JsonArray(listOf(
                            kotlinx.serialization.json.JsonPrimitive("startByte"),
                            kotlinx.serialization.json.JsonPrimitive("endByte"),
                            kotlinx.serialization.json.JsonPrimitive("replacement"),
                        )))
                        put("additionalProperties", false)
                    })
                })
            },
            required = listOf("documentId", "expectedVersion", "edits"),
        ),
        capability = CAPABILITY_WRITE,
        risk = AgentToolRisk.LOCAL_MUTATION,
        requiresApproval = true,
        timeoutMillis = 15_000L,
        maxOutputBytes = 16L * 1024L,
    ) {
        override suspend fun executeForDocument(
            invocation: AgentToolInvocation,
            document: AgentEditorDocument,
        ): AgentToolResult {
            if (document.isReadOnly) return failure("DOCUMENT_READ_ONLY")
            val expectedVersion = requiredLong(invocation.arguments, "expectedVersion")
            require(expectedVersion >= 0L) { "INVALID_EXPECTED_VERSION" }
            val rawEdits = invocation.arguments["edits"] as? JsonArray
                ?: throw IllegalArgumentException("INVALID_ARGUMENT_edits")
            require(rawEdits.isNotEmpty() && rawEdits.size <= MAX_EDITS) { "INVALID_EDIT_COUNT" }

            var replacementBytes = 0L
            val edits = rawEdits.map { raw ->
                val item = raw as? JsonObject ?: throw IllegalArgumentException("INVALID_EDIT")
                val start = item["startByte"]?.jsonPrimitive?.longOrNull
                    ?: throw IllegalArgumentException("INVALID_EDIT_startByte")
                val end = item["endByte"]?.jsonPrimitive?.longOrNull
                    ?: throw IllegalArgumentException("INVALID_EDIT_endByte")
                val replacement = item["replacement"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalArgumentException("INVALID_EDIT_replacement")
                require(start >= 0L && end >= start) { "INVALID_EDIT_RANGE" }
                replacementBytes = Math.addExact(
                    replacementBytes,
                    replacement.toByteArray(Charsets.UTF_8).size.toLong(),
                )
                require(replacementBytes <= MAX_REPLACEMENT_BYTES) { "REPLACEMENT_BUDGET_EXCEEDED" }
                AgentEditorByteEdit(AgentEditorTextRange(start, end), replacement)
            }.sortedBy { it.range.startByte }

            for (index in 1 until edits.size) {
                require(edits[index - 1].range.endByte <= edits[index].range.startByte) {
                    "OVERLAPPING_EDITS"
                }
            }

            val snapshot = document.snapshot()
            try {
                require(snapshot.documentId == document.id) { "DOCUMENT_ID_CHANGED" }
                require(snapshot.version == expectedVersion) { "VERSION_CONFLICT" }
                edits.forEach { edit ->
                    require(edit.range.endByte <= snapshot.byteLength) { "EDIT_RANGE_OUT_OF_BOUNDS" }
                }
            } finally {
                snapshot.close()
            }

            return when (val result = document.applyEdits(
                expectedVersion = expectedVersion,
                edits = edits,
                operationId = invocation.invocationId.value,
            )) {
                is AgentEditorEditResult.Applied -> success(
                    "Applied ${edits.size} edit(s).",
                    buildJsonObject {
                        put("documentId", result.documentId.value)
                        put("previousVersion", result.previousVersion)
                        put("newVersion", result.newVersion)
                        put("changedRangeCount", result.changedRangeCount)
                    },
                )
                is AgentEditorEditResult.VersionConflict -> failure(
                    "VERSION_CONFLICT",
                    "expected=$expectedVersion,current=${result.currentVersion}",
                )
                is AgentEditorEditResult.Rejected -> failure("EDIT_REJECTED", result.reason)
                is AgentEditorEditResult.Failed -> failure("EDIT_FAILED", result.reason)
            }
        }
    }

    private companion object {
        const val CAPABILITY_READ = "editor.read"
        const val CAPABILITY_WRITE = "editor.write"
        const val DEFAULT_READ_BYTES = 32 * 1024
        const val MAX_READ_BYTES = 64 * 1024
        const val MAX_EDITS = 32
        const val MAX_REPLACEMENT_BYTES = 64 * 1024L

        fun objectSchema(properties: JsonObject, required: List<String>): JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", properties)
            put("required", JsonArray(required.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("additionalProperties", false)
        }

        fun stringSchema(description: String) = buildJsonObject {
            put("type", "string")
            put("description", description)
        }

        fun integerSchema(minimum: Int) = buildJsonObject {
            put("type", "integer")
            put("minimum", minimum)
        }

        fun integerSchema(minimum: Int, maximum: Int) = buildJsonObject {
            put("type", "integer")
            put("minimum", minimum)
            put("maximum", maximum)
        }
    }
}
