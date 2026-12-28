package com.zerostudio.ai.agent.storage.android

import androidx.room.withTransaction
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryDatabase
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryDatabaseTransaction
import com.zerostudio.ai.agent.runtime.AgentToolInvocationRecoveryState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Room implementation of the runtime-owned transactional recovery database port.
 *
 * Each store operation is executed inside one SQLite transaction. Conditional writes use
 * indexed identity/state/version columns, so concurrent workers cannot overwrite newer state.
 */
class RoomAgentRunRecoveryDatabase(
    private val database: AgentRecoveryDatabase,
    private val json: Json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
    },
) : AgentRunRecoveryDatabase {
    override suspend fun <T> transaction(
        block: suspend AgentRunRecoveryDatabaseTransaction.() -> T,
    ): T = database.withTransaction {
        block(RoomTransaction(database.recoveryDao(), json))
    }

    private class RoomTransaction(
        private val dao: AgentRecoveryDao,
        private val json: Json,
    ) : AgentRunRecoveryDatabaseTransaction {
        override suspend fun findCheckpointPayload(runId: AgentRunId): String? =
            dao.findCheckpoint(runId.value)?.payload

        override suspend fun insertCheckpointPayload(
            runId: AgentRunId,
            payload: String,
        ): Boolean {
            val fields = payload.jsonFields()
            return dao.insertCheckpoint(
                AgentRecoveryCheckpointEntity(
                    runId = runId.value,
                    checkpointVersion = fields.long("checkpointVersion"),
                    updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                    payload = payload,
                ),
            ) != -1L
        }

        override suspend fun replaceCheckpointPayload(
            runId: AgentRunId,
            expectedVersion: Long,
            payload: String,
        ): Boolean {
            val fields = payload.jsonFields()
            return dao.replaceCheckpoint(
                runId = runId.value,
                expectedVersion = expectedVersion,
                checkpointVersion = fields.long("checkpointVersion"),
                updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                payload = payload,
            ) == 1
        }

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
            val fields = payload.jsonFields()
            return dao.insertInvocation(
                AgentToolInvocationEntity(
                    runId = runId.value,
                    invocationId = invocationId,
                    state = fields.string("state"),
                    updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                    payload = payload,
                ),
            ) != -1L
        }

        override suspend fun replaceInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
            expectedState: AgentToolInvocationRecoveryState,
            payload: String,
        ): Boolean {
            val fields = payload.jsonFields()
            return dao.replaceInvocation(
                runId = runId.value,
                invocationId = invocationId,
                expectedState = expectedState.name,
                updatedState = fields.string("state"),
                updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                payload = payload,
            ) == 1
        }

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

        private fun String.jsonFields() = json.parseToJsonElement(this).jsonObject

        private fun kotlinx.serialization.json.JsonObject.long(name: String): Long =
            getValue(name).jsonPrimitive.content.toLongOrNull()
                ?: error("Serialized recovery payload field '$name' is not a valid Long")

        private fun kotlinx.serialization.json.JsonObject.string(name: String): String =
            getValue(name).jsonPrimitive.content
    }
}
