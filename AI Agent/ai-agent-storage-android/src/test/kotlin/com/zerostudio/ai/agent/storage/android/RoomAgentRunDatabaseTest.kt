package com.zerostudio.ai.agent.storage.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.zerostudio.ai.agent.api.AgentEvent
import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import com.zerostudio.ai.agent.api.AgentRunStatus
import com.zerostudio.ai.agent.runtime.TransactionalAgentRunStore
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomAgentRunDatabaseTest {
    @Test
    fun snapshotsAndOrderedEventsAreCommittedAndObservedDurably() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            AgentRunRoomDatabase::class.java,
        ).allowMainThreadQueries().build()

        try {
            val runId = AgentRunId("run-room-test")
            val store = TransactionalAgentRunStore(RoomAgentRunDatabase(database))
            store.create(
                AgentRunSnapshot(
                    runId = runId,
                    agentId = AgentId("agent-test"),
                    workspaceId = "workspace-test",
                    status = AgentRunStatus.CREATED,
                    createdAtEpochMillis = 1L,
                    updatedAtEpochMillis = 1L,
                    sequence = 0L,
                ),
            )

            store.append(
                AgentEventEnvelope(
                    runId = runId,
                    sequence = 1L,
                    occurredAtEpochMillis = 2L,
                    event = AgentEvent.RunStatusChanged(
                        previous = null,
                        current = AgentRunStatus.CREATED,
                    ),
                ),
            )
            store.append(
                AgentEventEnvelope(
                    runId = runId,
                    sequence = 2L,
                    occurredAtEpochMillis = 3L,
                    event = AgentEvent.AssistantDelta("ready"),
                ),
            )

            val snapshot = store.get(runId)
            assertNotNull(snapshot)
            assertEquals(2L, snapshot?.sequence)
            assertEquals(listOf(runId), store.unfinished().map { it.runId })

            val observed = store.observe(runId).take(2).toList()
            assertEquals(listOf(1L, 2L), observed.map { it.sequence })
            assertEquals("ready", (observed.last().event as AgentEvent.AssistantDelta).text)
        } finally {
            database.close()
        }
    }
}
