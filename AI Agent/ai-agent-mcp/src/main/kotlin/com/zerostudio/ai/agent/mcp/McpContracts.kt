package com.zerostudio.ai.agent.mcp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URI

@Serializable
enum class McpTransportKind {
    @SerialName("stdio") STDIO,
    @SerialName("sse") SSE,
    @SerialName("streamable_http") STREAMABLE_HTTP
}

@Serializable
data class McpServerConfig(
    val id: String,
    val displayName: String,
    val transport: McpTransportKind,
    val endpoint: String,
    val enabled: Boolean = true,
    val headers: Map<String, String> = emptyMap(),
    val credentialReference: String? = null,
    val commandArguments: List<String> = emptyList(),
    val requestTimeoutMillis: Long = 120_000L,
) {
    init {
        require(id.isNotBlank()) { "MCP server id must not be blank" }
        require(displayName.isNotBlank()) { "MCP server display name must not be blank" }
        require(endpoint.isNotBlank()) { "MCP endpoint must not be blank" }
        require(requestTimeoutMillis in 1L..600_000L) {
            "MCP request timeout must be between 1ms and 10 minutes"
        }
        require(headers.keys.none { it.isBlank() }) { "MCP header names must not be blank" }
        require(headers.values.none { '\\r' in it || '\\n' in it }) {
            "MCP header values must not contain line breaks"
        }
        require(headers.keys.none { it.equals("authorization", ignoreCase = true) }) {
            "Authorization credentials must be supplied through the credential vault"
        }
        require(credentialReference == null || credentialReference.isNotBlank()) {
            "MCP credential reference must not be blank"
        }
        require(commandArguments.size <= 128) {
            "MCP STDIO command cannot contain more than 128 arguments"
        }
        require(commandArguments.sumOf { it.length } <= 65_536) {
            "MCP STDIO command arguments exceed the 64 KiB limit"
        }
        if (transport == McpTransportKind.STDIO) {
            require(headers.isEmpty() && credentialReference == null) {
                "STDIO MCP servers cannot define HTTP headers or HTTP credentials"
            }
        } else {
            val uri = URI(endpoint)
            require(uri.scheme.equals("https", ignoreCase = true) ||
                uri.scheme.equals("http", ignoreCase = true)) {
                "HTTP MCP transports require an http or https endpoint"
            }
            require(!uri.host.isNullOrBlank() && uri.userInfo == null) {
                "MCP endpoint must contain a host and must not embed user credentials"
            }
        }
    }
}

@Serializable
enum class McpConnectionPhase {
    DISABLED,
    DISCONNECTED,
    CONNECTING,
    INITIALIZING,
    READY,
    RECONNECTING,
    CLOSING,
    FAILED
}

@Serializable
data class McpServerIdentity(
    val name: String,
    val version: String,
    val protocolVersion: String?,
)

@Serializable
data class McpRemoteTool(
    val name: String,
    val description: String? = null,
    val inputSchema: JsonObject = JsonObject(emptyMap()),
    val annotations: JsonObject = JsonObject(emptyMap()),
) {
    init {
        require(name.isNotBlank())
    }
}

@Serializable
data class McpRemoteResource(
    val uri: String,
    val name: String,
    val description: String? = null,
    val mimeType: String? = null,
) {
    init {
        require(uri.isNotBlank())
        require(name.isNotBlank())
    }
}

@Serializable
data class McpRemotePrompt(
    val name: String,
    val description: String? = null,
    val arguments: List<McpPromptArgument> = emptyList(),
) {
    init {
        require(name.isNotBlank())
    }
}

@Serializable
data class McpPromptArgument(
    val name: String,
    val description: String? = null,
    val required: Boolean = false,
)

@Serializable
data class McpToolCallResult(
    val content: List<JsonElement>,
    val structuredContent: JsonObject? = null,
    val isError: Boolean = false,
)

@Serializable
data class McpResourceReadResult(
    val contents: List<JsonElement>,
)

@Serializable
data class McpPromptMessage(
    val role: String,
    val content: JsonElement,
)

@Serializable
data class McpPromptResult(
    val description: String? = null,
    val messages: List<McpPromptMessage>,
)

@Serializable
data class McpServerSnapshot(
    val config: McpServerConfig,
    val phase: McpConnectionPhase,
    val identity: McpServerIdentity? = null,
    val tools: List<McpRemoteTool> = emptyList(),
    val resources: List<McpRemoteResource> = emptyList(),
    val prompts: List<McpRemotePrompt> = emptyList(),
    val lastError: String? = null,
    val updatedAtEpochMillis: Long,
)

interface McpProtocolConnection {
    suspend fun initialize(): McpServerIdentity
    suspend fun listTools(): List<McpRemoteTool>
    suspend fun callTool(name: String, arguments: JsonObject): McpToolCallResult
    suspend fun listResources(): List<McpRemoteResource>
    suspend fun readResource(uri: String): McpResourceReadResult
    suspend fun listPrompts(): List<McpRemotePrompt>
    suspend fun getPrompt(name: String, arguments: JsonObject): McpPromptResult
    suspend fun close()
}

fun interface McpProtocolConnector {
    suspend fun connect(config: McpServerConfig): McpProtocolConnection
}
