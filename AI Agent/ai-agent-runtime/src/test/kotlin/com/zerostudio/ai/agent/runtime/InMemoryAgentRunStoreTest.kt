package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentEvent
import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import com.zerostudio.ai.agent.api.AgentRunStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class InMemoryAgentRunStoreTest {
    @Test
    fun appendAtomicallyAdvancesSnapshotAndReplaysEvents() = runBlocking {
        val store = InMemoryAgentRunStore()
        val runId = AgentRunId("run-store-test")
        store.create(
            AgentRunSnapshot(
                runId = runId,
                agentId = AgentId("test-agent"),
                workspaceId = "workspace",
                status = AgentRunStatus.CREATED,
                createdAtEpochMillis = 100,
                updatedAtEpochMillis = 100,
                sequence = 0
            )
        )
        val event = AgentEventEnvelope(
            runId = runId,
            sequence = 1,
            occurredAtEpochMillis = 120,
            event = AgentEvent.RunStatusChanged(null, AgentRunStatus.CREATED)
        )

        store.append(event)

        assertEquals(1L, store.get(runId)?.sequence)
        assertEquals(120L, store.get(runId)?.updatedAtEpochMillis)
        assertEquals(event, store.history(runId).single())
        assertEquals(event, store.observe(runId).first())
    }
}
