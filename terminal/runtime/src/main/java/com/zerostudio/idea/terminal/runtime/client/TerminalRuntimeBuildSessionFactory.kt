package com.zerostudio.idea.terminal.runtime.client

import android.content.Context
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildEvent
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSnapshot
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildTask
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Creates build sessions whose Runtime client lifetime is owned by the returned session.
 * This factory is safe to use from WorkManager workers and does not depend on terminal UI.
 */
class TerminalRuntimeBuildSessionFactory(context: Context) {
    private val appContext = context.applicationContext

    fun create(rootfsId: String): RuntimeBuildSession {
        require(rootfsId.isNotBlank()) { "Rootfs ID must not be blank" }
        val client = TerminalRuntimeClient(appContext)
        return try {
            OwnedRuntimeBuildSession(
                delegate = client.createBuildSession(RootfsId(rootfsId)),
                runtimeClient = client,
            )
        } catch (failure: Throwable) {
            client.close()
            throw failure
        }
    }
}

private class OwnedRuntimeBuildSession(
    private val delegate: RuntimeBuildSession,
    private val runtimeClient: TerminalRuntimeClient,
) : RuntimeBuildSession {
    override val snapshot: StateFlow<RuntimeBuildSnapshot> = delegate.snapshot
    override val events: Flow<RuntimeBuildEvent> = delegate.events

    override suspend fun run(tasks: List<RuntimeBuildTask>): RuntimeBuildSnapshot =
        delegate.run(tasks)

    override suspend fun cancel() = delegate.cancel()

    override fun close() {
        try {
            delegate.close()
        } finally {
            runtimeClient.close()
        }
    }
}
