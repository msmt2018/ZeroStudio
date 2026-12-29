package com.zerostudio.ai.agent.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class AgentToolRisk {
    READ_ONLY,
    LOCAL_MUTATION,
    BUILD_EXECUTION,
    NETWORK_ACCESS,
    DESTRUCTIVE,
    PRIVILEGED
}

@Serializable
enum class AgentToolExecutionMode {
    INLINE,
    BACKGROUND,
    STREAMING
}

@Serializable
data class AgentToolDescriptor(
    val id: AgentToolId,
    val version: String,
    val title: String,
    val description: String,
    val inputSchema: JsonObject,
    val requiredCapabilities: Set<String>,
    val risk: AgentToolRisk,
    val executionMode: AgentToolExecutionMode,
    val timeoutMillis: Long,
    val maxOutputBytes: Long,
    val requiresApproval: Boolean,
) {
    init {
        require(version.isNotBlank())
        require(title.isNotBlank())
        require(description.isNotBlank())
        require(timeoutMillis in 1L..24 * 60 * 60 * 1_000L)
        require(maxOutputBytes in 1L..64L * 1024L * 1024L)
    }
}

@Serializable
data class AgentToolInvocation(
    val invocationId: AgentInvocationId,
    val runId: AgentRunId,
    val stepId: AgentStepId?,
    val toolId: AgentToolId,
    val arguments: JsonObject,
    val workspaceId: String,
    val requestedAtEpochMillis: Long,
)

@Serializable
data class AgentToolExecutionContext(
    val runId: AgentRunId,
    val workspaceId: String,
    val workingDirectory: String?,
    val grantedCapabilities: Set<String>,
    val cancellationTokenId: String,
    val deadlineEpochMillis: Long,
)

@Serializable
data class AgentToolResult(
    val isError: Boolean,
    val content: String,
    val structuredContent: JsonObject = JsonObject(emptyMap()),
    val exitCode: Int? = null,
    val truncated: Boolean = false,
    val artifactIds: List<String> = emptyList(),
) {
    init {
        require(content.length <= 8 * 1024 * 1024) {
            "Tool result content exceeds the API safety limit"
        }
    }
}

interface AgentTool {
    val descriptor: AgentToolDescriptor

    suspend fun execute(
        invocation: AgentToolInvocation,
        context: AgentToolExecutionContext,
    ): AgentToolResult
}

interface AgentToolRegistry {
    fun descriptors(): List<AgentToolDescriptor>

    fun find(toolId: AgentToolId): AgentTool?

    suspend fun register(tool: AgentTool)

    suspend fun unregister(toolId: AgentToolId)
}

/** A registry lease pins one tool implementation until its active invocation is complete. */
interface AgentToolLease : AutoCloseable {
    val tool: AgentTool
}

/** Optional lifecycle-aware registry contract used to drain active invocations before removal. */
interface LeasedAgentToolRegistry : AgentToolRegistry {
    suspend fun acquire(toolId: AgentToolId): AgentToolLease?
}
