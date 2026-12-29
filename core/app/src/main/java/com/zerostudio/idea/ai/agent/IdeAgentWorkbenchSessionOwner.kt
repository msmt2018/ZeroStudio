package com.zerostudio.idea.ai.agent

import com.zerostudio.ai.agent.application.AgentApplicationDependencies
import com.zerostudio.ai.agent.application.AgentRuntimeComponent
import com.zerostudio.ai.agent.ui.IdeAgentRunRequestFactory
import com.zerostudio.ai.agent.ui.IdeAgentWorkbenchViewModelFactory
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Feature-scoped owner for one IDE Agent Workbench runtime session.
 *
 * Provider gateway and host adapters are supplied by the caller. Opening a session registers
 * IDE workspace/editor tools and performs recovery through IdeAgentRuntimeSessionManager.
 * Closing the owner closes the matching runtime component; the Application manager itself stays
 * alive for other feature sessions.
 */
class IdeAgentWorkbenchSessionOwner(
    private val sessionManager: IdeAgentRuntimeSessionManager,
    private val sessionId: String,
    private val dependencies: AgentApplicationDependencies,
    private val workspaceBindings: IdeAgentWorkspaceBindings = IdeAgentWorkspaceBindings(),
) {
    private val mutex = Mutex()
    private var component: AgentRuntimeComponent? = null

    suspend fun open(): AgentRuntimeComponent = mutex.withLock {
        component ?: sessionManager.openSession(
            sessionId = sessionId,
            dependencies = dependencies,
            workspaceBindings = workspaceBindings,
        ).also { component = it }
    }

    /**
     * Creates the ViewModel factory after [open] has completed. The resulting ViewModel borrows
     * this owner's runtime and must not outlive the owning session.
     */
    suspend fun viewModelFactory(
        requestFactory: IdeAgentRunRequestFactory,
    ): IdeAgentWorkbenchViewModelFactory = mutex.withLock {
        val active = checkNotNull(component) {
            "Open the Agent Workbench session before creating its ViewModel factory"
        }
        IdeAgentWorkbenchViewModelFactory(
            runtime = active.runtime,
            requestFactory = requestFactory,
        )
    }

    suspend fun close(): Boolean = mutex.withLock {
        if (component == null) return@withLock false
        component = null
        sessionManager.closeSession(sessionId)
    }

    suspend fun isOpen(): Boolean = mutex.withLock { component != null }
}
