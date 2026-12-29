package com.zerostudio.ai.agent.storage.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zerostudio.ai.agent.api.AgentPermissionDecision
import com.zerostudio.ai.agent.api.AgentToolRisk
import com.zerostudio.ai.agent.runtime.AgentPermissionAuditRecord
import com.zerostudio.ai.agent.runtime.AgentPermissionProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomAgentPermissionStorageTest {
    @Test
    fun profilesAndAuditRecordsSurviveStorageReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "agent-permission-storage-test.db"
        context.deleteDatabase(databaseName)

        val profile = AgentPermissionProfile(
            id = "workspace-read-only",
            allowedCapabilities = setOf("workspace.read", "editor.read"),
            deniedCapabilities = setOf("workspace.write"),
            allowedWorkspaceIds = setOf("/workspace/project"),
        )
        val record = AgentPermissionAuditRecord(
            runId = "run-permission-test",
            invocationId = "invocation-permission-test",
            toolId = "workspace.list",
            workspaceId = "/workspace/project",
            requestedCapabilities = setOf("workspace.read"),
            risk = AgentToolRisk.READ_ONLY,
            decision = AgentPermissionDecision.ALLOW,
            reasonCode = "ALLOWED",
            occurredAtEpochMillis = 1234L,
            invocationDigest = "a".repeat(64),
        )

        try {
            AgentPermissionStorage.open(context, databaseName).use { storage ->
                storage.profiles.put(profile)
                assertEquals(profile, storage.profiles.find(profile.id))
                assertEquals(listOf(profile), storage.profiles.all())

                storage.audit.record(record)
                assertEquals(listOf(record), storage.auditRepository.recent())
                assertEquals(listOf(record), storage.auditRepository.forRun(record.runId))
            }

            AgentPermissionStorage.open(context, databaseName).use { reopened ->
                assertEquals(profile, reopened.profiles.find(profile.id))
                assertEquals(listOf(record), reopened.auditRepository.recent())
                assertNotNull(reopened.profiles.find(profile.id))
                assertTrue(reopened.profiles.remove(profile.id))
                assertFalse(reopened.profiles.remove(profile.id))
                assertEquals(null, reopened.profiles.find(profile.id))
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }
}
