package com.zerostudio.idea.terminal.runtime.service

import android.os.Bundle
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Messenger bridge for non-interactive guest commands. Command ownership is
 * bound to the Binder endpoint that started the command; a different client
 * cannot cancel or observe that command by guessing its identifier.
 *
 * Process and Rootfs lifecycle remain owned by RuntimeSessionSupervisor through
 * RuntimeCommandExecutorImpl. This adapter owns only IPC subscriptions.
 */
class RuntimeCommandIpcAdapter(
    private val executor: RuntimeCommandExecutor,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val authorizationProvider: RuntimeBackendAuthorizationProvider? = null,
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val commands = ConcurrentHashMap<String, CommandBinding>()
    private val lifecycleLock = Any()
    private val closed = AtomicBoolean(false)

    fun handle(message: Message) {
        val request = Bundle(message.data ?: Bundle())
        val replyTo = message.replyTo
        if (closed.get()) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SERVICE_STOPPING, "Terminal runtime is stopping")
            return
        }
        when (message.what) {
            RuntimeIpcProtocol.MSG_EXECUTE_COMMAND ->
                launch(replyTo, request) { execute(replyTo, request) }
            RuntimeIpcProtocol.MSG_CANCEL_COMMAND ->
                launch(replyTo, request) { cancel(replyTo, request) }
            else -> sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "Unknown command runtime request")
        }
    }

    private fun launch(replyTo: Messenger?, request: Bundle, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                sendError(
                    replyTo,
                    request,
                    (error as? com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException)?.code
                        ?: RuntimeIpcProtocol.ERROR_COMMAND_EXECUTION_FAILED,
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    private suspend fun execute(replyTo: Messenger?, request: Bundle) {
        requireNotNull(replyTo) { "A reply Messenger is required for command execution" }
        val rootfsId = request.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)
            ?.takeIf(String::isNotBlank)?.let(::RootfsId)
            ?: throw IllegalArgumentException("rootfs_id is required")
        val executable = request.getString(RuntimeIpcProtocol.KEY_EXECUTABLE)
            ?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("executable is required")
        val arguments = request.getStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS)?.toList().orEmpty()
        val environment = parseEnvironment(
            request.getStringArrayList(RuntimeIpcProtocol.KEY_ENVIRONMENT).orEmpty()
        )
        val policy = RuntimeResourcePolicy(
            maxConcurrentProcesses = request.getInt(RuntimeIpcProtocol.KEY_MAX_CONCURRENT_PROCESSES, 1),
            maxOutputBytes = request.getLong(RuntimeIpcProtocol.KEY_MAX_OUTPUT_BYTES, DEFAULT_MAX_OUTPUT_BYTES),
            maxExecutionDurationMillis = request.getLong(
                RuntimeIpcProtocol.KEY_MAX_EXECUTION_DURATION_MILLIS,
                DEFAULT_MAX_EXECUTION_DURATION_MILLIS,
            ),
            maxMemoryBytes = request.getLongOrNull(RuntimeIpcProtocol.KEY_MAX_MEMORY_BYTES),
            cpuTimeLimitMillis = request.getLongOrNull(RuntimeIpcProtocol.KEY_CPU_TIME_LIMIT_MILLIS),
            killProcessTreeOnCancellation = request.getBoolean(
                RuntimeIpcProtocol.KEY_KILL_PROCESS_TREE,
                true,
            ),
        )
        val timeout = request.getLongOrNull(RuntimeIpcProtocol.KEY_TIMEOUT_MILLIS)
        val outputQuota = request.getLongOrNull(RuntimeIpcProtocol.KEY_OUTPUT_QUOTA_BYTES)
        val stdin = request.getByteArray(RuntimeIpcProtocol.KEY_INPUT_BYTES)
        require((stdin?.size ?: 0) <= RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES) {
            "Command stdin exceeds the IPC chunk limit"
        }
        val backendId = request.getString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID)
            ?.takeIf(String::isNotBlank)
        val commandId = RuntimeCommandId.new()
        val clientId = RuntimeClientId(
            "ipc-" + Integer.toHexString(System.identityHashCode(replyTo.binder)),
        )
        val backendAuthorizationToken = if (backendId.equals("chroot", ignoreCase = true)) {
            val provider = authorizationProvider
                ?: throw IllegalStateException("Chroot command authorization provider is unavailable")
            val authorization = provider.authorizeChrootCommand(
                userConfirmed = request.getBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, false),
                rootfsId = rootfsId,
                commandId = commandId,
                clientId = clientId,
            )
            if (!authorization.authorized || authorization.authorizationToken.isNullOrBlank()) {
                throw com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException.PermissionRequired(
                    "The root manager did not authorize this Chroot command",
                )
            }
            authorization.authorizationToken
        } else null

        val handle = executor.execute(
            RuntimeCommandRequest(
                rootfsId = rootfsId,
                commandId = commandId,
                clientId = clientId,
                backendAuthorizationToken = backendAuthorizationToken,
                executable = executable,
                arguments = arguments,
                workingDirectory = request.getString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY)
                    ?.takeIf(String::isNotBlank) ?: "/",
                environment = environment,
                environmentInherit = request.getBoolean(RuntimeIpcProtocol.KEY_ENVIRONMENT_INHERIT, true),
                stdin = stdin,
                timeoutMillis = timeout,
                outputQuotaBytes = outputQuota,
                resourcePolicy = policy,
                lifecycle = RuntimeLifecyclePolicy.Task,
                backendId = backendId,
            )
        )
        check(handle.commandId == commandId) {
            "Runtime command executor returned an identifier different from the authorized command"
        }
        val commandIdValue = handle.commandId.value
        val owner = replyTo.binder
        val binding = CommandBinding(owner, handle.commandId, null)
        val registered = synchronized(lifecycleLock) {
            if (closed.get()) {
                false
            } else {
                check(commands.putIfAbsent(commandIdValue, binding) == null) {
                    "Duplicate command identifier"
                }
                binding.job = scope.launch {
                    try {
                        val outputJob = launch {
                            handle.output.collect { event -> sendOutput(replyTo, event) }
                        }
                        val result = handle.result.first()
                        outputJob.join()
                        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_COMMAND_RESULT)
                        message.data = Bundle().apply {
                            putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandIdValue)
                            putString(RuntimeIpcProtocol.KEY_EXECUTION_PHASE, result.phase.name)
                            result.exitStatus?.let { putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, it) }
                            putLong(RuntimeIpcProtocol.KEY_STDOUT_BYTES, result.stdoutBytes)
                            putLong(RuntimeIpcProtocol.KEY_STDERR_BYTES, result.stderrBytes)
                            putBoolean(RuntimeIpcProtocol.KEY_OUTPUT_TRUNCATED, result.outputTruncated)
                            putString(RuntimeIpcProtocol.KEY_ERROR_CODE, result.errorCode)
                            putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, result.errorMessage)
                            putLong(RuntimeIpcProtocol.KEY_COMPLETED_AT, result.completedAtEpochMillis)
                        }
                        send(replyTo, message)
                    } finally {
                        commands.remove(commandIdValue, binding)
                    }
                }
                true
            }
        }
        if (!registered) {
            withContext(NonCancellable) {
                runCatching { executor.cancel(handle.commandId) }
            }
            throw CancellationException("Terminal runtime closed while command was starting")
        }
        sendResult(replyTo, request) {
            putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
            putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandIdValue)
        }
    }

    private suspend fun cancel(replyTo: Messenger?, request: Bundle) {
        requireNotNull(replyTo) { "A reply Messenger is required" }
        val commandId = request.getString(RuntimeIpcProtocol.KEY_COMMAND_ID)
            ?.takeIf(String::isNotBlank)?.let(::RuntimeCommandId)
            ?: throw IllegalArgumentException("command_id is required")
        val binding = commands[commandId.value]
            ?: throw IllegalArgumentException("Unknown or completed command: $commandId")
        require(binding.owner === replyTo.binder) {
            "Command belongs to a different IPC client"
        }
        executor.cancel(commandId)
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private fun sendOutput(replyTo: Messenger, event: RuntimeOutputEvent) {
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_COMMAND_OUTPUT)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_COMMAND_ID, event.commandId.value)
            putLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, event.sequence)
            putString(RuntimeIpcProtocol.KEY_OUTPUT_STREAM, event.stream.name)
            putByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES, event.bytes)
            putLong(RuntimeIpcProtocol.KEY_TIMESTAMP, event.timestampEpochMillis)
        }
        send(replyTo, message)
    }

    private fun parseEnvironment(entries: List<String>): Map<String, String> =
        entries.associate { entry ->
            val separator = entry.indexOf('=')
            require(separator > 0) { "Environment entries must use KEY=value syntax" }
            entry.substring(0, separator) to entry.substring(separator + 1)
        }

    private fun sendResult(replyTo: Messenger?, request: Bundle, fill: Bundle.() -> Unit) {
        if (replyTo == null) return
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_RESULT)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            fill()
        }
        send(replyTo, message)
    }

    private fun sendError(replyTo: Messenger?, request: Bundle, code: String, detail: String) {
        if (replyTo == null) return
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_ERROR)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            putString(RuntimeIpcProtocol.KEY_ERROR_CODE, code)
            putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, detail)
        }
        send(replyTo, message)
    }

    private fun send(replyTo: Messenger, message: Message) {
        try {
            replyTo.send(message)
        } catch (_: RemoteException) {
            Unit
        }
    }

    /**
     * Stops IPC collectors, requests cancellation of every command owned by this adapter,
     * and waits for observer jobs to finish before the service closes its executor/supervisor.
     */
    suspend fun closeAndJoin() {
        val activeBindings = synchronized(lifecycleLock) {
            if (!closed.compareAndSet(false, true)) return
            commands.values.toList()
        }
        activeBindings.forEach { it.job?.cancel() }
        activeBindings.forEach { binding ->
            runCatching { executor.cancel(binding.commandId) }
        }
        activeBindings.mapNotNull { it.job }.joinAll()
        commands.clear()
        scope.coroutineContext[Job]?.cancelAndJoin()
    }

    /**
     * Non-suspending fallback for owners that cannot await teardown. The Android Service uses
     * [closeAndJoin] so command cancellation is completed before executor shutdown.
     */
    override fun close() {
        val activeBindings = synchronized(lifecycleLock) {
            if (!closed.compareAndSet(false, true)) return
            commands.values.toList()
        }
        activeBindings.forEach { it.job?.cancel() }
        commands.clear()
        scope.cancel()
    }

    private fun Bundle.getLongOrNull(key: String): Long? =
        if (containsKey(key)) getLong(key) else null

    private class CommandBinding(
        val owner: IBinder,
        val commandId: RuntimeCommandId,
        @Volatile var job: Job?,
    )

    private companion object {
        const val DEFAULT_MAX_OUTPUT_BYTES = 8L * 1024L * 1024L
        const val DEFAULT_MAX_EXECUTION_DURATION_MILLIS = 15L * 60L * 1000L
    }
}
