package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for resumable Agent runs. Implementations must make append()
 * transactional: persist the event and advance the snapshot sequence/timestamp atomically.
 * Snapshot status/plan/counter updates must also be durable before returning.
 */
interface AgentRunStore {
    suspend fun create(snapshot: AgentRunSnapshot)
    suspend fun update(snapshot: AgentRunSnapshot)
    suspend fun append(event: AgentEventEnvelope)
    suspend fun get(runId: AgentRunId): AgentRunSnapshot?
    suspend fun unfinished(): List<AgentRunSnapshot>
    fun observe(runId: AgentRunId): Flow<AgentEventEnvelope>
}
