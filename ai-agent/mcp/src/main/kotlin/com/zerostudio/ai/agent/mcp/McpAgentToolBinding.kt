package com.zerostudio.ai.agent.mcp

import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolRegistry
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Publishes tools discovered from one MCP server into the Agent Tool Registry.
 * Each invocation remains an MCP request and retains the originating server identity.
 */
class McpAgentToolBinding(
    private val manager: McpClientManager,
    private val registry: AgentToolRegistry,
) {
    private val registeredByServer = LinkedHashMap<String, Map<AgentToolId, AgentTool>>()

    suspend fun synchronize(serverId: String) {
        val snapshot = manager.state.value[serverId]
        if (snapshot == null || snapshot.phase != McpConnectionPhase.READY) {
            unregisterServer(serverId)
            return
        }

        val next = snapshot.tools.associate { remoteTool ->
            val adapter = McpAgentTool(manager, snapshot.config, remoteTool)
            adapter.descriptor.id to adapter
        }
        require(next.size == snapshot.tools.size) {
            "MCP server '${snapshot.config.displayName}' exposed duplicate tool names"
        }

        val previous = registeredByServer[serverId].orEmpty()
        val foreignConflicts = next.keys - previous.keys
        foreignConflicts.forEach { id ->
            check(registry.find(id) == null) {
                "MCP tool id collides with an already registered Agent tool: ${id.value}"
            }
        }

        previous.keys.forEach { registry.unregister(it) }
        val installed = LinkedHashMap<AgentToolId, AgentTool>()
        try {
            next.values.forEach { tool ->
                registry.register(tool)
                installed[tool.descriptor.id] = tool
            }
            registeredByServer[serverId] = installed
        } catch (failure: Throwable) {
            installed.keys.forEach { registry.unregister(it) }
            val restored = LinkedHashMap<AgentToolId, AgentTool>()
            previous.values.forEach { oldTool ->
                runCatching {
                    registry.register(oldTool)
                    restored[oldTool.descriptor.id] = oldTool
                }
            }
            if (restored.isNotEmpty()) registeredByServer[serverId] = restored
            else registeredByServer.remove(serverId)
            throw failure
        }
    }

    suspend fun unregisterServer(serverId: String) {
        registeredByServer.remove(serverId)?.keys?.forEach { registry.unregister(it) }
    }

    suspend fun unregisterAll() {
        registeredByServer.keys.toList().forEach { unregisterServer(it) }
    }
}

private class McpAgentTool(
    private val manager: McpClientManager,
    private val server: McpServerConfig,
    private val remote: McpRemoteTool,
) : AgentTool {
    override val descriptor: AgentToolDescriptor = AgentToolDescriptor(
        id = AgentToolId("mcp.${stableId(server.id)}.${stableId(remote.name)}"),
        version = "1",
        title = "${server.displayName}: ${remote.name}",
        description = remote.description?.takeIf { it.isNotBlank() }
            ?: "MCP tool '${remote.name}' provided by ${server.displayName}.",
        inputSchema = normalizedSchema(remote.inputSchema),
        requiredCapabilities = setOf("mcp.server.${stableId(server.id)}.invoke"),
        risk = AgentToolRisk.NETWORK_ACCESS,
        executionMode = AgentToolExecutionMode.INLINE,
        timeoutMillis = server.requestTimeoutMillis,
        maxOutputBytes = 1L * 1024L * 1024L,
        requiresApproval = true,
    )

    override suspend fun execute(
        invocation: AgentToolInvocation,
        context: AgentToolExecutionContext,
    ): AgentToolResult {
        require(invocation.toolId == descriptor.id) { "Invocation targets a different MCP tool" }
        require(invocation.workspaceId == context.workspaceId) {
            "MCP invocation workspace does not match its execution context"
        }
        val result = manager.callTool(server.id, remote.name, invocation.arguments)
        val completeContent = result.content.joinToString(separator = "\n", transform = ::renderContentElement)
        val completeBytes = completeContent.toByteArray(Charsets.UTF_8)
        val truncated = completeBytes.size > MAX_OUTPUT_BYTES
        val boundedContent = if (truncated) {
            utf8Prefix(completeBytes, MAX_OUTPUT_BYTES)
        } else {
            completeContent
        }
        return AgentToolResult(
            isError = result.isError,
            content = boundedContent,
            structuredContent = result.structuredContent ?: JsonObject(emptyMap()),
            truncated = truncated,
        )
    }
}

private fun normalizedSchema(schema: JsonObject): JsonObject {
    val declaredType = schema["type"]?.let { (it as? JsonPrimitive)?.content }
    require(declaredType == null || declaredType == "object") {
        "MCP tool input schema root must be an object"
    }
    return if (declaredType == "object") schema else buildJsonObject {
        put("type", "object")
        schema.forEach { (key, value) -> put(key, value) }
    }
}

private const val MAX_OUTPUT_BYTES = 1024 * 1024

private fun utf8Prefix(bytes: ByteArray, maxBytes: Int): String {
    var end = maxBytes.coerceIn(0, bytes.size)
    while (end > 0) {
        try {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, 0, end))
                .toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            end--
        }
    }
    return ""
}

private fun stableId(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .take(10)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

private fun renderContentElement(element: JsonElement): String =
    if (element is JsonPrimitive && element.isString) element.content else element.toString()
