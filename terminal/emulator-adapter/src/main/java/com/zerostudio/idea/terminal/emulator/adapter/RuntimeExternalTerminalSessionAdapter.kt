package com.zerostudio.idea.terminal.emulator.adapter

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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A local emulator facade for a PTY that remains owned by Terminal Runtime.
 * It owns only bounded stream adapters and emulator state; it never owns a
 * Linux process, native PTY descriptor, Rootfs lease or backend resource.
 */
class AttachedRuntimeTerminalSession internal constructor(
    val sessionId: String,
    val processId: Int,
    val processGroupId: Int,
    val terminalSession: TerminalSession,
    private val detachAction: () -> Unit,
    private val detachAndJoinAction: suspend () -> Unit,
    private val terminateAction: suspend () -> Unit,
) : Closeable {
    fun detach() = detachAction()
    suspend fun detachAndJoin() = detachAndJoinAction()
    suspend fun terminateAndJoin() = terminateAction()
    override fun close() = detach()
}

/**
 * Connects Runtime IPC to TerminalSession.initializeExternalEmulator().
 *
 * TerminalSession's input writer thread writes into a bounded queue. A
 * dedicated IO coroutine forwards chunks to Binder, so no emulator/UI thread
 * performs a blocking IPC call. Output is delivered through a bounded pipe;
 * backpressure propagates to the Runtime event stream instead of growing an
 * unbounded byte buffer.
 */
class RuntimeExternalTerminalSessionAdapter(
    private val client: TerminalRuntimeClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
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
        } catch (failure: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { client.stopSession(started.sessionId) }
                runCatching { client.releaseSessionEvents(started.sessionId) }
            }
            throw failure
        }
    }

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
        require(lastOutputSequence >= 0L)

        val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        val outputWriter = PipedOutputStream()
        val outputReader = PipedInputStream(outputWriter, PTY_PIPE_BUFFER_BYTES)
        val closed = AtomicBoolean(false)
        val pendingInputBytes = AtomicLong(0L)
        val inputQueue = Channel<ByteArray>(INPUT_QUEUE_CAPACITY)
        val resizeQueue = Channel<ResizeCommand>(Channel.CONFLATED)
        var inputJob: Job? = null
        var outputJob: Job? = null
        val cleanupMutex = Mutex()
        var localClosed = false
        var remoteStopped = false

        val terminalSession = TerminalSession(
            "/system/bin/true",
            "/",
            emptyArray(),
            emptyArray(),
            transcriptRows,
            sessionClient,
        )

        fun closePipes() {
            runCatching { outputWriter.close() }
            runCatching { outputReader.close() }
        }

        suspend fun cleanup(stopRemote: Boolean) {
            cleanupMutex.withLock {
                if (!localClosed) {
                    closed.set(true)
                    inputQueue.close()
                    resizeQueue.close()
                    closePipes()
                    inputJob?.cancelAndJoin()
                    outputJob?.cancelAndJoin()
                    while (true) {
                        val chunk = inputQueue.tryReceive().getOrNull() ?: break
                        pendingInputBytes.addAndGet(-chunk.size.toLong())
                    }
                    runCatching { client.unsubscribe(sessionId) }
                    localClosed = true
                }
                if (stopRemote && !remoteStopped) {
                    runCatching { client.stopSession(sessionId) }
                    remoteStopped = true
                }
                runCatching { client.releaseSessionEvents(sessionId) }
                scope.cancel()
            }
        }

        val inputStream = object : OutputStream() {
            override fun write(value: Int) {
                write(byteArrayOf(value.toByte()), 0, 1)
            }

            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (closed.get()) throw IOException("Runtime terminal adapter is closed")
                if (offset < 0 || length < 0 || length > bytes.size - offset) {
                    throw IndexOutOfBoundsException("Invalid terminal input buffer range")
                }
                if (length == 0) return

                val newPending = pendingInputBytes.addAndGet(length.toLong())
                if (newPending > MAX_PENDING_INPUT_BYTES) {
                    pendingInputBytes.addAndGet(-length.toLong())
                    throw IOException("Terminal input queue exceeded its byte limit")
                }

                var cursor = offset
                val end = offset + length
                while (cursor < end) {
                    val chunkSize = minOf(RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES, end - cursor)
                    val chunk = bytes.copyOfRange(cursor, cursor + chunkSize)
                    if (inputQueue.trySend(chunk).isFailure) {
                        pendingInputBytes.addAndGet(-(end - cursor).toLong())
                        throw IOException("Terminal input queue is full")
                    }
                    cursor += chunkSize
                }
            }

            override fun close() {
                inputQueue.close()
            }
        }

        val control = object : TerminalSession.ExternalPtyControl {
            override fun resize(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
                if (closed.get() || columns !in 2..500 || rows !in 2..300) return
                resizeQueue.trySend(
                    ResizeCommand(
                        rows = rows,
                        columns = columns,
                        cellWidthPixels = cellWidthPixels.coerceAtLeast(0),
                        cellHeightPixels = cellHeightPixels.coerceAtLeast(0),
                    ),
                )
            }

            override fun terminate() {
                scope.launch { cleanup(stopRemote = true) }
            }
        }

        // External initialization must precede TerminalView.attachSession(),
        // because attaching the session immediately requests a PTY resize.
        try {
            terminalSession.initializeExternalEmulator(
                columns,
                rows,
                cellWidthPixels,
                cellHeightPixels,
                processId,
                outputReader,
                inputStream,
                control,
            )
        } catch (failure: Throwable) {
            closePipes()
            scope.cancel()
            throw failure
        }

        inputJob = scope.launch {
            try {
                for (chunk in inputQueue) {
                    try {
                        client.writeInput(sessionId, chunk)
                    } finally {
                        pendingInputBytes.addAndGet(-chunk.size.toLong())
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (!closed.get()) {
                    runCatching { terminalSession.finishExternalSession(125) }
                    scope.launch { cleanup(stopRemote = true) }
                }
            }
        }

        scope.launch {
            for (resize in resizeQueue) {
                if (closed.get()) break
                runCatching {
                    client.resize(
                        sessionId = sessionId,
                        rows = resize.rows,
                        columns = resize.columns,
                        cellWidthPixels = resize.cellWidthPixels,
                        cellHeightPixels = resize.cellHeightPixels,
                    )
                }
            }
        }

        outputJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var exitDelivered = false
            try {
                client.observeSessionEvents(sessionId).collect { event ->
                    if (closed.get()) return@collect
                    when (event) {
                        is TerminalRuntimeEvent.Output -> {
                            outputWriter.write(event.bytes)
                            outputWriter.flush()
                        }
                        is TerminalRuntimeEvent.OutputGap -> {
                            val marker = "\r\n[ZeroStudio terminal output gap; next sequence ${event.firstAvailableSequence}]\r\n"
                            outputWriter.write(marker.toByteArray(Charsets.UTF_8))
                            outputWriter.flush()
                        }
                        is TerminalRuntimeEvent.Exited -> {
                            exitDelivered = true
                            runCatching { outputWriter.close() }
                            terminalSession.finishExternalSession(event.exitCode)
                            scope.launch { cleanup(stopRemote = false) }
                            return@collect
                        }
                        is TerminalRuntimeEvent.StateChanged -> {
                            val phase = event.snapshot.phase
                            if (!exitDelivered && phase in TERMINAL_PHASES) {
                                exitDelivered = true
                                runCatching { outputWriter.close() }
                                terminalSession.finishExternalSession(event.snapshot.exitCode ?: -1)
                                scope.launch { cleanup(stopRemote = false) }
                                return@collect
                            }
                        }
                        is TerminalRuntimeEvent.Disconnected -> {
                            exitDelivered = true
                            runCatching { outputWriter.close() }
                            terminalSession.finishExternalSession(125)
                            scope.launch { cleanup(stopRemote = true) }
                            return@collect
                        }
                        is TerminalRuntimeEvent.CommandOutput,
                        is TerminalRuntimeEvent.CommandCompleted -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (!closed.get()) {
                    runCatching { terminalSession.finishExternalSession(125) }
                    scope.launch { cleanup(stopRemote = true) }
                }
            } finally {
                runCatching { outputWriter.close() }
                if (!exitDelivered && !closed.get()) {
                    runCatching { terminalSession.finishExternalSession(-1) }
                    scope.launch { cleanup(stopRemote = true) }
                }
            }
        }

        try {
            client.subscribe(sessionId, lastOutputSequence)
        } catch (failure: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable) {
                cleanup(stopRemote = false)
            }
            throw failure
        }

        return AttachedRuntimeTerminalSession(
            sessionId = sessionId,
            processId = processId,
            processGroupId = processGroupId,
            terminalSession = terminalSession,
            detachAction = {
                scope.launch { cleanup(stopRemote = false) }
            },
            detachAndJoinAction = { cleanup(stopRemote = false) },
            terminateAction = { cleanup(stopRemote = true) },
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
        const val INPUT_QUEUE_CAPACITY = 64
        const val MAX_PENDING_INPUT_BYTES = 1024L * 1024L
        val TERMINAL_PHASES = setOf(
            TerminalSessionPhase.TERMINATED,
            TerminalSessionPhase.FAILED,
            TerminalSessionPhase.ORPHANED,
        )
    }
}
