package com.zerostudio.idea.ai.agent

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.idea.projects.IProjectManager
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectModelWorkspaceAgentToolsTest {

    @Test
    fun registersOnlyReadOnlyWorkspaceToolsWithExplicitCapability() {
        val tools = ProjectModelWorkspaceAgentTools(unavailableProjectManager()).all()

        assertEquals(
            setOf(
                AgentToolId("workspace.list"),
                AgentToolId("workspace.read_file"),
                AgentToolId("workspace.search"),
            ),
            tools.map { it.descriptor.id }.toSet(),
        )
        tools.forEach { tool ->
            assertEquals(AgentToolRisk.READ_ONLY, tool.descriptor.risk)
            assertFalse(tool.descriptor.requiresApproval)
            assertEquals(setOf("workspace.read"), tool.descriptor.requiredCapabilities)
            assertTrue(tool.descriptor.maxOutputBytes > 0L)
            assertTrue(tool.descriptor.timeoutMillis > 0L)
        }
    }

    @Test
    fun everyWorkspaceToolFailsClosedWithoutReadCapability() = runBlocking {
        val tools = ProjectModelWorkspaceAgentTools(unavailableProjectManager()).all()
        tools.forEach { tool ->
            val result = tool.execute(
                invocation(tool.descriptor.id),
                context(emptySet()),
            )

            assertTrue("Expected tool to be denied: " + tool.descriptor.id, result.isError)
            assertEquals("CAPABILITY_NOT_GRANTED", result.content)
        }
    }

    @Test
    fun workspaceIdentityMismatchIsRejectedBeforeProjectAccess() = runBlocking {
        val tool = ProjectModelWorkspaceAgentTools(unavailableProjectManager())
            .all()
            .first()
        val result = tool.execute(
            invocation(tool.descriptor.id, workspaceId = "other-workspace"),
            context(setOf("workspace.read")),
        )

        assertTrue(result.isError)
        assertEquals("WORKSPACE_ID_MISMATCH", result.content)
    }

    private fun invocation(
        toolId: AgentToolId,
        workspaceId: String = WORKSPACE_ID,
    ) = AgentToolInvocation(
        invocationId = AgentInvocationId("workspace-test-invocation"),
        runId = AgentRunId("workspace-test-run"),
        stepId = AgentStepId("workspace-test-step"),
        toolId = toolId,
        arguments = JsonObject(emptyMap()),
        workspaceId = workspaceId,
        requestedAtEpochMillis = 1L,
    )

    private fun context(capabilities: Set<String>) = AgentToolExecutionContext(
        runId = AgentRunId("workspace-test-run"),
        workspaceId = WORKSPACE_ID,
        workingDirectory = null,
        grantedCapabilities = capabilities,
        cancellationTokenId = "workspace-test-cancel",
        deadlineEpochMillis = System.currentTimeMillis() + 60_000L,
    )

    private fun unavailableProjectManager(): IProjectManager =
        Proxy.newProxyInstance(
            IProjectManager::class.java.classLoader,
            arrayOf(IProjectManager::class.java),
        ) { proxy, method, arguments ->
            when (method.name) {
                "toString" -> "UnavailableProjectManager"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === arguments?.firstOrNull()
                else -> throw AssertionError(
                    "Project manager must not be accessed before permission and identity checks: " + method.name,
                )
            }
        } as IProjectManager

    private companion object {
        const val WORKSPACE_ID = "/workspace/project"
    }
}
