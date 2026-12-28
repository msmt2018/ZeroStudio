package com.zerostudio.ai.agent.application.workspace

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WorkspaceAgentToolsTest {
    private lateinit var root: Path
    private lateinit var tools: Map<String, com.zerostudio.ai.agent.api.AgentTool>

    @Before
    fun setUp() {
        root = Files.createTempDirectory("agent-workspace-tools")
        Files.createDirectories(root.resolve("src"))
        Files.write(root.resolve("src/Main.kt"), "package sample\n\nfun main() = println(\"agent workspace\")\n".toByteArray(Charsets.UTF_8))
        Files.write(root.resolve("README.md"), "# Workspace\nagent workspace tools\n".toByteArray(Charsets.UTF_8))
        tools = WorkspaceAgentTools(WorkspaceRootResolver { id ->
            if (id == "workspace-1") root else null
        }).all().associateBy { it.descriptor.id.value }
    }

    @After
    fun tearDown() {
        if (Files.exists(root)) {
            Files.walk(root).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    @Test
    fun listsWorkspaceEntriesWithinRoot() = runBlocking {
        val result = invoke(
            toolId = "workspace.list",
            arguments = buildJsonObject { put("path", "src") },
        )

        assertFalse(result.isError)
        assertTrue(result.content.contains("Main.kt"))
        assertTrue(result.content.contains("\"type\":\"file\""))
    }

    @Test
    fun readsWorkspaceFileThroughFileManager() = runBlocking {
        val result = invoke(
            toolId = "workspace.read_file",
            arguments = buildJsonObject { put("path", "src/Main.kt") },
        )

        assertFalse(result.isError)
        assertTrue(result.content.contains("fun main()"))
        assertTrue(result.structuredContent["path"].toString().contains("src/Main.kt"))
    }

    @Test
    fun searchesWorkspaceTextWithBoundedResult() = runBlocking {
        val result = invoke(
            toolId = "workspace.search",
            arguments = buildJsonObject {
                put("query", "agent workspace")
                put("maxResults", 5)
            },
        )

        assertFalse(result.isError)
        assertTrue(result.content.contains("README.md"))
        assertTrue(result.content.contains("Main.kt"))
    }

    @Test
    fun rejectsPathTraversal() = runBlocking {
        val result = invoke(
            toolId = "workspace.read_file",
            arguments = buildJsonObject { put("path", "../outside.txt") },
        )

        assertTrue(result.isError)
        assertEquals("PATH_OUTSIDE_WORKSPACE", result.content)
    }

    @Test
    fun deniesExecutionWithoutGrantedCapability() = runBlocking {
        val result = invoke(
            toolId = "workspace.list",
            arguments = buildJsonObject {},
            capabilities = emptySet(),
        )

        assertTrue(result.isError)
        assertEquals("CAPABILITY_NOT_GRANTED", result.content)
    }

    @Test
    fun rejectsUnknownWorkspaceIdentity() = runBlocking {
        val result = invoke(
            toolId = "workspace.list",
            arguments = buildJsonObject {},
            workspaceId = "another-workspace",
        )

        assertTrue(result.isError)
        assertEquals("WORKSPACE_NOT_AVAILABLE", result.content)
    }

    private suspend fun invoke(
        toolId: String,
        arguments: kotlinx.serialization.json.JsonObject,
        capabilities: Set<String> = setOf("workspace.read"),
        workspaceId: String = "workspace-1",
    ) = checkNotNull(tools[toolId]).execute(
        invocation = AgentToolInvocation(
            invocationId = AgentInvocationId("invocation-1"),
            runId = AgentRunId("run-1"),
            stepId = AgentStepId("step-1"),
            toolId = AgentToolId(toolId),
            arguments = arguments,
            workspaceId = workspaceId,
            requestedAtEpochMillis = System.currentTimeMillis(),
        ),
        context = AgentToolExecutionContext(
            runId = AgentRunId("run-1"),
            workspaceId = workspaceId,
            workingDirectory = null,
            grantedCapabilities = capabilities,
            cancellationTokenId = "cancel-1",
            deadlineEpochMillis = System.currentTimeMillis() + 30_000L,
        ),
    )
}
