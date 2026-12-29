package com.zerostudio.idea.utils.executioncommand

import android.content.Context
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.shell.RuntimeShellRequest
import com.zerostudio.idea.terminal.runtime.shell.RuntimeShellSession
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lifecycle owner for interactive shells backed exclusively by Terminal Runtime.
 *
 * The runner does not create PTYs, mount Rootfs filesystems, or own guest
 * processes. Those resources remain inside TerminalSessionService. Callers
 * receive a RuntimeShellSession and consume its sequenced Runtime events.
 */
class RuntimeInteractiveTerminalRunner(
    context: Context,
) : Closeable {
    private val runtimeClient = TerminalRuntimeClient(context.applicationContext)
    private val shellProvider = runtimeClient.shells
    private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val closeRequested = AtomicBoolean(false)
    private val sessions = ConcurrentHashMap<String, RuntimeShellSession>()
    private var closed = false

    val activeSessionIds: Set<String>
        get() = sessions.keys.toSet()

    suspend fun launchTerminalCommand(request: RuntimeShellRequest): RuntimeShellSession =
        lifecycleMutex.withLock {
            check(!closeRequested.get()) { "RuntimeInteractiveTerminalRunner is closed" }
            check(!sessions.containsKey(request.sessionId)) {
                "Runtime shell session already registered: ${request.sessionId}"
            }

            val session = shellProvider.open(request)
            if (closeRequested.get()) {
                runCatching { session.stop() }
                throw IllegalStateException("RuntimeInteractiveTerminalRunner closed during shell startup")
            }

            val previous = sessions.putIfAbsent(session.sessionId, session)
            if (previous != null) {
                runCatching { session.stop() }
                throw IllegalStateException("Runtime shell session already registered: ${session.sessionId}")
            }
            session
        }

    suspend fun stopSession(sessionId: String): Boolean = lifecycleMutex.withLock {
        val session = sessions.remove(sessionId) ?: return@withLock false
        session.stop()
        true
    }

    /**
     * Suspends until every tracked Runtime shell has stopped and the IPC client
     * has released its service binding. Safe to call repeatedly.
     */
    suspend fun closeAndJoin() {
        closeRequested.set(true)
        try {
            lifecycleMutex.withLock {
                if (closed) return@withLock
                closed = true
                val active = sessions.values.toList()
                sessions.clear()
                var firstFailure: Throwable? = null
                active.forEach { session ->
                    try {
                        session.stop()
                    } catch (failure: Throwable) {
                        if (firstFailure == null) firstFailure = failure
                        else firstFailure?.addSuppressed(failure)
                    }
                }
                runtimeClient.close()
                firstFailure?.let { throw it }
            }
        } finally {
            closeScope.cancel()
        }
    }

    /**
     * Closeable cannot suspend. The suspend [closeAndJoin] API is available
     * when the caller must wait for process and service teardown to complete.
     */
    override fun close() {
        if (!closeRequested.compareAndSet(false, true)) return
        closeScope.launch {
            try {
                lifecycleMutex.withLock {
                    if (closed) return@withLock
                    closed = true
                    val active = sessions.values.toList()
                    sessions.clear()
                    active.forEach { session -> runCatching { session.stop() } }
                    runtimeClient.close()
                }
            } finally {
                closeScope.cancel()
            }
        }
    }
}
