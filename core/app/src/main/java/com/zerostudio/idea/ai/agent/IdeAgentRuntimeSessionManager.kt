package com.zerostudio.idea.ai.agent

import android.content.Context
import com.zerostudio.ai.agent.application.AgentApplicationDependencies
import com.zerostudio.ai.agent.application.AgentRuntimeComponent
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns Agent runtime components for explicit IDE interaction sessions.
 *
 * A session is created only after the host has assembled its authenticated model gateway and
 * complete initial tool set. Recovery runs after [IdeAgentRuntimeFactory] has registered the
 * IDE workspace/editor adapters and all host-provided tools. No runtime is started from
 * Application.onCreate().
 *
 * Call [closeSession] when the owning IDE interaction session ends, or [closeAll] when the
 * host is shutting down its Agent feature scope.
 */
class IdeAgentRuntimeSessionManager(
    context: Context,
    private val parentScope: kotlinx.coroutines.CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val registry = RuntimeSessionRegistry<AgentRuntimeComponent>()

    /**
     * Creates one runtime for [sessionId]. Duplicate IDs are rejected instead of silently
     * sharing a component configured with potentially different providers or permissions.
     *
     * All host tools must be supplied through [dependencies] before this call so recovery cannot
     * observe a partially registered tool registry.
     */
    suspend fun openSession(
        sessionId: String,
        dependencies: AgentApplicationDependencies,
        workspaceBindings: IdeAgentWorkspaceBindings = IdeAgentWorkspaceBindings(),
    ): AgentRuntimeComponent {
        require(sessionId.isNotBlank()) { "SESSION_ID_REQUIRED" }
        return registry.open(sessionId) {
            val component = IdeAgentRuntimeFactory.create(
                context = appContext,
                parentScope = parentScope,
                dependencies = dependencies,
                workspaceBindings = workspaceBindings,
            )
            try {
                component.recoverAfterToolRegistration()
                component
            } catch (failure: Throwable) {
                component.closeAndJoin()
                throw failure
            }
        }
    }

    /** Closes exactly one session. Returns false when the ID is not currently open. */
    suspend fun closeSession(sessionId: String): Boolean =
        registry.close(sessionId) { component -> component.closeAndJoin() }

    /** Closes every open runtime and permanently rejects further session creation. */
    suspend fun closeAll() = registry.closeAll { component -> component.closeAndJoin() }
}

/**
 * Serializes session creation and teardown. Kept generic so lifecycle semantics can be tested
 * without opening Android Room databases or constructing a real model gateway.
 */
internal class RuntimeSessionRegistry<T : AutoCloseable> {
    private val mutex = Mutex()
    private val sessions = linkedMapOf<String, T>()
    private var closed = false

    suspend fun open(sessionId: String, factory: suspend () -> T): T = mutex.withLock {
        check(!closed) { "Agent runtime session manager is closed" }
        check(sessionId !in sessions) { "Agent runtime session already exists: $sessionId" }
        val created = factory()
        sessions[sessionId] = created
        created
    }

    suspend fun close(
        sessionId: String,
        closeSession: suspend (T) -> Unit = { session -> session.close() },
    ): Boolean = mutex.withLock {
        val session = sessions.remove(sessionId) ?: return@withLock false
        closeSession(session)
        true
    }

    suspend fun closeAll(
        closeSession: suspend (T) -> Unit = { session -> session.close() },
    ) = mutex.withLock {
        if (closed) return@withLock
        closed = true
        val active = sessions.values.toList().asReversed()
        sessions.clear()
        var closeFailure: Throwable? = null
        active.forEach { session ->
            try {
                closeSession(session)
            } catch (failure: Throwable) {
                if (closeFailure == null) closeFailure = failure
                else closeFailure!!.addSuppressed(failure)
            }
        }
        closeFailure?.let { throw it }
    }
}
