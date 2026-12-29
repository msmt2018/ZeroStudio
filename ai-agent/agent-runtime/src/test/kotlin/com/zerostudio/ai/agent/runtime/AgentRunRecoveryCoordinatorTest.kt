package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AgentRunRecoveryCoordinatorTest {
    @Test
    fun resumesOnlyAfterPolicyAcceptsCheckpointAndLedger() = runBlocking {
        val store = FakeRecoveryStore(checkpoint())
        val calls = AtomicInteger()
        val coordinator = coordinator(store) { _, _ -> calls.incrementAndGet() }

        val result = coordinator.recover(RUN_ID)

        assertEquals(AgentRunRecoveryCoordinatorStatus.RESUMED, result.status)
        assertEquals(AgentRunRecoveryDisposition.RESUMABLE, result.assessment?.disposition)
        assertEquals(1, calls.get())
        assertTrue(store.released)
    }

    @Test
    fun startedInvocationBlocksRecoveryAndNeverCallsHandler() = runBlocking {
        val store = FakeRecoveryStore(
            checkpoint(),
            mutableListOf(
                AgentToolInvocationRecoveryRecord(
                    runId = RUN_ID,
                    invocationId = "invoke-1",
                    toolId = TOOL_ID,
                    toolDescriptorVersion = "1",
                    state = AgentToolInvocationRecoveryState.STARTED,
                    arguments = JsonObject(emptyMap()),
                    updatedAtEpochMillis = NOW,
                )
            ),
        )
        val calls = AtomicInteger()
        val coordinator = coordinator(store) { _, _ -> calls.incrementAndGet() }

        val result = coordinator.recover(RUN_ID)

        assertEquals(AgentRunRecoveryCoordinatorStatus.BLOCKED, result.status)
        assertEquals(
            AgentRunRecoveryDisposition.BLOCKED_UNKNOWN_TOOL_OUTCOME,
            result.assessment?.disposition,
        )
        assertEquals(0, calls.get())
        assertTrue(store.released)
    }

    @Test
    fun missingCheckpointDoesNotAcquireLease() = runBlocking {
        val store = FakeRecoveryStore(null)
        val coordinator = coordinator(store) { _, _ -> error("must not run") }

        val result = coordinator.recover(RUN_ID)

        assertEquals(AgentRunRecoveryCoordinatorStatus.MISSING_CHECKPOINT, result.status)
        assertFalse(store.claimed)
    }

    @Test
    fun failedLeaseClaimDoesNotInvokeHandler() = runBlocking {
        val store = FakeRecoveryStore(checkpoint()).apply { allowClaim = false }
        val calls = AtomicInteger()
        val coordinator = coordinator(store) { _, _ -> calls.incrementAndGet() }

        val result = coordinator.recover(RUN_ID)

        assertEquals(AgentRunRecoveryCoordinatorStatus.LEASE_NOT_ACQUIRED, result.status)
        assertEquals(0, calls.get())
        assertFalse(store.released)
    }

    @Test
    fun handlerFailureIsReportedAndLeaseIsReleased() = runBlocking {
        val store = FakeRecoveryStore(checkpoint())
        val coordinator = coordinator(store) { _, _ -> error("restore failed") }

        val result = coordinator.recover(RUN_ID)

        assertEquals(AgentRunRecoveryCoordinatorStatus.HANDLER_FAILED, result.status)
        assertEquals("restore failed", result.detail)
        assertTrue(store.released)
    }

    private fun coordinator(
        store: FakeRecoveryStore,
        resume: suspend (AgentRunRecoveryCheckpoint, List<AgentToolInvocationRecoveryRecord>) -> Unit,
    ) = AgentRunRecoveryCoordinator(
        recoveryStore = store,
        tools = TestToolRegistry,
        handler = AgentRunRecoveryHandler(resume),
        clock = { NOW },
        leaseDurationMillis = 10_000L,
        ownerId = "test-owner",
    )

    private fun checkpoint() = AgentRunRecoveryCheckpoint(
        runId = RUN_ID,
        request = AgentRunRequest(
            goal = "Recover the run",
            workspaceId = "workspace",
            agentId = AgentId("agent"),
            modelId = "model",
            providerId = "provider",
            permissionProfileId = "safe",
        ),
        checkpointVersion = 1L,
        createdAtEpochMillis = NOW,
        updatedAtEpochMillis = NOW,
        deadlineEpochMillis = NOW + 60_000L,
        completedSteps = 1,
        completedToolCalls = 0,
        modelTurnIndex = 1,
        conversationStateSchema = "zerostudio.agent.conversation.v1",
        conversationState = JsonObject(emptyMap()),
        safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
    )

    private class FakeRecoveryStore(
        initialCheckpoint: AgentRunRecoveryCheckpoint?,
        private val records: MutableList<AgentToolInvocationRecoveryRecord> = mutableListOf(),
    ) : AgentRunRecoveryStore {
        private var savedCheckpoint = initialCheckpoint
        var allowClaim = true
        var claimed = false
        var released = false

        override suspend fun checkpoint(runId: AgentRunId) =
            savedCheckpoint?.takeIf { it.runId == runId }

        override suspend fun checkpoints() = listOfNotNull(savedCheckpoint)

        override suspend fun saveCheckpoint(
            checkpoint: AgentRunRecoveryCheckpoint,
            expectedVersion: Long?,
        ): Boolean {
            val current = savedCheckpoint
            if (current?.checkpointVersion != expectedVersion) return false
            savedCheckpoint = checkpoint
            return true
        }

        override suspend fun invocations(runId: AgentRunId) =
            records.filter { it.runId == runId }

        override suspend fun insertInvocation(record: AgentToolInvocationRecoveryRecord): Boolean {
            if (records.any { it.runId == record.runId && it.invocationId == record.invocationId }) return false
            records += record
            return true
        }

        override suspend fun transitionInvocation(
            runId: AgentRunId,
            invocationId: String,
            expectedState: AgentToolInvocationRecoveryState,
            updated: AgentToolInvocationRecoveryRecord,
        ): Boolean {
            val index = records.indexOfFirst {
                it.runId == runId && it.invocationId == invocationId && it.state == expectedState
            }
            if (index < 0) return false
            records[index] = updated
            return true
        }

        override suspend fun claimRecovery(
            runId: AgentRunId,
            ownerId: String,
            nowEpochMillis: Long,
            leaseUntilEpochMillis: Long,
        ): Boolean {
            if (!allowClaim || claimed || checkpoint(runId) == null) return false
            claimed = true
            return true
        }

        override suspend fun releaseRecovery(runId: AgentRunId, ownerId: String): Boolean {
            if (!claimed) return false
            released = true
            claimed = false
            return true
        }
    }

    private object TestToolRegistry : AgentToolRegistry {
        private val descriptor = AgentToolDescriptor(
            id = TOOL_ID,
            version = "1",
            title = "Test tool",
            description = "Test tool for recovery policy",
            inputSchema = JsonObject(emptyMap()),
            requiredCapabilities = emptySet(),
            risk = AgentToolRisk.READ_ONLY,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 1_000L,
            maxOutputBytes = 1_024L,
            requiresApproval = false,
        )

        override fun descriptors() = listOf(descriptor)
        override fun find(toolId: AgentToolId): AgentTool? = null
        override suspend fun register(tool: AgentTool) = Unit
        override suspend fun unregister(toolId: AgentToolId) = Unit
    }

    private companion object {
        val RUN_ID = AgentRunId("recovery-run")
        val TOOL_ID = AgentToolId("workspace.read")
        const val NOW = 1_800_000_000_000L
    }
}
