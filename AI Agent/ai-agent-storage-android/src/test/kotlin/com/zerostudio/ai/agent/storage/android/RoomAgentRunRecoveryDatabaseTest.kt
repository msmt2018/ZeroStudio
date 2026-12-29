package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.runtime.AgentRecoverySafePoint
import com.zerostudio.ai.agent.runtime.AgentRunRecoveryCheckpoint
import com.zerostudio.ai.agent.runtime.AgentToolInvocationRecoveryRecord
import com.zerostudio.ai.agent.runtime.AgentToolInvocationRecoveryState
import com.zerostudio.ai.agent.runtime.TransactionalAgentRunRecoveryStore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomAgentRunRecoveryDatabaseTest {
    @Test
    fun checkpointCompareAndSetPersistsAcrossStoreInstances() = runBlocking {
        withDatabase { database ->
            val store = TransactionalAgentRunRecoveryStore(RoomAgentRunRecoveryDatabase(database))
            val initial = checkpoint()
            assertTrue(store.saveCheckpoint(initial, expectedVersion = null))
            assertFalse(store.saveCheckpoint(initial, expectedVersion = null))

            val updated = initial.copy(
                checkpointVersion = 2L,
                updatedAtEpochMillis = NOW + 1L,
            )
            assertTrue(store.saveCheckpoint(updated, expectedVersion = 1L))
            assertFalse(store.saveCheckpoint(updated, expectedVersion = 1L))

            val reopenedStore = TransactionalAgentRunRecoveryStore(RoomAgentRunRecoveryDatabase(database))
            assertEquals(2L, reopenedStore.checkpoint(RUN_ID)?.checkpointVersion)
        }
    }

    @Test
    fun invocationLedgerUsesUniqueIdentityAndConditionalStateUpdates() = runBlocking {
        withDatabase { database ->
            val store = TransactionalAgentRunRecoveryStore(RoomAgentRunRecoveryDatabase(database))
            val prepared = invocation(AgentToolInvocationRecoveryState.PREPARED)
            assertTrue(store.insertInvocation(prepared))
            assertFalse(store.insertInvocation(prepared))

            val started = prepared.copy(
                state = AgentToolInvocationRecoveryState.STARTED,
                updatedAtEpochMillis = NOW + 1L,
            )
            assertTrue(
                store.transitionInvocation(
                    RUN_ID,
                    prepared.invocationId,
                    AgentToolInvocationRecoveryState.PREPARED,
                    started,
                ),
            )
            assertFalse(
                store.transitionInvocation(
                    RUN_ID,
                    prepared.invocationId,
                    AgentToolInvocationRecoveryState.PREPARED,
                    started,
                ),
            )

            val completed = started.copy(
                state = AgentToolInvocationRecoveryState.COMPLETED,
                result = JsonObject(emptyMap()),
                updatedAtEpochMillis = NOW + 2L,
            )
            assertTrue(
                store.transitionInvocation(
                    RUN_ID,
                    prepared.invocationId,
                    AgentToolInvocationRecoveryState.STARTED,
                    completed,
                ),
            )
            assertEquals(
                AgentToolInvocationRecoveryState.COMPLETED,
                store.invocations(RUN_ID).single().state,
            )
        }
    }

    @Test
    fun leaseClaimIsExclusiveRenewableAndOwnerBound() = runBlocking {
        withDatabase { database ->
            val store = TransactionalAgentRunRecoveryStore(RoomAgentRunRecoveryDatabase(database))
            assertTrue(store.saveCheckpoint(checkpoint(), expectedVersion = null))

            val owners = listOf("worker-a", "worker-b", "worker-c")
            val results = owners.map { owner ->
                async {
                    store.claimRecovery(
                        runId = RUN_ID,
                        ownerId = owner,
                        nowEpochMillis = NOW,
                        leaseUntilEpochMillis = NOW + 100L,
                    )
                }
            }.awaitAll()
            assertEquals(1, results.count { it })

            val owner = owners.zip(results).single { it.second }.first
            assertFalse(store.claimRecovery(RUN_ID, owner, NOW + 1L, NOW + 200L))
            assertTrue(store.renewRecovery(RUN_ID, owner, NOW + 1L, NOW + 300L))
            assertFalse(store.releaseRecovery(RUN_ID, "not-the-owner"))
            assertTrue(store.releaseRecovery(RUN_ID, owner))
        }
    }

    private suspend fun withDatabase(
        block: suspend (AgentRecoveryDatabase) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(
            context,
            AgentRecoveryDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            block(database)
        } finally {
            database.close()
        }
    }

    private fun checkpoint() = AgentRunRecoveryCheckpoint(
        runId = RUN_ID,
        request = AgentRunRequest(
            goal = "Recover the Agent run",
            workspaceId = "workspace-1",
            agentId = AgentId("agent-1"),
            modelId = "model-1",
            providerId = "provider-1",
            permissionProfileId = "safe",
        ),
        checkpointVersion = 1L,
        createdAtEpochMillis = NOW,
        updatedAtEpochMillis = NOW,
        deadlineEpochMillis = NOW + 60_000L,
        completedSteps = 0,
        completedToolCalls = 0,
        modelTurnIndex = 0,
        conversationStateSchema = "zerostudio.agent.conversation.v1",
        conversationState = JsonObject(emptyMap()),
        safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
    )

    private fun invocation(state: AgentToolInvocationRecoveryState) =
        AgentToolInvocationRecoveryRecord(
            runId = RUN_ID,
            invocationId = "tool-call-1",
            toolId = AgentToolId("workspace.read"),
            toolDescriptorVersion = "1",
            state = state,
            arguments = JsonObject(emptyMap()),
            result = if (state == AgentToolInvocationRecoveryState.COMPLETED) {
                JsonObject(emptyMap())
            } else {
                null
            },
            updatedAtEpochMillis = NOW,
        )

    private companion object {
        val RUN_ID = AgentRunId("room-recovery-run")
        const val NOW = 1_800_000_000_000L
    }
}
