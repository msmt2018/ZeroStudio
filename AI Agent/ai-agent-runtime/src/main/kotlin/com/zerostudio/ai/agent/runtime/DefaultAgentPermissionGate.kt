package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentPermissionDecision
import com.zerostudio.ai.agent.api.AgentPermissionGate
import com.zerostudio.ai.agent.api.AgentPermissionRequest
import com.zerostudio.ai.agent.api.AgentPermissionResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.serialization.Serializable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class AgentPermissionProfile(
    val id: String,
    val allowedCapabilities: Set<String>,
    val deniedCapabilities: Set<String> = emptySet(),
    val deniedRisks: Set<AgentToolRisk> = emptySet(),
    val approvalRequiredRisks: Set<AgentToolRisk> = setOf(
        AgentToolRisk.BUILD_EXECUTION,
        AgentToolRisk.NETWORK_ACCESS,
        AgentToolRisk.DESTRUCTIVE,
        AgentToolRisk.PRIVILEGED,
    ),
    val approvalRequiredCapabilities: Set<String> = emptySet(),
    val allowedWorkspaceIds: Set<String> = emptySet(),
    val approvalTimeoutMillis: Long = 5 * 60 * 1_000L,
) {
    init {
        require(id.isNotBlank())
        require(allowedCapabilities.none(String::isBlank))
        require(deniedCapabilities.none(String::isBlank))
        require(approvalRequiredCapabilities.none(String::isBlank))
        require(approvalTimeoutMillis in 1_000L..24 * 60 * 60 * 1_000L)
    }
}

fun interface AgentPermissionProfileStore {
    suspend fun find(profileId: String): AgentPermissionProfile?
}

interface AgentPermissionAuditSink {
    suspend fun record(record: AgentPermissionAuditRecord)
}

data class AgentPermissionAuditRecord(
    val runId: String,
    val invocationId: String,
    val toolId: String,
    val workspaceId: String,
    val requestedCapabilities: Set<String>,
    val risk: AgentToolRisk,
    val decision: AgentPermissionDecision,
    val reasonCode: String,
    val occurredAtEpochMillis: Long,
    val invocationDigest: String? = null,
)

class InMemoryAgentPermissionProfileStore(
    profiles: Collection<AgentPermissionProfile> = emptyList(),
) : AgentPermissionProfileStore {
    private val mutex = Mutex()
    private val values = profiles.associateBy { it.id }.toMutableMap()

    init {
        require(values.size == profiles.size) { "Permission profile IDs must be unique" }
    }

    override suspend fun find(profileId: String): AgentPermissionProfile? =
        mutex.withLock { values[profileId] }

    suspend fun put(profile: AgentPermissionProfile) {
        mutex.withLock { values[profile.id] = profile }
    }

    suspend fun remove(profileId: String): Boolean = mutex.withLock {
        values.remove(profileId) != null
    }
}

class InMemoryAgentPermissionAuditSink : AgentPermissionAuditSink {
    private val mutex = Mutex()
    private val records = mutableListOf<AgentPermissionAuditRecord>()

    override suspend fun record(record: AgentPermissionAuditRecord) {
        mutex.withLock { records += record }
    }

    suspend fun snapshot(): List<AgentPermissionAuditRecord> =
        mutex.withLock { records.toList() }
}

/** Fail-closed policy evaluation. Audit failures propagate and therefore block execution. */
class DefaultAgentPermissionGate(
    private val profiles: AgentPermissionProfileStore,
    private val audit: AgentPermissionAuditSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val approvalIdFactory: () -> String = { UUID.randomUUID().toString() },
) : AgentPermissionGate {

    private val pendingApprovals = ConcurrentHashMap<String, PendingApproval>()
    private val approvalMutex = Mutex()

    override suspend fun evaluate(request: AgentPermissionRequest): AgentPermissionResult {
        val profile = profiles.find(request.permissionProfileId)
        val decision = if (profile == null) {
            denied("PROFILE_NOT_FOUND", "Permission profile was not found")
        } else {
            evaluateAgainstProfile(request, profile)
        }
        val result = decision.result.copy(
            invocationDigest = decision.result.invocationDigest
                ?: AgentInvocationDigest.compute(request, decision.result.expiresAtEpochMillis),
        )
        try {
            audit.record(
                AgentPermissionAuditRecord(
                    runId = request.runId.value,
                    invocationId = request.invocation.invocationId.value,
                    toolId = request.descriptor.id.value,
                    workspaceId = request.invocation.workspaceId,
                    requestedCapabilities = request.requestedCapabilities.toSortedSet(),
                    risk = request.descriptor.risk,
                    decision = result.decision,
                    reasonCode = decision.reasonCode,
                    occurredAtEpochMillis = clock().coerceAtLeast(1L),
                    invocationDigest = result.invocationDigest,
                )
            )
        } catch (failure: Throwable) {
            result.approvalId?.let(pendingApprovals::remove)
            throw failure
        }
        return result
    }

    override suspend fun recordApproval(approvalId: String, approved: Boolean, reason: String?) {
        approvalMutex.withLock {
            val pending = pendingApprovals[approvalId] ?: return@withLock
            val expired = clock() >= pending.expiresAtEpochMillis
            val accepted = approved && !expired
            val request = pending.request
            audit.record(
                AgentPermissionAuditRecord(
                    runId = request.runId.value,
                    invocationId = request.invocation.invocationId.value,
                    toolId = request.descriptor.id.value,
                    workspaceId = request.invocation.workspaceId,
                    requestedCapabilities = request.requestedCapabilities.toSortedSet(),
                    risk = request.descriptor.risk,
                    decision = if (accepted) AgentPermissionDecision.ALLOW else AgentPermissionDecision.DENY,
                    reasonCode = when {
                        expired -> "APPROVAL_EXPIRED"
                        accepted -> "USER_APPROVED"
                        reason == "APPROVAL_EXPIRED_OR_CANCELLED" -> "APPROVAL_EXPIRED_OR_CANCELLED"
                        reason.isNullOrBlank() -> "USER_REJECTED"
                        else -> "USER_REJECTED_WITH_REASON"
                    },
                    occurredAtEpochMillis = clock().coerceAtLeast(1L),
                    invocationDigest = pending.invocationDigest,
                ),
            )
            pendingApprovals.remove(approvalId, pending)
        }
    }

    private fun evaluateAgainstProfile(
        request: AgentPermissionRequest,
        profile: AgentPermissionProfile,
    ): Decision {
        val descriptor = request.descriptor
        val requested = request.requestedCapabilities
        if (requested != descriptor.requiredCapabilities) {
            return denied("CAPABILITY_REQUEST_MISMATCH", "Requested capabilities do not match the registered tool descriptor")
        }
        if (profile.allowedWorkspaceIds.isNotEmpty() &&
            request.invocation.workspaceId !in profile.allowedWorkspaceIds
        ) {
            return denied("WORKSPACE_NOT_ALLOWED", "Workspace is outside the permission profile scope")
        }
        if (descriptor.risk in profile.deniedRisks) {
            return denied("RISK_DENIED", "Tool risk is denied by the permission profile")
        }
        if (requested.any { it in profile.deniedCapabilities }) {
            return denied("CAPABILITY_DENIED", "A requested capability is explicitly denied")
        }
        if (!profile.allowedCapabilities.containsAll(requested)) {
            return denied("CAPABILITY_NOT_GRANTED", "The profile does not grant every requested capability")
        }

        val requiresApproval = descriptor.requiresApproval ||
            descriptor.risk in profile.approvalRequiredRisks ||
            requested.any { it in profile.approvalRequiredCapabilities }
        if (!requiresApproval) {
            return Decision(
                AgentPermissionResult(
                    decision = AgentPermissionDecision.ALLOW,
                    reason = "Capabilities and risk are allowed by profile '${profile.id}'",
                    grantedCapabilities = requested,
                ),
                "ALLOWED",
            )
        }

        val approvalId = approvalIdFactory().also {
            require(it.isNotBlank()) { "Approval ID factory returned a blank ID" }
        }
        val expiresAt = Math.addExact(clock(), profile.approvalTimeoutMillis)
        val invocationDigest = AgentInvocationDigest.compute(request, expiresAt)
        pendingApprovals[approvalId] = PendingApproval(request, expiresAt, invocationDigest)
        return Decision(
            AgentPermissionResult(
                decision = AgentPermissionDecision.REQUIRE_APPROVAL,
                reason = "Tool invocation requires explicit approval under profile '${profile.id}'",
                approvalId = approvalId,
                expiresAtEpochMillis = expiresAt,
                grantedCapabilities = emptySet(),
                invocationDigest = invocationDigest,
            ),
            "APPROVAL_REQUIRED",
        )
    }

    private fun denied(code: String, message: String) = Decision(
        AgentPermissionResult(AgentPermissionDecision.DENY, message),
        code,
    )

    private data class PendingApproval(
        val request: AgentPermissionRequest,
        val expiresAtEpochMillis: Long,
        val invocationDigest: String,
    )

    private data class Decision(
        val result: AgentPermissionResult,
        val reasonCode: String,
    )
}
