package com.zerostudio.idea.terminal.runtime.emulator

import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import com.zerostudio.idea.terminal.terminal.TerminalSession
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class AttachedRuntimeTerminalSession(
    val sessionId: String,
    val processId: Int,
    val processGroupId: Int,
    val terminalSession: TerminalSession,
    private val detachAction: () -> Unit,
    private val terminateAction: () -> Unit,
) : Closeable {
    /** Detaches UI streams without killing the service-owned Linux process. */
    fun detach() = detachAction()

    /** Terminates the service-owned Linux process and cleans up streams. */
    fun terminate() = terminateAction()

    override fun close() = detach()
}

/**
 * Bridges :terminal:runtime's isolated IPC client ([TerminalRuntimeClient]) to
 * :terminal:emulator's [TerminalSession.initializeExternalEmulator].
 *
 * Allows any host using :terminal:view (full TerminalActivity or embedded mini-PTY)
 * to switch from legacy MkSession/SessionService without modifying :terminal:emulator.
 */
class RuntimeExternalTerminalSessionAdapter(
    private val client: TerminalRuntimeClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Starts a new runtime-owned Linux session and returns an already-initialized [TerminalSession]. */
    suspend fun startAndAttach(
        request: TerminalSessionStartRequest,
        sessionClient: TerminalSessionClient,
        transcriptRows: Int = DEFAULT_TRANSCRIPT_ROWS,
        cellWidthPixels: Int = 0,
        cellHeightPixels: Int = 0,
    ): AttachedRuntimeTerminalSession {
        val started = client.startSession(request)
        return try {
            attachToRunningSession(
                sessionId = started.sessionId,
                processId = started.processId,
                processGroupId = started.processGroupId,
                columns = request.columns,
                rows = request.rows,
                cellWidthPixels = cellWidthPixels,
                cellHeightPixels = cellHeightPixels,
                transcriptRows = transcriptRows,
                sessionClient = sessionClient,
                lastOutputSequence = 0L,
            )
        } catch (error: Throwable) {
            runCatching { client.stopSession(started.sessionId) }
            runCatching { client.releaseSessionEvents(started.sessionId) }
            throw error
        }
    }

    /** Reattaches to an already-running runtime session (e.g., after Activity recreation). */
    suspend fun attachToRunningSession(
        sessionId: String,
        processId: Int,
        processGroupId: Int = processId,
        columns: Int = 80,
        rows: Int = 24,
        cellWidthPixels: Int = 0,
        cellHeightPixels: Int = 0,
        transcriptRows: Int = DEFAULT_TRANSCRIPT_ROWS,
        sessionClient: TerminalSessionClient,
        lastOutputSequence: Long = 0L,
    ): AttachedRuntimeTerminalSession {
        require(sessionId.isNotBlank())
        require(processId > 0)
        require(columns in 2..500 && rows in 2..300)

        val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        val pipedOut = PipedOutputStream()
        val pipedIn = PipedInputStream(pipedOut, PTY_PIPE_BUFFER_BYTES)
        val closed = AtomicBoolean(false)
        val resizeRequests = Channel<ResizeCommand>(capacity = Channel.CONFLATED)
        var outputPumpJob: Job? = null

        val ipcOut = object : OutputStream() {
            override fun write(b: Int) {
                write(byteArrayOf(b.toByte()), 0, 1)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (closed.get()) throw IOException("External terminal session is closed")
                if (len <= 0) return
                var offset = off
                val end = off + len
                while (offset < end) {
                    if (closed.get()) throw IOException("External terminal session is closed")
                    val chunkSize = minOf(RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES, end - offset)
                    val chunk = b.copyOfRange(offset, offset + chunkSize)
                    try {
                        runBlocking { client.writeInput(sessionId, chunk) }
                    } catch (error: Throwable) {
                        throw IOException("Failed to forward input to terminal runtime", error)
                    }
                    offset += chunkSize
                }
            }

            override fun close() {
                closed.set(true)
            }
        }

        val session = TerminalSession(
            /* shellPath = */ "/system/bin/true",
            /* cwd = */ "/",
            /* args = */ emptyArray(),
            /* env = */ emptyArray(),
            /* transcriptRows = */ transcriptRows,
            /* client = */ sessionClient,
        )

        lateinit var control: TerminalSession.ExternalPtyControl
        fun cleanupLocal(stopRemoteSession: Boolean) {
            if (!closed.compareAndSet(false, true)) return
            resizeRequests.close()
            outputPumpJob?.cancel()
            runCatching { pipedOut.close() }
            runCatching { pipedIn.close() }
            scope.launch {
                try {
                    if (stopRemoteSession) {
                        runCatching { client.stopSession(sessionId) }
                        runCatching { client.releaseSessionEvents(sessionId) }
                    } else {
                        runCatching { client.unsubscribe(sessionId) }
                    }
                } finally {
                    scope.cancel()
                }
            }
        }

        control = object : TerminalSession.ExternalPtyControl {
            override fun resize(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
                if (closed.get()) return
                if (rows in 2..300 && columns in 2..500) {
                    resizeRequests.trySend(
                        ResizeCommand(
                            rows = rows,
                            columns = columns,
                            cellWidthPixels = cellWidthPixels.coerceAtLeast(0),
                            cellHeightPixels = cellHeightPixels.coerceAtLeast(0),
                        ),
                    )
                }
            }

            override fun terminate() {
                cleanupLocal(stopRemoteSession = true)
            }
        }

        // Must run BEFORE TerminalView.attachSession(session) triggers updateSize().
        session.initializeExternalEmulator(
            columns,
            rows,
            cellWidthPixels,
            cellHeightPixels,
            processId,
            pipedIn,
            ipcOut,
            control,
        )

        scope.launch {
            for (cmd in resizeRequests) {
                runCatching {
                    client.resize(
                        sessionId = sessionId,
                        rows = cmd.rows,
                        columns = cmd.columns,
                        cellWidthPixels = cmd.cellWidthPixels,
                        cellHeightPixels = cmd.cellHeightPixels,
                    )
                }
            }
        }

        outputPumpJob = scope.launch {
            var exitNotified = false
            try {
                client.subscribe(sessionId, lastOutputSequence)
                client.observeSessionEvents(sessionId).collect { event ->
                    if (closed.get()) return@collect
                    when (event) {
                        is TerminalRuntimeEvent.Output -> {
                            pipedOut.write(event.bytes)
                            pipedOut.flush()
                        }
                        is TerminalRuntimeEvent.OutputGap -> {
                            val notice = "\r\n[ZeroStudio: skipped output before seq ${event.firstAvailableSequence}]\r\n"
                                .toByteArray(Charsets.UTF_8)
                            pipedOut.write(notice)
                            pipedOut.flush()
                        }
                        is TerminalRuntimeEvent.Exited -> {
                            exitNotified = true
                            runCatching { pipedOut.close() }
                            session.finishExternalSession(event.exitCode)
                            return@collect
                        }
                        is TerminalRuntimeEvent.StateChanged -> {
                            val snap = event.snapshot
                            if (!exitNotified && snap.phase in setOf(
                                    TerminalSessionPhase.TERMINATED,
                                    TerminalSessionPhase.FAILED,
                                    TerminalSessionPhase.ORPHANED,
                                )
                            ) {
                                exitNotified = true
                                runCatching { pipedOut.close() }
                                session.finishExternalSession(snap.exitCode ?: -1)
                            }
                        }
                        is TerminalRuntimeEvent.Disconnected -> Unit
                        is TerminalRuntimeEvent.CommandOutput -> Unit
                        is TerminalRuntimeEvent.CommandCompleted -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Closing pipedOut ensures TermSessionExternalInputReader hits clean EOF.
            } finally {
                runCatching { pipedOut.close() }
                if (!exitNotified && !closed.get()) {
                    runCatching { session.finishExternalSession(-1) }
                }
            }
        }

        return AttachedRuntimeTerminalSession(
            sessionId = sessionId,
            processId = processId,
            processGroupId = processGroupId,
            terminalSession = session,
            detachAction = { cleanupLocal(stopRemoteSession = false) },
            terminateAction = { cleanupLocal(stopRemoteSession = true) },
        )
    }

    private data class ResizeCommand(
        val rows: Int,
        val columns: Int,
        val cellWidthPixels: Int,
        val cellHeightPixels: Int,
    )

    private companion object {
        const val DEFAULT_TRANSCRIPT_ROWS = 2_000
        const val PTY_PIPE_BUFFER_BYTES = 64 * 1024
    }
}