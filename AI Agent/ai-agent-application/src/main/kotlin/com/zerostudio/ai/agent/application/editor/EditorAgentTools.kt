package com.zerostudio.ai.agent.application.editor

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Host adapter for resolving a currently open document by its stable identity.
 *
 * The resolver must enforce workspace membership and return only documents owned by that
 * workspace. It must not open arbitrary paths or create a document as a side effect.
 */
fun interface EditorDocumentResolver {
    fun resolve(workspaceId: String, documentId: DocumentId): EditorDocument?
}

/**
 * Agent tools that operate on the authoritative editor document model.
 *
 * Reads use immutable, bounded snapshots. Mutations use version-checked EditTransaction commits;
 * there is no direct buffer mutation, filesystem write, or implicit save.
 */
class EditorAgentTools(
    private val documentResolver: EditorDocumentResolver,
) {
    fun all(): List<AgentTool> = listOf(
        ReadEditorDocumentTool(documentResolver),
        ApplyEditorEditsTool(documentResolver),
    )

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
            if (rawId.isBlank() || rawId.length > MAX_DOCUMENT_ID_LENGTH) {
                return failure("INVALID_DOCUMENT_ID")
            }
            val document = resolver.resolve(context.workspaceId, DocumentId(rawId))
                ?: return failure("DOCUMENT_NOT_OPEN_OR_NOT_IN_WORKSPACE")

            return try {
                currentCoroutineContext().ensureActive()
                executeForDocument(invocation, context, document)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                failure(invalid.message?.takeIf(String::isNotBlank) ?: "INVALID_ARGUMENT")
            } catch (denied: SecurityException) {
                failure("DOCUMENT_ACCESS_DENIED")
            } catch (unexpected: IllegalStateException) {
                failure("DOCUMENT_STATE_UNAVAILABLE")
            }
        }

        protected abstract suspend fun executeForDocument(
            invocation: AgentToolInvocation,
            context: AgentToolExecutionContext,
            document: EditorDocument,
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

        protected fun requiredString(arguments: JsonObject, name: String): String =
            arguments[name]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("INVALID_ARGUMENT_$name")
    }

    private class ReadEditorDocumentTool(resolver: EditorDocumentResolver) : EditorDocumentTool(
        resolver = resolver,
        toolName = "read_document",
        title = "Read open editor document",
        description = "Read a bounded UTF-8 byte range from an open editor document snapshot.",
        schema = objectSchema(
            properties = buildJsonObject {
                put("documentId", stringSchema("Stable ID of an open document."))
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
            context: AgentToolExecutionContext,
            document: EditorDocument,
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
                val chunk = snapshot.read(
                    range = TextRange(TextOffset(start), TextOffset(end)),
                    maxBytes = maxBytes,
                )
                val structured = buildJsonObject {
                    put("documentId", snapshot.documentId.value)
                    put("version", snapshot.version.value)
                    put("startByte", chunk.range.start.byteOffset)
                    put("endByte", chunk.range.end.byteOffset)
                    put("byteLength", chunk.range.length)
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
                put("documentId", stringSchema("Stable ID of an open document."))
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
                            JsonPrimitive("startByte"),
                            JsonPrimitive("endByte"),
                            JsonPrimitive("replacement"),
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
            context: AgentToolExecutionContext,
            document: EditorDocument,
        ): AgentToolResult {
            if (document.metadata.isReadOnly) return failure("DOCUMENT_READ_ONLY")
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
                replacementBytes = Math.addExact(replacementBytes, replacement.toByteArray(Charsets.UTF_8).size.toLong())
                require(replacementBytes <= MAX_REPLACEMENT_BYTES) { "REPLACEMENT_BUDGET_EXCEEDED" }
                TextEdit(TextRange(TextOffset(start), TextOffset(end)), replacement)
            }

            val currentVersion = document.version
            if (currentVersion.value != expectedVersion) {
                return failure("VERSION_CONFLICT", "expected=$expectedVersion,current=${currentVersion.value}")
            }
            val snapshot = document.snapshot()
            try {
                require(snapshot.version.value == expectedVersion) { "VERSION_CONFLICT" }
                edits.forEach { edit ->
                    require(edit.range.end.byteOffset <= snapshot.byteLength) { "EDIT_RANGE_OUT_OF_BOUNDS" }
                    snapshot.coordinateAt(edit.range.start, com.zerostudio.idea.editor.api.model.TextCoordinateEncoding.UTF8)
                    snapshot.coordinateAt(edit.range.end, com.zerostudio.idea.editor.api.model.TextCoordinateEncoding.UTF8)
                }
            } finally {
                snapshot.close()
            }

            return when (val result = document.apply(
                EditTransaction(
                    expectedVersion = DocumentVersion(expectedVersion),
                    edits = edits,
                    label = "AI Agent edit",
                    origin = EditOrigin.CODE_ACTION,
                    operationId = invocation.invocationId.value,
                ),
            )) {
                is EditApplyResult.Applied -> success(
                    "Applied ${edits.size} edit(s).",
                    buildJsonObject {
                        put("documentId", result.change.documentId.value)
                        put("previousVersion", result.change.previousVersion.value)
                        put("newVersion", result.change.newVersion.value)
                        put("changedRangeCount", result.change.changedRanges.size)
                    },
                )
                is EditApplyResult.VersionConflict -> failure(
                    "VERSION_CONFLICT",
                    "expected=${result.expectedVersion.value},current=${result.currentVersion.value}",
                )
                is EditApplyResult.Rejected -> failure("EDIT_REJECTED", result.reason)
                is EditApplyResult.Failed -> failure("EDIT_FAILED", result.cause.javaClass.simpleName)
            }
        }
    }

    private companion object {
        const val CAPABILITY_READ = "editor.read"
        const val CAPABILITY_WRITE = "editor.write"
        const val MAX_DOCUMENT_ID_LENGTH = 256
        const val DEFAULT_READ_BYTES = 32 * 1024
        const val MAX_READ_BYTES = 64 * 1024
        const val MAX_EDITS = 32
        const val MAX_REPLACEMENT_BYTES = 64 * 1024L

        fun objectSchema(
            properties: JsonObject,
            required: List<String>,
        ): JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", properties)
            put("required", JsonArray(required.map { JsonPrimitive(it) }))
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
