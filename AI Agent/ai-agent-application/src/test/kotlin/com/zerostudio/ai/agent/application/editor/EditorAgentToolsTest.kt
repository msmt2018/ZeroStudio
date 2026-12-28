package com.zerostudio.ai.agent.application.editor

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorAgentToolsTest {
    @Test
    fun exposesBoundedReadAndApprovalGatedEditTools() {
        val tools = EditorAgentTools(EditorDocumentResolver { _, _ -> null }).all()
        assertEquals(
            setOf(AgentToolId("editor.read_document"), AgentToolId("editor.apply_edits")),
            tools.map { it.descriptor.id }.toSet(),
        )

        val read = tools.single { it.descriptor.id == AgentToolId("editor.read_document") }.descriptor
        assertEquals(AgentToolRisk.READ_ONLY, read.risk)
        assertFalse(read.requiresApproval)
        assertEquals(setOf("editor.read"), read.requiredCapabilities)

        val edit = tools.single { it.descriptor.id == AgentToolId("editor.apply_edits") }.descriptor
        assertEquals(AgentToolRisk.LOCAL_MUTATION, edit.risk)
        assertTrue(edit.requiresApproval)
        assertEquals(setOf("editor.write"), edit.requiredCapabilities)
    }

    @Test
    fun resolverReceivesExactWorkspaceAndDocumentIdentity() {
        var resolvedWorkspace: String? = null
        var resolvedDocument: AgentEditorDocumentId? = null
        val expected = AgentEditorDocumentId("document-42")
        val resolver = EditorDocumentResolver { workspaceId, documentId ->
            resolvedWorkspace = workspaceId
            resolvedDocument = documentId
            null
        }

        resolver.resolve("workspace-7", expected)

        assertEquals("workspace-7", resolvedWorkspace)
        assertEquals(expected, resolvedDocument)
    }

    @Test
    fun readUsesBoundedSnapshotAndAlwaysClosesIt() = runBlocking {
        val document = FakeDocument("document-42", "hello world")
        val tool = EditorAgentTools(EditorDocumentResolver { _, _ -> document })
            .all().single { it.descriptor.id == AgentToolId("editor.read_document") }
        val result = tool.execute(
            invocation(
                toolId = "editor.read_document",
                arguments = buildJsonObject {
                    put("documentId", "document-42")
                    put("startByte", 0)
                    put("endByte", 5)
                    put("maxBytes", 5)
                },
            ),
            context(setOf("editor.read")),
        )

        assertFalse(result.isError)
        assertEquals("hello", result.content)
        assertTrue(document.snapshotClosed)
        assertEquals(5, document.lastReadMaxBytes)
    }

    @Test
    fun editRequiresWriteCapabilityAndUsesExpectedVersion() = runBlocking {
        val document = FakeDocument("document-42", "hello world")
        val tool = EditorAgentTools(EditorDocumentResolver { _, _ -> document })
            .all().single { it.descriptor.id == AgentToolId("editor.apply_edits") }
        val arguments = buildJsonObject {
            put("documentId", "document-42")
            put("expectedVersion", 7)
            put("edits", buildJsonArray {
                add(buildJsonObject {
                    put("startByte", 6)
                    put("endByte", 11)
                    put("replacement", "agent")
                })
            })
        }

        val denied = tool.execute(
            invocation("editor.apply_edits", arguments),
            context(emptySet()),
        )
        assertTrue(denied.isError)
        assertEquals(0, document.applyCount)

        val allowed = tool.execute(
            invocation("editor.apply_edits", arguments),
            context(setOf("editor.write")),
        )
        assertFalse(allowed.isError)
        assertEquals(1, document.applyCount)
        assertEquals(7L, document.appliedExpectedVersion)
        assertEquals("agent", document.appliedEdits.single().replacement)
    }

    @Test
    fun rejectsOverlappingEditsBeforeCallingHost() = runBlocking {
        val document = FakeDocument("document-42", "hello world")
        val tool = EditorAgentTools(EditorDocumentResolver { _, _ -> document })
            .all().single { it.descriptor.id == AgentToolId("editor.apply_edits") }
        val result = tool.execute(
            invocation(
                "editor.apply_edits",
                buildJsonObject {
                    put("documentId", "document-42")
                    put("expectedVersion", 7)
                    put("edits", buildJsonArray {
                        add(buildJsonObject {
                            put("startByte", 1)
                            put("endByte", 5)
                            put("replacement", "A")
                        })
                        add(buildJsonObject {
                            put("startByte", 4)
                            put("endByte", 8)
                            put("replacement", "B")
                        })
                    })
                },
            ),
            context(setOf("editor.write")),
        )

        assertTrue(result.isError)
        assertEquals(0, document.applyCount)
    }

    @Test
    fun openDocumentListingIsReadOnlyBoundedAndCapabilityGated() = runBlocking {
        var requestedWorkspace: String? = null
        val resolver = object : OpenEditorDocumentsResolver {
            override fun resolve(
                workspaceId: String,
                documentId: AgentEditorDocumentId,
            ): AgentEditorDocument? = null

            override fun listOpenDocuments(workspaceId: String): List<AgentEditorDocumentInfo> {
                requestedWorkspace = workspaceId
                return listOf(
                    AgentEditorDocumentInfo(
                        documentId = AgentEditorDocumentId("src/Main.kt"),
                        displayName = "Main.kt",
                        version = 12L,
                        modifiedAtEpochMillis = 1234L,
                    ),
                )
            }
        }
        val tool = EditorAgentTools(resolver).all().single {
            it.descriptor.id == AgentToolId("editor.list_open_documents")
        }
        assertEquals(AgentToolRisk.READ_ONLY, tool.descriptor.risk)
        assertFalse(tool.descriptor.requiresApproval)

        val denied = tool.execute(
            invocation("editor.list_open_documents", buildJsonObject {}),
            context(emptySet()),
        )
        assertTrue(denied.isError)
        assertEquals("CAPABILITY_NOT_GRANTED", denied.content)

        val result = tool.execute(
            invocation("editor.list_open_documents", buildJsonObject {}),
            context(setOf("editor.read")),
        )
        assertFalse(result.isError)
        assertEquals("workspace-7", requestedWorkspace)
        assertTrue(result.content.contains("src/Main.kt"))
        assertTrue(result.content.contains("1234"))
    }

    private fun invocation(
        toolId: String,
        arguments: kotlinx.serialization.json.JsonObject,
    ) = AgentToolInvocation(
        invocationId = AgentInvocationId("invocation-1"),
        runId = AgentRunId("run-1"),
        stepId = AgentStepId("step-1"),
        toolId = AgentToolId(toolId),
        arguments = arguments,
        workspaceId = "workspace-7",
        requestedAtEpochMillis = 1L,
    )

    private fun context(capabilities: Set<String>) = AgentToolExecutionContext(
        runId = AgentRunId("run-1"),
        workspaceId = "workspace-7",
        workingDirectory = null,
        grantedCapabilities = capabilities,
        cancellationTokenId = "cancel-1",
        deadlineEpochMillis = System.currentTimeMillis() + 60_000L,
    )

    private class FakeDocument(
        documentId: String,
        private val text: String,
    ) : AgentEditorDocument {
        override val id = AgentEditorDocumentId(documentId)
        override val isReadOnly: Boolean = false
        override val version: Long = 7L
        var snapshotClosed = false
        var lastReadMaxBytes = 0
        var applyCount = 0
        var appliedExpectedVersion: Long? = null
        var appliedEdits: List<AgentEditorByteEdit> = emptyList()

        override fun snapshot(): AgentEditorDocumentSnapshot =
            object : AgentEditorDocumentSnapshot {
                override val documentId = this@FakeDocument.id
                override val version = this@FakeDocument.version
                override val byteLength = text.toByteArray(Charsets.UTF_8).size.toLong()

                override fun readUtf8(range: AgentEditorTextRange, maxBytes: Int): AgentEditorTextChunk {
                    lastReadMaxBytes = maxBytes
                    val bytes = text.toByteArray(Charsets.UTF_8)
                    val start = range.startByte.toInt()
                    val end = range.endByte.toInt().coerceAtMost(bytes.size)
                    val actualEnd = minOf(end, start + maxBytes)
                    val content = bytes.copyOfRange(start, actualEnd).toString(Charsets.UTF_8)
                    return AgentEditorTextChunk(
                        range = AgentEditorTextRange(start.toLong(), actualEnd.toLong()),
                        text = content,
                        isComplete = actualEnd == end,
                    )
                }

                override fun close() {
                    snapshotClosed = true
                }
            }

        override fun applyEdits(
            expectedVersion: Long,
            edits: List<AgentEditorByteEdit>,
            operationId: String,
        ): AgentEditorEditResult {
            applyCount += 1
            appliedExpectedVersion = expectedVersion
            appliedEdits = edits
            return AgentEditorEditResult.Applied(
                documentId = id,
                previousVersion = expectedVersion,
                newVersion = expectedVersion + 1,
                changedRangeCount = edits.size,
            )
        }
    }
}
