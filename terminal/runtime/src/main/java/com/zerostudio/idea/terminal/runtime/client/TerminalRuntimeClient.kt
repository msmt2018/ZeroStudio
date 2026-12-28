package com.zerostudio.idea.terminal.runtime.client

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.zerostudio.idea.terminal.bootstrap.TerminalRuntimeBootstrap
import com.zerostudio.idea.terminal.runtime.events.TerminalRuntimeDomainEvent
import com.zerostudio.idea.terminal.runtime.events.TerminalRuntimeEventHub
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendDescriptor
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSession
import com.zerostudio.idea.terminal.runtime.command.RuntimeBuildSessionImpl
import com.zerostudio.idea.terminal.runtime.shell.RuntimeShellProvider
import com.zerostudio.idea.terminal.runtime.shell.TerminalRuntimeShellTransport
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.service.TerminalSessionService
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionSnapshot
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.LinkedHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class TerminalSessionStartRequest(
    val sessionId: String,
    val rootfsId: String,
    /** Reserved for backend-owned arguments; callers currently must pass an empty list. */
    val arguments: List<String>,
    val environment: List<String>,
    val workingDirectory: String,
    val rows: Int = 24,
    val columns: Int = 80,
    val backendId: String? = null,
    val rootAccessConfirmed: Boolean = false,
    val guestCommand: List<String> = emptyList(),
)

data class TerminalSessionStartResult(
    val sessionId: String,
    val processId: Int,
    val processGroupId: Int,
)

sealed interface TerminalRuntimeEvent {
    data class StateChanged(val snapshot: TerminalSessionSnapshot) : TerminalRuntimeEvent
    data class Output(val sessionId: String, val sequence: Long, val bytes: ByteArray) : TerminalRuntimeEvent
    data class OutputGap(val sessionId: String, val firstAvailableSequence: Long) : TerminalRuntimeEvent
    data class Exited(val sessionId: String, val exitCode: Int) : TerminalRuntimeEvent
    data class Disconnected(val message: String) : TerminalRuntimeEvent
    data class CommandOutput(
        val commandId: String,
        val sequence: Long,
        val stream: RuntimeOutputStream,
        val bytes: ByteArray,
    ) : TerminalRuntimeEvent
    data class CommandCompleted(val result: RuntimeCommandResult) : TerminalRuntimeEvent
}

/** An IPC error returned by TerminalSessionService. */
class TerminalRuntimeException(
    val errorCode: String,
    message: String,
) : IOException(errorCode + ": " + message)

/**
 * Messenger client for the isolated terminal-session service.
 *
 * PTY descriptors and process handles never enter the UI process. Incoming
 * output uses a bounded suspending channel. If the consumer is slower than the
 * PTY reader, the IPC handler applies backpressure instead of silently dropping
 * terminal bytes.
 */
class TerminalRuntimeClient(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val connectionMutex = Mutex()
    private val incomingThread = HandlerThread("terminal-runtime-client-ipc").apply { start() }
    private val incomingHandler = Handler(incomingThread.looper)
    private val incomingMessenger = Messenger(IncomingHandler(incomingThread.looper))
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<Bundle>>()
    private val commandOutputs = ConcurrentHashMap<String, Channel<RuntimeOutputEvent>>()
    private val commandResults = ConcurrentHashMap<String, MutableSharedFlow<RuntimeCommandResult>>()
    private val knownCommandIds = ConcurrentHashMap.newKeySet<String>()
    private val commandFlowOrder = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val subscriptions = ConcurrentHashMap<String, Long>()
    private val sessionFlowLock = Any()
    private val sessionEventFlows = LinkedHashMap<String, MutableSharedFlow<TerminalRuntimeEvent>>()
    private val sessionActiveCollectors = HashMap<String, Int>()
    private val sessionDroppedOutputThrough = ConcurrentHashMap<String, Long>()
    private val domainEventHub = TerminalRuntimeEventHub()
    private val eventChannel = Channel<TerminalRuntimeEvent>(capacity = EVENT_BUFFER_CAPACITY)
    private val mutableSessionStates = MutableStateFlow<Map<String, TerminalSessionSnapshot>>(emptyMap())
    private val mutableDomainEventDeliveryFailures = MutableStateFlow(0L)
    private val clientClosed = MutableStateFlow(false)

    val events: Flow<TerminalRuntimeEvent> = eventChannel.receiveAsFlow()
    val sessionStates = mutableSessionStates.asStateFlow()
    /** Number of lifecycle events rejected by the local Flow Event Core admission path. */
    val domainEventDeliveryFailures = mutableDomainEventDeliveryFailures.asStateFlow()
    val commands: RuntimeCommandExecutor by lazy { IpcRuntimeCommandExecutor(this) }
    val shells: RuntimeShellProvider by lazy { RuntimeShellProvider(TerminalRuntimeShellTransport(this)) }

    fun createBuildSession(rootfsId: RootfsId): RuntimeBuildSession =
        RuntimeBuildSessionImpl(rootfsId = rootfsId, commandExecutor = commands)

    @Volatile private var remoteMessenger: Messenger? = null
    @Volatile private var isBound = false
    @Volatile private var isClosed = false
    @Volatile private var connectionReady: CompletableDeferred<Unit>? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            handleServiceConnected(binder)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleServiceDisconnected()
        }

        override fun onBindingDied(name: ComponentName?) {
            remoteMessenger = null
            isBound = false
            connectionReady?.completeExceptionally(IOException("Terminal runtime binding died"))
            runCatching { appContext.unbindService(this) }
            emitEvent(TerminalRuntimeEvent.Disconnected("Terminal runtime binding died"))
        }

        override fun onNullBinding(name: ComponentName?) {
            remoteMessenger = null
            connectionReady?.completeExceptionally(IOException("Terminal runtime returned a null binding"))
        }
    }

    internal fun handleServiceConnected(binder: IBinder?) {
        if (isClosed || binder == null) {
            connectionReady?.completeExceptionally(IOException("Terminal runtime returned an empty Binder"))
            return
        }
        remoteMessenger = Messenger(binder)
        connectionReady?.complete(Unit)
        subscriptions.forEach { (sessionId, lastSequence) ->
            sendSubscription(sessionId, lastSequence)
        }
    }

    internal fun handleServiceDisconnected() {
        remoteMessenger = null
        connectionReady = CompletableDeferred()
        emitEvent(TerminalRuntimeEvent.Disconnected("Terminal runtime service disconnected"))
    }

    suspend fun connect() {
        check(!isClosed) { "TerminalRuntimeClient is closed" }
        // Bootstrap the Termux-compatible process environment before binding the
        // isolated service. All runtime entry points pass through connect(), so
        // callers cannot accidentally start a PTY before environment setup.
        TerminalRuntimeBootstrap.ensureInitialized(appContext)
        connectionMutex.withLock {
            check(!isClosed) { "TerminalRuntimeClient is closed" }
            if (remoteMessenger != null) return
            val ready = connectionReady?.takeUnless { it.isCompleted }
                ?: CompletableDeferred<Unit>().also { connectionReady = it }
            withContext(Dispatchers.Main.immediate) {
                if (!isBound) {
                    val intent = Intent(appContext, TerminalSessionService::class.java)
                        .setAction(TerminalSessionService.ACTION_START)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appContext.startForegroundService(intent)
                    } else {
                        appContext.startService(intent)
                    }
                    val bound = appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                    if (!bound) {
                        connectionReady?.completeExceptionally(IOException("Unable to bind terminal runtime service"))
                        throw IOException("Unable to bind terminal runtime service")
                    }
                    isBound = true
                }
            }
            try {
                withTimeout(CONNECT_TIMEOUT_MILLIS) { ready.await() }
            } catch (timeout: TimeoutCancellationException) {
                throw IOException("Timed out waiting for terminal runtime service", timeout)
            }
        }
    }

    suspend fun listInstalledRootfs(): List<String> {
        val response = request(RuntimeIpcProtocol.MSG_LIST_ROOTFS)
        return response.getStringArrayList(RuntimeIpcProtocol.KEY_ROOTFS_IDS)?.toList().orEmpty()
    }

    suspend fun listBackends(): List<TerminalBackendDescriptor> {
        val response = request(RuntimeIpcProtocol.MSG_LIST_BACKENDS)
        val ids = response.getStringArrayList(RuntimeIpcProtocol.KEY_BACKEND_IDS).orEmpty()
        val rootIds = response.getStringArrayList(RuntimeIpcProtocol.KEY_BACKEND_ROOT_IDS).orEmpty().toSet()
        return ids.mapNotNull { value ->
            val id = TerminalBackendId.fromPersistedValue(value) ?: return@mapNotNull null
            TerminalBackendDescriptor(
                id = id,
                requiresRoot = value in rootIds,
                supportsInteractiveSessions = true,
                supportsRootfsMounts = true,
            )
        }
    }

    suspend fun startSession(sessionRequest: TerminalSessionStartRequest): TerminalSessionStartResult {
        require(sessionRequest.sessionId.isNotBlank())
        require(sessionRequest.rootfsId.isNotBlank())
        require(sessionRequest.arguments.size <= MAX_ARGUMENT_COUNT)
        require(sessionRequest.environment.size <= MAX_ENVIRONMENT_COUNT)
        require(sessionRequest.guestCommand.size <= MAX_ARGUMENT_COUNT)
        require(sessionRequest.backendId == null || sessionRequest.backendId in setOf("proot", "proroot", "chroot")) {
            "Unsupported terminal backend: ${sessionRequest.backendId}"
        }
        if (sessionRequest.backendId == "chroot") {
            require(sessionRequest.arguments.isEmpty()) {
                "Chroot does not accept PRoot arguments"
            }
            require(sessionRequest.rootAccessConfirmed) {
                "Chroot requires explicit root-access confirmation"
            }
        } else {
            require(sessionRequest.arguments.isEmpty()) {
                "Backend arguments are generated by trusted backend launchers"
            }
        }
        sessionEventFlow(sessionRequest.sessionId)
        val response = request(
            RuntimeIpcProtocol.MSG_START_SESSION,
            timeoutMillis = SESSION_START_TIMEOUT_MILLIS,
        ) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionRequest.sessionId)
            putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, sessionRequest.rootfsId)
            putString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID, sessionRequest.backendId)
            putBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, sessionRequest.rootAccessConfirmed)
            putStringArrayList(RuntimeIpcProtocol.KEY_GUEST_COMMAND, ArrayList(sessionRequest.guestCommand))
            putStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS, ArrayList(sessionRequest.arguments))
            putStringArrayList(RuntimeIpcProtocol.KEY_ENVIRONMENT, ArrayList(sessionRequest.environment))
            putString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY, sessionRequest.workingDirectory)
            putInt(RuntimeIpcProtocol.KEY_ROWS, sessionRequest.rows)
            putInt(RuntimeIpcProtocol.KEY_COLUMNS, sessionRequest.columns)
        }
        subscriptions.putIfAbsent(sessionRequest.sessionId, 0L)
        return TerminalSessionStartResult(
            sessionId = response.getString(RuntimeIpcProtocol.KEY_SESSION_ID) ?: sessionRequest.sessionId,
            processId = response.getInt(RuntimeIpcProtocol.KEY_PROCESS_ID),
            processGroupId = response.getInt(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID),
        )
    }

    /**
     * Starts a non-interactive guest command through the pipe-based runtime path.
     * Output and completion are delivered through [events] as CommandOutput and
     * CommandCompleted; no PTY is allocated for this request.
     */
    suspend fun executeCommand(command: RuntimeCommandRequest): String {
        require(command.arguments.size <= MAX_COMMAND_ARGUMENT_COUNT)
        require(command.environment.size <= MAX_ENVIRONMENT_COUNT)
        require((command.stdin?.size ?: 0) <= RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES)
        val response = request(
            RuntimeIpcProtocol.MSG_EXECUTE_COMMAND,
            timeoutMillis = COMMAND_START_TIMEOUT_MILLIS,
        ) {
            putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, command.rootfsId.value)
            putString(RuntimeIpcProtocol.KEY_EXECUTABLE, command.executable)
            putStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS, ArrayList(command.arguments))
            putStringArrayList(
                RuntimeIpcProtocol.KEY_ENVIRONMENT,
                ArrayList(command.environment.map { (key, value) -> "$key=$value" }),
            )
            putBoolean(RuntimeIpcProtocol.KEY_ENVIRONMENT_INHERIT, command.environmentInherit)
            putString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY, command.workingDirectory)
            putString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID, command.backendId)
            putBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, command.rootAccessConfirmed)
            command.stdin?.let { putByteArray(RuntimeIpcProtocol.KEY_INPUT_BYTES, it) }
            command.timeoutMillis?.let { putLong(RuntimeIpcProtocol.KEY_TIMEOUT_MILLIS, it) }
            command.outputQuotaBytes?.let { putLong(RuntimeIpcProtocol.KEY_OUTPUT_QUOTA_BYTES, it) }
            putInt(RuntimeIpcProtocol.KEY_MAX_CONCURRENT_PROCESSES, command.resourcePolicy.maxConcurrentProcesses)
            putLong(RuntimeIpcProtocol.KEY_MAX_OUTPUT_BYTES, command.resourcePolicy.maxOutputBytes)
            putLong(
                RuntimeIpcProtocol.KEY_MAX_EXECUTION_DURATION_MILLIS,
                command.resourcePolicy.maxExecutionDurationMillis,
            )
            command.resourcePolicy.maxMemoryBytes?.let {
                putLong(RuntimeIpcProtocol.KEY_MAX_MEMORY_BYTES, it)
            }
            command.resourcePolicy.cpuTimeLimitMillis?.let {
                putLong(RuntimeIpcProtocol.KEY_CPU_TIME_LIMIT_MILLIS, it)
            }
            putBoolean(
                RuntimeIpcProtocol.KEY_KILL_PROCESS_TREE,
                command.resourcePolicy.killProcessTreeOnCancellation,
            )
        }
        return response.getString(RuntimeIpcProtocol.KEY_COMMAND_ID)
            ?.takeIf(String::isNotBlank)
            ?: throw IOException("Terminal runtime accepted command without returning command_id")
    }

    fun observeCommandOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> =
        commandOutputFlow(commandId.value).receiveAsFlow()

    fun observeCommandResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> =
        commandResultFlow(commandId.value).asSharedFlow()

    suspend fun cancelCommand(commandId: String) {
        require(commandId.isNotBlank())
        request(RuntimeIpcProtocol.MSG_CANCEL_COMMAND) {
            putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandId)
        }
    }

    suspend fun subscribe(sessionId: String, lastOutputSequence: Long = subscriptions[sessionId] ?: 0L) {
        require(sessionId.isNotBlank())
        val sequence = lastOutputSequence.coerceAtLeast(0L)
        subscriptions[sessionId] = sequence
        request(RuntimeIpcProtocol.MSG_SUBSCRIBE_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putLong(RuntimeIpcProtocol.KEY_LAST_OUTPUT_SEQUENCE, sequence)
        }
    }

    suspend fun unsubscribe(sessionId: String) {
        request(RuntimeIpcProtocol.MSG_UNSUBSCRIBE_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
        }
        subscriptions.remove(sessionId)
    }

    /**
     * Returns a replaying, session-scoped event stream. Unlike [events], this
     * stream is broadcast to its collectors and does not consume events from
     * other runtime-client subscribers.
     */
    fun observeSessionEvents(sessionId: String): Flow<TerminalRuntimeEvent> {
        require(sessionId.isNotBlank())
        val sharedFlow = sessionEventFlow(sessionId)
        return flow {
            if (clientClosed.value) return@flow
            synchronized(sessionFlowLock) {
                check(!isClosed) { "TerminalRuntimeClient is closed" }
                check(sessionEventFlows[sessionId] === sharedFlow) {
                    "Terminal session event stream was released before collection began"
                }
                val active = sessionActiveCollectors[sessionId] ?: 0
                check(active < Int.MAX_VALUE) { "Active session event collector count exhausted" }
                sessionActiveCollectors[sessionId] = active + 1
            }
            try {
                val droppedThrough = sessionDroppedOutputThrough[sessionId] ?: 0L
                if (droppedThrough > 0L) {
                    emit(TerminalRuntimeEvent.OutputGap(sessionId, droppedThrough + 1L))
                }
                coroutineScope {
                    val pendingEvents = Channel<TerminalRuntimeEvent>(Channel.RENDEZVOUS)
                    val deliveryAcks = Channel<Unit>(Channel.RENDEZVOUS)
                    val eventJob = launch(start = CoroutineStart.UNDISPATCHED) {
                        sharedFlow.collect { event ->
                            pendingEvents.send(event)
                            deliveryAcks.receive()
                        }
                    }
                    val closeJob = async(start = CoroutineStart.UNDISPATCHED) {
                        clientClosed.filter { it }.first()
                    }
                    try {
                        var collecting = true
                        while (collecting) {
                            collecting = select {
                                pendingEvents.onReceiveCatching { result ->
                                    val event = result.getOrNull()
                                    if (event == null) {
                                        false
                                    } else {
                                        // Emit directly to the caller before acknowledging the
                                        // upstream collector. This preserves the configured
                                        // replay bound without an extra in-flight hand-off slot.
                                        emit(copyForSubscriber(event))
                                        deliveryAcks.send(Unit)
                                        true
                                    }
                                }
                                closeJob.onAwait {
                                    eventJob.cancel()
                                    false
                                }
                                eventJob.onJoin { false }
                            }
                        }
                    } finally {
                        eventJob.cancelAndJoin()
                        closeJob.cancel()
                        pendingEvents.cancel()
                        deliveryAcks.cancel()
                    }
                }
            } finally {
                synchronized(sessionFlowLock) {
                    val active = sessionActiveCollectors[sessionId] ?: 0
                    check(active > 0) { "Active session event collector count underflow" }
                    if (active == 1) sessionActiveCollectors.remove(sessionId)
                    else sessionActiveCollectors[sessionId] = active - 1
                }
            }
        }
    }

    fun observeSessionDomainEvents(sessionId: String): Flow<EventEnvelope<TerminalRuntimeDomainEvent>> {
        require(sessionId.isNotBlank())
        check(!isClosed) { "TerminalRuntimeClient is closed" }
        return domainEventHub.observe(sessionId)
    }

    /**
     * Releases retained session event history only after all consumers have stopped.
     * Returns false while either the compatibility stream or domain-event scope is active.
     */
    fun releaseSessionEvents(sessionId: String): Boolean {
        require(sessionId.isNotBlank())
        val domainReleased = domainEventHub.release(sessionId)
        if (!domainReleased) return false

        return synchronized(sessionFlowLock) {
            val flow = sessionEventFlows[sessionId]
            if (flow == null) {
                true
            } else if ((sessionActiveCollectors[sessionId] ?: 0) > 0) {
                false
            } else {
                sessionEventFlows.remove(sessionId)
                sessionActiveCollectors.remove(sessionId)
                sessionDroppedOutputThrough.remove(sessionId)
                true
            }
        }
    }

    suspend fun writeInput(sessionId: String, bytes: ByteArray) {
        require(sessionId.isNotBlank())
        require(bytes.size <= RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES) {
            "PTY input chunk exceeds " + RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES + " bytes"
        }
        request(RuntimeIpcProtocol.MSG_WRITE_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putByteArray(RuntimeIpcProtocol.KEY_INPUT_BYTES, bytes)
        }
    }

    suspend fun resize(
        sessionId: String,
        rows: Int,
        columns: Int,
        cellWidthPixels: Int = 0,
        cellHeightPixels: Int = 0,
    ) {
        request(RuntimeIpcProtocol.MSG_RESIZE_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putInt(RuntimeIpcProtocol.KEY_ROWS, rows)
            putInt(RuntimeIpcProtocol.KEY_COLUMNS, columns)
            putInt(RuntimeIpcProtocol.KEY_CELL_WIDTH, cellWidthPixels)
            putInt(RuntimeIpcProtocol.KEY_CELL_HEIGHT, cellHeightPixels)
        }
    }

    suspend fun signal(sessionId: String, signal: Int) {
        request(RuntimeIpcProtocol.MSG_SIGNAL_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putInt(RuntimeIpcProtocol.KEY_SIGNAL, signal)
        }
    }

    suspend fun stopSession(sessionId: String) {
        request(RuntimeIpcProtocol.MSG_STOP_SESSION) {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
        }
        subscriptions.remove(sessionId)
    }

    private suspend fun request(
        what: Int,
        timeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
        fill: Bundle.() -> Unit = {},
    ): Bundle {
        connect()
        val requestId = UUID.randomUUID().toString()
        val response = CompletableDeferred<Bundle>()
        pendingRequests[requestId] = response
        val message = Message.obtain(null, what)
        message.replyTo = incomingMessenger
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, requestId)
            fill()
        }
        try {
            val remote = remoteMessenger ?: throw IOException("Terminal runtime is disconnected")
            remote.send(message)
            val result = withTimeout(timeoutMillis) { response.await() }
            if (result.getBoolean(KEY_RESPONSE_ERROR)) {
                throw TerminalRuntimeException(
                    result.getString(RuntimeIpcProtocol.KEY_ERROR_CODE) ?: "UNKNOWN",
                    result.getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE) ?: "Terminal runtime request failed",
                )
            }
            return result
        } catch (timeout: TimeoutCancellationException) {
            throw IOException("Terminal runtime request timed out: " + what, timeout)
        } catch (remoteError: RemoteException) {
            remoteMessenger = null
            throw IOException("Unable to send terminal runtime request: " + what, remoteError)
        } finally {
            pendingRequests.remove(requestId)
        }
    }

    private fun sendSubscription(sessionId: String, lastSequence: Long) {
        val remote = remoteMessenger ?: return
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SUBSCRIBE_SESSION)
        message.replyTo = incomingMessenger
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, UUID.randomUUID().toString())
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putLong(RuntimeIpcProtocol.KEY_LAST_OUTPUT_SEQUENCE, lastSequence)
        }
        runCatching { remote.send(message) }
    }

    private inner class IncomingHandler(looper: android.os.Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            dispatchIncomingMessage(message)
        }
    }

    /**
     * Decodes one service message. Internal visibility allows deterministic transport tests
     * without starting a foreground Android Service or relying on real Binder scheduling.
     */
    internal fun dispatchIncomingMessage(message: Message) {
        val data = message.data ?: Bundle()
        when (message.what) {
            RuntimeIpcProtocol.MSG_RESULT,
            RuntimeIpcProtocol.MSG_ERROR -> handleRequestResponse(
                data = data,
                isError = message.what == RuntimeIpcProtocol.MSG_ERROR,
            )
            RuntimeIpcProtocol.MSG_SESSION_STATE -> handleSessionState(data)
            RuntimeIpcProtocol.MSG_SESSION_OUTPUT -> handleSessionOutput(data)
            RuntimeIpcProtocol.MSG_SESSION_OUTPUT_GAP -> handleSessionOutputGap(data)
            RuntimeIpcProtocol.MSG_COMMAND_OUTPUT -> handleCommandOutput(data)
            RuntimeIpcProtocol.MSG_COMMAND_RESULT -> handleCommandResult(data)
            RuntimeIpcProtocol.MSG_SESSION_EXITED -> handleSessionExited(data)
        }
    }

    private fun handleRequestResponse(data: Bundle, isError: Boolean) {
        val requestId = data.getString(RuntimeIpcProtocol.KEY_REQUEST_ID) ?: return
        val response = Bundle(data).apply {
            putBoolean(KEY_RESPONSE_ERROR, isError)
        }
        pendingRequests[requestId]?.complete(response)
    }

    private fun handleSessionState(data: Bundle) {
        val snapshot = parseSnapshot(data) ?: return
        val sessionId = snapshot.sessionId ?: return
        mutableSessionStates.update { current ->
            val previous = current[sessionId]
            if (previous == null || snapshot.revision >= previous.revision) {
                current + (sessionId to snapshot)
            } else {
                current
            }
        }
        publishDomainEvent(
            sessionId,
            TerminalRuntimeDomainEvent.StateChanged(
                sessionId = sessionId,
                revision = snapshot.revision,
                phase = snapshot.phase,
                processId = snapshot.processId,
                processGroupId = snapshot.processGroupId,
            ),
        )
        val event = TerminalRuntimeEvent.StateChanged(snapshot)
        publishSessionEvent(sessionId, event)
        emitEvent(event)
    }

    private fun handleSessionOutput(data: Bundle) {
        val sessionId = data.getString(RuntimeIpcProtocol.KEY_SESSION_ID) ?: return
        val sequence = data.getLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, 0L)
        val bytes = data.getByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES) ?: return
        subscriptions.compute(sessionId) { _, previous -> maxOf(previous ?: 0L, sequence) }
        val event = TerminalRuntimeEvent.Output(sessionId, sequence, bytes)
        publishSessionEvent(sessionId, event)
        emitEvent(event)
    }

    private fun handleSessionOutputGap(data: Bundle) {
        val sessionId = data.getString(RuntimeIpcProtocol.KEY_SESSION_ID) ?: return
        val firstAvailable = data.getLong(RuntimeIpcProtocol.KEY_OUTPUT_FIRST_AVAILABLE_SEQUENCE, 0L)
        publishDomainEvent(
            sessionId,
            TerminalRuntimeDomainEvent.OutputGapDetected(sessionId, firstAvailable),
        )
        val event = TerminalRuntimeEvent.OutputGap(sessionId, firstAvailable)
        publishSessionEvent(sessionId, event)
        emitEvent(event)
    }

    private fun handleCommandOutput(data: Bundle) {
        val commandId = data.getString(RuntimeIpcProtocol.KEY_COMMAND_ID) ?: return
        val streamName = data.getString(RuntimeIpcProtocol.KEY_OUTPUT_STREAM) ?: return
        val stream = runCatching { RuntimeOutputStream.valueOf(streamName) }.getOrNull() ?: return
        val bytes = data.getByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES) ?: return
        val event = RuntimeOutputEvent(
            commandId = RuntimeCommandId(commandId),
            sequence = data.getLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE),
            stream = stream,
            bytes = bytes,
            timestampEpochMillis = data.getLong(RuntimeIpcProtocol.KEY_TIMESTAMP),
        )
        val outputChannel = commandOutputFlow(commandId)
        val delivery = outputChannel.trySend(event)
        if (delivery.isFailure) {
            outputChannel.close(IOException("Command output channel is closed or exceeded its bounded capacity"))
        }
        emitEventBestEffort(
            TerminalRuntimeEvent.CommandOutput(
                commandId = commandId,
                sequence = event.sequence,
                stream = stream,
                bytes = bytes,
            ),
        )
    }

    private fun handleCommandResult(data: Bundle) {
        val commandId = data.getString(RuntimeIpcProtocol.KEY_COMMAND_ID) ?: return
        val phaseName = data.getString(RuntimeIpcProtocol.KEY_EXECUTION_PHASE) ?: return
        val phase = runCatching { RuntimeExecutionPhase.valueOf(phaseName) }.getOrNull() ?: return
        if (phase !in TERMINAL_COMMAND_PHASES) return

        val result = RuntimeCommandResult(
            commandId = RuntimeCommandId(commandId),
            phase = phase,
            exitStatus = if (data.containsKey(RuntimeIpcProtocol.KEY_EXIT_CODE)) {
                data.getInt(RuntimeIpcProtocol.KEY_EXIT_CODE)
            } else null,
            startedAtEpochMillis = null,
            completedAtEpochMillis = data.getLong(RuntimeIpcProtocol.KEY_COMPLETED_AT),
            stdoutBytes = data.getLong(RuntimeIpcProtocol.KEY_STDOUT_BYTES),
            stderrBytes = data.getLong(RuntimeIpcProtocol.KEY_STDERR_BYTES),
            outputTruncated = data.getBoolean(RuntimeIpcProtocol.KEY_OUTPUT_TRUNCATED),
            errorCode = data.getString(RuntimeIpcProtocol.KEY_ERROR_CODE),
            errorMessage = data.getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE),
        )
        commandResultFlow(commandId).tryEmit(result)
        commandOutputFlow(commandId).close()
        emitEventBestEffort(TerminalRuntimeEvent.CommandCompleted(result))
    }

    private fun handleSessionExited(data: Bundle) {
        val sessionId = data.getString(RuntimeIpcProtocol.KEY_SESSION_ID) ?: return
        val exitCode = data.getInt(RuntimeIpcProtocol.KEY_EXIT_CODE)
        publishDomainEvent(sessionId, TerminalRuntimeDomainEvent.Exited(sessionId, exitCode))
        val event = TerminalRuntimeEvent.Exited(sessionId, exitCode)
        publishSessionEvent(sessionId, event)
        emitEvent(event)
    }

    private fun sessionEventFlow(sessionId: String): MutableSharedFlow<TerminalRuntimeEvent> =
        synchronized(sessionFlowLock) {
            check(!isClosed) { "TerminalRuntimeClient is closed" }
            sessionEventFlows[sessionId]?.let { return@synchronized it }

            while (sessionEventFlows.size >= MAX_RETAINED_SESSION_FLOWS) {
                val inactiveEntry = sessionEventFlows.entries.firstOrNull {
                    (sessionActiveCollectors[it.key] ?: 0) == 0
                } ?: throw IllegalStateException(
                    "Terminal runtime reached the retained session event limit; " +
                        "release inactive session streams before opening another session",
                )
                sessionEventFlows.remove(inactiveEntry.key)
                sessionActiveCollectors.remove(inactiveEntry.key)
                sessionDroppedOutputThrough.remove(inactiveEntry.key)
            }

            MutableSharedFlow<TerminalRuntimeEvent>(replay = SESSION_EVENT_REPLAY).also {
                sessionEventFlows[sessionId] = it
            }
        }

    private fun publishDomainEvent(sessionId: String, event: TerminalRuntimeDomainEvent) {
        if (domainEventHub.tryPublish(sessionId, event) is DeliveryResult.Rejected) {
            mutableDomainEventDeliveryFailures.update { current ->
                if (current == Long.MAX_VALUE) current else current + 1L
            }
        }
    }

    /**
     * Session output is lossless and ordered. SharedFlow replay is bounded by event count;
     * when an active collector falls behind, the dedicated IPC handler applies suspending
     * backpressure rather than silently dropping PTY output.
     */
    private fun publishSessionEvent(sessionId: String, event: TerminalRuntimeEvent) {
        val flow = synchronized(sessionFlowLock) { sessionEventFlows[sessionId] } ?: return
        if (event is TerminalRuntimeEvent.Output && flow.subscriptionCount.value == 0 &&
            flow.replayCache.size >= SESSION_EVENT_REPLAY
        ) {
            val oldestOutput = flow.replayCache.firstOrNull() as? TerminalRuntimeEvent.Output
            if (oldestOutput != null) {
                sessionDroppedOutputThrough.merge(sessionId, oldestOutput.sequence) { previous, current ->
                    maxOf(previous, current)
                }
            }
        }
        runBlocking { flow.emit(copyForSubscriber(event)) }
    }

    private fun copyForSubscriber(event: TerminalRuntimeEvent): TerminalRuntimeEvent =
        when (event) {
            is TerminalRuntimeEvent.Output -> event.copy(bytes = event.bytes.copyOf())
            else -> event
        }

    private fun commandOutputFlow(commandId: String): Channel<RuntimeOutputEvent> {
        registerCommandFlow(commandId)
        return commandOutputs.computeIfAbsent(commandId) {
            Channel(capacity = COMMAND_OUTPUT_REPLAY)
        }
    }

    private fun commandResultFlow(commandId: String): MutableSharedFlow<RuntimeCommandResult> {
        registerCommandFlow(commandId)
        return commandResults.computeIfAbsent(commandId) {
            MutableSharedFlow(replay = 1, extraBufferCapacity = 1)
        }
    }

    private fun registerCommandFlow(commandId: String) {
        if (knownCommandIds.add(commandId)) {
            commandFlowOrder.add(commandId)
        }
        while (commandFlowOrder.size > MAX_RETAINED_COMMAND_FLOWS) {
            val expired = commandFlowOrder.poll() ?: break
            knownCommandIds.remove(expired)
            commandOutputs.remove(expired)?.close(IOException("Command output stream was evicted from the bounded retention window"))
            commandResults.remove(expired)
        }
    }

    private fun parseSnapshot(data: Bundle): TerminalSessionSnapshot? {
        val sessionId = data.getString(RuntimeIpcProtocol.KEY_SESSION_ID) ?: return null
        val phaseName = data.getString(RuntimeIpcProtocol.KEY_PHASE) ?: return null
        val phase = runCatching { TerminalSessionPhase.valueOf(phaseName) }.getOrNull() ?: return null
        return TerminalSessionSnapshot(
            sessionId = sessionId,
            rootfsId = data.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID),
            revision = data.getLong(RuntimeIpcProtocol.KEY_REVISION),
            phase = phase,
            processId = data.getIntOrNull(RuntimeIpcProtocol.KEY_PROCESS_ID),
            processGroupId = data.getIntOrNull(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID),
            exitCode = data.getIntOrNull(RuntimeIpcProtocol.KEY_EXIT_CODE),
            message = data.getString(RuntimeIpcProtocol.KEY_MESSAGE).orEmpty(),
            errorCode = data.getString(RuntimeIpcProtocol.KEY_ERROR_CODE),
            errorMessage = data.getString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE),
            createdAtEpochMillis = null,
            updatedAtEpochMillis = System.currentTimeMillis(),
        )
    }

    /**
     * Command-specific flows are authoritative. The aggregate event stream is
     * best-effort for command events so an uncollected aggregate stream cannot
     * block the Binder handler and prevent command cancellation/result delivery.
     */
    private fun emitEventBestEffort(event: TerminalRuntimeEvent) {
        if (!isClosed) eventChannel.trySend(event)
    }

    private fun emitEvent(event: TerminalRuntimeEvent) {
        if (isClosed) return
        val send = {
            try {
                runBlocking { eventChannel.send(event) }
            } catch (_: Throwable) {
                Unit
            }
        }
        if (Looper.myLooper() == incomingThread.looper) {
            send()
        } else {
            incomingHandler.post { send() }
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        clientClosed.value = true
        pendingRequests.values.forEach { it.cancel() }
        pendingRequests.clear()
        commandOutputs.values.forEach { it.close(IOException("TerminalRuntimeClient is closed")) }
        commandOutputs.clear()
        commandResults.clear()
        knownCommandIds.clear()
        commandFlowOrder.clear()
        synchronized(sessionFlowLock) {
            sessionEventFlows.clear()
            // Active collectors own their count until their Flow finally blocks run. Clearing
            // this map here races those finalizers and causes an artificial underflow.
            sessionActiveCollectors.entries.removeAll { it.value == 0 }
        }
        sessionDroppedOutputThrough.clear()
        domainEventHub.close()
        eventChannel.close()
        remoteMessenger = null
        if (isBound) {
            runCatching { appContext.unbindService(serviceConnection) }
            isBound = false
        }
        incomingThread.quitSafely()
    }

    private fun Bundle.getIntOrNull(key: String): Int? =
        if (containsKey(key)) getInt(key) else null

    private companion object {
        const val KEY_RESPONSE_ERROR = "_runtime_response_error"
        const val CONNECT_TIMEOUT_MILLIS = 15_000L
        const val REQUEST_TIMEOUT_MILLIS = 15_000L
        const val SESSION_START_TIMEOUT_MILLIS = 75_000L
        const val COMMAND_START_TIMEOUT_MILLIS = 30_000L
        const val MAX_COMMAND_ARGUMENT_COUNT = 4096
        const val COMMAND_OUTPUT_REPLAY = 256
        const val MAX_RETAINED_COMMAND_FLOWS = 256
        const val SESSION_EVENT_REPLAY = 16
        const val MAX_RETAINED_SESSION_FLOWS = 64
        const val EVENT_BUFFER_CAPACITY = 64
        const val MAX_ARGUMENT_COUNT = 256
        const val MAX_ENVIRONMENT_COUNT = 256
        val TERMINAL_COMMAND_PHASES = setOf(
            RuntimeExecutionPhase.SUCCEEDED,
            RuntimeExecutionPhase.FAILED,
            RuntimeExecutionPhase.CANCELLED,
            RuntimeExecutionPhase.TIMED_OUT,
        )
    }
}
