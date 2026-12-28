package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class RuntimeBuildPhase {
    CREATED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

enum class RuntimeBuildTaskPhase {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    SKIPPED,
}

data class RuntimeBuildTask(
    val id: String,
    val command: RuntimeCommandRequest,
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,96}")))
    }
}

data class RuntimeBuildTaskSnapshot(
    val taskId: String,
    val phase: RuntimeBuildTaskPhase,
    val commandId: RuntimeCommandId? = null,
    val result: RuntimeCommandResult? = null,
    val errorMessage: String? = null,
)

data class RuntimeBuildSnapshot(
    val buildId: String,
    val rootfsId: RootfsId,
    val phase: RuntimeBuildPhase,
    val tasks: List<RuntimeBuildTaskSnapshot>,
    val startedAtEpochMillis: Long? = null,
    val completedAtEpochMillis: Long? = null,
    val errorMessage: String? = null,
)

sealed interface RuntimeBuildEvent {
    data class Output(val buildId: String, val taskId: String, val event: RuntimeOutputEvent) : RuntimeBuildEvent
    data class TaskChanged(val snapshot: RuntimeBuildTaskSnapshot) : RuntimeBuildEvent
    data class BuildChanged(val snapshot: RuntimeBuildSnapshot) : RuntimeBuildEvent
}

interface RuntimeBuildSession : Closeable {
    val snapshot: kotlinx.coroutines.flow.StateFlow<RuntimeBuildSnapshot>
    val events: Flow<RuntimeBuildEvent>
    suspend fun run(tasks: List<RuntimeBuildTask>): RuntimeBuildSnapshot
    suspend fun cancel()
}

/**
 * Sequential build orchestration over the runtime command API. It owns task
 * orchestration only; process, backend and Rootfs lifetimes remain in the
 * RuntimeCommandExecutor and RuntimeSessionSupervisor.
 * Closing this object cancels its active runtime command and output collectors,
 * but never cancels the coroutine that invoked run().
 */
class RuntimeBuildSessionImpl(
    private val rootfsId: RootfsId,
    private val commandExecutor: RuntimeCommandExecutor,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    buildId: String = UUID.randomUUID().toString(),
) : RuntimeBuildSession {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val runMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val mutableSnapshot = MutableStateFlow(
        RuntimeBuildSnapshot(
            buildId = buildId,
            rootfsId = rootfsId,
            phase = RuntimeBuildPhase.CREATED,
            tasks = emptyList(),
        ),
    )
    private val mutableEvents = MutableSharedFlow<RuntimeBuildEvent>(extraBufferCapacity = EVENT_BUFFER_CAPACITY)
    private var activeCommandId: RuntimeCommandId? = null

    override val snapshot = mutableSnapshot.asStateFlow()
    override val events: Flow<RuntimeBuildEvent> = mutableEvents.asSharedFlow()

    override suspend fun run(tasks: List<RuntimeBuildTask>): RuntimeBuildSnapshot = runMutex.withLock {
        check(!closed.get()) { "Build session is closed" }
        check(mutableSnapshot.value.phase == RuntimeBuildPhase.CREATED) { "Build session can only run once" }
        require(tasks.isNotEmpty()) { "A build must contain at least one task" }
        require(tasks.map(RuntimeBuildTask::id).distinct().size == tasks.size) { "Build task IDs must be unique" }
        require(tasks.all { it.command.rootfsId == rootfsId }) { "All build tasks must target this session Rootfs" }

        updateBuild {
            it.copy(
                phase = RuntimeBuildPhase.RUNNING,
                tasks = tasks.map { task -> RuntimeBuildTaskSnapshot(task.id, RuntimeBuildTaskPhase.PENDING) },
                startedAtEpochMillis = clock(),
            )
        }
        try {
            for ((index, task) in tasks.withIndex()) {
                ensureNotClosed()
                updateTask(task.id) { it.copy(phase = RuntimeBuildTaskPhase.RUNNING) }
                val handle = commandExecutor.execute(task.command)
                activeCommandId = handle.commandId
                if (closed.get()) {
                    runCatching { commandExecutor.cancel(handle.commandId) }
                    throw CancellationException("Build session closed")
                }
                updateTask(task.id) { it.copy(commandId = handle.commandId) }

                val outputFailure = AtomicReference<Throwable?>(null)
                val outputJob = scope.launch {
                    try {
                        handle.output.collect { output ->
                            mutableEvents.emit(RuntimeBuildEvent.Output(snapshot.value.buildId, task.id, output))
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        outputFailure.set(error)
                    }
                }
                val result = try {
                    handle.result.first()
                } catch (cancelled: CancellationException) {
                    runCatching { commandExecutor.cancel(handle.commandId) }
                    throw cancelled
                } finally {
                    outputJob.join()
                    activeCommandId = null
                }
                outputFailure.get()?.let { throw it }

                val taskPhase = when (result.phase) {
                    RuntimeExecutionPhase.SUCCEEDED -> RuntimeBuildTaskPhase.SUCCEEDED
                    RuntimeExecutionPhase.CANCELLED -> RuntimeBuildTaskPhase.CANCELLED
                    RuntimeExecutionPhase.TIMED_OUT -> RuntimeBuildTaskPhase.FAILED
                    else -> RuntimeBuildTaskPhase.FAILED
                }
                updateTask(task.id) {
                    it.copy(
                        phase = taskPhase,
                        result = result,
                        errorMessage = result.errorMessage,
                    )
                }
                if (taskPhase != RuntimeBuildTaskPhase.SUCCEEDED) {
                    val remaining = tasks.drop(index + 1).map(RuntimeBuildTask::id).toSet()
                    updateTasks { current ->
                        current.map { item ->
                            if (item.taskId in remaining) item.copy(phase = RuntimeBuildTaskPhase.SKIPPED) else item
                        }
                    }
                    val phase = if (taskPhase == RuntimeBuildTaskPhase.CANCELLED) {
                        RuntimeBuildPhase.CANCELLED
                    } else RuntimeBuildPhase.FAILED
                    return@withLock updateBuild {
                        it.copy(
                            phase = phase,
                            completedAtEpochMillis = clock(),
                            errorMessage = result.errorMessage ?: "Build task ${task.id} failed",
                        )
                    }
                }
            }
            updateBuild { it.copy(phase = RuntimeBuildPhase.SUCCEEDED, completedAtEpochMillis = clock()) }
        } catch (cancelled: CancellationException) {
            activeCommandId?.let { commandId -> runCatching { commandExecutor.cancel(commandId) } }
            updateBuild {
                it.copy(
                    phase = RuntimeBuildPhase.CANCELLED,
                    completedAtEpochMillis = clock(),
                    errorMessage = "Build was cancelled",
                )
            }
            throw cancelled
        } catch (error: Throwable) {
            updateBuild {
                it.copy(
                    phase = RuntimeBuildPhase.FAILED,
                    completedAtEpochMillis = clock(),
                    errorMessage = error.message ?: error.javaClass.simpleName,
                )
            }
        } finally {
            activeCommandId = null
        }
        snapshot.value
    }

    override suspend fun cancel() {
        val commandId = activeCommandId ?: return
        commandExecutor.cancel(commandId)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val commandId = activeCommandId
        if (commandId == null) {
            scope.cancel()
            return
        }
        scope.launch {
            try {
                commandExecutor.cancel(commandId)
            } finally {
                scope.cancel()
            }
        }
    }

    private fun ensureNotClosed() {
        check(!closed.get()) { "Build session is closed" }
    }

    private inline fun updateBuild(transform: (RuntimeBuildSnapshot) -> RuntimeBuildSnapshot): RuntimeBuildSnapshot {
        mutableSnapshot.update(transform)
        return mutableSnapshot.value.also { mutableEvents.tryEmit(RuntimeBuildEvent.BuildChanged(it)) }
    }

    private inline fun updateTask(
        taskId: String,
        transform: (RuntimeBuildTaskSnapshot) -> RuntimeBuildTaskSnapshot,
    ) {
        updateTasks { tasks -> tasks.map { if (it.taskId == taskId) transform(it) else it } }
    }

    private inline fun updateTasks(
        transform: (List<RuntimeBuildTaskSnapshot>) -> List<RuntimeBuildTaskSnapshot>,
    ) {
        updateBuild { it.copy(tasks = transform(it.tasks)) }
        snapshot.value.tasks.forEach { task -> mutableEvents.tryEmit(RuntimeBuildEvent.TaskChanged(task)) }
    }

    private companion object {
        const val EVENT_BUFFER_CAPACITY = 512
    }
}
