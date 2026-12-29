package com.zerostudio.idea.terminal.runtime.client

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import kotlinx.coroutines.flow.Flow

/**
 * Implements the public RuntimeCommandExecutor contract over TerminalRuntimeClient
 * Messenger IPC. It never owns a process, PTY descriptor or Rootfs lease.
 */
class IpcRuntimeCommandExecutor(
    private val client: TerminalRuntimeClient,
) : RuntimeCommandExecutor {
    override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
        val commandId = RuntimeCommandId(client.executeCommand(request))
        return IpcCommandHandle(commandId)
    }

    override suspend fun cancel(commandId: RuntimeCommandId) {
        client.cancelCommand(commandId.value)
    }

    override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> =
        client.observeCommandOutput(commandId)

    override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> =
        client.observeCommandResult(commandId)

    private inner class IpcCommandHandle(
        override val commandId: RuntimeCommandId,
    ) : RuntimeCommandHandle {
        override val output: Flow<RuntimeOutputEvent> = observeOutput(commandId)
        override val result: Flow<RuntimeCommandResult> = observeResult(commandId)

        override suspend fun cancel() {
            this@IpcRuntimeCommandExecutor.cancel(commandId)
        }
    }
}
