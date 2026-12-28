package com.zerostudio.idea.terminal.runtime.shell

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class RuntimeShellRequest(
    val rootfsId: RootfsId,
    val shellExecutable: String = "/bin/bash",
    val loginShell: Boolean = true,
    val workingDirectory: String = "/",
    val environment: Map<String, String> = emptyMap(),
    val rows: Int = 24,
    val columns: Int = 80,
    val backendId: String? = null,
    val rootAccessConfirmed: Boolean = false,
    val sessionId: String = UUID.randomUUID().toString(),
) {
    init {
        require(shellExecutable.startsWith("/") && '\u0000' !in shellExecutable)
        require(workingDirectory.startsWith("/") && '\u0000' !in workingDirectory)
        require(environment.size <= 256)
        require(environment.all { (key, value) ->
            key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value
        })
        require(rows in 2..1000 && columns in 2..1000)
        require(sessionId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(backendId == null || backendId in setOf("proot", "proroot", "chroot"))
    }

    internal fun guestCommand(): List<String> =
        listOf(shellExecutable) + if (loginShell) listOf("-l") else emptyList()
}

interface RuntimeShellSession : Closeable {
    val sessionId: String
    val startResult: TerminalSessionStartResult
    val events: Flow<TerminalRuntimeEvent>
    suspend fun write(bytes: ByteArray)
    suspend fun resize(rows: Int, columns: Int, cellWidthPixels: Int = 0, cellHeightPixels: Int = 0)
    suspend fun signal(signal: Int)
    suspend fun stop()
}

interface RuntimeShellTransport {
    suspend fun start(request: TerminalSessionStartRequest): TerminalSessionStartResult
    suspend fun subscribe(sessionId: String)
    fun observe(sessionId: String): Flow<TerminalRuntimeEvent>
    suspend fun write(sessionId: String, bytes: ByteArray)
    suspend fun resize(sessionId: String, rows: Int, columns: Int, cellWidthPixels: Int, cellHeightPixels: Int)
    suspend fun signal(sessionId: String, signal: Int)
    suspend fun stop(sessionId: String)
    fun release(sessionId: String)
}

/**
 * A thin interactive-shell facade over the runtime's PTY session API.
 * It owns no PTY descriptor, process, backend instance or Rootfs lease.
 */
class RuntimeShellProvider(
    private val transport: RuntimeShellTransport,
    private val closeDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun open(request: RuntimeShellRequest): RuntimeShellSession {
        val start = try {
            transport.start(
                TerminalSessionStartRequest(
                    sessionId = request.sessionId,
                    rootfsId = request.rootfsId.value,
                    arguments = emptyList(),
                    environment = request.environment.map { (key, value) -> "$key=$value" },
                    workingDirectory = request.workingDirectory,
                    rows = request.rows,
                    columns = request.columns,
                    backendId = request.backendId,
                    rootAccessConfirmed = request.rootAccessConfirmed,
                    guestCommand = request.guestCommand(),
                ),
            )
        } catch (error: Throwable) {
            transport.release(request.sessionId)
            throw error
        }
        try {
            transport.subscribe(start.sessionId)
        } catch (error: Throwable) {
            runCatching { transport.stop(start.sessionId) }
            transport.release(start.sessionId)
            throw error
        }
        return RuntimeShellSessionImpl(start, transport, closeDispatcher)
    }
}

class TerminalRuntimeShellTransport(
    private val client: TerminalRuntimeClient,
) : RuntimeShellTransport {
    override suspend fun start(request: TerminalSessionStartRequest): TerminalSessionStartResult =
        client.startSession(request)

    override suspend fun subscribe(sessionId: String) {
        client.subscribe(sessionId, 0L)
    }

    override fun observe(sessionId: String): Flow<TerminalRuntimeEvent> =
        client.observeSessionEvents(sessionId)

    override suspend fun write(sessionId: String, bytes: ByteArray) =
        client.writeInput(sessionId, bytes)

    override suspend fun resize(
        sessionId: String,
        rows: Int,
        columns: Int,
        cellWidthPixels: Int,
        cellHeightPixels: Int,
    ) = client.resize(sessionId, rows, columns, cellWidthPixels, cellHeightPixels)

    override suspend fun signal(sessionId: String, signal: Int) =
        client.signal(sessionId, signal)

    override suspend fun stop(sessionId: String) = client.stopSession(sessionId)

    override fun release(sessionId: String) {
        client.releaseSessionEvents(sessionId)
    }
}

private class RuntimeShellSessionImpl(
    override val startResult: TerminalSessionStartResult,
    private val transport: RuntimeShellTransport,
    closeDispatcher: CoroutineDispatcher,
) : RuntimeShellSession {
    private val closed = AtomicBoolean(false)
    private val closeScope = CoroutineScope(SupervisorJob() + closeDispatcher)

    override val sessionId: String = startResult.sessionId
    override val events: Flow<TerminalRuntimeEvent> =
        transport.observe(sessionId).filter { event ->
            when (event) {
                is TerminalRuntimeEvent.StateChanged -> event.snapshot.sessionId == sessionId
                is TerminalRuntimeEvent.Output -> event.sessionId == sessionId
                is TerminalRuntimeEvent.OutputGap -> event.sessionId == sessionId
                is TerminalRuntimeEvent.Exited -> event.sessionId == sessionId
                else -> false
            }
        }

    override suspend fun write(bytes: ByteArray) {
        check(!closed.get()) { "Shell session is closed" }
        require(bytes.isNotEmpty())
        transport.write(sessionId, bytes)
    }

    override suspend fun resize(
        rows: Int,
        columns: Int,
        cellWidthPixels: Int,
        cellHeightPixels: Int,
    ) {
        check(!closed.get()) { "Shell session is closed" }
        require(rows in 2..1000 && columns in 2..1000)
        require(cellWidthPixels >= 0 && cellHeightPixels >= 0)
        transport.resize(sessionId, rows, columns, cellWidthPixels, cellHeightPixels)
    }

    override suspend fun signal(signal: Int) {
        check(!closed.get()) { "Shell session is closed" }
        require(signal in 1..64)
        transport.signal(sessionId, signal)
    }

    override suspend fun stop() {
        if (!closed.compareAndSet(false, true)) return
        try {
            transport.stop(sessionId)
        } finally {
            transport.release(sessionId)
            closeScope.cancel()
        }
    }

    /**
     * Closeable cannot suspend. Schedule the service-side stop on an owned
     * IO scope; callers needing completion confirmation should call [stop].
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closeScope.launch {
            try {
                transport.stop(sessionId)
            } finally {
                transport.release(sessionId)
                closeScope.cancel()
            }
        }
    }
}
