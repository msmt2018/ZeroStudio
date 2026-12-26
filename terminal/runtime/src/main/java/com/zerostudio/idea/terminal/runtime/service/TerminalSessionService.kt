package com.zerostudio.idea.terminal.runtime.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.system.OsConstants
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsLeaseManager
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionSnapshot
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionStateMachine
import com.zerostudio.idea.terminal.terminal.PtyProcess
import com.zerostudio.idea.terminal.terminal.PtyProcessListener
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns interactive Linux processes in the isolated :terminal_sessions process.
 *
 * UI clients only exchange primitive Messenger messages. No TerminalSession,
 * PTY descriptor, process handle, StateFlow or Rootfs lease crosses the process
 * boundary. The Rootfs shared lease remains held until the PTY descriptor and
 * output reader have both been closed.
 */
class TerminalSessionService : Service() {
    private val ipcThread = HandlerThread("terminal-runtime-ipc").apply { start() }
    private val registry by lazy { RootfsRegistry(applicationContext) }
    private val chrootBackend by lazy { ChrootBackend() }
    private val backendRegistry by lazy { TerminalBackendRegistry(listOf(ProotBackend(), ProrootBackend(), chrootBackend)) }
    private val leaseManager by lazy { RootfsLeaseManager(File(filesDir, "LinuxSystem")) }
    private val sessions = ConcurrentHashMap<String, RuntimeSession>()
    private val startupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "terminal-runtime-session-startup").apply { isDaemon = true }
    }
    private val messenger by lazy { Messenger(IncomingHandler(ipcThread.looper)) }

    override fun onCreate() {
        super.onCreate()
        RuntimeNotificationFactory.ensureChannel(
            this,
            RuntimeNotificationFactory.SESSION_CHANNEL_ID,
            "Linux terminal sessions",
        )
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START) {
            promoteForeground("Linux terminal runtime", "Terminal runtime is available")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        sessions.values.forEach { it.startupCancelled.set(true) }
        startupExecutor.shutdownNow()
        val active = sessions.values.toList()
        val cleanup = Thread({
            active.forEach { session ->
                runCatching { session.process?.close() }
                if (!session.machine.snapshot.value.isTerminal) {
                    runCatching {
                        if (session.machine.snapshot.value.phase == TerminalSessionPhase.RUNNING) {
                            session.machine.transition(session.sessionId, TerminalSessionPhase.STOPPING, "Service is shutting down")
                        }
                    }
                }
                if ((session.process?.areResourcesClosed() == true || session.process == null) &&
                    session.cleanupConfirmed.get()
                ) {
                    runCatching { session.lease.close() }
                }
            }
        }, "terminal-runtime-shutdown")
        cleanup.start()
        runCatching { cleanup.join(SHUTDOWN_WAIT_MILLIS) }
        runCatching { startupExecutor.awaitTermination(SHUTDOWN_WAIT_MILLIS, TimeUnit.MILLISECONDS) }
        ipcThread.quitSafely()
        super.onDestroy()
    }

    private fun promoteForeground(title: String, text: String) {
        val notification = RuntimeNotificationFactory.build(
            this,
            RuntimeNotificationFactory.SESSION_CHANNEL_ID,
            title,
            text,
            NOTIFICATION_ID,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private inner class IncomingHandler(looper: android.os.Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            val replyTo = message.replyTo
            val request = message.data ?: Bundle()
            when (message.what) {
                RuntimeIpcProtocol.MSG_LIST_ROOTFS -> listRootfs(replyTo, request)
                RuntimeIpcProtocol.MSG_LIST_BACKENDS -> listBackends(replyTo, request)
                RuntimeIpcProtocol.MSG_START_SESSION -> enqueueSessionStart(replyTo, request)
                RuntimeIpcProtocol.MSG_STOP_SESSION -> stopSession(replyTo, request)
                RuntimeIpcProtocol.MSG_WRITE_SESSION -> writeSession(replyTo, request)
                RuntimeIpcProtocol.MSG_RESIZE_SESSION -> resizeSession(replyTo, request)
                RuntimeIpcProtocol.MSG_SIGNAL_SESSION -> signalSession(replyTo, request)
                RuntimeIpcProtocol.MSG_SUBSCRIBE_SESSION -> subscribe(replyTo, request)
                RuntimeIpcProtocol.MSG_UNSUBSCRIBE_SESSION -> unsubscribe(replyTo, request)
                else -> sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "Unknown terminal runtime request")
            }
        }
    }

    private fun listRootfs(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        runCatching { registry.listInstalled().map { it.rootfsId } }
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
        if (replyTo == null) return
        val descriptors = backendRegistry.descriptors()
        sendResult(replyTo, request) {
            putStringArrayList(
                RuntimeIpcProtocol.KEY_BACKEND_IDS,
                ArrayList(descriptors.map { it.id.persistedValue }),
            )
            putStringArrayList(
                RuntimeIpcProtocol.KEY_BACKEND_ROOT_IDS,
                ArrayList(descriptors.filter { it.requiresRoot }.map { it.id.persistedValue }),
            )
            putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
        }
    }

    private fun enqueueSessionStart(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        val requestCopy = Bundle(request)
        runCatching {
            startupExecutor.execute { startSession(replyTo, requestCopy) }
        }.onFailure { error ->
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SERVICE_STOPPING, error.message ?: "Terminal runtime is stopping")
        }
    }

    private fun startSession(replyTo: Messenger?, request: Bundle) {
        if (replyTo == null) return
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)?.takeIf(String::isNotBlank)
        val rootfsId = request.getString(RuntimeIpcProtocol.KEY_ROOTFS_ID)?.takeIf(String::isNotBlank)
        if (sessionId == null || rootfsId == null) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "session_id and rootfs_id are required")
            return
        }
        if (sessions.containsKey(sessionId)) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_EXISTS, "Session already exists: $sessionId")
            return
        }

        val rootfs = runCatching { registry.findInstalled(rootfsId) }.getOrNull()
        if (rootfs == null) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_ROOTFS_NOT_FOUND, "No verified Rootfs matches $rootfsId")
            return
        }
        val requestedBackendValue = request.getString(RuntimeIpcProtocol.KEY_SESSION_BACKEND_ID)
        val backendId = if (requestedBackendValue.isNullOrBlank()) {
            TerminalBackendId.fromPersistedValue(rootfs.backendId)
        } else {
            TerminalBackendId.fromPersistedValue(requestedBackendValue)
        }
        if (backendId == null) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_PTY_START_FAILED, "Unsupported terminal backend: ${requestedBackendValue ?: rootfs.backendId}")
            return
        }
        if (backendId != TerminalBackendId.CHROOT && chrootBackend.hasOrphanedNamespaces(filesDir)) {
            sendError(
                replyTo,
                request,
                "CHROOT_NAMESPACE_ORPHANED",
                "A previous Chroot session left an isolated mount namespace. Select Chroot and confirm root access to recover it before starting another backend.",
            )
            return
        }
        val args = request.getStringArrayList(RuntimeIpcProtocol.KEY_ARGUMENTS)?.toList().orEmpty()
        val guestCommand = request.getStringArrayList(RuntimeIpcProtocol.KEY_GUEST_COMMAND)?.toList().orEmpty()
        val workingDirectory = request.getString(RuntimeIpcProtocol.KEY_WORKING_DIRECTORY)
            ?.takeIf(String::isNotBlank)
            ?: filesDir.absolutePath
        val environment = request.getStringArrayList(RuntimeIpcProtocol.KEY_ENVIRONMENT)?.toList().orEmpty()
        if (environment.any { !it.substringBefore('=', "").matches(ENVIRONMENT_NAME) || '=' !in it }) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "Environment entries must use KEY=value syntax")
            return
        }
        if (backendId == TerminalBackendId.CHROOT &&
            !request.getBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, false)
        ) {
            sendError(replyTo, request, "ROOT_CONSENT_REQUIRED", "Chroot requires explicit user confirmation before requesting root access")
            return
        }
        val rows = request.getInt(RuntimeIpcProtocol.KEY_ROWS, DEFAULT_ROWS).coerceIn(2, MAX_ROWS)
        val columns = request.getInt(RuntimeIpcProtocol.KEY_COLUMNS, DEFAULT_COLUMNS).coerceIn(2, MAX_COLUMNS)

        val machine = TerminalSessionStateMachine()
        val lease = try {
            machine.begin(sessionId, rootfsId)
            machine.transition(sessionId, TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquiring Rootfs shared lease")
            leaseManager.acquireShared(rootfsId)
        } catch (error: Throwable) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_ROOTFS_BUSY, error.message ?: "Unable to acquire Rootfs lease")
            return
        }

        val record = RuntimeSession(sessionId, rootfsId, machine, lease).apply {
            startupThread = Thread.currentThread()
        }
        if (sessions.putIfAbsent(sessionId, record) != null) {
            lease.close()
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_EXISTS, "Session already exists: $sessionId")
            return
        }
        record.subscribers.add(replyTo)
        var launchPlan: BackendLaunchPlan? = null

        try {
            machine.transition(sessionId, TerminalSessionPhase.PREPARING_RUNTIME, "Preparing ${backendId.persistedValue} runtime")
            val launcherScript = if (backendId == TerminalBackendId.CHROOT) {
                null
            } else {
                BackendLauncherAssets.ensureInstalled(this, backendId)
            }
            val preparedLaunchPlan = backendRegistry.require(backendId).createLaunchPlan(
                RootfsBackendLaunchRequest(
                    sessionId = sessionId,
                    rootfsId = rootfsId,
                    rootfsDirectory = File(rootfs.absolutePath),
                    appFilesDirectory = filesDir,
                    nativeLibraryDirectory = File(applicationInfo.nativeLibraryDir),
                    workingDirectory = File(workingDirectory),
                    arguments = args,
                    environment = environment,
                    rows = rows,
                    columns = columns,
                    architecture = rootfs.architecture,
                    rootAccessConfirmed = request.getBoolean(RuntimeIpcProtocol.KEY_ROOT_ACCESS_CONFIRMED, false),
                    guestCommand = guestCommand,
                    launcherScript = launcherScript,
                ),
            )
            launchPlan = preparedLaunchPlan
            if (backendId == TerminalBackendId.CHROOT) {
                chrootBackend.drainRecoveredSessionIds().forEach { recoveredSessionId ->
                    sessions[recoveredSessionId]?.let { recovered ->
                        recovered.cleanupConfirmed.set(true)
                        recovered.lease.close()
                        publishState(recovered)
                    }
                }
            }
            check(!record.startupCancelled.get()) { "Session startup was cancelled" }
            machine.transition(sessionId, TerminalSessionPhase.STARTING_PTY, "Creating PTY and starting ${backendId.persistedValue}")
            val process = PtyProcess.start(
                preparedLaunchPlan.executable.absolutePath,
                preparedLaunchPlan.workingDirectory.absolutePath,
                preparedLaunchPlan.arguments.toTypedArray(),
                preparedLaunchPlan.environment.toTypedArray(),
                rows,
                columns,
                object : PtyProcessListener {
                    override fun onProcessStarted(processId: Int, processGroupId: Int) {
                        machine.attachProcess(sessionId, processId, processGroupId)
                        publishState(record)
                    }

                    override fun onOutput(data: ByteArray, length: Int) {
                        publishOutput(record, data, length)
                    }

                    override fun onProcessExited(processId: Int, exitCode: Int) {
                        // A PTY leader may exit while a child remains in its process group.
                        // Reap the group before backend teardown and Rootfs lease release.
                        runCatching { android.system.Os.kill(-processId, OsConstants.SIGKILL) }
                        val cleanupResult = runCatching { launchPlan?.cleanupResources() }
                        if (cleanupResult.isSuccess) {
                            record.cleanupConfirmed.set(true)
                            val snapshot = machine.snapshot.value
                            if (snapshot.isActive || snapshot.phase == TerminalSessionPhase.FAILED) {
                                runCatching {
                                    machine.markTerminated(sessionId, exitCode, "${backendId.persistedValue} process exited and backend resources were released")
                                }
                            }
                            record.lease.close()
                        } else {
                            record.cleanupConfirmed.set(false)
                            val snapshot = machine.snapshot.value
                            if (snapshot.isActive) {
                                runCatching {
                                    machine.markOrphaned(
                                        sessionId,
                                        "Backend cleanup could not be confirmed: ${cleanupResult.exceptionOrNull()?.message}",
                                    )
                                }
                            }
                        }
                        publishState(record)
                        publishExit(record, exitCode)
                    }

                    override fun onProcessError(processId: Int, message: String, cause: Throwable?) {
                        val snapshot = machine.snapshot.value
                        if (snapshot.isActive) {
                            runCatching { machine.fail(sessionId, "PTY_IO_ERROR", message) }
                        }
                        publishState(record)
                        val process = record.process
                        if (process != null) {
                            process.signal(OsConstants.SIGKILL)
                        } else {
                            runCatching { android.system.Os.kill(-processId, OsConstants.SIGKILL) }
                                .recoverCatching { android.system.Os.kill(processId, OsConstants.SIGKILL) }
                        }
                    }
                },
            )
            record.process = process
            record.startupThread = null
            if (record.startupCancelled.get()) {
                runCatching { process.close() }
            }
            publishState(record)
            sendResult(replyTo, request) {
                putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true)
                putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
                putInt(RuntimeIpcProtocol.KEY_PROCESS_ID, process.processId)
                putInt(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID, process.processGroupId)
            }
        } catch (error: Throwable) {
            record.startupThread = null
            val cleanupResult = runCatching { launchPlan?.cleanupResources() }
            if (cleanupResult.isSuccess) {
                record.cleanupConfirmed.set(true)
                if (machine.snapshot.value.isActive) {
                    runCatching { machine.fail(sessionId, RuntimeIpcProtocol.ERROR_PTY_START_FAILED, error.message ?: "PTY start failed") }
                }
                record.lease.close()
                sessions.remove(sessionId, record)
            } else {
                if (machine.snapshot.value.isActive) {
                    runCatching {
                        machine.markOrphaned(
                            sessionId,
                            "Startup failed and backend cleanup could not be confirmed: ${cleanupResult.exceptionOrNull()?.message}",
                        )
                    }
                }
            }
            val errorCode = (error as? com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException)?.code
                ?: RuntimeIpcProtocol.ERROR_PTY_START_FAILED
            sendError(replyTo, request, errorCode, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun stopSession(replyTo: Messenger?, request: Bundle) {
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
        val record = sessionId?.let(sessions::get)
        if (record == null) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_FOUND, "Session does not exist")
            return
        }
        val current = record.machine.snapshot.value
        if (current.isActive && current.phase != TerminalSessionPhase.STOPPING) {
            runCatching {
                record.machine.transition(sessionId, TerminalSessionPhase.STOPPING, "Stopping PTY process group")
            }.onFailure {
                sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_RUNNING, it.message ?: "Session cannot be stopped")
                return
            }
        }
        val process = record.process
        if (process == null) {
            record.startupCancelled.set(true)
            record.startupThread?.interrupt()
            sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
            return
        }
        process.close()
        if (process.isAlive || !process.areResourcesClosed()) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_RUNNING, "PTY process or output reader did not terminate; Rootfs lease is retained")
        } else {
            sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
        }
    }

    private fun writeSession(replyTo: Messenger?, request: Bundle) {
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
        val record = sessionId?.let(sessions::get)
        val bytes = request.getByteArray(RuntimeIpcProtocol.KEY_INPUT_BYTES)
        if (record == null || record.process?.isAlive != true) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_RUNNING, "Session is not running")
            return
        }
        if (bytes == null || bytes.size > RuntimeIpcProtocol.MAX_IPC_INPUT_CHUNK_BYTES) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "input_bytes is required and must not exceed the PTY frame limit")
            return
        }
        runCatching { record.process?.write(bytes, 0, bytes.size) }
            .onSuccess { sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) } }
            .onFailure { sendError(replyTo, request, "PTY_WRITE_FAILED", it.message ?: "Unable to write PTY input") }
    }

    private fun resizeSession(replyTo: Messenger?, request: Bundle) {
        val record = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)?.let(sessions::get)
        val process = record?.process
        if (process == null || !process.isAlive) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_RUNNING, "Session is not running")
            return
        }
        runCatching {
            process.resize(
                request.getInt(RuntimeIpcProtocol.KEY_ROWS, DEFAULT_ROWS).coerceIn(2, MAX_ROWS),
                request.getInt(RuntimeIpcProtocol.KEY_COLUMNS, DEFAULT_COLUMNS).coerceIn(2, MAX_COLUMNS),
                request.getInt(RuntimeIpcProtocol.KEY_CELL_WIDTH, 0).coerceAtLeast(0),
                request.getInt(RuntimeIpcProtocol.KEY_CELL_HEIGHT, 0).coerceAtLeast(0),
            )
        }.onSuccess {
            sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
        }.onFailure {
            sendError(replyTo, request, "PTY_RESIZE_FAILED", it.message ?: "Unable to resize PTY")
        }
    }

    private fun signalSession(replyTo: Messenger?, request: Bundle) {
        val record = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)?.let(sessions::get)
        val process = record?.process
        val signal = request.getInt(RuntimeIpcProtocol.KEY_SIGNAL, -1)
        val allowedSignals = setOf(
            OsConstants.SIGINT,
            OsConstants.SIGTERM,
            OsConstants.SIGKILL,
            OsConstants.SIGSTOP,
            OsConstants.SIGCONT,
            OsConstants.SIGHUP,
        )
        if (process == null || !process.isAlive) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_RUNNING, "Session is not running")
            return
        }
        if (signal !in allowedSignals) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_INVALID_REQUEST, "Signal is not allowed")
            return
        }
        if (process.signal(signal)) {
            sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
        } else {
            sendError(replyTo, request, "PTY_SIGNAL_FAILED", "Unable to signal PTY process group")
        }
    }

    private fun subscribe(replyTo: Messenger?, request: Bundle) {
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
        val record = sessionId?.let(sessions::get)
        if (replyTo == null || record == null) {
            sendError(replyTo, request, RuntimeIpcProtocol.ERROR_SESSION_NOT_FOUND, "Session does not exist")
            return
        }
        synchronized(record.outputLock) {
            record.subscribers.add(replyTo)
            sendSnapshot(replyTo, record.machine.snapshot.value)
            val lastSeen = request.getLong(RuntimeIpcProtocol.KEY_LAST_OUTPUT_SEQUENCE, 0L).coerceAtLeast(0L)
            val firstAvailable = record.outputFrames.firstOrNull()?.sequence
                ?: (record.outputSequence.get() + 1L)
            if (lastSeen + 1L < firstAvailable) {
                val gap = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_OUTPUT_GAP)
                gap.data = Bundle().apply {
                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, record.sessionId)
                    putLong(RuntimeIpcProtocol.KEY_OUTPUT_FIRST_AVAILABLE_SEQUENCE, firstAvailable)
                }
                runCatching { replyTo.send(gap) }
            }
            record.outputFrames.filter { it.sequence > lastSeen }.forEach { frame ->
                try {
                    sendOutput(replyTo, record.sessionId, frame)
                } catch (_: android.os.RemoteException) {
                    record.subscribers.remove(replyTo)
                }
            }
        }
    }

    private fun unsubscribe(replyTo: Messenger?, request: Bundle) {
        val sessionId = request.getString(RuntimeIpcProtocol.KEY_SESSION_ID)
        val record = sessionId?.let(sessions::get)
        if (record != null && replyTo != null) record.subscribers.remove(replyTo)
        sendResult(replyTo, request) { putBoolean(RuntimeIpcProtocol.KEY_ACCEPTED, true) }
    }

    private fun publishOutput(record: RuntimeSession, data: ByteArray, length: Int) {
        if (length <= 0 || length > RuntimeIpcProtocol.MAX_IPC_OUTPUT_CHUNK_BYTES) return
        synchronized(record.outputLock) {
            val frame = OutputFrame(record.outputSequence.incrementAndGet(), data.copyOf(length))
            record.outputFrames.addLast(frame)
            record.bufferedOutputBytes += frame.bytes.size
            while (record.bufferedOutputBytes > MAX_RECONNECT_BUFFER_BYTES && record.outputFrames.isNotEmpty()) {
                record.bufferedOutputBytes -= record.outputFrames.removeFirst().bytes.size
            }
            record.subscribers.forEach { subscriber ->
                try {
                    sendOutput(subscriber, record.sessionId, frame)
                } catch (_: android.os.RemoteException) {
                    record.subscribers.remove(subscriber)
                }
            }
        }
    }

    private fun sendOutput(target: Messenger, sessionId: String, frame: OutputFrame) {
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_OUTPUT)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
            putLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, frame.sequence)
            putByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES, frame.bytes)
        }
        target.send(message)
    }

    private fun publishState(record: RuntimeSession) {
        val snapshot = record.machine.snapshot.value
        record.subscribers.forEach { subscriber -> sendSnapshot(subscriber, snapshot) }
    }

    private fun sendSnapshot(target: Messenger, snapshot: TerminalSessionSnapshot) {
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_STATE)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, snapshot.sessionId)
            putString(RuntimeIpcProtocol.KEY_ROOTFS_ID, snapshot.rootfsId)
            putString(RuntimeIpcProtocol.KEY_PHASE, snapshot.phase.name)
            putLong(RuntimeIpcProtocol.KEY_REVISION, snapshot.revision)
            putString(RuntimeIpcProtocol.KEY_MESSAGE, snapshot.message)
            snapshot.processId?.let { putInt(RuntimeIpcProtocol.KEY_PROCESS_ID, it) }
            snapshot.processGroupId?.let { putInt(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID, it) }
            snapshot.exitCode?.let { putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, it) }
            snapshot.errorCode?.let { putString(RuntimeIpcProtocol.KEY_ERROR_CODE, it) }
            snapshot.errorMessage?.let { putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, it) }
        }
        try {
            target.send(message)
        } catch (_: android.os.RemoteException) {
            snapshot.sessionId?.let { sessions[it]?.subscribers?.remove(target) }
        }
    }

    private fun publishExit(record: RuntimeSession, exitCode: Int) {
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_EXITED)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_SESSION_ID, record.sessionId)
            putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, exitCode)
        }
        record.subscribers.forEach { subscriber ->
            try {
                subscriber.send(message)
            } catch (_: android.os.RemoteException) {
                record.subscribers.remove(subscriber)
            }
        }
    }

    private fun sendResult(target: Messenger?, request: Bundle, fill: Bundle.() -> Unit = {}) {
        if (target == null) return
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_RESULT)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            fill()
        }
        try {
            target.send(message)
        } catch (_: android.os.RemoteException) {
            Unit
        }
    }

    private fun sendError(target: Messenger?, request: Bundle, code: String, description: String) {
        if (target == null) return
        val message = Message.obtain(null, RuntimeIpcProtocol.MSG_ERROR)
        message.data = Bundle().apply {
            putString(RuntimeIpcProtocol.KEY_REQUEST_ID, request.getString(RuntimeIpcProtocol.KEY_REQUEST_ID))
            putString(RuntimeIpcProtocol.KEY_ERROR_CODE, code)
            putString(RuntimeIpcProtocol.KEY_ERROR_MESSAGE, description)
        }
        try {
            target.send(message)
        } catch (_: android.os.RemoteException) {
            Unit
        }
    }

    private fun containsRootfsArgument(arguments: Array<String>, rootfsPath: String): Boolean =
        arguments.indices.any { index ->
            arguments[index] == "-r" && arguments.getOrNull(index + 1) == rootfsPath
        }

    private class RuntimeSession(
        val sessionId: String,
        val rootfsId: String,
        val machine: TerminalSessionStateMachine,
        val lease: RootfsLeaseManager.Lease,
    ) {
        @Volatile
        var process: PtyProcess? = null
        val outputSequence = AtomicLong(0L)
        val outputLock = Any()
        val outputFrames = ArrayDeque<OutputFrame>()
        var bufferedOutputBytes: Int = 0
        val subscribers = CopyOnWriteArraySet<Messenger>()
        val startupCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val cleanupConfirmed = java.util.concurrent.atomic.AtomicBoolean(false)
        @Volatile var startupThread: Thread? = null
    }

    private data class OutputFrame(
        val sequence: Long,
        val bytes: ByteArray,
    )

    companion object {
        const val ACTION_START = "com.zerostudio.idea.terminal.runtime.action.START_TERMINAL_SESSION_SERVICE"
        private const val NOTIFICATION_ID = 7311
        private const val DEFAULT_ROWS = 24
        private const val DEFAULT_COLUMNS = 80
        private const val MAX_ROWS = 512
        private const val MAX_COLUMNS = 512
        private const val SHUTDOWN_WAIT_MILLIS = 4_500L
        private const val MAX_RECONNECT_BUFFER_BYTES = 256 * 1024
        private val ENVIRONMENT_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}
