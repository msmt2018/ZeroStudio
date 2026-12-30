package com.zerostudio.idea.terminal.runtime.service

import android.os.Bundle
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.zerostudio.idea.terminal.runtime.api.PtyEvent
import com.zerostudio.idea.terminal.runtime.api.PtySize
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionManager
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionSnapshot
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionSnapshot
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Translates primitive Messenger IPC into public Runtime session & PTY contracts.
 * Supports multi-client state broadcast on reconnect and IBinder.DeathRecipient cleanup.
 */
class RuntimeSessionIpcAdapter(
    private val sessions: RuntimeSessionManager,
    private val ptyController: RuntimePtyController,
    private val rootfsCatalog: RootfsRegistry,
    private val authorizationProvider: RuntimeBackendAuthorizationProvider,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    private val ownerJob = SupervisorJob()
    private val scope = CoroutineScope(ownerJob + dispatcher)
    private val sessionHandles = ConcurrentHashMap<String, RuntimeSessionHandle>()
    private val ptyHandles = ConcurrentHashMap<String, RuntimePtyHandle>()
    private val latestSnapshots = ConcurrentHashMap<String, RuntimeSessionSnapshot>()
    private val stateSubscribers = ConcurrentHashMap<String, CopyOnWriteArraySet<Messenger>>()
    private val subscriptions = ConcurrentHashMap<String, Subscription>()
    private val deathRecipients = ConcurrentHashMap<IBinder, IBinder.DeathRecipient>()
    private val closed = AtomicBoolean(false)
    private val closeCompletion = CompletableDeferred<Unit>()

    fun handle(message: Message) {
        if (closed.get()) {
            sendError(
                message.replyTo,
                message.data ?: Bundle(),
                RuntimeIpcProtocol.ERROR_SERVICE_STOPPING,
                "Terminal runtime is stopping",
            )
            return
        }
        val request = Bundle(message.data ?: Bundle())
        val replyTo = message.replyTo
        when (message.what) {
            RuntimeIpcProtocol.MSG_LIST_ROOTFS -> listRootfs(replyTo, request)
            RuntimeIpcProtocol.MSG_LIST_BACKENDS -> listBackends(replyTo, request)
            RuntimeIpcProtocol.MSG_AUTHORIZE_BACKEND -> launch(replyTo, request) { authorizeBackend(replyTo, request) }
            RuntimeIpcProtocol.MSG_START_SESSION -> launch(replyTo, request) { startSession(replyTo, request) }
            RuntimeIpcProtocol.MSG_STOP_SESSION -> launch(replyTo, request) { stopSession(replyTo, request) }
            RuntimeIpcProtocol.MSG_WRITE_SESSION -> launch(replyTo, request) { writeSession(replyTo, request) }
            RuntimeIpcProtocol.MSG_RESIZE_SESSION -> launch(replyTo, request) { resizeSession(replyTo, request) }
            RuntimeIpcProtocol.MSG_SIGNAL_SESSION -> launch(replyTo, request) { signalSession(replyTo, request) }
            RuntimeIpcProtocol.MSG_SUBSCRIBE_SESSION -> launch(replyTo, request) { subscribe(replyTo, request) }
            RuntimeIpcProtocol.MSG_UNSUBSCRIBE_SESSION -> launch(replyTo, request) { unsubscribe(replyTo, request) }
            else -> sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "Unknown terminal runtime request")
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
                    (error as? TerminalBackendException)?.code ?: "RUNTIME_REQUEST_FAILED",
                    error.message ?: error.javaClass.simpleName,
                )
            }
        }
    }

    private fun listRootfs(replyTo: Messenger?, request: Bundle) {
        runCatching { rootfsCatalog.listInstalled().map { it.rootfsId } }
            .onSuccess { ids ->
                sendResult(replyTo, request) {
                    putStringArrayList(RuntimeIpcProtocol.KEY_ROOTFS_IDS, ArrayList(ids))
                    putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                }
            }
            .onFailure { error ->
                sendError(replyTo, request, "ROOTFS_REGISTRY_READ_FAILED", error.message ?: "Unable to read Rootfs registry")
            }
    }

    private fun listBackends(replyTo: Messenger?, request: Bundle) {
        sendResult(replyTo, request) {
            putStringArrayList(RuntimeIpcProtocol.KEY_BACKEND_IDS, arrayListOf("proot", "proroot", "uproot", "chroot"))
            putStringArrayList(RuntimeIpcProtocol.KEY_BACKEND_ROOT_IDS, arrayListOf("chroot"))
            putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
        }
    }

    private suspend fun authorizeBackend(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        val rootfsId = request.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)
            ?.takeIf(String::isNotBlank)?.let(::RootfsId)
            ?: throw IllegalArgumentException("rootfs_id is required")
        val installedRootfs = rootfsCatalog.findInstalled(rootfsId.value)
            ?: throw IllegalArgumentException("Rootfs is not installed, verified or registered: $rootfsId")
        val backendId = request.getString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID)
            ?.takeIf(String::isNotBlank) ?: installedRootfs.backendId
        require(TerminalBackendId.fromPersistedValue(backendId) == TerminalBackendId.CHROOT) {
            "Only the Chroot backend requires interactive root authorization"
        }
        if (!request.getBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, false)) {
            sendError(
                replyTo,
                request,
                RuntimeIpcProtocol.ERROR_ROOT_AUTHORIZATION_REQUIRED,
                "The Chroot security disclosure must be confirmed before requesting root access",
            )
            return
        }
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
            ?.takeIf(String::isNotBlank)?.let(::RuntimeSessionId)
            ?: throw IllegalArgumentException("session_id is required")
        val clientId = request.getString(RuntimeIpcProtocol.KEY_CLIENT_ID)
            ?.takeIf(String::isNotBlank)?.let(::RuntimeClientId) ?: LEGACY_CLIENT_ID

        val authorization = authorizationProvider.authorizeChroot(
            userConfirmed = true,
            rootfsId = rootfsId,
            sessionId = sessionId,
            clientId = clientId,
        )
        if (!authorization.authorized || authorization.authorizationToken == null) {
            sendError(
                replyTo,
                request,
                RuntimeIpcProtocol.ERROR_ROOT_AUTHORIZATION_DENIED,
                "The installed root manager did not grant Chroot root access",
            )
            return
        }
        sendResult(replyTo, request) {
            putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
            putString(RuntimeIpcProtocol.KEY_BACKEND_AUTHORIZATION_TOKEN, authorization.authorizationToken)
            putLong(RuntimeIpcProtocol.KEY_BACKEND_AUTHORIZATION_EXPIRES_AT, authorization.expiresAtEpochMillis ?: 0L)
        }
    }

    private suspend fun startSession(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
            ?.takeIf(String::isNotBlank)?.let(::RuntimeSessionId)
            ?: throw IllegalArgumentException("session_id is required")
        val rootfsId = request.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)
            ?.takeIf(String::isNotBlank)?.let(::RootfsId)
            ?: throw IllegalArgumentException("rootfs_id is required")
        check(!sessionHandles.containsKey(sessionId.value)) { "Session already exists: $sessionId" }

        val requestedBackendId = request.getString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID)
            ?.takeIf(String::isNotBlank)
        val installedRootfs = rootfsCatalog.findInstalled(rootfsId.value)
            ?: throw IllegalArgumentException("Rootfs is not installed or verified: $rootfsId")
        val backendId = requestedBackendId ?: installedRootfs.backendId
        require(TerminalBackendId.fromPersistedValue(backendId) != null) {
            "Unsupported terminal backend: $backendId"
        }
        val clientId = request.getString(RuntimeIpcProtocol.KEY_CLIENT_ID)
            ?.takeIf(String::isNotBlank)?.let(::RuntimeClientId) ?: LEGACY_CLIENT_ID
        val authorizationToken = request.getString(RuntimeIpcProtocol.KEY_BACKEND_AUTHORIZATION_TOKEN)
            ?.takeIf(String::isNotBlank)
        require(TerminalBackendId.fromPersistedValue(backendId) != TerminalBackendId.CHROOT || authorizationToken != null) {
            "Chroot session requires a short-lived authorization token"
        }
        val environment = request.getStringArrayList(RuntimeIpcProtocol.KEY_ENVIRONMENT).orEmpty().associate { entry ->
            val separator = entry.indexOf('=')
            require(separator > 0) { "Environment entries must use KEY=value syntax" }
            entry.substring(0, separator) to entry.substring(separator + 1)
        }
        val backendArguments = request.getStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS)?.toList().orEmpty()
        require(backendArguments.size <= 256) {
            "Backend argument list exceeds the 256-token limit"
        }
        require(backendId.equals("uproot", ignoreCase = true) || backendArguments.isEmpty()) {
            "Only the uProot backend accepts native backend options"
        }
        val command = request.getStringArrayList(RuntimeIpcProtocol.KEY_GUEST_COMMAND)?.toList().orEmpty()
        val size = PtySize(
            rows = request.getInt(RuntimeIpcProtocol.KEY_ROWS, 24).coerceIn(2, 300),
            columns = request.getInt(RuntimeIpcProtocol.KEY_COLUMNS, 80).coerceIn(2, 500),
        )
        val runtimeRequest = RuntimeSessionRequest(
            rootfsId = rootfsId,
            purpose = RuntimeSessionPurpose.INTERACTIVE,
            lifecycle = RuntimeLifecyclePolicy.ServiceOwned,
            backendId = backendId,
            backendArguments = backendArguments,
            command = command,
            workingDirectory = request.getString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY)
                ?.takeIf(String::isNotBlank) ?: "/",
            environment = environment,
            ptySize = size,
            clientId = clientId,
            sessionId = sessionId,
            backendAuthorizationToken = authorizationToken,
        )
        registerStateSubscriber(sessionId.value, replyTo)
        val handle = sessions.create(runtimeRequest)
        try {
            sessionHandles[sessionId.value] = handle
            val pty = ptyController.create(sessionId, size)
            ptyHandles[sessionId.value] = pty
            scope.launch {
                try {
                    handle.snapshots
                        .onEach { snapshot ->
                            latestSnapshots[sessionId.value] = snapshot
                            broadcastSessionState(snapshot)
                        }
                        .takeWhile { snapshot ->
                            snapshot.phase !in TerminalSessionSnapshot.TERMINAL_PHASES
                        }
                        .collect { }
                } finally {
                    if (sessionHandles.remove(sessionId.value, handle)) {
                        subscriptions.remove(sessionId.value)?.job?.cancelAndJoin()
                        ptyHandles.remove(sessionId.value)?.close()
                        runCatching { ptyController.close(sessionId) }
                    }
                    stateSubscribers.remove(sessionId.value)
                    latestSnapshots.remove(sessionId.value)
                }
            }
            val snapshot = handle.snapshots.first {
                it.phase == TerminalSessionPhase.RUNNING ||
                    it.phase in setOf(
                        TerminalSessionPhase.FAILED,
                        TerminalSessionPhase.ORPHANED,
                        TerminalSessionPhase.TERMINATED,
                    )
            }
            check(snapshot.phase == TerminalSessionPhase.RUNNING) {
                snapshot.errorMessage ?: "Runtime session failed to start"
            }
            sendResult(replyTo, request) {
                putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId.value)
                putInt(RuntimeIpcProtocol.KEY_PROCESS_ID, snapshot.processId ?: 0)
                putInt(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID, snapshot.processGroupId ?: 0)
            }
        } catch (error: Throwable) {
            stateSubscribers.remove(sessionId.value)
            latestSnapshots.remove(sessionId.value)
            ptyHandles.remove(sessionId.value)?.close()
            sessionHandles.remove(sessionId.value)
            runCatching { handle.cancel() }
            throw error
        }
    }

    private suspend fun stopSession(replyTo: Messenger?, request: Bundle) {
        val id = requireSessionId(request)
        val handle = sessionHandles.remove(id) ?: throw IllegalArgumentException("Unknown session: $id")
        handle.cancel()
        subscriptions.remove(id)?.job?.cancelAndJoin()
        ptyHandles.remove(id)?.close()
        runCatching { ptyController.close(RuntimeSessionId(id)) }
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private suspend fun writeSession(replyTo: Messenger?, request: Bundle) {
        val id = requireSessionId(request)
        val bytes = request.getByteArray(RuntimeIpcProtocol.KEY_INPUT_BYTES)
            ?: throw IllegalArgumentException("input_bytes is required")
        require(bytes.size <= RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES)
        requirePty(id).write(bytes)
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private suspend fun resizeSession(replyTo: Messenger?, request: Bundle) {
        val id = requireSessionId(request)
        val size = PtySize(
            request.getInt(RuntimeIpcProtocol.KEY_ROWS),
            request.getInt(RuntimeIpcProtocol.KEY_COLUMNS),
            request.getInt(RuntimeIpcProtocol.KEY_CELL_WIDTH),
            request.getInt(RuntimeIpcProtocol.KEY_CELL_HEIGHT),
        )
        requirePty(id).resize(size)
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private suspend fun signalSession(replyTo: Messenger?, request: Bundle) {
        val id = requireSessionId(request)
        val signal = when (request.getInt(RuntimeIpcProtocol.KEY_SIGNAL)) {
            android.system.OsConstants.SIGHUP -> RuntimeSignal.HUP
            android.system.OsConstants.SIGINT -> RuntimeSignal.INT
            android.system.OsConstants.SIGQUIT -> RuntimeSignal.QUIT
            android.system.OsConstants.SIGKILL -> RuntimeSignal.KILL
            android.system.OsConstants.SIGTERM -> RuntimeSignal.TERM
            android.system.OsConstants.SIGSTOP -> RuntimeSignal.STOP
            android.system.OsConstants.SIGCONT -> RuntimeSignal.CONT
            android.system.OsConstants.SIGWINCH -> RuntimeSignal.WINCH
            else -> throw IllegalArgumentException("Unsupported signal")
        }
        requirePty(id).signal(signal)
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private suspend fun subscribe(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        val id = requireSessionId(request)
        val lastSequence = request.getLong(RuntimeIpcProtocol.KEY_LAST_OUTPUT_SEQUENCE, 0L).coerceAtLeast(0L)
        registerStateSubscriber(id, replyTo)
        latestSnapshots[id]?.let { sendSessionState(replyTo, it) }

        subscriptions.remove(id)?.job?.cancelAndJoin()
        val previousPty = ptyHandles.remove(id)
        val pty = ptyController.attach(RuntimeSessionId(id), lastSequence)
        ptyHandles[id] = pty
        runCatching { previousPty?.detach() }

        lateinit var subscription: Subscription
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                pty.events
                    .onEach { event ->
                        when (event) {
                            is PtyEvent.Output -> {
                                val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_OUTPUT)
                                message.data = Bundle().apply {
                                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, id)
                                    putLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, event.sequence)
                                    putByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES, event.bytes)
                                }
                                if (!send(replyTo, message)) {
                                    removeDeadSubscriber(replyTo)
                                    throw CancellationException("Subscriber disconnected")
                                }
                            }
                            is PtyEvent.OutputGap -> {
                                val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_OUTPUT_GAP)
                                message.data = Bundle().apply {
                                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, id)
                                    putLong(RuntimeIpcProtocol.KEY_OUTPUT_FIRST_AVAILABLE_SEQUENCE, event.firstAvailableSequence)
                                }
                                if (!send(replyTo, message)) {
                                    removeDeadSubscriber(replyTo)
                                    throw CancellationException("Subscriber disconnected")
                                }
                            }
                            is PtyEvent.Closed -> {
                                val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_EXITED)
                                message.data = Bundle().apply {
                                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, id)
                                    if (event.exitStatus != null) putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, event.exitStatus)
                                }
                                send(replyTo, message)
                            }
                            is PtyEvent.Error -> sendError(
                                replyTo,
                                Bundle().apply { putString(RuntimeIpcProtocol.KEY_SESSION_ID, id) },
                                event.code,
                                event.message,
                            )
                        }
                    }
                    .takeWhile { it !is PtyEvent.Closed }
                    .collect { }
            } finally {
                subscriptions.remove(id, subscription)
                ptyHandles.remove(id, pty)
                runCatching { pty.detach() }
            }
        }
        subscription = Subscription(replyTo, pty, job)
        subscriptions[id] = subscription
        job.start()
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private suspend fun unsubscribe(replyTo: Messenger?, request: Bundle) {
        val id = requireSessionId(request)
        if (replyTo != null) {
            stateSubscribers[id]?.removeIf { it.binder === replyTo.binder }
        }
        val subscription = subscriptions.remove(id)
        if (subscription != null) {
            subscription.job.cancelAndJoin()
        } else {
            ptyHandles.remove(id)?.detach()
        }
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private fun registerStateSubscriber(sessionId: String, messenger: Messenger) {
        val set = stateSubscribers.computeIfAbsent(sessionId) { CopyOnWriteArraySet() }
        set.removeIf { it.binder === messenger.binder }
        set.add(messenger)
        val binder = messenger.binder ?: return
        deathRecipients.computeIfAbsent(binder) {
            IBinder.DeathRecipient { removeDeadSubscriber(messenger) }.also { recipient ->
                runCatching { binder.linkToDeath(recipient, 0) }
            }
        }
    }

    private fun removeDeadSubscriber(dead: Messenger) {
        val binder = dead.binder
        if (binder != null) {
            deathRecipients.remove(binder)?.let { recipient ->
                runCatching { binder.unlinkToDeath(recipient, 0) }
            }
        }
        stateSubscribers.values.forEach { set ->
            set.removeIf { it.binder === binder }
        }
        subscriptions.entries.forEach { (id, sub) ->
            if (sub.replyTo.binder === binder) {
                subscriptions.remove(id, sub)
                sub.job.cancel()
            }
        }
    }

    private fun broadcastSessionState(snapshot: RuntimeSessionSnapshot) {
        val subscribers = stateSubscribers[snapshot.sessionId.value] ?: return
        subscribers.forEach { subscriber ->
            if (!sendSessionState(subscriber, snapshot)) {
                removeDeadSubscriber(subscriber)
            }
        }
    }

    private fun sendSessionState(replyTo: Messenger, snapshot: RuntimeSessionSnapshot): Boolean {
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_STATE)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, snapshot.sessionId.value)
            putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, snapshot.rootfsId.value)
            putString(RuntimeIpcProtocol.KEY_PHASE, snapshot.phase.name)
            putIntOrNull(RuntimeIpcProtocol.KEY_PROCESS_ID, snapshot.processId)
            putIntOrNull(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID, snapshot.processGroupId)
            putIntOrNull(RuntimeIpcProtocol.KEY_EXIT_CODE, snapshot.exitStatus)
            putLong(RuntimeIpcProtocol.KEY_REVISION, snapshot.revision)
            putString(RuntimeIpcProtocol.KEY_ERROR_CODE, snapshot.errorCode)
            putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, snapshot.errorMessage)
            putString(RuntimeIpcProtocol.KEY_MESSAGE, snapshot.errorMessage.orEmpty())
        }
        return send(replyTo, message)
    }

    private fun requirePty(id: String): RuntimePtyHandle =
        ptyHandles[id] ?: throw IllegalArgumentException("PTY is not attached for session: $id")

    private fun requireSessionId(request: Bundle): String =
        request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("session_id is required")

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

    private fun send(replyTo: Messenger, message: Message): Boolean =
        try {
            replyTo.send(message)
            true
        } catch (_: RemoteException) {
            false
        }

    private fun Bundle.putIntOrNull(key: String, value: Int?) {
        if (value != null) putInt(key, value)
    }

    suspend fun closeAndJoin() {
        if (!closed.compareAndSet(false, true)) {
            closeCompletion.await()
            return
        }
        try {
            ownerJob.cancelAndJoin()
            deathRecipients.forEach { (binder, recipient) ->
                runCatching { binder.unlinkToDeath(recipient, 0) }
            }
            deathRecipients.clear()
            stateSubscribers.clear()
            latestSnapshots.clear()
            subscriptions.clear()
            ptyHandles.values.toList().forEach { handle -> runCatching { handle.close() } }
            ptyHandles.clear()
            sessionHandles.clear()
            runCatching { authorizationProvider.close() }
        } finally {
            scope.cancel()
            closeCompletion.complete(Unit)
        }
    }

    override fun close() {
        runBlocking { closeAndJoin() }
    }

    private data class Subscription(
        val replyTo: Messenger,
        val pty: RuntimePtyHandle,
        val job: Job,
    )

    private companion object {
        val LEGACY_CLIENT_ID = RuntimeClientId("legacy-messenger")
    }
}