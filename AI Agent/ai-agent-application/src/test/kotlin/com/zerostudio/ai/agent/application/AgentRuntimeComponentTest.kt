package com.zerostudio.ai.agent.application

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.zerostudio.ai.chat.runtime.ChatModelEvent
import com.zerostudio.ai.chat.runtime.ChatModelGateway
import com.zerostudio.ai.agent.runtime.InMemoryAgentPermissionAuditSink
import com.zerostudio.ai.agent.runtime.InMemoryAgentPermissionProfileStore
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AgentRuntimeComponentTest {
    @Test
    fun startupRecoveryRunsAfterComponentCreationAndCloseIsIdempotent() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val component = AgentRuntimeComponent.create(
            context = context,
            parentScope = parentScope,
            dependencies = AgentApplicationDependencies(
                gateway = ChatModelGateway { flowOf(ChatModelEvent.Completed()) },
                permissionProfiles = InMemoryAgentPermissionProfileStore(),
                permissionAudit = InMemoryAgentPermissionAuditSink(),
            ),
            runDatabaseName = "agent-application-test-runs.db",
            recoveryDatabaseName = "agent-application-test-recovery.db",
        )

        assertTrue(component.recoverAfterToolRegistration().isEmpty())
        component.close()
        component.close()
        parentScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }
}
