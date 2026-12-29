package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentToolId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AgentRunRecoveryStoreTest {

    @Test
    fun checkpointInsertAndCompareAndSetRejectStaleVersion() = runTest {
        val store = newStore()
        val initial = checkpoint(version = 1L)
        assertTrue(store.saveCheckpoint(initial, expectedVersion = null))
        assertFalse(store.saveCheckpoint(initial, expectedVersion = null))

        val next = initial.copy(checkpointVersion = 2L, updatedAtEpochMillis = 200L)
        assertTrue(store.saveCheckpoint(next, expectedVersion = 1L))

        val stale = next.copy(checkpointVersion = 2L, updatedAtEpochMillis = 250L)
        assertFalse(store.saveCheckpoint(stale, expectedVersion = 1L))
        assertEquals(2L, store.checkpoint(initial.runId)?.checkpointVersion)
    }

    @Test
    fun invocationLedgerEnforcesStateTransitionsAndCompareAndSet() = runTest {
        val store = newStore()
        val prepared = invocation(AgentToolInvocationRecoveryState.PREPARED)
        assertTrue(store.insertInvocation(prepared))
        assertFalse(store.insertInvocation(prepared))

        val started = prepared.copy(
            state = AgentToolInvocationRecoveryState.STARTED,
            updatedAtEpochMillis = 200L,
        )
        assertTrue(
            store.transitionInvocation(
                prepared.runId,
                prepared.invocationId,
                AgentToolInvocationRecoveryState.PREPARED,
                started,
            )
        )
        assertFalse(
            store.transitionInvocation(
                prepared.runId,
                prepared.invocationId,
                AgentToolInvocationRecoveryState.PREPARED,
                started.copy(updatedAtEpochMillis = 300L),
            )
        )

        val completed = started.copy(
            state = AgentToolInvocationRecoveryState.COMPLETED,
            result = JsonObject(emptyMap()),
            updatedAtEpochMillis = 300L,
        )
        assertTrue(
            store.transitionInvocation(
                prepared.runId,
                prepared.invocationId,
                AgentToolInvocationRecoveryState.STARTED,
                completed,
            )
        )
        assertEquals(
            AgentToolInvocationRecoveryState.COMPLETED,
            store.invocations(prepared.runId).single().state,
        )
    }

    @Test
    fun recoveryClaimIsExclusiveAndCanBeTakenAfterLeaseExpiry() = runTest {
        val store = newStore()
        val runId = checkpoint().runId
        assertTrue(store.saveCheckpoint(checkpoint(), expectedVersion = null))

        val outcomes = listOf("worker-a", "worker-b", "worker-c").map { owner ->
            async { store.claimRecovery(runId, owner, 100L, 200L) }
        }.awaitAll()
        assertEquals(1, outcomes.count { it })

        val winner = listOf("worker-a", "worker-b", "worker-c")
            .zip(outcomes)
            .single { it.second }.first
        assertFalse(store.claimRecovery(runId, winner, 150L, 250L))
        assertFalse(store.releaseRecovery(runId, "not-the-owner"))
        assertTrue(store.claimRecovery(runId, "worker-after-expiry", 200L, 300L))
        assertFalse(store.releaseRecovery(runId, winner))
        assertTrue(store.releaseRecovery(runId, "worker-after-expiry"))
    }

    @Test
    fun transactionRollsBackAllRecoveryWritesWhenBlockFails() = runTest {
        val database = MemoryRecoveryDatabase()
        val runId = checkpoint().runId
        try {
            database.transaction {
                insertCheckpointPayload(runId, "checkpoint")
                insertInvocationPayload(runId, "invocation", "record")
                error("simulated transaction failure")
            }
        } catch (_: IllegalStateException) {
            // Expected: the fake database models atomic rollback.
        }

        assertNull(database.transaction { findCheckpointPayload(runId) })
        assertNull(database.transaction { findInvocationPayload(runId, "invocation") })
    }

    @Test
    fun leaseReleaseRequiresMatchingOwner() = runTest {
        val store = newStore()
        val runId = checkpoint().runId
        assertTrue(store.saveCheckpoint(checkpoint(), expectedVersion = null))
        assertTrue(store.claimRecovery(runId, "owner", 100L, 200L))
        assertFalse(store.releaseRecovery(runId, "other-owner"))
        assertTrue(store.claimRecovery(runId, "new-owner", 200L, 300L))
    }

    private fun newStore(): TransactionalAgentRunRecoveryStore =
        TransactionalAgentRunRecoveryStore(MemoryRecoveryDatabase())

    private fun checkpoint(version: Long = 1L) = AgentRunRecoveryCheckpoint(
        runId = AgentRunId("run-1"),
        request = AgentRunRequest(
            goal = "Inspect the project",
            workspaceId = "workspace-1",
            agentId = AgentId("agent-1"),
            modelId = "model-1",
            providerId = "provider-1",
            permissionProfileId = "profile-1",
        ),
        checkpointVersion = version,
        createdAtEpochMillis = 100L,
        updatedAtEpochMillis = if (version == 1L) 100L else 200L,
        deadlineEpochMillis = 10_000L,
        completedSteps = 0,
        completedToolCalls = 0,
        modelTurnIndex = 0,
        conversationStateSchema = "chat-history/v1",
        conversationState = JsonObject(emptyMap()),
        safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
    )

    private fun invocation(state: AgentToolInvocationRecoveryState) =
        AgentToolInvocationRecoveryRecord(
            runId = AgentRunId("run-1"),
            invocationId = "call-1",
            toolId = AgentToolId("filesystem.read"),
            toolDescriptorVersion = "1",
            state = state,
            arguments = JsonObject(emptyMap()),
            result = if (state == AgentToolInvocationRecoveryState.COMPLETED) {
                JsonObject(emptyMap())
            } else {
                null
            },
            updatedAtEpochMillis = 100L,
        )
}

private class MemoryRecoveryDatabase : AgentRunRecoveryDatabase {
    private val mutex = Mutex()
    private val checkpoints = mutableMapOf<AgentRunId, String>()
    private val invocations = mutableMapOf<Pair<AgentRunId, String>, String>()
    private val leases = mutableMapOf<AgentRunId, RecoveryLease>()

    private val transaction = object : AgentRunRecoveryDatabaseTransaction {
        override suspend fun findCheckpointPayload(runId: AgentRunId): String? =
            checkpoints[runId]

        override suspend fun insertCheckpointPayload(runId: AgentRunId, payload: String): Boolean {
            if (checkpoints.containsKey(runId)) return false
            checkpoints[runId] = payload
            return true
        }

        override suspend fun replaceCheckpointPayload(
            runId: AgentRunId,
            expectedVersion: Long,
            payload: String,
        ): Boolean {
            val old = checkpoints[runId] ?: return false
            val oldVersion = Regex("\"checkpointVersion\"\\s*:\\s*(\\d+)")
                .find(old)?.groupValues?.get(1)?.toLongOrNull() ?: return false
            if (oldVersion != expectedVersion) return false
            checkpoints[runId] = payload
            return true
        }

        override suspend fun allCheckpointPayloads(): List<String> = checkpoints.values.toList()

        override suspend fun findInvocationPayload(runId: AgentRunId, invocationId: String): String? =
            invocations[runId to invocationId]

        override suspend fun insertInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
            payload: String,
        ): Boolean {
            val key = runId to invocationId
            if (invocations.containsKey(key)) return false
            invocations[key] = payload
            return true
        }

        override suspend fun replaceInvocationPayload(
            runId: AgentRunId,
            invocationId: String,
            expectedState: AgentToolInvocationRecoveryState,
            payload: String,
        ): Boolean {
            val key = runId to invocationId
            val old = invocations[key] ?: return false
            if (!old.contains("\"state\":\"$expectedState\"")) return false
            invocations[key] = payload
            return true
        }

        override suspend fun invocationPayloads(runId: AgentRunId): List<String> =
            invocations.filterKeys { it.first == runId }.values.toList()

        override suspend fun claimRecoveryLease(
            runId: AgentRunId,
            ownerId: String,
            nowEpochMillis: Long,
            leaseUntilEpochMillis: Long,
        ): Boolean {
            val current = leases[runId]
            if (current != null && current.expiresAtEpochMillis > nowEpochMillis) return false
            leases[runId] = RecoveryLease(ownerId, leaseUntilEpochMillis)
            return true
        }

        override suspend fun releaseRecoveryLease(runId: AgentRunId, ownerId: String): Boolean {
            val current = leases[runId] ?: return false
            if (current.ownerId != ownerId) return false
            leases.remove(runId)
            return true
        }
    }

    override suspend fun <T> transaction(
        block: suspend AgentRunRecoveryDatabaseTransaction.() -> T,
    ): T = mutex.withLock {
        val checkpointBackup = checkpoints.toMap()
        val invocationBackup = invocations.toMap()
        val leaseBackup = leases.toMap()
        try {
            block.invoke(transaction)
        } catch (failure: Throwable) {
            checkpoints.clear()
            checkpoints.putAll(checkpointBackup)
            invocations.clear()
            invocations.putAll(invocationBackup)
            leases.clear()
            leases.putAll(leaseBackup)
            throw failure
        }
    }

    private data class RecoveryLease(
        val ownerId: String,
        val expiresAtEpochMillis: Long,
    )
}
