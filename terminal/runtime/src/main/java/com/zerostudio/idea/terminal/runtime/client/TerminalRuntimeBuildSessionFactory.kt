package com.zerostudio.idea.terminal.runtime.client

import android.content.Context
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSnapshot
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildTask
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildEvent
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow

/**
 * Creates a Runtime build session with an IPC client owned by that session.
 *
 * The factory is intended for background workers that do not share a
 * TerminalRuntimeClient with an interactive terminal view.
 */
class TerminalRuntimeBuildSessionFactory(context: Context) {
    private val applicationContext = context.applicationContext

    fun create(rootfsId: String): RuntimeBuildSession {
        require(rootfsId.isNotBlank()) { "Rootfs ID must not be blank" }
        val client = TerminalRuntimeClient(applicationContext)
        val delegate = client.createBuildSession(RootfsId(rootfsId))
        return OwnedRuntimeBuildSession(delegate, client)
    }

    private class OwnedRuntimeBuildSession(
        private val delegate: RuntimeBuildSession,
        private val client: TerminalRuntimeClient,
    ) : RuntimeBuildSession {
        private val closed = AtomicBoolean(false)
        private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        override val snapshot: StateFlow<RuntimeBuildSnapshot>
            get() = delegate.snapshot

        override val events: Flow<RuntimeBuildEvent>
            get() = delegate.events

        override suspend fun run(tasks: List<RuntimeBuildTask>): RuntimeBuildSnapshot =
            delegate.run(tasks)

        override suspend fun cancel() {
            delegate.cancel()
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            closeScope.launch {
                try {
                    runCatching { delegate.cancel() }
                } finally {
                    try {
                        delegate.close()
                    } finally {
                        client.close()
                        closeScope.cancel()
                    }
                }
            }
        }
    }
}
