package com.zerostudio.ai.agent.application.editor

import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.idea.editor.api.model.DocumentId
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
        var resolvedDocument: DocumentId? = null
        val expected = DocumentId("document-42")
        val resolver = EditorDocumentResolver { workspaceId, documentId ->
            resolvedWorkspace = workspaceId
            resolvedDocument = documentId
            null
        }

        resolver.resolve("workspace-7", expected)

        assertEquals("workspace-7", resolvedWorkspace)
        assertEquals(expected, resolvedDocument)
    }
}
