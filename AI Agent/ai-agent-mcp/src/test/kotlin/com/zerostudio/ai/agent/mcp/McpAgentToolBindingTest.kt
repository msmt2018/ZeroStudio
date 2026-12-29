package com.zerostudio.ai.agent.mcp

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolRegistry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpAgentToolBindingTest {
    @Test
    fun publishesRemoteToolsAsApprovalGatedAgentToolsAndUnregistersThem() = runTest {
        val registry = FakeRegistry()
        val manager = McpClientManager(
            connector = McpProtocolConnector { config ->
                FakeConnection(config)
            },
            parentContext = coroutineContext,
        )
        val config = McpServerConfig(
            id = "local-server",
            displayName = "Local MCP",
            transport = McpTransportKind.STREAMABLE_HTTP,
            endpoint = "https://example.test/mcp",
        )
        manager.connect(config)
        val binding = McpAgentToolBinding(manager, registry)

        binding.synchronize(config.id)

        val registered = registry.descriptors().single()
        assertEquals("Local MCP: echo", registered.title)
        assertTrue(registered.requiresApproval)
        assertEquals(setOf("mcp.server.${registered.id.value.split('.')[1]}.invoke"), registered.requiredCapabilities)

        val invocation = AgentToolInvocation(
            invocationId = AgentInvocationId("invocation-1"),
            runId = AgentRunId("run-1"),
            stepId = AgentStepId("step-1"),
            toolId = registered.id,
            arguments = JsonObject(emptyMap()),
            workspaceId = "workspace-1",
            requestedAtEpochMillis = 1L,
        )
        val result = registry.find(registered.id)!!.execute(
            invocation,
            AgentToolExecutionContext(
                runId = invocation.runId,
                workspaceId = invocation.workspaceId,
                workingDirectory = null,
                grantedCapabilities = registered.requiredCapabilities,
                cancellationTokenId = "cancel-1",
                deadlineEpochMillis = 10_000L,
            ),
        )
        assertEquals("echo-result", result.content)

        binding.unregisterServer(config.id)
        assertTrue(registry.descriptors().isEmpty())
        manager.closeAndJoin()
    }

    private class FakeRegistry : AgentToolRegistry {
        private val tools = LinkedHashMap<AgentToolId, AgentTool>()

        override fun descriptors() = tools.values.map { it.descriptor }

        override fun find(toolId: AgentToolId) = tools[toolId]

        override suspend fun register(tool: AgentTool) {
            check(tools.putIfAbsent(tool.descriptor.id, tool) == null)
        }

        override suspend fun unregister(toolId: AgentToolId) {
            tools.remove(toolId)
        }
    }

    private class FakeConnection(
        private val config: McpServerConfig,
    ) : McpProtocolConnection {
        override suspend fun initialize() =
            McpServerIdentity("fake", "1", "2025-11-25")

        override suspend fun listTools() = listOf(
            McpRemoteTool(
                name = "echo",
                description = "Echo input",
                inputSchema = buildJsonObject { put("type", JsonPrimitive("object")) },
            )
        )

        override suspend fun callTool(name: String, arguments: JsonObject) =
            McpToolCallResult(content = listOf(JsonPrimitive("echo-result")))

        override suspend fun listResources() = emptyList<McpRemoteResource>()

        override suspend fun readResource(uri: String) =
            McpResourceReadResult(contents = emptyList())

        override suspend fun subscribeResource(uri: String) = Unit

        override suspend fun unsubscribeResource(uri: String) = Unit

        override suspend fun listPrompts() = emptyList<McpRemotePrompt>()

        override suspend fun getPrompt(name: String, arguments: JsonObject) =
            McpPromptResult(messages = emptyList())

        override suspend fun close() = Unit
    }
}
