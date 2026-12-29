package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Transaction boundary required from a durable Agent runtime database.
 *
 * Every operation performed through [AgentRunDatabase.transaction] must commit atomically.
 * In particular, [AgentRunDatabaseTransaction.appendEvent] and
 * [AgentRunDatabaseTransaction.replaceSnapshot] are used in the same transaction.
 * Implementations should back this contract with SQLite/Room or another transactional store;
 * this runtime module deliberately does not select an Android-specific database.
 */
interface AgentRunDatabase {
    suspend fun <T> transaction(
        block: suspend AgentRunDatabaseTransaction.() -> T,
    ): T

    /**
     * Emits the durable event history for [runId] in ascending sequence order, then emits
     * newly committed events. Implementations must not omit events between subscription and
     * observation, and must surface storage failures instead of silently completing.
     */
    fun observeEventPayloads(runId: AgentRunId): Flow<String>
}

interface AgentRunDatabaseTransaction {
    suspend fun findSnapshotPayload(runId: AgentRunId): String?

    suspend fun insertSnapshotPayload(runId: AgentRunId, payload: String)

    /**
     * Replaces a snapshot only when its persisted sequence equals [expectedSequence].
     * Returns false when another writer has advanced the snapshot.
     */
    suspend fun replaceSnapshotPayload(
        runId: AgentRunId,
        expectedSequence: Long,
        payload: String,
    ): Boolean

    /**
     * Inserts one event. The (runId, sequence) pair must be unique.
     * Returns false when that event already exists.
     */
    suspend fun appendEventPayload(
        runId: AgentRunId,
        sequence: Long,
        occurredAtEpochMillis: Long,
        payload: String,
    ): Boolean

    suspend fun unfinishedSnapshotPayloads(): List<String>
}

/**
 * Durable [AgentRunStore] adapter over a transactional database port.
 *
 * This class owns serialization and enforces the event/snapshot atomicity contract. The
 * application storage module supplies [AgentRunDatabase] using its chosen database engine.
 */
class TransactionalAgentRunStore(
    private val database: AgentRunDatabase,
    private val json: Json = Json {
        classDiscriminator = "eventType"
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = false
    },
) : AgentRunStore {

    override suspend fun create(snapshot: AgentRunSnapshot) {
        val payload = json.encodeToString(snapshot)
        database.transaction {
            check(findSnapshotPayload(snapshot.runId) == null) {
                "Agent run already exists: ${snapshot.runId.value}"
            }
            insertSnapshotPayload(snapshot.runId, payload)
        }
    }

    override suspend fun update(snapshot: AgentRunSnapshot) {
        database.transaction {
            val previousPayload = findSnapshotPayload(snapshot.runId)
                ?: error("Agent run does not exist: ${snapshot.runId.value}")
            val previous = json.decodeFromString<AgentRunSnapshot>(previousPayload)
            require(snapshot.runId == previous.runId) {
                "Agent run identity cannot change during an update"
            }
            require(snapshot.sequence >= previous.sequence) {
                "Run sequence cannot move backwards"
            }
            require(snapshot.updatedAtEpochMillis >= previous.updatedAtEpochMillis) {
                "Run update timestamp cannot move backwards"
            }
            check(
                replaceSnapshotPayload(
                    runId = snapshot.runId,
                    expectedSequence = previous.sequence,
                    payload = json.encodeToString(snapshot),
                )
            ) {
                "Agent run snapshot was concurrently modified: ${snapshot.runId.value}"
            }
        }
    }

    override suspend fun append(event: AgentEventEnvelope) {
        database.transaction {
            val previousPayload = findSnapshotPayload(event.runId)
                ?: error("Agent run does not exist: ${event.runId.value}")
            val previous = json.decodeFromString<AgentRunSnapshot>(previousPayload)
            val expectedSequence = Math.addExact(previous.sequence, 1L)
            require(event.sequence == expectedSequence) {
                "Expected event sequence $expectedSequence but received ${event.sequence}"
            }
            val nextSnapshot = previous.copy(
                sequence = event.sequence,
                updatedAtEpochMillis = event.occurredAtEpochMillis
                    .coerceAtLeast(previous.updatedAtEpochMillis),
            )
            check(
                appendEventPayload(
                    runId = event.runId,
                    sequence = event.sequence,
                    occurredAtEpochMillis = event.occurredAtEpochMillis,
                    payload = json.encodeToString(event),
                )
            ) {
                "Agent event already exists at sequence ${event.sequence}"
            }
            check(
                replaceSnapshotPayload(
                    runId = event.runId,
                    expectedSequence = previous.sequence,
                    payload = json.encodeToString(nextSnapshot),
                )
            ) {
                "Agent run snapshot was concurrently modified: ${event.runId.value}"
            }
        }
    }

    override suspend fun get(runId: AgentRunId): AgentRunSnapshot? =
        database.transaction {
            findSnapshotPayload(runId)?.let { json.decodeFromString<AgentRunSnapshot>(it) }
        }

    override suspend fun unfinished(): List<AgentRunSnapshot> =
        database.transaction {
            unfinishedSnapshotPayloads().map { json.decodeFromString<AgentRunSnapshot>(it) }
                .filterNot { it.status.isTerminal }
                .sortedWith(compareBy<AgentRunSnapshot> { it.createdAtEpochMillis }.thenBy { it.runId.value })
        }

    override fun observe(runId: AgentRunId): Flow<AgentEventEnvelope> =
        database.observeEventPayloads(runId).map { payload ->
            json.decodeFromString<AgentEventEnvelope>(payload).also { event ->
                require(event.runId == runId) {
                    "Database emitted an event for a different Agent run"
                }
            }
        }
}
