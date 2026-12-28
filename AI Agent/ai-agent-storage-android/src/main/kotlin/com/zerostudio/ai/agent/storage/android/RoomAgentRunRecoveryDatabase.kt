package com.zerostudio.ai.agent.storage.android

import androidx.room.withTransaction
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryDatabase
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryDatabaseTransaction
import com.zerostudio.ai.agent.runtime.AgentToolInvocationRecoveryState

/**
 * Room implementation of the runtime-owned transactional recovery database port.
 *
 * Each store operation is executed inside one SQLite transaction. Conditional writes use
 * indexed identity/state/version columns, so concurrent workers cannot overwrite newer state.
 */
class RoomAgentRunRecoveryDatabase(
    private val database: AgentRecoveryDatabase,
) : AgentRunRecoveryDatabase {
    override suspend fun <T> transaction(
        block: suspend AgentRunRecoveryDatabaseTransaction.() -> T,
    ): T = database.withTransaction {
        block(RoomTransaction(database.recoveryDao()))
    }

    private class RoomTransaction(
        private val dao: AgentRecoveryDao,
    ) : AgentRunRecoveryDatabaseTransaction {
        override suspend fun findCheckpointPayload(runId: AgentRunId): String? =
            dao.findCheckpoint(runId.value)?.payload

        override suspend fun insertCheckpointPayload(
            runId: AgentRunId,
            payload: String,
        ): Boolean {
            val version = extractCheckpointVersion(payload)
            val updatedAt = extractCheckpointUpdatedAt(payload)
            return dao.insertCheckpoint(
                AgentRecoveryCheckpointEntity(
                    runId = runId.value,
                    checkpointVersion = version,
                    updatedAtEpochMillis = updatedAt,
                    payload = payload,
                ),
            ) != -1L
        }

        override suspend fun replaceCheckpointPayload(
            runId: AgentRunId,
            expectedVersion: Long,
            payload: String,
        ): Boolean = dao.replaceCheckpoint(
            runId = runId.value,
            expectedVersion = expectedVersion,
            checkpointVersion = extractCheckpointVersion(payload),
            updatedAtEpochMillis = extractCheckpointUpdatedAt(payload),
            payload = payload,
        ) == 1

        override suspend fun allCheckpointPayloads(): List<String> =
            dao.allCheckpointPayloads()

        override suspend fun findInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
        ): String? = dao.findInvocation(runId.value, invocationId)?.payload

        override suspend fun insertInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
            payload: String,
        ): Boolean {
            val state = extractInvocationState(payload)
            val updatedAt = extractInvocationUpdatedAt(payload)
            return dao.insertInvocation(
                AgentToolInvocationEntity(
                    runId = runId.value,
                    invocationId = invocationId,
                    state = state,
                    updatedAtEpochMillis = updatedAt,
                    payload = payload,
                ),
            ) != -1L
        }

        override suspend fun replaceInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
            expectedState: AgentToolInvocationRecoveryState,
            payload: String,
        ): Boolean = dao.replaceInvocation(
            runId = runId.value,
            invocationId = invocationId,
            expectedState = expectedState.name,
            updatedState = extractInvocationState(payload),
            updatedAtEpochMillis = extractInvocationUpdatedAt(payload),
            payload = payload,
        ) == 1

        override suspend fun invocationPayloads(runId: AgentRunId): List<String> =
            dao.invocationPayloads(runId.value)

        override suspend fun claimRecoveryLease(
            runId: AgentRunId,
            ownerId: String,
            nowEpochMillis: Long,
            leaseUntilEpochMillis: Long,
        ): Boolean {
            val inserted = dao.insertLease(
                AgentRecoveryLeaseEntity(
                    runId = runId.value,
                    ownerId = ownerId,
                    leaseUntilEpochMillis = leaseUntilEpochMillis,
                ),
            )
            if (inserted != -1L) return true
            return dao.replaceExpiredLease(
                runId = runId.value,
                ownerId = ownerId,
                nowEpochMillis = nowEpochMillis,
                leaseUntilEpochMillis = leaseUntilEpochMillis,
            ) == 1
        }

        override suspend fun renewRecoveryLease(
            runId: AgentRunId,
            ownerId: String,
            nowEpochMillis: Long,
            leaseUntilEpochMillis: Long,
        ): Boolean = dao.renewLease(
            runId = runId.value,
            ownerId = ownerId,
            nowEpochMillis = nowEpochMillis,
            leaseUntilEpochMillis = leaseUntilEpochMillis,
        ) == 1

        override suspend fun releaseRecoveryLease(
            runId: AgentRunId,
            ownerId: String,
        ): Boolean = dao.releaseLease(runId.value, ownerId) == 1

        private fun extractCheckpointVersion(payload: String): Long =
            payload.readLongField("checkpointVersion")

        private fun extractCheckpointUpdatedAt(payload: String): Long =
            payload.readLongField("updatedAtEpochMillis")

        private fun extractInvocationUpdatedAt(payload: String): Long =
            payload.readLongField("updatedAtEpochMillis")

        private fun extractInvocationState(payload: String): String =
            payload.readStringField("state")

        private fun String.readLongField(field: String): Long {
            val regex = Regex("\"$field\"\\s*:\\s*(\\d+)")
            return regex.find(this)?.groupValues?.get(1)?.toLongOrNull()
                ?: error("Serialized recovery payload is missing numeric field '$field'")
        }

        private fun String.readStringField(field: String): String {
            val regex = Regex("\"$field\"\\s*:\\s*\"([^\"]+)\"")
            return regex.find(this)?.groupValues?.get(1)
                ?: error("Serialized recovery payload is missing string field '$field'")
        }
    }
}
