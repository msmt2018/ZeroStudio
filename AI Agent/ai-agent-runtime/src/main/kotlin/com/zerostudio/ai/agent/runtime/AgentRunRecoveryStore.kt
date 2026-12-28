package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentRunId

/**
 * Durable persistence contract for resumable Agent execution.
 *
 * Implementations must make every mutating operation atomic. A checkpoint write is a
 * compare-and-set against [expectedVersion]; null means that no checkpoint may exist yet.
 * Tool invocation records are append-only in identity and transition through the explicitly
 * permitted states. Recovery claims are leases, not proof that a process is alive.
 */
interface AgentRunRecoveryStore {
    suspend fun checkpoint(runId: AgentRunId): AgentRunRecoveryCheckpoint?

    suspend fun checkpoints(): List<AgentRunRecoveryCheckpoint>

    suspend fun saveCheckpoint(
        checkpoint: AgentRunRecoveryCheckpoint,
        expectedVersion: Long?,
    ): Boolean

    suspend fun invocations(runId: AgentRunId): List<AgentToolInvocationRecoveryRecord>

    suspend fun insertInvocation(record: AgentToolInvocationRecoveryRecord): Boolean

    suspend fun transitionInvocation(
        runId: AgentRunId,
        invocationId: String,
        expectedState: AgentToolInvocationRecoveryState,
        updated: AgentToolInvocationRecoveryRecord,
    ): Boolean

    /**
     * Atomically acquires an exclusive lease when no unexpired lease exists.
     * Implementations must reject a second claim even when it uses the same owner ID.
     */
    suspend fun claimRecovery(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean

    /**
     * Extends an unexpired lease owned by [ownerId]. Implementations must update it atomically
     * only when the stored owner matches and the previous lease has not expired.
     * The default keeps source compatibility for adapters that do not yet support renewal;
     * a coordinator will fail closed if a long-running handler needs renewal and it returns false.
     */
    suspend fun renewRecovery(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean = false

    /** Releases only a lease currently owned by [ownerId]. */
    suspend fun releaseRecovery(runId: AgentRunId, ownerId: String): Boolean
}

/**
 * Allowed durable tool-ledger transitions. STARTED is intentionally not automatically
 * converted to FAILED: after process death the external side effect may already have happened.
 */
object AgentToolInvocationTransitions {
    fun isAllowed(
        from: AgentToolInvocationRecoveryState,
        to: AgentToolInvocationRecoveryState,
    ): Boolean = when (from) {
        AgentToolInvocationRecoveryState.PREPARED ->
            to == AgentToolInvocationRecoveryState.STARTED ||
                to == AgentToolInvocationRecoveryState.FAILED
        AgentToolInvocationRecoveryState.STARTED ->
            to == AgentToolInvocationRecoveryState.COMPLETED ||
                to == AgentToolInvocationRecoveryState.FAILED ||
                to == AgentToolInvocationRecoveryState.UNKNOWN_AFTER_CRASH
        AgentToolInvocationRecoveryState.COMPLETED,
        AgentToolInvocationRecoveryState.FAILED,
        AgentToolInvocationRecoveryState.UNKNOWN_AFTER_CRASH -> false
    }
}
