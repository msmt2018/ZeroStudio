package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentPermissionDecision
import com.zerostudio.ai.agent.api.AgentPermissionRequest
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentTool
import com.zerostudio.ai.agent.api.AgentToolDescriptor
import com.zerostudio.ai.agent.api.AgentToolExecutionContext
import com.zerostudio.ai.agent.api.AgentToolExecutionMode
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolInvocation
import com.zerostudio.ai.agent.api.AgentToolResult
import com.zerostudio.ai.agent.api.AgentToolRisk
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolRegistryAndPermissionGateTest {

    @Test
    fun registryPublishesDeterministicSnapshotsAndSupportsVersionCompareAndSet() = runBlocking {
        val registry = DefaultAgentToolRegistry()
        val read = testTool("workspace.read", "1")
        val write = testTool("workspace.write", "1")

        registry.register(write)
        registry.register(read)

        assertEquals(listOf("workspace.read", "workspace.write"), registry.descriptors().map { it.id.value })
        assertEquals(2L, registry.snapshots.value.revision)
        assertEquals("workspace.read", registry.snapshots.value.descriptors.first().id.value)
        assertFalse(registry.replace(testTool("workspace.read", "2"), "0"))
        assertTrue(registry.replace(testTool("workspace.read", "2"), "1"))
        assertEquals("2", registry.find(AgentToolId("workspace.read"))?.descriptor?.version)
        assertEquals(3L, registry.snapshots.value.revision)

        registry.unregister(AgentToolId("workspace.write"))
        assertNull(registry.find(AgentToolId("workspace.write")))
        assertEquals(4L, registry.snapshots.value.revision)
    }

    @Test
    fun unregisterHidesToolAndWaitsForActiveLeaseBeforeClosingIt() = runBlocking {
        val registry = DefaultAgentToolRegistry()
        val closeCount = AtomicInteger()
        val tool = object : AgentTool, AutoCloseable {
            override val descriptor = testTool("workspace.read", "1").descriptor
            override suspend fun execute(
                invocation: AgentToolInvocation,
                context: AgentToolExecutionContext,
            ) = AgentToolResult(isError = false, content = "leased")

            override fun close() {
                closeCount.incrementAndGet()
            }
        }
        registry.register(tool)
        val lease = checkNotNull(registry.acquire(AgentToolId("workspace.read")))
        val unregister = async { registry.unregister(AgentToolId("workspace.read")) }
        yield()

        assertNull(registry.find(AgentToolId("workspace.read")))
        assertEquals(0, closeCount.get())
        lease.close()
        unregister.await()

        assertEquals(1, closeCount.get())
        assertTrue(registry.descriptors().isEmpty())
    }

    @Test
    fun replacementWaitsForOldToolLeaseAndPublishesNewVersionAtomically() = runBlocking {
        val registry = DefaultAgentToolRegistry()
        val closeCount = AtomicInteger()
        val oldTool = object : AgentTool, AutoCloseable {
            override val descriptor = testTool("workspace.read", "1").descriptor
            override suspend fun execute(
                invocation: AgentToolInvocation,
                context: AgentToolExecutionContext,
            ) = AgentToolResult(isError = false, content = "old")

            override fun close() {
                closeCount.incrementAndGet()
            }
        }
        registry.register(oldTool)
        val lease = checkNotNull(registry.acquire(AgentToolId("workspace.read")))
        val replacement = async {
            registry.replace(testTool("workspace.read", "2"), expectedCurrentVersion = "1")
        }
        yield()

        assertNull(registry.find(AgentToolId("workspace.read")))
        assertEquals(0, closeCount.get())
        lease.close()

        assertTrue(replacement.await())
        assertEquals(1, closeCount.get())
        assertEquals("2", registry.find(AgentToolId("workspace.read"))?.descriptor?.version)
    }

    @Test
    fun registryRejectsDuplicateIdsAndUnsafeRiskMetadata() = runBlocking {
        val registry = DefaultAgentToolRegistry()
        registry.register(testTool("workspace.read", "1"))
        val duplicateRejected = runCatching {
            registry.register(testTool("workspace.read", "2"))
        }.isFailure
        assertTrue(duplicateRejected)

        val destructiveRejected = runCatching {
            registry.register(testTool("workspace.delete", "1", risk = AgentToolRisk.DESTRUCTIVE, requiresApproval = false))
        }.isFailure
        assertTrue(destructiveRejected)
        assertEquals(1, registry.descriptors().size)
    }

    @Test
    fun permissionGateDeniesMissingCapabilitiesAndWritesAuditRecord() = runBlocking {
        val profile = AgentPermissionProfile(
            id = "safe",
            allowedCapabilities = setOf("workspace.read"),
        )
        val profiles = InMemoryAgentPermissionProfileStore(listOf(profile))
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(profiles, audit, clock = { 100L })
        val request = permissionRequest(
            profileId = "safe",
            capabilities = setOf("workspace.write"),
        )

        val result = gate.evaluate(request)

        assertEquals(AgentPermissionDecision.DENY, result.decision)
        assertEquals("CAPABILITY_NOT_GRANTED", audit.snapshot().single().reasonCode)
        assertEquals(100L, audit.snapshot().single().occurredAtEpochMillis)
    }

    @Test
    fun permissionGateRequiresApprovalForRiskAndGrantsOnlyAllowedCapabilities() = runBlocking {
        val profile = AgentPermissionProfile(
            id = "workspace",
            allowedCapabilities = setOf("workspace.read", "workspace.write"),
            approvalRequiredRisks = setOf(AgentToolRisk.LOCAL_MUTATION),
            approvalTimeoutMillis = 2_000L,
            allowedWorkspaceIds = setOf("workspace-1"),
        )
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(
            profiles = InMemoryAgentPermissionProfileStore(listOf(profile)),
            audit = audit,
            clock = { 5_000L },
            approvalIdFactory = { "approval-1" },
        )
        val result = gate.evaluate(
            permissionRequest(
                profileId = "workspace",
                capabilities = setOf("workspace.write"),
                risk = AgentToolRisk.LOCAL_MUTATION,
            )
        )

        assertEquals(AgentPermissionDecision.REQUIRE_APPROVAL, result.decision)
        assertEquals("approval-1", result.approvalId)
        assertEquals(7_000L, result.expiresAtEpochMillis)
        assertTrue(result.grantedCapabilities.isEmpty())
        assertEquals("APPROVAL_REQUIRED", audit.snapshot().single().reasonCode)
    }

    @Test
    fun permissionGateRejectsCapabilitiesThatDifferFromRegisteredDescriptor() = runBlocking {
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(
            profiles = InMemoryAgentPermissionProfileStore(
                listOf(AgentPermissionProfile(id = "all", allowedCapabilities = setOf("workspace.read", "workspace.write")))
            ),
            audit = audit,
        )
        val request = permissionRequest(
            profileId = "all",
            capabilities = setOf("workspace.write"),
            descriptorCapabilities = setOf("workspace.read"),
        )

        val result = gate.evaluate(request)

        assertEquals(AgentPermissionDecision.DENY, result.decision)
        assertEquals("CAPABILITY_REQUEST_MISMATCH", audit.snapshot().single().reasonCode)
    }

    @Test
    fun permissionGateFailsClosedForUnknownProfilesAndWorkspaceMismatch() = runBlocking {
        val audit = InMemoryAgentPermissionAuditSink()
        val gate = DefaultAgentPermissionGate(
            profiles = InMemoryAgentPermissionProfileStore(
                listOf(
                    AgentPermissionProfile(
                        id = "scoped",
                        allowedCapabilities = setOf("workspace.read"),
                        allowedWorkspaceIds = setOf("workspace-allowed"),
                    )
                )
            ),
            audit = audit,
        )

        val missing = gate.evaluate(permissionRequest(profileId = "missing"))
        val wrongWorkspace = gate.evaluate(permissionRequest(profileId = "scoped", workspaceId = "workspace-other"))

        assertEquals(AgentPermissionDecision.DENY, missing.decision)
        assertEquals(AgentPermissionDecision.DENY, wrongWorkspace.decision)
        assertEquals(listOf("PROFILE_NOT_FOUND", "WORKSPACE_NOT_ALLOWED"), audit.snapshot().map { it.reasonCode })
    }

    private fun testTool(
        id: String,
        version: String,
        risk: AgentToolRisk = AgentToolRisk.READ_ONLY,
        requiresApproval: Boolean = risk == AgentToolRisk.DESTRUCTIVE || risk == AgentToolRisk.PRIVILEGED,
    ): AgentTool {
        val descriptor = AgentToolDescriptor(
            id = AgentToolId(id),
            version = version,
            title = id,
            description = "Test tool $id",
            inputSchema = buildJsonObject { put("type", "object") },
            requiredCapabilities = setOf("workspace.read"),
            risk = risk,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 1_000L,
            maxOutputBytes = 4_096L,
            requiresApproval = requiresApproval,
        )
        val toolDescriptor = descriptor
        return object : AgentTool {
            override val descriptor = toolDescriptor
            override suspend fun execute(
                invocation: AgentToolInvocation,
                context: AgentToolExecutionContext,
            ) = AgentToolResult(isError = false, content = "ok")
        }
    }

    private fun permissionRequest(
        profileId: String,
        capabilities: Set<String> = setOf("workspace.read"),
        risk: AgentToolRisk = AgentToolRisk.READ_ONLY,
        workspaceId: String = "workspace-1",
        descriptorCapabilities: Set<String> = capabilities,
    ): AgentPermissionRequest {
        val descriptor = AgentToolDescriptor(
            id = AgentToolId("workspace.read"),
            version = "1",
            title = "Read workspace",
            description = "Read workspace content",
            inputSchema = buildJsonObject { put("type", "object") },
            requiredCapabilities = descriptorCapabilities,
            risk = risk,
            executionMode = AgentToolExecutionMode.INLINE,
            timeoutMillis = 1_000L,
            maxOutputBytes = 4_096L,
            requiresApproval = false,
        )
        return AgentPermissionRequest(
            runId = AgentRunId("run-1"),
            permissionProfileId = profileId,
            invocation = AgentToolInvocation(
                invocationId = AgentInvocationId("invocation-1"),
                runId = AgentRunId("run-1"),
                stepId = AgentStepId("step-1"),
                toolId = descriptor.id,
                arguments = buildJsonObject {},
                workspaceId = workspaceId,
                requestedAtEpochMillis = 1L,
            ),
            descriptor = descriptor,
            targetSummary = "test target",
            requestedCapabilities = capabilities,
        )
    }
}
