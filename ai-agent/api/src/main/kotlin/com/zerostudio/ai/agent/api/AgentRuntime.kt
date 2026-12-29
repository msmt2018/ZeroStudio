package com.zerostudio.ai.agent.api

import kotlinx.coroutines.flow.Flow

interface AgentRuntime {
    suspend fun start(request: AgentRunRequest): AgentRunSnapshot

    fun observe(runId: AgentRunId): Flow<AgentEventEnvelope>

    suspend fun snapshot(runId: AgentRunId): AgentRunSnapshot?

    suspend fun cancel(runId: AgentRunId, reason: String? = null): Boolean

    suspend fun pause(runId: AgentRunId): Boolean

    suspend fun resume(runId: AgentRunId): Boolean

    suspend fun submitApproval(
        approvalId: String,
        approved: Boolean,
        reason: String? = null,
        invocationDigest: String? = null,
    ): Boolean
}

enum class AgentPermissionDecision {
    ALLOW,
    REQUIRE_APPROVAL,
    DENY
}

data class AgentPermissionRequest(
    val runId: AgentRunId,
    val permissionProfileId: String,
    val invocation: AgentToolInvocation,
    val descriptor: AgentToolDescriptor,
    val targetSummary: String,
    val requestedCapabilities: Set<String>,
)

data class AgentPermissionResult(
    val decision: AgentPermissionDecision,
    val reason: String,
    val approvalId: String? = null,
    val expiresAtEpochMillis: Long? = null,
    val grantedCapabilities: Set<String> = emptySet(),
    val invocationDigest: String? = null,
)

interface AgentPermissionGate {
    suspend fun evaluate(request: AgentPermissionRequest): AgentPermissionResult

    /** Records the user's final decision for a previously requested approval, when supported. */
    suspend fun recordApproval(approvalId: String, approved: Boolean, reason: String? = null) = Unit
}
