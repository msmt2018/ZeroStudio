package com.zerostudio.ai.agent.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentContractsTest {
    @Test
    fun requestRejectsUnboundedOrInvalidLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentRunRequest(
                goal = "Implement a feature",
                workspaceId = "workspace-1",
                agentId = AgentId("coding"),
                modelId = "model-1",
                providerId = "provider-1",
                permissionProfileId = "safe",
                maxSteps = 0,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            AgentRunRequest(
                goal = "Implement a feature",
                workspaceId = "workspace-1",
                agentId = AgentId("coding"),
                modelId = "model-1",
                providerId = "provider-1",
                permissionProfileId = "safe",
                maxToolCalls = 2_000,
            )
        }
    }

    @Test
    fun runStatusIdentifiesOnlyTerminalStates() {
        assertFalse(AgentRunStatus.EXECUTING.isTerminal)
        assertFalse(AgentRunStatus.AWAITING_APPROVAL.isTerminal)
        assertTrue(AgentRunStatus.SUCCEEDED.isTerminal)
        assertTrue(AgentRunStatus.FAILED.isTerminal)
        assertTrue(AgentRunStatus.CANCELLED.isTerminal)
        assertTrue(AgentRunStatus.LIMIT_REACHED.isTerminal)
    }

    @Test
    fun planStepRejectsSelfDependency() {
        val id = AgentStepId("step-1")
        assertThrows(IllegalArgumentException::class.java) {
            AgentPlanStep(
                id = id,
                title = "Build",
                description = "Build the project",
                dependsOn = listOf(id),
            )
        }
    }

    @Test
    fun toolDescriptorRequiresPositiveResourceLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            AgentToolDescriptor(
                id = AgentToolId("workspace.read"),
                version = "1.0.0",
                title = "Read file",
                description = "Read a workspace file",
                inputSchema = kotlinx.serialization.json.JsonObject(emptyMap()),
                requiredCapabilities = setOf("workspace.read"),
                risk = AgentToolRisk.READ_ONLY,
                executionMode = AgentToolExecutionMode.INLINE,
                timeoutMillis = 0,
                maxOutputBytes = 1024,
                requiresApproval = false,
            )
        }
    }

    @Test
    fun runSnapshotPreservesSequenceAndToolCount() {
        val snapshot = AgentRunSnapshot(
            runId = AgentRunId("run-1"),
            agentId = AgentId("coding"),
            workspaceId = "workspace-1",
            status = AgentRunStatus.PLANNING,
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 150,
            sequence = 3,
            completedToolCalls = 2,
        )

        assertEquals(3L, snapshot.sequence)
        assertEquals(2, snapshot.completedToolCalls)
    }
}
