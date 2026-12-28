package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import kotlinx.coroutines.flow.Flow

/**
 * Process lease created and owned by RuntimeSessionSupervisor.
 * Implementations retain the Rootfs lease until process-group death, backend
 * cleanup and descriptor teardown are all confirmed.
 */
interface RuntimeCommandProcessLease {
    val commandId: RuntimeCommandId
    val output: Flow<RuntimeCommandProcessOutput>
    suspend fun writeStdin(bytes: ByteArray)
    suspend fun closeStdin()
    suspend fun awaitExit(): Int
    suspend fun terminate(graceful: Boolean)
    suspend fun close()
}

data class RuntimeCommandProcessOutput(
    val stream: RuntimeOutputStream?,
    val bytes: ByteArray,
    val errorMessage: String? = null,
)

/** The supervisor is the sole process and Rootfs lifecycle owner. */
interface RuntimeCommandExecutionCoordinator {
    suspend fun start(commandId: RuntimeCommandId, request: RuntimeCommandRequest): RuntimeCommandProcessLease
    suspend fun cancel(commandId: RuntimeCommandId)
}
