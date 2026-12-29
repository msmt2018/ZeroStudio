package com.zerostudio.idea.ai.agent

import android.content.Context
import com.zerostudio.ai.agent.application.AgentApplicationDependencies
import com.zerostudio.ai.agent.application.AgentRuntimeComponent
import kotlinx.coroutines.sync.Mutex
import java.security.MessageDigest
import kotlinx.coroutines.sync.withLock

/**
 * Owns isolated Agent runtime components for explicit IDE interaction sessions.
 *
 * Each session receives deterministic, session-scoped Room database names. This prevents
 * independent tool registries from recovering each other's runs and avoids opening multiple
 * Room instances against the same database files.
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
                runDatabaseName = agentSessionDatabaseName(DEFAULT_RUN_DATABASE, sessionId),
                recoveryDatabaseName = agentSessionDatabaseName(DEFAULT_RECOVERY_DATABASE, sessionId),
                permissionDatabaseName = agentSessionDatabaseName(DEFAULT_PERMISSION_DATABASE, sessionId),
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
    private companion object {
        const val DEFAULT_RUN_DATABASE = "zerostudio-agent-runs.db"
        const val DEFAULT_RECOVERY_DATABASE = "zerostudio-agent-recovery.db"
        const val DEFAULT_PERMISSION_DATABASE = "zerostudio-agent-permissions.db"
    }
}

/** Stable, path-safe database filename scoped to one IDE session identity. */
internal fun agentSessionDatabaseName(baseName: String, sessionId: String): String {
    require(baseName.isNotBlank() && sessionId.isNotBlank())
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(sessionId.toByteArray(Charsets.UTF_8))
        .take(12)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    val stem = baseName.removeSuffix(".db")
    return "$stem-$digest.db"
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
