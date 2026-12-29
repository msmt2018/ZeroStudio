package com.zerostudio.ai.agent.mcp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class McpSdkProtocolConnectorPolicyTest {
    @Test
    fun rejectsHttpEndpointWithoutExplicitHostNetworkPolicy() = runBlocking {
        val config = McpServerConfig(
            id = "untrusted-http",
            displayName = "Untrusted HTTP server",
            transport = McpTransportKind.STREAMABLE_HTTP,
            endpoint = "http://127.0.0.1:4318/mcp",
        )

        val failure = runCatching {
            McpSdkProtocolConnector().connect(config)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("host network policy"))
    }

    @Test
    fun rejectsStdioCommandWithoutExplicitHostAllowlist() = runBlocking {
        val config = McpServerConfig(
            id = "untrusted-stdio",
            displayName = "Untrusted process",
            transport = McpTransportKind.STDIO,
            endpoint = "untrusted-server-command",
        )

        val failure = runCatching {
            McpSdkProtocolConnector().connect(config)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("host command policy"))
    }
}
