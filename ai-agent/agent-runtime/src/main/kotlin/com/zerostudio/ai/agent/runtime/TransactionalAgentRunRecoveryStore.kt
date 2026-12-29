package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentRunId
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Database port for recovery data. Each method is called inside [AgentRunRecoveryDatabase.transaction].
 * Implementations must enforce the stated unique keys and compare-and-set semantics in durable
 * storage (for example, SQLite transactions with conditional UPDATE statements).
 */
interface AgentRunRecoveryDatabase {
    suspend fun <T> transaction(
        block: suspend AgentRunRecoveryDatabaseTransaction.() -> T,
    ): T
}

interface AgentRunRecoveryDatabaseTransaction {
    suspend fun findCheckpointPayload(runId: AgentRunId): String?

    suspend fun insertCheckpointPayload(runId: AgentRunId, payload: String): Boolean

    /** Replace only if the stored checkpoint version equals [expectedVersion]. */
    suspend fun replaceCheckpointPayload(
        runId: AgentRunId,
        expectedVersion: Long,
        payload: String,
    ): Boolean

    suspend fun allCheckpointPayloads(): List<String>

    suspend fun findInvocationPayload(runId: AgentRunId, invocationId: String): String?

    /** The pair (runId, invocationId) is unique. */
    suspend fun insertInvocationPayload(
        runId: AgentRunId,
        invocationId: String,
        payload: String,
    ): Boolean

    /** Replace only if the persisted invocation state equals [expectedState]. */
    suspend fun replaceInvocationPayload(
        runId: AgentRunId,
        invocationId: String,
        expectedState: AgentToolInvocationRecoveryState,
        payload: String,
    ): Boolean

    suspend fun invocationPayloads(runId: AgentRunId): List<String>

    /**
     * Atomically acquire a lease if it is absent or expired at [nowEpochMillis].
     * A currently unexpired lease is never re-entrant, including for the same owner.
     */
    suspend fun claimRecoveryLease(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean

    /**
     * Extend an unexpired lease only when its owner matches [ownerId]. The database must
     * perform this as one conditional update using [nowEpochMillis] as the expiry guard.
     */
    suspend fun renewRecoveryLease(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean = false

    /** Delete a lease only when its owner matches [ownerId]. */
    suspend fun releaseRecoveryLease(runId: AgentRunId, ownerId: String): Boolean
}

/**
 * Transactional implementation of [AgentRunRecoveryStore].
 *
 * The database port owns the actual SQL transaction and conditional writes. This adapter
 * validates domain transitions, serializes versioned records, and ensures that the read,
 * validation and compare-and-set write happen in one transaction.
 */
class TransactionalAgentRunRecoveryStore(
    private val database: AgentRunRecoveryDatabase,
    private val json: Json = Json {
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = false
    },
) : AgentRunRecoveryStore {

    override suspend fun checkpoint(runId: AgentRunId): AgentRunRecoveryCheckpoint? =
        database.transaction {
            findCheckpointPayload(runId)?.let {
                json.decodeFromString<AgentRunRecoveryCheckpoint>(it)
            }
        }

    override suspend fun checkpoints(): List<AgentRunRecoveryCheckpoint> =
        database.transaction {
            allCheckpointPayloads()
                .map { json.decodeFromString<AgentRunRecoveryCheckpoint>(it) }
                .sortedWith(
                    compareBy<AgentRunRecoveryCheckpoint> { it.createdAtEpochMillis }
                        .thenBy { it.runId.value }
                )
        }

    override suspend fun saveCheckpoint(
        checkpoint: AgentRunRecoveryCheckpoint,
        expectedVersion: Long?,
    ): Boolean {
        require(expectedVersion == null || expectedVersion > 0L)
        require(
            if (expectedVersion == null) checkpoint.checkpointVersion == 1L
            else checkpoint.checkpointVersion == Math.addExact(expectedVersion, 1L)
        ) {
            "Checkpoint version must advance exactly once"
        }
        return database.transaction {
            val payload = json.encodeToString(checkpoint)
            if (expectedVersion == null) {
                if (findCheckpointPayload(checkpoint.runId) != null) return@transaction false
                insertCheckpointPayload(checkpoint.runId, payload)
            } else {
                val previousPayload = findCheckpointPayload(checkpoint.runId)
                    ?: return@transaction false
                val previous = json.decodeFromString<AgentRunRecoveryCheckpoint>(previousPayload)
                if (previous.checkpointVersion != expectedVersion) return@transaction false
                require(previous.runId == checkpoint.runId) {
                    "Checkpoint run identity cannot change"
                }
                require(checkpoint.createdAtEpochMillis == previous.createdAtEpochMillis) {
                    "Checkpoint creation time cannot change"
                }
                require(checkpoint.updatedAtEpochMillis >= previous.updatedAtEpochMillis) {
                    "Checkpoint update time cannot move backwards"
                }
                replaceCheckpointPayload(
                    runId = checkpoint.runId,
                    expectedVersion = expectedVersion,
                    payload = payload,
                )
            }
        }
    }

    override suspend fun invocations(
        runId: AgentRunId,
    ): List<AgentToolInvocationRecoveryRecord> = database.transaction {
        invocationPayloads(runId)
            .map { json.decodeFromString<AgentToolInvocationRecoveryRecord>(it) }
            .onEach { record ->
                require(record.runId == runId) {
                    "Database returned an invocation record for a different run"
                }
            }
            .sortedBy { it.invocationId }
    }

    override suspend fun insertInvocation(
        record: AgentToolInvocationRecoveryRecord,
    ): Boolean {
        require(record.state == AgentToolInvocationRecoveryState.PREPARED) {
            "New invocation records must begin in PREPARED state"
        }
        return database.transaction {
            if (findInvocationPayload(record.runId, record.invocationId) != null) {
                return@transaction false
            }
            insertInvocationPayload(
                runId = record.runId,
                invocationId = record.invocationId,
                payload = json.encodeToString(record),
            )
        }
    }

    override suspend fun transitionInvocation(
        runId: AgentRunId,
        invocationId: String,
        expectedState: AgentToolInvocationRecoveryState,
        updated: AgentToolInvocationRecoveryRecord,
    ): Boolean {
        require(invocationId.isNotBlank())
        require(updated.runId == runId && updated.invocationId == invocationId) {
            "Invocation identity cannot change during a state transition"
        }
        return database.transaction {
            val previousPayload = findInvocationPayload(runId, invocationId)
                ?: return@transaction false
            val previous = json.decodeFromString<AgentToolInvocationRecoveryRecord>(previousPayload)
            if (previous.state != expectedState) return@transaction false
            require(
                AgentToolInvocationTransitions.isAllowed(expectedState, updated.state)
            ) {
                "Illegal tool invocation transition: $expectedState -> ${updated.state}"
            }
            require(updated.toolId == previous.toolId) { "Invocation tool identity cannot change" }
            require(updated.toolDescriptorVersion == previous.toolDescriptorVersion) {
                "Invocation tool descriptor version cannot change"
            }
            require(updated.arguments == previous.arguments) {
                "Invocation arguments cannot change after PREPARED"
            }
            require(updated.idempotencyKey == previous.idempotencyKey) {
                "Invocation idempotency key cannot change"
            }
            require(updated.updatedAtEpochMillis >= previous.updatedAtEpochMillis) {
                "Invocation update timestamp cannot move backwards"
            }
            replaceInvocationPayload(
                runId = runId,
                invocationId = invocationId,
                expectedState = expectedState,
                payload = json.encodeToString(updated),
            )
        }
    }

    override suspend fun claimRecovery(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean {
        require(ownerId.isNotBlank())
        require(nowEpochMillis > 0L)
        require(leaseUntilEpochMillis > nowEpochMillis)
        return database.transaction {
            if (findCheckpointPayload(runId) == null) return@transaction false
            claimRecoveryLease(
                runId = runId,
                ownerId = ownerId,
                nowEpochMillis = nowEpochMillis,
                leaseUntilEpochMillis = leaseUntilEpochMillis,
            )
        }
    }

    override suspend fun renewRecovery(
        runId: AgentRunId,
        ownerId: String,
        nowEpochMillis: Long,
        leaseUntilEpochMillis: Long,
    ): Boolean {
        require(ownerId.isNotBlank())
        require(nowEpochMillis > 0L)
        require(leaseUntilEpochMillis > nowEpochMillis)
        return database.transaction {
            renewRecoveryLease(
                runId = runId,
                ownerId = ownerId,
                nowEpochMillis = nowEpochMillis,
                leaseUntilEpochMillis = leaseUntilEpochMillis,
            )
        }
    }

    override suspend fun releaseRecovery(runId: AgentRunId, ownerId: String): Boolean {
        require(ownerId.isNotBlank())
        return database.transaction {
            releaseRecoveryLease(runId, ownerId)
        }
    }
}
