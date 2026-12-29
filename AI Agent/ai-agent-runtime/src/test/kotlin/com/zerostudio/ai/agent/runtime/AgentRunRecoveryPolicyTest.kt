package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentToolId
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRunRecoveryPolicyTest {

    @Test
    fun committedCheckpointWithPreparedAndCompletedToolsCanResume() {
        val runId = AgentRunId("recoverable")
        val toolId = AgentToolId("workspace.read")
        val checkpoint = checkpoint(runId)
        val records = listOf(
            invocation(runId, "prepared", toolId, AgentToolInvocationRecoveryState.PREPARED),
            invocation(
                runId,
                "completed",
                toolId,
                AgentToolInvocationRecoveryState.COMPLETED,
                result = JsonObject(emptyMap())
            )
        )

        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint = checkpoint,
            invocations = records,
            installedToolVersions = mapOf(toolId to "2"),
            nowEpochMillis = 1_500
        )

        assertEquals(AgentRunRecoveryDisposition.RESUMABLE, assessment.disposition)
        assertTrue(assessment.unresolvedInvocationIds.isEmpty())
    }

    @Test
    fun startedToolWithoutDurableResultBlocksAutomaticReplay() {
        val runId = AgentRunId("ambiguous")
        val toolId = AgentToolId("workspace.write")
        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint = checkpoint(runId),
            invocations = listOf(
                invocation(runId, "possibly-executed", toolId, AgentToolInvocationRecoveryState.STARTED)
            ),
            installedToolVersions = mapOf(toolId to "1"),
            nowEpochMillis = 1_500
        )

        assertEquals(
            AgentRunRecoveryDisposition.BLOCKED_UNKNOWN_TOOL_OUTCOME,
            assessment.disposition
        )
        assertEquals(listOf("possibly-executed"), assessment.unresolvedInvocationIds)
    }

    @Test
    fun explicitlyUnknownToolOutcomeBlocksAutomaticReplay() {
        val runId = AgentRunId("unknown")
        val toolId = AgentToolId("workspace.write")
        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint(runId),
            listOf(
                invocation(runId, "unknown-result", toolId, AgentToolInvocationRecoveryState.UNKNOWN_AFTER_CRASH)
            ),
            mapOf(toolId to "1"),
            1_500
        )

        assertEquals(
            AgentRunRecoveryDisposition.BLOCKED_UNKNOWN_TOOL_OUTCOME,
            assessment.disposition
        )
    }

    @Test
    fun changedOrMissingToolDescriptorBlocksRecovery() {
        val runId = AgentRunId("tool-version")
        val toolId = AgentToolId("terminal.execute")
        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint(runId),
            listOf(
                invocation(
                    runId,
                    "terminal-call",
                    toolId,
                    AgentToolInvocationRecoveryState.COMPLETED,
                    result = JsonObject(emptyMap())
                )
            ),
            emptyMap(),
            1_500
        )

        assertEquals(
            AgentRunRecoveryDisposition.BLOCKED_TOOL_VERSION_MISMATCH,
            assessment.disposition
        )
    }

    @Test
    fun expiredRunCannotBeResumed() {
        val runId = AgentRunId("expired")
        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint(runId),
            emptyList(),
            emptyMap(),
            2_000
        )

        assertEquals(
            AgentRunRecoveryDisposition.BLOCKED_EXPIRED_DEADLINE,
            assessment.disposition
        )
    }

    @Test
    fun approvalStateIsNotRestoredAsGrantedCapability() {
        val runId = AgentRunId("approval")
        val assessment = AgentRunRecoveryPolicy.assess(
            checkpoint(runId),
            emptyList(),
            emptyMap(),
            1_500
        )

        assertEquals(AgentRunRecoveryDisposition.RESUMABLE, assessment.disposition)
        assertTrue(assessment.reason.contains("approvals must be requested again"))
    }

    private fun checkpoint(runId: AgentRunId) = AgentRunRecoveryCheckpoint(
        runId = runId,
        request = AgentRunRequest(
            goal = "Inspect project state",
            workspaceId = "workspace",
            agentId = AgentId("test-agent"),
            modelId = "test-model",
            providerId = "test-provider",
            permissionProfileId = "restricted"
        ),
        checkpointVersion = 1,
        createdAtEpochMillis = 1_000,
        updatedAtEpochMillis = 1_500,
        deadlineEpochMillis = 2_000,
        completedSteps = 1,
        completedToolCalls = 1,
        modelTurnIndex = 1,
        conversationStateSchema = "zerostudio.agent.conversation.v1",
        conversationState = JsonObject(emptyMap()),
        safePoint = AgentRecoverySafePoint.MODEL_TURN_COMMITTED
    )

    private fun invocation(
        runId: AgentRunId,
        invocationId: String,
        toolId: AgentToolId,
        state: AgentToolInvocationRecoveryState,
        result: JsonObject? = null
    ) = AgentToolInvocationRecoveryRecord(
        runId = runId,
        invocationId = invocationId,
        toolId = toolId,
        toolDescriptorVersion = "2",
        state = state,
        arguments = JsonObject(emptyMap()),
        result = result,
        updatedAtEpochMillis = 1_400
    )
}
