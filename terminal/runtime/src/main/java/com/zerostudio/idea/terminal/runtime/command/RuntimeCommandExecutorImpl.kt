package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Applies command-level quotas and result semantics to a process lease owned by
 * RuntimeSessionSupervisor. This class is not a process or Rootfs lifecycle owner.
 */
class RuntimeCommandExecutorImpl(
    private val coordinator: RuntimeCommandExecutionCoordinator,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : RuntimeCommandExecutor, Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val active = ConcurrentHashMap<String, CommandRun>()
    private val completed = ConcurrentHashMap<String, RuntimeCommandResult>()
    private val completedOrder = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val activeByRootfs = ConcurrentHashMap<String, AtomicInteger>()
    private val closed = AtomicBoolean(false)
    private val starting = AtomicInteger(0)
    private val lifecycleLock = Any()

    override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
        val commandId = request.commandId ?: RuntimeCommandId.new()
        val rootfsCounter = activeByRootfs.computeIfAbsent(request.rootfsId.value) { AtomicInteger(0) }
        while (true) {
            val current = rootfsCounter.get()
            check(current < request.resourcePolicy.maxConcurrentProcesses) {
                "Rootfs command concurrency limit has been reached"
            }
            if (rootfsCounter.compareAndSet(current, current + 1)) break
        }
        synchronized(lifecycleLock) {
            if (closed.get()) {
                rootfsCounter.decrementAndGet()
                throw IllegalStateException("Runtime command executor is closed")
            }
            starting.incrementAndGet()
        }
        try {
            val process = try {
                coordinator.start(commandId, request)
            } catch (error: Throwable) {
                rootfsCounter.decrementAndGet()
                throw error
            }
            val run = CommandRun(commandId, request, process, rootfsCounter)
            try {
                synchronized(lifecycleLock) {
                    check(!closed.get()) { "Runtime command executor is closed" }
                    check(active.putIfAbsent(commandId.value, run) == null) {
                        "Duplicate runtime command id"
                    }
                    run.job = scope.launch { supervise(run) }
                }
            } catch (error: Throwable) {
                runCatching { coordinator.cancel(commandId) }
                runCatching { process.terminate(false) }
                runCatching { process.close() }
                rootfsCounter.decrementAndGet()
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
        active[commandId.value]?.output?.receiveAsFlow()
            ?: kotlinx.coroutines.flow.emptyFlow()

    override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> =
        active[commandId.value]?.result?.asSharedFlow()
            ?: completed[commandId.value]?.let { kotlinx.coroutines.flow.flowOf(it) }
            ?: kotlinx.coroutines.flow.emptyFlow()

    private suspend fun supervise(run: CommandRun) {
        var startedAt: Long? = clock()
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
                        if (stream == RuntimeOutputStream.STDOUT) stdoutBytes += accepted
                        else stderrBytes += accepted
                        val event = RuntimeOutputEvent(
                            commandId = run.commandId,
                            sequence = sequence++,
                            stream = stream,
                            bytes = bytes,
                            timestampEpochMillis = clock(),
                        )
                        run.output.send(event)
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
            run.request.stdin?.let { input ->
                if (input.isNotEmpty()) run.process.writeStdin(input)
            }
            run.process.closeStdin()
            val timeout = minOf(
                run.request.timeoutMillis ?: run.request.resourcePolicy.maxExecutionDurationMillis,
                run.request.resourcePolicy.maxExecutionDurationMillis,
            )
            val completedExit = withTimeoutOrNull(timeout) {
                run.process.awaitExit()
            }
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
                run.rootfsCounter.decrementAndGet()
            }
        }
    }

    /**
     * Stops accepting commands, requests process-tree termination and waits for
     * every command lease to complete supervisor-owned cleanup. Android service
     * owners should call this before closing RuntimeSessionSupervisor.
     */
    suspend fun shutdown(timeoutMillis: Long = 10_000L): Boolean {
        require(timeoutMillis > 0L)
        synchronized(lifecycleLock) {
            closed.set(true)
        }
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
        val shouldStart = synchronized(lifecycleLock) {
            closed.compareAndSet(false, true)
        }
        if (!shouldStart) return
        scope.launch {
            shutdown()
        }
    }

    private inner class CommandRun(
        val commandId: RuntimeCommandId,
        val request: RuntimeCommandRequest,
        val process: RuntimeCommandProcessLease,
        val rootfsCounter: AtomicInteger,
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
