package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentPermissionRequest
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AgentInvocationDigestTest {
    @Test
    fun digestIsCanonicalAcrossObjectKeyOrder() {
        val first = request(buildJsonObject {
            put("path", "src/Main.kt")
            put("mode", "read")
        })
        val second = request(buildJsonObject {
            put("mode", "read")
            put("path", "src/Main.kt")
        })

        assertEquals(
            AgentInvocationDigest.compute(first, 50_000L),
            AgentInvocationDigest.compute(second, 50_000L),
        )
    }

    @Test
    fun digestChangesWhenWorkspaceArgumentsOrExpiryChanges() {
        val base = request(buildJsonObject { put("path", "src/Main.kt") })
        val otherArguments = request(buildJsonObject { put("path", "src/Other.kt") })
        val otherWorkspace = request(buildJsonObject { put("path", "src/Main.kt") }, "workspace-other")

        val digest = AgentInvocationDigest.compute(base, 50_000L)
        assertNotEquals(digest, AgentInvocationDigest.compute(otherArguments, 50_000L))
        assertNotEquals(digest, AgentInvocationDigest.compute(otherWorkspace, 50_000L))
        assertNotEquals(digest, AgentInvocationDigest.compute(base, 50_001L))
    }

    private fun request(arguments: kotlinx.serialization.json.JsonObject, workspaceId: String = "workspace-main") =
        AgentPermissionRequest(
            runId = AgentRunId("run-1"),
            permissionProfileId = "safe",
            invocation = AgentToolInvocation(
                invocationId = AgentInvocationId("invocation-1"),
                runId = AgentRunId("run-1"),
                stepId = null,
                toolId = AgentToolId("workspace.read"),
                arguments = arguments,
                workspaceId = workspaceId,
                requestedAtEpochMillis = 1L,
            ),
            descriptor = AgentToolDescriptor(
                id = AgentToolId("workspace.read"),
                version = "2",
                title = "Read workspace",
                description = "Read a workspace file",
                inputSchema = buildJsonObject { put("type", "object") },
                requiredCapabilities = setOf("workspace.read"),
                risk = AgentToolRisk.READ_ONLY,
                executionMode = AgentToolExecutionMode.INLINE,
                timeoutMillis = 1_000L,
                maxOutputBytes = 4_096L,
                requiresApproval = true,
            ),
            targetSummary = "Read workspace file",
            requestedCapabilities = setOf("workspace.read"),
        )
}
