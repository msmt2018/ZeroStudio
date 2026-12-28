package com.zerostudio.ai.agent.runtime

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Idempotent startup gate for crash recovery.
 *
 * The application composition root must call [recoverAfterToolRegistration] only after all
 * persisted tool adapters have been registered. This ordering ensures descriptor-version
 * validation sees the complete registry and prevents a transient empty registry from blocking
 * otherwise recoverable runs.
 *
 * The callback is intentionally injected instead of depending on a concrete runtime. The
 * application can bind it to `runtime::recoverUnfinishedRuns` while retaining ownership of the
 * runtime, tool registry, and startup ordering.
 */
class AgentRuntimeRecoveryStartup(
    private val recover: suspend () -> List<AgentRunRecoveryCoordinatorResult>,
) : AutoCloseable {
    private val mutex = Mutex()
    private val closed = AtomicBoolean(false)
    private var completedResult: List<AgentRunRecoveryCoordinatorResult>? = null

    /**
     * Runs recovery once. Concurrent callers share the first completed result.
     *
     * If recovery throws, the failure is propagated and a later call may retry. Per-run
     * BLOCKED/LEASE_NOT_ACQUIRED results are normal completed results and are cached.
     */
    suspend fun recoverAfterToolRegistration(): List<AgentRunRecoveryCoordinatorResult> {
        check(!closed.get()) { "Agent recovery startup gate is closed" }
        return mutex.withLock {
            check(!closed.get()) { "Agent recovery startup gate is closed" }
            completedResult?.let { return@withLock it }
            recover().toList().also { completedResult = it }
        }
    }

    override fun close() {
        closed.set(true)
    }
}
