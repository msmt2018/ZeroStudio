package com.zerostudio.ai.agent.application

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.agent.mcp.McpProtocolConnector
import com.zerostudio.ai.agent.mcp.McpClientManager
import com.zerostudio.ai.agent.mcp.McpRemoteResource
import com.zerostudio.ai.agent.mcp.McpRemotePrompt
import com.zerostudio.ai.agent.mcp.McpPromptMessage
import com.zerostudio.ai.chat.context.ContextSensitivity
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.zerostudio.ai.agent.mcp.McpProtocolConnection
import com.zerostudio.ai.agent.mcp.McpServerConfig
import com.zerostudio.ai.agent.mcp.McpServerIdentity
import com.zerostudio.ai.agent.mcp.McpRemoteTool
import com.zerostudio.ai.agent.mcp.McpToolCallResult
import com.zerostudio.ai.agent.mcp.McpResourceReadResult
import com.zerostudio.ai.agent.mcp.McpPromptResult
import com.zerostudio.ai.agent.mcp.McpTransportKind
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.agent.runtime.InMemoryAgentPermissionAuditSink
import com.zerostudio.ai.agent.runtime.InMemoryAgentPermissionProfileStore
import com.zerostudio.ai.agent.runtime.AgentPermissionProfile
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AgentRuntimeComponentTest {
    @Test
    fun startupRecoveryRunsAfterComponentCreationAndCloseIsIdempotent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val component = AgentRuntimeComponent.create(
            context = context,
            parentScope = parentScope,
            dependencies = AgentApplicationDependencies(
                gateway = ChatModelGateway { flowOf(ChatModelEvent.Completed()) },
                permissionProfiles = InMemoryAgentPermissionProfileStore(),
                permissionAudit = InMemoryAgentPermissionAuditSink(),
            ),
            runDatabaseName = "agent-application-test-runs.db",
            recoveryDatabaseName = "agent-application-test-recovery.db",
        )

        assertTrue(component.recoverAfterToolRegistration().isEmpty())
        component.close()
        component.closeAndJoin()
        component.closeAndJoin()
        parentScope.cancel()
    }
    @Test
    fun mcpServersAreConnectedBoundAndClosedWithTheAgentComponent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val connection = FakeMcpConnection()
        val config = McpServerConfig(
            id = "local-test-server",
            displayName = "Local test server",
            transport = McpTransportKind.STDIO,
            endpoint = "fake-mcp-server",
        )
        val component = AgentRuntimeComponent.create(
            context = context,
            parentScope = parentScope,
            dependencies = AgentApplicationDependencies(
                gateway = ChatModelGateway { flowOf(ChatModelEvent.Completed()) },
                permissionProfiles = InMemoryAgentPermissionProfileStore(),
                permissionAudit = InMemoryAgentPermissionAuditSink(),
                mcpServers = listOf(config),
                mcpConnector = McpProtocolConnector { connection },
            ),
            runDatabaseName = "agent-mcp-test-runs.db",
            recoveryDatabaseName = "agent-mcp-test-recovery.db",
            permissionDatabaseName = "agent-mcp-test-permissions.db",
        )

        try {
            assertTrue(component.toolRegistry.descriptors().any { it.id.value.startsWith("mcp.") })
        } finally {
            component.closeAndJoin()
            parentScope.cancel()
        }
        assertEquals(1, connection.closeCount)
    }

    private class FakeMcpConnection : McpProtocolConnection {
        var closeCount = 0
            private set

        override suspend fun initialize() =
            McpServerIdentity("fake-mcp", "1.0", "2025-03-26")

        override suspend fun listTools() = listOf(
            McpRemoteTool(
                name = "echo",
                inputSchema = JsonObject(mapOf("type" to JsonPrimitive("object"))),
            ),
        )

        override suspend fun callTool(name: String, arguments: JsonObject) =
            McpToolCallResult(content = emptyList())

        override suspend fun listResources() = listOf(
            McpRemoteResource(
                uri = "file:///workspace/README.md",
                name = "README",
                mimeType = "text/markdown",
            ),
        )

        override suspend fun readResource(uri: String) = McpResourceReadResult(
            contents = listOf(
                buildJsonObject {
                    put("type", "text")
                    put("text", "MCP resource text")
                },
            ),
        )

        override suspend fun subscribeResource(uri: String) = Unit

        override suspend fun unsubscribeResource(uri: String) = Unit

        override suspend fun listPrompts() = listOf(
            McpRemotePrompt(name = "review", description = "Review a workspace"),
        )

        override suspend fun getPrompt(name: String, arguments: JsonObject) =
            McpPromptResult(
                messages = listOf(
                    McpPromptMessage(
                        role = "user",
                        content = buildJsonObject {
                            put("type", "text")
                            put("text", "MCP prompt text")
                        },
                    ),
                ),
            )

        override suspend fun close() {
            closeCount++
        }
    }

    @Test
    fun selectedMcpResourcesAndPromptsBecomeUntrustedContextSources() = runBlocking {
        val connection = FakeMcpConnection()
        val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = McpClientManager(
            connector = McpProtocolConnector { connection },
            parentContext = parentScope.coroutineContext,
        )
        val config = McpServerConfig(
            id = "context-server",
            displayName = "Context server",
            transport = McpTransportKind.STDIO,
            endpoint = "fake-mcp-server",
        )
        try {
            manager.reconcile(listOf(config))
            val provider = McpAgentContextSourceProvider(
                manager = manager,
                resources = listOf(
                    McpResourceContextSelection(
                        serverId = config.id,
                        uri = "file:///workspace/README.md",
                    ),
                ),
                prompts = listOf(
                    McpPromptContextSelection(
                        serverId = config.id,
                        promptName = "review",
                    ),
                ),
            )

            val sources = provider.load()
            assertEquals(2, sources.size)
            assertTrue(sources.all { it.trust == com.zerostudio.ai.agent.runtime.AgentContextTrust.TOOL_UNTRUSTED })
            assertEquals(ContextSensitivity.WORKSPACE, sources.first().sensitivity)
            assertEquals(ContextSensitivity.PRIVATE, sources.last().sensitivity)
            assertTrue(sources.first().content.contains("MCP resource text"))
            assertTrue(sources.last().content.contains("user: MCP prompt text"))
        } finally {
            manager.closeAndJoin()
            parentScope.cancel()
        }
    }

    @Test
    fun createsDurablePermissionStorageWhenHostDoesNotOverrideIt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val databaseName = "agent-application-permissions-test.db"
        context.deleteDatabase(databaseName)

        val component = AgentRuntimeComponent.create(
            context = context,
            parentScope = parentScope,
            dependencies = AgentApplicationDependencies(
                gateway = ChatModelGateway { flowOf(ChatModelEvent.Completed()) },
            ),
            runDatabaseName = "agent-application-permission-runs-test.db",
            recoveryDatabaseName = "agent-application-permission-recovery-test.db",
            permissionDatabaseName = databaseName,
        )
        try {
            val profiles = checkNotNull(component.permissionProfiles)
            val profile = AgentPermissionProfile(
                id = "component-read-only",
                allowedCapabilities = setOf("workspace.read"),
            )
            profiles.put(profile)
            assertTrue(profiles.find(profile.id) == profile)
        } finally {
            component.closeAndJoin()
            parentScope.cancel()
            context.deleteDatabase(databaseName)
        }
    }

}
