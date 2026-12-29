package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentPermissionDecision
import com.zerostudio.ai.agent.api.AgentPermissionRequest
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultAgentPermissionGateApprovalTest {
    @Test
    fun recordsApprovalRequestAndFinalUserDecision() = runBlocking {
        val profiles = InMemoryAgentPermissionProfileStore(
            listOf(
                AgentPermissionProfile(
                    id = "approval-profile",
                    allowedCapabilities = setOf("workspace.write"),
                    approvalRequiredCapabilities = setOf("workspace.write"),
                ),
            ),
        )
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(
            profiles = profiles,
            audit = audit,
            clock = { 10_000L },
            approvalIdFactory = { "approval-1" },
        )

        val result = gate.evaluate(request())
        assertEquals(AgentPermissionDecision.REQUIRE_APPROVAL, result.decision)
        assertEquals("approval-1", result.approvalId)
        assertEquals(64, result.invocationDigest?.length)
        assertEquals(result.invocationDigest, audit.snapshot().single().invocationDigest)
        assertEquals(AgentPermissionDecision.REQUIRE_APPROVAL, audit.snapshot().single().decision)

        gate.recordApproval(checkNotNull(result.approvalId), approved = true)

        val records = audit.snapshot()
        assertEquals(2, records.size)
        assertEquals(AgentPermissionDecision.ALLOW, records.last().decision)
        assertEquals("USER_APPROVED", records.last().reasonCode)
        assertEquals("invocation-1", records.last().invocationId)
        assertEquals(result.invocationDigest, records.last().invocationDigest)
    }

    @Test
    fun expiredApprovalCannotBeRecordedAsGranted() = runBlocking {
        var now = 10_000L
        val profiles = InMemoryAgentPermissionProfileStore(
            listOf(
                AgentPermissionProfile(
                    id = "short-approval",
                    allowedCapabilities = setOf("workspace.write"),
                    approvalRequiredCapabilities = setOf("workspace.write"),
                    approvalTimeoutMillis = 1_000L,
                ),
            ),
        )
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(
            profiles = profiles,
            audit = audit,
            clock = { now },
            approvalIdFactory = { "approval-expired" },
        )

        val result = gate.evaluate(request(permissionProfileId = "short-approval"))
        now = 11_001L
        gate.recordApproval(checkNotNull(result.approvalId), approved = true)

        val finalRecord = audit.snapshot().last()
        assertEquals(AgentPermissionDecision.DENY, finalRecord.decision)
        assertEquals("APPROVAL_EXPIRED", finalRecord.reasonCode)
    }

    private fun request(permissionProfileId: String = "approval-profile") = AgentPermissionRequest(
        runId = AgentRunId("run-1"),
        permissionProfileId = permissionProfileId,
        invocation = AgentToolInvocation(
            invocationId = AgentInvocationId("invocation-1"),
            runId = AgentRunId("run-1"),
            stepId = AgentStepId("step-1"),
            toolId = AgentToolId("workspace.write"),
            arguments = JsonObject(emptyMap()),
            workspaceId = "/workspace/project",
            requestedAtEpochMillis = 10_000L,
        ),
        descriptor = AgentToolDescriptor(
            id = AgentToolId("workspace.write"),
            version = "1.0.0",
            title = "Write workspace file",
            description = "Test write operation requiring explicit approval.",
            inputSchema = JsonObject(emptyMap()),
            requiredCapabilities = setOf("workspace.write"),
            risk = AgentToolRisk.LOCAL_MUTATION,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 5_000L,
            maxOutputBytes = 1_024L,
            requiresApproval = true,
        ),
        targetSummary = "workspace file",
        requestedCapabilities = setOf("workspace.write"),
    )
}
