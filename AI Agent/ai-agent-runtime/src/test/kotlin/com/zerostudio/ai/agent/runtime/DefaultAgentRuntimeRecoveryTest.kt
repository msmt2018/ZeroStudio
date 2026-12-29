package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.*
import com.zerostudio.ai.agent.planner.AgentEvaluationEvidence
import com.zerostudio.ai.agent.planner.ConservativeAgentEvaluator
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DefaultAgentRuntimeRecoveryTest {
    @Test
    fun committedAssistantTextIsNotTreatedAsVerifiedCompletion() = runBlocking {
        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val runRequest = request().copy(maxSteps = 1)
        val runId = AgentRunId("recovery-needs-verification")
        val modelCalls = AtomicInteger()
        val recoveryStore = FakeRecoveryStore(
            checkpoint = AgentRunRecoveryCheckpoint(
                runId = runId,
                request = runRequest,
                checkpointVersion = 1L,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                deadlineEpochMillis = now + 60_000L,
                completedSteps = 0,
                completedToolCalls = 0,
                modelTurnIndex = 0,
                conversationStateSchema = "zerostudio.agent.conversation.v1",
                conversationState = buildJsonObject {
                    put("history", JsonArray(emptyList()))
                    put("pendingToolCalls", JsonArray(emptyList()))
                    put("assistantText", "The task is complete.")
                },
                safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED,
            ),
        )
        val runStore = InMemoryAgentRunStore()
        runStore.create(
            AgentRunSnapshot(
                runId = runId,
                agentId = runRequest.agentId,
                workspaceId = runRequest.workspaceId,
                status = AgentRunStatus.EXECUTING,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                sequence = 0L,
            ),
        )
        val registry = object : AgentToolRegistry {
            override fun descriptors() = emptyList<AgentToolDescriptor>()
            override fun find(toolId: AgentToolId): AgentTool? = null
            override suspend fun register(tool: AgentTool) = Unit
            override suspend fun unregister(toolId: AgentToolId) = Unit
        }
        val permissionGate = object : AgentPermissionGate {
            override suspend fun evaluate(request: AgentPermissionRequest) =
                AgentPermissionResult(AgentPermissionDecision.DENY, "No tools are registered")
        }
        val gateway = ChatModelGateway {
            modelCalls.incrementAndGet()
            flow {
                emit(ChatModelEvent.TextDelta("I will verify before claiming completion."))
                emit(ChatModelEvent.Completed("stop"))
            }
        }
        val runtime = DefaultAgentRuntime(
            parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            gateway = gateway,
            tools = registry,
            permissions = permissionGate,
            store = runStore,
            recoveryStore = recoveryStore,
        )
        try {
            runtime.recoverUnfinishedRuns()
            withTimeout(3_000L) {
                runtime.observe(runId).first { it.event is AgentEvent.RunFinished }
            }
            assertEquals(AgentRunStatus.LIMIT_REACHED, runtime.snapshot(runId)?.status)
            assertEquals(1, modelCalls.get())
        } finally {
            runtime.closeAndJoin()
        }
    }

    @Test
    fun resumesPreparedToolInvocationWithoutRepeatingCommittedModelTurn() = runBlocking {
        val now = System.currentTimeMillis().coerceAtLeast(1L)
        val request = request()
        val runId = AgentRunId("recoverable-run")
        val toolExecutions = AtomicInteger()
        val modelCalls = AtomicInteger()
        val contextReads = AtomicInteger()
        val toolId = AgentToolId("workspace.read")
        val arguments = buildJsonObject { put("path", "README.md") }
        val checkpointStore = FakeRecoveryStore(
            checkpoint = AgentRunRecoveryCheckpoint(
                runId = runId,
                request = request,
                checkpointVersion = 1L,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                deadlineEpochMillis = now + 60_000L,
                completedSteps = 1,
                completedToolCalls = 0,
                modelTurnIndex = 1,
                conversationStateSchema = "zerostudio.agent.conversation.v1",
                conversationState = buildJsonObject {
                    put("history", JsonArray(emptyList()))
                    put("pendingToolCalls", buildJsonArray {
                        add(buildJsonObject {
                            put("callId", "call-restore")
                            put("name", toolId.value)
                            put("arguments", arguments)
                            put("providerCallId", "provider-call-restore")
                        })
                    })
                    put("assistantText", "")
                },
                safePoint = AgentRecoverySafePoint.TOOL_BATCH_PENDING,
            ),
            records = mutableListOf(
                AgentToolInvocationRecoveryRecord(
                    runId = runId,
                    invocationId = "call-restore",
                    toolId = toolId,
                    toolDescriptorVersion = "1",
                    state = AgentToolInvocationRecoveryState.PREPARED,
                    arguments = arguments,
                    updatedAtEpochMillis = now,
                )
            ),
        )
        val toolDescriptor = AgentToolDescriptor(
            id = toolId,
            version = "1",
            title = "Read workspace file",
            description = "Reads a workspace file",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("required", buildJsonArray { add(JsonPrimitive("path")) })
                put("properties", buildJsonObject {
                    put("path", buildJsonObject { put("type", "string") })
                })
                put("additionalProperties", false)
            },
            requiredCapabilities = setOf("workspace.read"),
            risk = AgentToolRisk.READ_ONLY,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 2_000L,
            maxOutputBytes = 4_096L,
            requiresApproval = false,
        )
        val tool = object : AgentTool {
            override val descriptor: AgentToolDescriptor = toolDescriptor

            override suspend fun execute(
                invocation: AgentToolInvocation,
                context: AgentToolExecutionContext,
            ): AgentToolResult {
                toolExecutions.incrementAndGet()
                return AgentToolResult(isError = false, content = "restored file contents")
            }
        }
        val registry = object : AgentToolRegistry {
            override fun descriptors() = listOf(toolDescriptor)
            override fun find(toolId: AgentToolId) = tool.takeIf { it.descriptor.id == toolId }
            override suspend fun register(tool: AgentTool) = Unit
            override suspend fun unregister(toolId: AgentToolId) = Unit
        }
        val permissionGate = object : AgentPermissionGate {
            override suspend fun evaluate(request: AgentPermissionRequest) = AgentPermissionResult(
                decision = AgentPermissionDecision.ALLOW,
                reason = "Allowed after recovery",
                grantedCapabilities = toolDescriptor.requiredCapabilities,
            )
        }
        val gateway = ChatModelGateway { modelRequest ->
            modelCalls.incrementAndGet()
            assertEquals("workspace", modelRequest.context.single { it.sourceKind == "workspace" }.sourceKind)
            contextReads.incrementAndGet()
            flow {
                emit(ChatModelEvent.TextDelta("Recovered and completed"))
                emit(ChatModelEvent.Completed("stop"))
            }
        }
        val runStore = InMemoryAgentRunStore()
        runStore.create(
            AgentRunSnapshot(
                runId = runId,
                agentId = request.agentId,
                workspaceId = request.workspaceId,
                status = AgentRunStatus.EXECUTING,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                sequence = 0L,
            )
        )
        val runtime = DefaultAgentRuntime(
            parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            gateway = gateway,
            tools = registry,
            permissions = permissionGate,
            store = runStore,
            recoveryStore = checkpointStore,
            recoveryLeaseMillis = 30_000L,
            evaluator = ConservativeAgentEvaluator(),
            evaluationEvidenceProvider = { _, _ ->
                listOf(AgentEvaluationEvidence(
                    evidenceId = "recovery-build-verification",
                    description = "Recovery test verification passed",
                    verified = true,
                    source = "recovery-test-verifier",
                ))
            },
            contextSourceProvider = { _, _ ->
                listOf(
                    AgentContextSource(
                        sourceId = "workspace:README.md",
                        content = "Recovered workspace source",
                        kind = AgentContextSourceKind.WORKSPACE,
                        trust = AgentContextTrust.WORKSPACE_UNTRUSTED,
                        revision = "commit-recovery-1",
                    ),
                )
            },
        )
        try {
            val results = runtime.recoverUnfinishedRuns()
            assertEquals(1, results.size)
            assertEquals(AgentRunRecoveryCoordinatorStatus.RESUMED, results.single().status)
            withTimeout(3_000L) {
                runtime.observe(runId).first { it.event is AgentEvent.RunFinished }
            }
            assertEquals(AgentRunStatus.SUCCEEDED, runtime.snapshot(runId)?.status)
            assertEquals(1, toolExecutions.get())
            assertEquals(1, modelCalls.get())
            assertEquals(1, contextReads.get())
            assertEquals(
                AgentToolInvocationRecoveryState.COMPLETED,
                checkpointStore.invocations(runId).single().state,
            )
            assertTrue(checkpointStore.released)
        } finally {
            runtime.close()
        }
    }

    private fun request() = AgentRunRequest(
        goal = "Read README.md and summarize it",
        workspaceId = "workspace-recovery-test",
        agentId = AgentId("ide-agent"),
        modelId = "test-model",
        providerId = "test-provider",
        permissionProfileId = "safe",
    )

    private class FakeRecoveryStore(
        private var checkpoint: AgentRunRecoveryCheckpoint?,
        private val records: MutableList<AgentToolInvocationRecoveryRecord> = mutableListOf(),
    ) : AgentRunRecoveryStore {
        private var leaseOwner: String? = null
        var released: Boolean = false
            private set

        override suspend fun checkpoint(runId: AgentRunId) =
            checkpoint?.takeIf { it.runId == runId }

        override suspend fun checkpoints() = listOfNotNull(checkpoint)

        override suspend fun saveCheckpoint(
            checkpoint: AgentRunRecoveryCheckpoint,
            expectedVersion: Long?,
        ): Boolean {
            if (this.checkpoint?.checkpointVersion != expectedVersion) return false
            this.checkpoint = checkpoint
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
            if (checkpoint(runId) == null || leaseOwner != null) return false
            leaseOwner = ownerId
            return true
        }

        override suspend fun renewRecovery(
            runId: AgentRunId,
            ownerId: String,
            nowEpochMillis: Long,
            leaseUntilEpochMillis: Long,
        ): Boolean = leaseOwner == ownerId

        override suspend fun releaseRecovery(runId: AgentRunId, ownerId: String): Boolean {
            if (leaseOwner != ownerId) return false
            leaseOwner = null
            released = true
            return true
        }
    }
}
