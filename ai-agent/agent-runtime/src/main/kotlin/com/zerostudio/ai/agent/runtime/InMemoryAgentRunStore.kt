package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.withLock

/**
 * Process-local reference store for tests and previews. Production applications should
 * provide a Room/database-backed AgentRunStore implementation.
 */
class InMemoryAgentRunStore : AgentRunStore {
    private val mutex = Mutex()
    private val snapshots = linkedMapOf<AgentRunId, AgentRunSnapshot>()
    private val histories = linkedMapOf<AgentRunId, MutableList<AgentEventEnvelope>>()
    private val streams = ConcurrentHashMap<AgentRunId, MutableSharedFlow<AgentEventEnvelope>>()

    override suspend fun create(snapshot: AgentRunSnapshot) = mutex.withLock {
        check(snapshot.runId !in snapshots) { "Agent run already exists: ${snapshot.runId.value}" }
        snapshots[snapshot.runId] = snapshot
        histories[snapshot.runId] = mutableListOf()
        streams[snapshot.runId] = MutableSharedFlow(replay = 256, extraBufferCapacity = 256)
    }

    override suspend fun update(snapshot: AgentRunSnapshot) = mutex.withLock {
        check(snapshot.runId in snapshots) { "Agent run does not exist: ${snapshot.runId.value}" }
        val previous = snapshots.getValue(snapshot.runId)
        check(snapshot.sequence >= previous.sequence) { "Run sequence cannot move backwards" }
        snapshots[snapshot.runId] = snapshot
    }

    override suspend fun append(event: AgentEventEnvelope) {
        val stream = mutex.withLock {
            val snapshot = snapshots[event.runId]
                ?: error("Agent run does not exist: ${event.runId.value}")
            check(event.sequence > snapshot.sequence) { "Event sequence must exceed snapshot sequence" }
            histories.getValue(event.runId).add(event)
            snapshots[event.runId] = snapshot.copy(
                sequence = event.sequence,
                updatedAtEpochMillis = event.occurredAtEpochMillis.coerceAtLeast(snapshot.updatedAtEpochMillis)
            )
            streams.getValue(event.runId)
        }
        stream.emit(event)
    }

    override suspend fun get(runId: AgentRunId): AgentRunSnapshot? = mutex.withLock { snapshots[runId] }

    override suspend fun unfinished(): List<AgentRunSnapshot> = mutex.withLock {
        snapshots.values.filterNot { it.status.isTerminal }
    }

    override fun observe(runId: AgentRunId): Flow<AgentEventEnvelope> {
        val stream = streams[runId] ?: return kotlinx.coroutines.flow.emptyFlow()
        return stream.asSharedFlow()
    }

    suspend fun history(runId: AgentRunId): List<AgentEventEnvelope> = mutex.withLock {
        histories[runId]?.toList().orEmpty()
    }
}
