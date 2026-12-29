package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies command-level quotas, per-Rootfs concurrency queuing and result semantics
 * over a process lease owned by RuntimeSessionSupervisor.
 */
class RuntimeCommandExecutorImpl(
    private val coordinator: RuntimeCommandExecutionCoordinator,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : RuntimeCommandExecutor, Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val active = ConcurrentHashMap<String, CommandRun>()
    private val completed = ConcurrentHashMap<String, RuntimeCommandResult>()
    private val completedOrder = ConcurrentLinkedQueue<String>()
    private val rootfsGates = ConcurrentHashMap<String, ConcurrencyGate>()
    private val closed = AtomicBoolean(false)
    private val starting = AtomicInteger(0)
    private val lifecycleLock = Any()

    override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
        val commandId = request.commandId ?: RuntimeCommandId.new()
        val limit = request.resourcePolicy.maxConcurrentProcesses
        val gate = rootfsGates.compute(request.rootfsId.value) { _, existing ->
            if (existing != null && existing.limit == limit) existing else ConcurrencyGate(limit)
        }!!
        gate.semaphore.acquire()
        synchronized(lifecycleLock) {
            if (closed.get()) {
                gate.semaphore.release()
                throw IllegalStateException("Runtime command executor is closed")
            }
            starting.incrementAndGet()
        }
        try {
            val process = try {
                coordinator.start(commandId, request)
            } catch (error: Throwable) {
                gate.semaphore.release()
                throw error
            }
            val run = CommandRun(commandId, request, process, gate)
            try {
                synchronized(lifecycleLock) {
                    check(!closed.get()) { "Runtime command executor is closed" }
                    check(active.putIfAbsent(commandId.value, run) == null) { "Duplicate runtime command id" }
                    run.job = scope.launch { supervise(run) }
                }
            } catch (error: Throwable) {
                runCatching { coordinator.cancel(commandId) }
                runCatching { process.terminate(false) }
                runCatching { process.close() }
                gate.semaphore.release()
                throw error
            }
            return run.handle
        } finally {
            starting.decrementAndGet()
        }
    }

    override suspend fun cancel(commandId: RuntimeCommandId) {
        val run = active[commandId.value] ?: return
        run.cancelRequested.set(true)
        runCatching { coordinator.cancel(commandId) }
        runCatching { run.process.terminate(graceful = true) }
    }

    override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> =
        active[commandId.value]?.output?.receiveAsFlow() ?: emptyFlow()

    override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> =
        active[commandId.value]?.result?.asSharedFlow()
            ?: completed[commandId.value]?.let(::flowOf)
            ?: emptyFlow()

    private suspend fun supervise(run: CommandRun) {
        val startedAt: Long = clock()
        var stdoutBytes = 0L
        var stderrBytes = 0L
        var sequence = 0L
        var truncated = false
        var terminalPhase = RuntimeExecutionPhase.FAILED
        var exitStatus: Int? = null
        var errorCode: String? = null
        var errorMessage: String? = null
        val quota = minOf(
            run.request.outputQuotaBytes ?: run.request.resourcePolicy.maxOutputBytes,
            run.request.resourcePolicy.maxOutputBytes,
        )
        val outputMutex = Mutex()
        val collector = scope.launch {
            run.process.output.collect { frame ->
                outputMutex.withLock {
                    if (frame.errorMessage != null) {
                        errorCode = "COMMAND_PIPE_IO_ERROR"
                        errorMessage = frame.errorMessage
                        run.cancelRequested.set(true)
                        runCatching { run.process.terminate(false) }
                        return@withLock
                    }
                    val stream = frame.stream ?: error("Command output frame has no stream")
                    check(stream != RuntimeOutputStream.PTY) { "Pipe process cannot emit PTY output" }
                    val remaining = (quota - stdoutBytes - stderrBytes).coerceAtLeast(0L)
                    val accepted = minOf(frame.bytes.size.toLong(), remaining).toInt()
                    if (accepted > 0) {
                        val bytes = frame.bytes.copyOf(accepted)
                        if (stream == RuntimeOutputStream.STDOUT) stdoutBytes += accepted else stderrBytes += accepted
                        run.output.send(RuntimeOutputEvent(run.commandId, sequence++, stream, bytes, clock()))
                    }
                    if (accepted < frame.bytes.size) {
                        truncated = true
                        errorCode = "COMMAND_OUTPUT_QUOTA_EXCEEDED"
                        errorMessage = "Command output exceeded the configured byte quota"
                        run.cancelRequested.set(true)
                        runCatching { run.process.terminate(false) }
                    }
                }
            }
        }
        try {
            run.request.stdin?.let { if (it.isNotEmpty()) run.process.writeStdin(it) }
            run.process.closeStdin()
            val timeout = minOf(
                run.request.timeoutMillis ?: run.request.resourcePolicy.maxExecutionDurationMillis,
                run.request.resourcePolicy.maxExecutionDurationMillis,
            )
            val completedExit = withTimeoutOrNull(timeout) { run.process.awaitExit() }
            if (completedExit == null) {
                terminalPhase = RuntimeExecutionPhase.TIMED_OUT
                errorCode = "COMMAND_TIMEOUT"
                errorMessage = "Command exceeded its execution time limit"
                run.cancelRequested.set(true)
                runCatching { run.process.terminate(false) }
                exitStatus = run.process.awaitExit()
            } else {
                exitStatus = completedExit
                terminalPhase = when {
                    truncated || errorCode != null -> RuntimeExecutionPhase.FAILED
                    run.cancelRequested.get() -> RuntimeExecutionPhase.CANCELLED
                    completedExit == 0 -> RuntimeExecutionPhase.SUCCEEDED
                    else -> RuntimeExecutionPhase.FAILED
                }
                if (completedExit != 0 && errorCode == null) {
                    errorCode = "COMMAND_EXIT_NON_ZERO"
                    errorMessage = "Command exited with status $completedExit"
                }
            }
        } catch (cancelled: CancellationException) {
            run.cancelRequested.set(true)
            runCatching { run.process.terminate(false) }
            withTimeoutOrNull(PROCESS_EXIT_GRACE_MILLIS) { run.process.awaitExit() }
            terminalPhase = RuntimeExecutionPhase.CANCELLED
            errorCode = "COMMAND_CANCELLED"
            errorMessage = "Command was cancelled"
            throw cancelled
        } catch (error: Throwable) {
            terminalPhase = RuntimeExecutionPhase.FAILED
            errorCode = errorCode ?: "COMMAND_EXECUTION_FAILED"
            errorMessage = error.message ?: error.javaClass.simpleName
            runCatching { run.process.terminate(false) }
            exitStatus = runCatching { run.process.awaitExit() }.getOrNull()
        } finally {
            withContext(NonCancellable) {
                val outputDrained = withTimeoutOrNull(OUTPUT_DRAIN_GRACE_MILLIS) {
                    collector.join()
                    true
                } ?: false
                if (!outputDrained) {
                    truncated = true
                    terminalPhase = RuntimeExecutionPhase.FAILED
                    errorCode = "COMMAND_OUTPUT_NOT_CONSUMED"
                    errorMessage = "Command output consumer did not drain the bounded output channel"
                }
                run.output.close()
                if (!outputDrained) {
                    collector.cancel()
                    collector.join()
                }
                try {
                    run.process.closeStdin()
                    run.process.close()
                } catch (error: Throwable) {
                    terminalPhase = RuntimeExecutionPhase.FAILED
                    errorCode = "COMMAND_CLEANUP_UNCONFIRMED"
                    errorMessage = error.message ?: "Command process cleanup could not be confirmed"
                }
                val result = RuntimeCommandResult(
                    commandId = run.commandId,
                    phase = terminalPhase,
                    exitStatus = exitStatus,
                    startedAtEpochMillis = startedAt,
                    completedAtEpochMillis = clock(),
                    stdoutBytes = stdoutBytes,
                    stderrBytes = stderrBytes,
                    outputTruncated = truncated,
                    errorCode = errorCode,
                    errorMessage = errorMessage,
                )
                run.result.tryEmit(result)
                run.resultCompletion.complete(result)
                completed[run.commandId.value] = result
                completedOrder.add(run.commandId.value)
                while (completedOrder.size > MAX_COMPLETED_RESULTS) {
                    completed.remove(completedOrder.poll())
                }
                active.remove(run.commandId.value, run)
                run.gate.semaphore.release()
            }
        }
    }

    suspend fun shutdown(timeoutMillis: Long = 10_000L): Boolean {
        require(timeoutMillis > 0L)
        synchronized(lifecycleLock) { closed.set(true) }
        active.values.toList().forEach { run ->
            run.cancelRequested.set(true)
            runCatching { coordinator.cancel(run.commandId) }
            runCatching { run.process.terminate(false) }
        }
        val drained = withTimeoutOrNull(timeoutMillis) {
            while (active.isNotEmpty() || starting.get() > 0) delay(25L)
            true
        } ?: false
        scope.cancel()
        return drained
    }

    override fun close() {
        val shouldStart = synchronized(lifecycleLock) { closed.compareAndSet(false, true) }
        if (!shouldStart) return
        scope.launch { shutdown() }
    }

    private class ConcurrencyGate(val limit: Int) {
        val semaphore = Semaphore(limit)
    }

    private inner class CommandRun(
        val commandId: RuntimeCommandId,
        val request: RuntimeCommandRequest,
        val process: RuntimeCommandProcessLease,
        val gate: ConcurrencyGate,
    ) {
        val cancelRequested = AtomicBoolean(false)
        val output = Channel<RuntimeOutputEvent>(capacity = OUTPUT_BUFFER_CAPACITY)
        val result = MutableSharedFlow<RuntimeCommandResult>(replay = 1)
        val resultCompletion = CompletableDeferred<RuntimeCommandResult>()
        var job: Job? = null
        val handle = object : RuntimeCommandHandle {
            override val commandId: RuntimeCommandId = this@CommandRun.commandId
            override val output: Flow<RuntimeOutputEvent> = this@CommandRun.output.receiveAsFlow()
            override val result: Flow<RuntimeCommandResult> = this@CommandRun.result.asSharedFlow()
            override suspend fun cancel() = this@RuntimeCommandExecutorImpl.cancel(commandId)
        }
    }

    private companion object {
        const val OUTPUT_BUFFER_CAPACITY = 128
        const val PROCESS_EXIT_GRACE_MILLIS = 10_000L
        const val OUTPUT_DRAIN_GRACE_MILLIS = 1_000L
        const val MAX_COMPLETED_RESULTS = 256
    }
}