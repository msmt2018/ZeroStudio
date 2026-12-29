package com.zerostudio.ai.agent.storage.android

import androidx.room.withTransaction
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.runtime.AgentRunDatabase
import com.zerostudio.ai.agent.runtime.AgentRunDatabaseTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Room adapter for the runtime's transactional snapshot/event database contract.
 *
 * Snapshot CAS, event insertion, and sequence advancement execute in one SQLite transaction.
 * Observation emits the persisted history once and then only events with newer sequence values.
 */
class RoomAgentRunDatabase(
    private val database: AgentRunRoomDatabase,
    private val json: Json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
    },
) : AgentRunDatabase {
    override suspend fun <T> transaction(
        block: suspend AgentRunDatabaseTransaction.() -> T,
    ): T = database.withTransaction {
        block(RoomTransaction(database.agentRunDao()))
    }

    override fun observeEventPayloads(runId: AgentRunId): Flow<String> = flow {
        var lastSequence = 0L
        database.agentRunDao().observeEvents(runId.value).collect { events ->
            events.asSequence()
                .filter { it.sequence > lastSequence }
                .forEach { event ->
                    check(event.sequence == Math.addExact(lastSequence, 1L)) {
                        "Agent event history contains a sequence gap for run ${runId.value}"
                    }
                    emit(event.payload)
                    lastSequence = event.sequence
                }
        }
    }

    private inner class RoomTransaction(
        private val dao: AgentRunDao,
    ) : AgentRunDatabaseTransaction {
        override suspend fun findSnapshotPayload(runId: AgentRunId): String? =
            dao.findSnapshot(runId.value)?.payload

        override suspend fun insertSnapshotPayload(
            runId: AgentRunId,
            payload: String,
        ) {
            val fields = payload.jsonFields()
            dao.insertSnapshot(
                AgentRunSnapshotEntity(
                    runId = runId.value,
                    sequence = fields.long("sequence"),
                    status = fields.string("status"),
                    createdAtEpochMillis = fields.long("createdAtEpochMillis"),
                    updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                    payload = payload,
                ),
            )
        }

        override suspend fun replaceSnapshotPayload(
            runId: AgentRunId,
            expectedSequence: Long,
            payload: String,
        ): Boolean {
            val fields = payload.jsonFields()
            return dao.replaceSnapshot(
                runId = runId.value,
                expectedSequence = expectedSequence,
                sequence = fields.long("sequence"),
                status = fields.string("status"),
                updatedAtEpochMillis = fields.long("updatedAtEpochMillis"),
                payload = payload,
            ) == 1
        }

        override suspend fun appendEventPayload(
            runId: AgentRunId,
            sequence: Long,
            occurredAtEpochMillis: Long,
            payload: String,
        ): Boolean = dao.insertEvent(
            AgentRunEventEntity(
                runId = runId.value,
                sequence = sequence,
                occurredAtEpochMillis = occurredAtEpochMillis,
                payload = payload,
            ),
        ) != -1L

        override suspend fun unfinishedSnapshotPayloads(): List<String> =
            dao.unfinishedSnapshotPayloads()

        private fun String.jsonFields() = json.parseToJsonElement(this).jsonObject

        private fun kotlinx.serialization.json.JsonObject.long(name: String): Long =
            getValue(name).jsonPrimitive.content.toLongOrNull()
                ?: error("Serialized Agent run field '$name' is not a valid Long")

        private fun kotlinx.serialization.json.JsonObject.string(name: String): String =
            getValue(name).jsonPrimitive.content
    }
}
