package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentEvent
import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import com.zerostudio.ai.agent.api.AgentRunStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionalAgentRunStoreTest {
    private val json = Json {
        classDiscriminator = "eventType"
        encodeDefaults = true
        explicitNulls = true
    }

    @Test
    fun appendCommitsEventAndSnapshotSequenceTogether() = runBlocking {
        val database = FakeAgentRunDatabase()
        val store = TransactionalAgentRunStore(database, json)
        val runId = AgentRunId("durable-run")
        store.create(snapshot(runId))

        store.append(
            AgentEventEnvelope(
                runId = runId,
                sequence = 1,
                occurredAtEpochMillis = 120,
                event = AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED),
            )
        )

        val persisted = store.get(runId)!!
        assertEquals(1L, persisted.sequence)
        assertEquals(120L, persisted.updatedAtEpochMillis)
        assertEquals(1, database.eventPayloads(runId).size)
        assertEquals(
            1L,
            json.decodeFromString<AgentEventEnvelope>(database.eventPayloads(runId).single()).sequence,
        )
    }

    @Test
    fun appendRejectsSequenceGapWithoutPersistingPartialEvent() = runBlocking {
        val database = FakeAgentRunDatabase()
        val store = TransactionalAgentRunStore(database, json)
        val runId = AgentRunId("sequence-gap")
        store.create(snapshot(runId))

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                store.append(
                    AgentEventEnvelope(
                        runId = runId,
                        sequence = 2,
                        occurredAtEpochMillis = 130,
                        event = AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED),
                    )
                )
            }
        }

        assertEquals(0L, store.get(runId)!!.sequence)
        assertTrue(database.eventPayloads(runId).isEmpty())
    }

    @Test
    fun failedSnapshotCompareAndSetRollsBackEventInsert() = runBlocking {
        val database = FakeAgentRunDatabase(failSnapshotReplace = true)
        val store = TransactionalAgentRunStore(database, json)
        val runId = AgentRunId("cas-failure")
        store.create(snapshot(runId))

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                store.append(
                    AgentEventEnvelope(
                        runId = runId,
                        sequence = 1,
                        occurredAtEpochMillis = 140,
                        event = AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED),
                    )
                )
            }
        }

        assertEquals(0L, store.get(runId)!!.sequence)
        assertTrue(database.eventPayloads(runId).isEmpty())
    }

    @Test
    fun unfinishedReturnsOnlyNonTerminalSnapshotsInStableOrder() = runBlocking {
        val database = FakeAgentRunDatabase()
        val store = TransactionalAgentRunStore(database, json)
        val activeId = AgentRunId("active")
        val doneId = AgentRunId("done")
        store.create(snapshot(activeId, createdAt = 100))
        store.create(snapshot(doneId, createdAt = 90, status = AgentRunStatus.SUCCEEDED))

        val unfinished = store.unfinished()

        assertEquals(listOf(activeId), unfinished.map { it.runId })
        assertFalse(unfinished.single().status.isTerminal)
    }

    private fun snapshot(
        runId: AgentRunId,
        createdAt: Long = 100,
        status: AgentRunStatus = AgentRunStatus.CREATED,
    ) = AgentRunSnapshot(
        runId = runId,
        agentId = AgentId("test-agent"),
        workspaceId = "workspace",
        status = status,
        createdAtEpochMillis = createdAt,
        updatedAtEpochMillis = createdAt,
        sequence = 0,
    )

    private class FakeAgentRunDatabase(
        private val failSnapshotReplace: Boolean = false,
    ) : AgentRunDatabase {
        private val codec = Json {
            classDiscriminator = "eventType"
            encodeDefaults = true
            explicitNulls = true
        }
        private val mutex = Mutex()
        private var snapshots = linkedMapOf<AgentRunId, String>()
        private var events = linkedMapOf<AgentRunId, MutableList<String>>()

        override suspend fun <T> transaction(
            block: suspend AgentRunDatabaseTransaction.() -> T,
        ): T = mutex.withLock {
            val workingSnapshots = LinkedHashMap(snapshots)
            val workingEvents = LinkedHashMap<AgentRunId, MutableList<String>>().also { target ->
                events.forEach { (id, values) -> target[id] = values.toMutableList() }
            }
            val transaction = object : AgentRunDatabaseTransaction {
                override suspend fun findSnapshotPayload(runId: AgentRunId): String? =
                    workingSnapshots[runId]

                override suspend fun insertSnapshotPayload(runId: AgentRunId, payload: String) {
                    check(workingSnapshots.putIfAbsent(runId, payload) == null)
                }

                override suspend fun replaceSnapshotPayload(
                    runId: AgentRunId,
                    expectedSequence: Long,
                    payload: String,
                ): Boolean {
                    if (failSnapshotReplace) return false
                    val current = workingSnapshots[runId] ?: return false
                    val currentSnapshot = codec.decodeFromString<AgentRunSnapshot>(current)
                    if (currentSnapshot.sequence != expectedSequence) return false
                    workingSnapshots[runId] = payload
                    return true
                }

                override suspend fun appendEventPayload(
                    runId: AgentRunId,
                    sequence: Long,
                    occurredAtEpochMillis: Long,
                    payload: String,
                ): Boolean {
                    val runEvents = workingEvents.getOrPut(runId) { mutableListOf() }
                    if (runEvents.any {
                            codec.decodeFromString<AgentEventEnvelope>(it).sequence == sequence
                        }
                    ) return false
                    runEvents += payload
                    return true
                }

                override suspend fun unfinishedSnapshotPayloads(): List<String> =
                    workingSnapshots.values.filter {
                        !codec.decodeFromString<AgentRunSnapshot>(it).status.isTerminal
                    }
            }
            val result = transaction.block()
            snapshots = workingSnapshots
            events = workingEvents
            result
        }

        override fun observeEventPayloads(runId: AgentRunId): Flow<String> = emptyFlow()

        suspend fun eventPayloads(runId: AgentRunId): List<String> =
            mutex.withLock { events[runId]?.toList().orEmpty() }
    }
}
