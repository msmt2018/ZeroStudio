package com.zerostudio.idea.terminal.runtime.session

import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionManager
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionSnapshot
import com.zerostudio.idea.terminal.runtime.command.RuntimeCommandExecutionCoordinator
import com.zerostudio.idea.terminal.runtime.command.RuntimeCommandProcessLease
import com.zerostudio.idea.terminal.runtime.command.RuntimeCommandProcessOutput
import com.zerostudio.idea.terminal.runtime.process.RuntimeResourceScope
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RuntimeRootfsCatalog
import com.zerostudio.idea.terminal.runtime.rootfs.RuntimeRootfsLeaseProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process abstraction implemented by the PTY/backend integration layer.
 *
 * awaitExit() must be safe for concurrent callers and complete only after the
 * process has actually exited. close() releases descriptors/readers but does not
 * imply process death. terminate() must never use a host-shell fallback.
 */
interface RuntimeSessionProcess : Closeable {
    val identity: LinuxProcessIdentity
    suspend fun awaitExit(): Int?
    suspend fun terminate(graceful: Boolean)
}

interface RuntimeSessionProcessFactory {
    suspend fun launch(sessionId: RuntimeSessionId, request: RuntimeSessionRequest, rootfs: InstalledRootfs): RuntimeSessionProcess

    suspend fun launchCommand(
        commandId: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId,
        request: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest,
        rootfs: InstalledRootfs,
    ): RuntimeSessionProcess = throw UnsupportedOperationException("Non-PTY command execution is not supported by this process factory")

    /**
     * Reattaches only when the backend can safely recover its PTY/process channel.
     * Returning null means that the process exists but its session cannot resume.
     */
    suspend fun attach(record: RuntimeSessionRecord, rootfs: InstalledRootfs): RuntimeSessionProcess?

    /**
     * Terminates a previously registered process when its PTY cannot be reattached.
     * False means process-group death could not be confirmed and its Rootfs lease
     * must remain held by the recovery owner.
     */
    suspend fun terminateOrphan(record: RuntimeSessionRecord): Boolean = false
}

/**
 * Owns process lifetime, Rootfs shared leases, state transitions, timeout,
 * cancellation, durable metadata and resource teardown for all runtime sessions.
 *
 * Backend-specific process creation is injected; this class never starts Android
 * host sh/sh -c and never falls back to a different backend.
 */
class RuntimeSessionSupervisor(
    private val rootfsRegistry: RuntimeRootfsCatalog,
    private val rootfsLeaseManager: RuntimeRootfsLeaseProvider,
    private val recordStore: RuntimeSessionRecordStore,
    private val processFactory: RuntimeSessionProcessFactory,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) : RuntimeSessionManager, RuntimePtySessionProvider, RuntimeCommandExecutionCoordinator, Closeable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operationMutex = Mutex()
    private val active = ConcurrentHashMap<String, ActiveSession>()
    private val pendingCleanup = ConcurrentHashMap.newKeySet<String>()
    private val mutableSessions = MutableStateFlow<List<RuntimeSessionSnapshot>>(emptyList())
    private val closed = AtomicBoolean(false)
    private val shutdownCompletion = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile private var ptyController: RuntimePtyController? = null

    override suspend fun start(
        commandId: RuntimeCommandId,
        request: RuntimeCommandRequest,
    ): RuntimeCommandProcessLease = operationMutex.withLock {
        check(!closed.get()) { "Terminal runtime supervisor is closed" }
        require(request.lifecycle == RuntimeLifecyclePolicy.Task || request.lifecycle == RuntimeLifecyclePolicy.ServiceOwned) {
            "Non-PTY commands must use Task or ServiceOwned lifecycle policies"
        }
        val sessionId = RuntimeSessionId("cmd_" + commandId.value.replace('-', '_'))
        check(!active.containsKey(sessionId.value)) { "Command session already exists: $sessionId" }
        val rootfs = requireRootfs(request.rootfsId.value)
        val machine = TerminalSessionStateMachine(clock)
        val resources = RuntimeResourceScope()
        var launched: RuntimeSessionProcess? = null
        val now = clock()
        var record = RuntimeSessionRecord(
            sessionId = sessionId.value,
            rootfsId = request.rootfsId.value,
            purpose = RuntimeSessionPurpose.HEADLESS,
            lifecycle = request.lifecycle,
            phase = TerminalSessionPhase.CREATED,
            backendId = request.backendId ?: rootfs.backendId,
            processId = null,
            processGroupId = null,
            processStartTimeTicks = null,
            clientId = "command_" + commandId.value.replace('-', '_'),
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            revision = 0L,
        )
        machine.begin(sessionId.value, request.rootfsId.value)
        persist(record)
        try {
            record = transition(record, machine, TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquiring Rootfs lease for command")
            resources.own(rootfsLeaseManager.acquireShared(request.rootfsId.value))
            record = transition(record, machine, TerminalSessionPhase.PREPARING_RUNTIME, "Preparing command backend")
            record = transition(record, machine, TerminalSessionPhase.STARTING_PROCESS, "Starting non-PTY command process")
            val process = processFactory.launchCommand(commandId, request, rootfs)
            launched = process
            require(process is RuntimeCommandSessionProcess) {
                "Command process factory returned a process without pipe stream support"
            }
            resources.own(process)
            val identity = process.identity
            require(identity.processId > 0 && identity.processGroupId > 0 && identity.startTimeTicks >= 0L) {
                "Command backend returned an invalid Linux process identity"
            }
            machine.attachProcess(sessionId.value, identity.processId, identity.processGroupId)
            record = record.copy(
                phase = TerminalSessionPhase.RUNNING,
                processId = identity.processId,
                processGroupId = identity.processGroupId,
                processStartTimeTicks = identity.startTimeTicks,
                updatedAtEpochMillis = clock(),
                revision = record.revision + 1L,
            )
            persist(record)
            val session = ActiveSession(
                request = null,
                record = record,
                machine = machine,
                process = process,
                resources = resources,
                commandTimeoutMillis = minOf(request.timeoutMillis ?: request.resourcePolicy.maxExecutionDurationMillis, request.resourcePolicy.maxExecutionDurationMillis),
            )
            active[sessionId.value] = session
            publish()
            monitor(session)
            SupervisorCommandLease(commandId, sessionId, session, process, this)
        } catch (cancelled: CancellationException) {
            val process = launched
            if (process == null) {
                runCatching { resources.close() }
                failCreation(record, machine, "COMMAND_CREATION_CANCELLED", "Command creation was cancelled")
            } else {
                retainFailedCreationCleanup(record, process, resources, "COMMAND_CREATION_CANCELLED", "Command creation was cancelled")
            }
            throw cancelled
        } catch (error: Throwable) {
            val process = launched
            if (process == null) {
                runCatching { resources.close() }
                failCreation(record, machine, "COMMAND_START_FAILED", error.message ?: error.javaClass.simpleName)
            } else {
                retainFailedCreationCleanup(record, process, resources, "COMMAND_START_FAILED", error.message ?: error.javaClass.simpleName)
            }
            throw error
        }
    }

    override suspend fun cancel(commandId: RuntimeCommandId) {
        val sessionId = RuntimeSessionId("cmd_" + commandId.value.replace('-', '_'))
        active[sessionId.value]?.let { stop(it, "Command cancelled by owner") }
    }

    override suspend fun create(request: RuntimeSessionRequest): RuntimeSessionHandle =
        operationMutex.withLock {
            check(!closed.get()) { "Terminal runtime supervisor is closed" }
            val sessionId = request.sessionId ?: RuntimeSessionId(UUID.randomUUID().toString())
            val rootfs = requireRootfs(request.rootfsId.value)
            val machine = TerminalSessionStateMachine(clock)
            val resources = RuntimeResourceScope()
            var launchedProcess: RuntimeSessionProcess? = null
            val now = clock()
            var record = RuntimeSessionRecord(
                sessionId = sessionId.value,
                rootfsId = request.rootfsId.value,
                purpose = request.purpose,
                lifecycle = request.lifecycle,
                phase = TerminalSessionPhase.CREATED,
                backendId = request.backendId ?: rootfs.backendId,
                processId = null,
                processGroupId = null,
                processStartTimeTicks = null,
                clientId = request.clientId.value,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                revision = 0L,
            )
            machine.begin(sessionId.value, request.rootfsId.value)
            persist(record)

            try {
                record = transition(record, machine, TerminalSessionPhase.ACQUIRING_ROOTFS, "Acquiring Rootfs lease")
                resources.own(rootfsLeaseManager.acquireShared(request.rootfsId.value))
                record = transition(record, machine, TerminalSessionPhase.PREPARING_RUNTIME, "Preparing selected backend")
                record = transition(record, machine, TerminalSessionPhase.STARTING_PTY, "Starting runtime process")
                val process = processFactory.launch(sessionId, request, rootfs)
                launchedProcess = process
                resources.own(process)
                val identity = process.identity
                require(identity.processId > 0 && identity.processGroupId > 0 && identity.startTimeTicks >= 0L) {
                    "Backend returned an invalid Linux process identity"
                }
                machine.attachProcess(sessionId.value, identity.processId, identity.processGroupId)
                record = record.copy(
                    phase = TerminalSessionPhase.RUNNING,
                    processId = identity.processId,
                    processGroupId = identity.processGroupId,
                    processStartTimeTicks = identity.startTimeTicks,
                    updatedAtEpochMillis = clock(),
                    revision = record.revision + 1L,
                )
                persist(record)
                val session = ActiveSession(request, record, machine, process, resources)
                active[sessionId.value] = session
                publish()
                monitor(session)
                Handle(sessionId, session, this)
            } catch (cancelled: CancellationException) {
                val process = launchedProcess
                if (process == null) {
                    runCatching { resources.close() }
                    failCreation(record, machine, "SESSION_CREATION_CANCELLED", "Session creation was cancelled")
                } else {
                    retainFailedCreationCleanup(
                        record = record,
                        process = process,
                        resources = resources,
                        errorCode = "SESSION_CREATION_CANCELLED",
                        errorMessage = "Session creation was cancelled",
                    )
                }
                throw cancelled
            } catch (error: Throwable) {
                val process = launchedProcess
                if (process == null) {
                    runCatching { resources.close() }
                    failCreation(
                        record,
                        machine,
                        "SESSION_START_FAILED",
                        error.message ?: error.javaClass.simpleName,
                    )
                } else {
                    retainFailedCreationCleanup(
                        record = record,
                        process = process,
                        resources = resources,
                        errorCode = "SESSION_START_FAILED",
                        errorMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
                throw error
            }
        }

    override suspend fun restore(
        sessionId: RuntimeSessionId,
        clientId: RuntimeClientId,
    ): RuntimeSessionHandle = operationMutex.withLock {
        check(!closed.get()) { "Terminal runtime supervisor is closed" }
        check(!active.containsKey(sessionId.value)) { "Session is already active in this service" }
        val record = recordStore.get(sessionId) ?: error("Unknown runtime session: $sessionId")
        require(record.clientId == clientId.value) { "Runtime session belongs to another client" }
        require(record.phase == TerminalSessionPhase.RUNNING) {
            "Only a previously running session can be restored"
        }
        val expectedStart = requireNotNull(record.processStartTimeTicks)
        val pid = requireNotNull(record.processId)
        val rootfs = runCatching { requireRootfs(record.rootfsId) }.getOrElse { rootfsError ->
            val orphaned = record.copy(
                phase = TerminalSessionPhase.ORPHANED,
                updatedAtEpochMillis = clock(),
                revision = record.revision + 1L,
                errorCode = "SESSION_ROOTFS_MISSING",
                errorMessage = rootfsError.message ?: "The session Rootfs is no longer registered",
            )
            runCatching {
                persist(orphaned)
                publish()
            }
            retainFailedRestoreCleanup(orphaned, RuntimeResourceScope(), process = null)
            error(orphaned.errorMessage!!)
        }
        val currentIdentity = LinuxProcessIdentityReader.read(pid)
        if (currentIdentity == null ||
            currentIdentity.startTimeTicks != expectedStart ||
            currentIdentity.processGroupId != record.processGroupId
        ) {
            val resources = RuntimeResourceScope()
            runCatching { resources.own(rootfsLeaseManager.acquireShared(record.rootfsId)) }
            val orphaned = record.copy(
                phase = TerminalSessionPhase.ORPHANED,
                updatedAtEpochMillis = clock(),
                revision = record.revision + 1L,
                errorCode = "SESSION_PROCESS_LOST",
                errorMessage = "The original process is no longer verifiably attachable",
            )
            runCatching {
                persist(orphaned)
                publish()
            }
            retainFailedRestoreCleanup(orphaned, resources, process = null)
            error(orphaned.errorMessage!!)
        }
        val resources = RuntimeResourceScope()
        var attachedProcess: RuntimeSessionProcess? = null
        try {
            resources.own(rootfsLeaseManager.acquireShared(record.rootfsId))
            val process = processFactory.attach(record, rootfs)
                ?: error("The backend cannot reattach this process's PTY stream")
            attachedProcess = process
            resources.own(process)
            require(process.identity.processId == pid &&
                process.identity.startTimeTicks == expectedStart &&
                process.identity.processGroupId == record.processGroupId) {
                "Backend attached to a process with a different identity"
            }
            val machine = restoredMachine(record)
            val session = ActiveSession(
                request = null,
                record = record,
                machine = machine,
                process = process,
                resources = resources,
            )
            active[sessionId.value] = session
            publish()
            monitor(session)
            Handle(sessionId, session, this)
        } catch (error: Throwable) {
            val reattachError = error.message ?: "The runtime session could not be reattached"
            val stopped = if (attachedProcess != null) {
                runCatching {
                    attachedProcess.terminate(graceful = false)
                    attachedProcess.awaitExit()
                    attachedProcess.close()
                    true
                }.getOrDefault(false)
            } else {
                runCatching { processFactory.terminateOrphan(record) }.getOrDefault(false)
            }

            val cleanupRecord = record.copy(
                phase = if (stopped) TerminalSessionPhase.TERMINATED else TerminalSessionPhase.ORPHANED,
                updatedAtEpochMillis = clock(),
                revision = record.revision + 1L,
                errorCode = if (stopped) "SESSION_REATTACH_FAILED" else "SESSION_ORPHAN_CLEANUP_PENDING",
                errorMessage = reattachError,
            )
            runCatching {
                persist(cleanupRecord)
                publish()
            }
            if (stopped) {
                runCatching { resources.close() }
            } else {
                retainFailedRestoreCleanup(cleanupRecord, resources, attachedProcess)
            }
            throw error
        }
    }

    override suspend fun cancel(sessionId: RuntimeSessionId, clientId: RuntimeClientId) {
        val session = active[sessionId.value]
        if (session == null) {
            val record = recordStore.get(sessionId) ?: return
            require(record.clientId == clientId.value) { "Runtime session belongs to another client" }
            if (record.phase in TerminalSessionSnapshot.TERMINAL_PHASES) return
            error("Session is not owned by this service process and cannot be safely cancelled")
        }
        require(session.record.clientId == clientId.value) { "Runtime session belongs to another client" }
        stop(session, "Session cancelled by owner")
    }

    override suspend fun inspect(sessionId: RuntimeSessionId): RuntimeSessionSnapshot? {
        val current = active[sessionId.value]
        return current?.machine?.snapshot?.value?.toRuntimeSnapshot(current.record)
            ?: recordStore.get(sessionId)?.toSnapshot()
    }

    override fun observeAll(): Flow<List<RuntimeSessionSnapshot>> = mutableSessions.asStateFlow()

    /**
     * True while a PTY/command process or deferred cleanup still owns resources.
     * This intentionally reads the live owner maps rather than persisted history:
     * terminal records remain in the registry after their processes have exited.
     */
    fun hasActiveProcesses(): Boolean =
        active.isNotEmpty() || pendingCleanup.isNotEmpty()

    override fun bindPtyController(controller: RuntimePtyController) {
        check(!closed.get()) { "Terminal runtime supervisor is closed" }
        val current = ptyController
        check(current == null || current === controller) { "A PTY controller is already bound" }
        ptyController = controller
    }

    internal suspend fun attachFromHandle(
        sessionId: RuntimeSessionId,
        lastOutputSequence: Long,
    ): RuntimePtyHandle =
        (ptyController ?: error("Runtime PTY controller is not bound to the supervisor"))
            .attach(sessionId, lastOutputSequence)

    override suspend fun requirePtyProcess(sessionId: RuntimeSessionId): RuntimePtySessionProcess {
        val session = active[sessionId.value]
            ?: throw IllegalStateException("Runtime session is not active: $sessionId")
        check(session.machine.snapshot.value.phase == TerminalSessionPhase.RUNNING) {
            "Runtime session is not running: $sessionId"
        }
        return session.process as? RuntimePtySessionProcess
            ?: throw IllegalStateException("Runtime session does not expose an interactive PTY")
    }

    override suspend fun cancelFromPtyController(sessionId: RuntimeSessionId) {
        active[sessionId.value]?.let { stop(it, "PTY controller closed the session") }
    }

    internal suspend fun cancelFromHandle(sessionId: RuntimeSessionId) {
        active[sessionId.value]?.let { stop(it, "Session cancelled by handle") }
    }

    internal suspend fun detachFromHandle(sessionId: RuntimeSessionId) {
        val session = active[sessionId.value] ?: return
        if (session.record.lifecycle == RuntimeLifecyclePolicy.Attached) {
            stop(session, "Attached client detached")
        }
    }

    private fun monitor(session: ActiveSession) {
        session.monitorJob?.cancel()
        session.monitorJob = scope.launch {
            var processExitConfirmed = false
            try {
                val timeout = session.commandTimeoutMillis ?: session.request?.resourcePolicy?.maxExecutionDurationMillis
                val completed = if (timeout != null) {
                    withTimeoutOrNull(timeout) { ProcessExit(session.process.awaitExit()) }
                } else {
                    ProcessExit(session.process.awaitExit())
                }
                val exit = if (completed == null) {
                    runCatching { session.process.terminate(graceful = false) }
                    val current = session.machine.snapshot.value
                    if (current.isActive) {
                        session.machine.fail(
                            session.record.sessionId,
                            "SESSION_TIMEOUT",
                            "Runtime session exceeded its execution time limit",
                        )
                    }
                    updateFromMachine(session, exitStatus = null)
                    ProcessExit(session.process.awaitExit())
                } else {
                    completed
                }
                processExitConfirmed = true
                val current = session.machine.snapshot.value
                if (current.phase == TerminalSessionPhase.RUNNING ||
                    current.phase == TerminalSessionPhase.STOPPING ||
                    current.phase == TerminalSessionPhase.FAILED
                ) {
                    session.machine.markTerminated(
                        session.record.sessionId,
                        exit.exitCode,
                        "Runtime process exited",
                    )
                }
                updateFromMachine(session, exitStatus = exit.exitCode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val current = session.machine.snapshot.value
                if (current.isActive) {
                    runCatching {
                        session.machine.fail(
                            session.record.sessionId,
                            "SESSION_MONITOR_FAILED",
                            error.message ?: "Runtime process monitor failed",
                        )
                    }
                }
                updateFromMachine(session, errorCode = "SESSION_MONITOR_FAILED", errorMessage = error.message)
                if (!processExitConfirmed) {
                    awaitExitBeforeRelease(session)
                    processExitConfirmed = true
                }
            } finally {
                if (processExitConfirmed) cleanup(session)
            }
        }
    }

    /**
     * A failed wait must never release the Rootfs lease. Retry the backend's
     * process wait until actual exit is observed; this deliberately prefers a
     * retained lease over exposing a live process to Rootfs mutation.
     */
    private suspend fun awaitExitBeforeRelease(session: ActiveSession) {
        while (true) {
            try {
                val exitCode = session.process.awaitExit()
                val current = session.machine.snapshot.value
                if (current.phase == TerminalSessionPhase.RUNNING ||
                    current.phase == TerminalSessionPhase.STOPPING ||
                    current.phase == TerminalSessionPhase.FAILED
                ) {
                    session.machine.markTerminated(
                        session.record.sessionId,
                        exitCode,
                        "Runtime process exit confirmed after monitor recovery",
                    )
                }
                updateFromMachine(session, exitStatus = exitCode)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                delay(PROCESS_WAIT_RETRY_MILLIS)
            }
        }
    }

    private suspend fun stop(session: ActiveSession, reason: String) {
        val current = session.machine.snapshot.value
        if (current.isTerminal) return
        if (current.phase != TerminalSessionPhase.STOPPING) {
            session.machine.transition(session.record.sessionId, TerminalSessionPhase.STOPPING, reason)
            updateFromMachine(session)
        }
        runCatching { session.process.terminate(graceful = true) }
        val completed = withTimeoutOrNull(STOP_GRACE_MILLIS) {
            ProcessExit(session.process.awaitExit())
        }
        if (completed == null) {
            // The monitor remains the sole authority that confirms process death
            // and releases the Rootfs lease after SIGKILL has taken effect.
            runCatching { session.process.terminate(graceful = false) }
        }
    }

    private suspend fun cleanup(session: ActiveSession) {
        if (!session.cleaned.compareAndSet(false, true)) return
        session.monitorJob?.cancel()
        try {
            // Process/backend resources must close before the Rootfs lease is released.
            session.process.close()
            session.resources.close()
        } catch (_: Throwable) {
            session.cleaned.set(false)
            scheduleCleanupRetry(session)
            return
        }

        active.remove(session.record.sessionId)
        session.cleanupCompletion.complete(Unit)
        publish()
    }

    private fun scheduleCleanupRetry(session: ActiveSession) {
        scope.launch {
            while (active.containsKey(session.record.sessionId)) {
                try {
                    session.process.close()
                    session.resources.close()
                    active.remove(session.record.sessionId)
                    session.cleanupCompletion.complete(Unit)
                    publish()
                    return@launch
                } catch (_: Throwable) {
                    delay(PROCESS_WAIT_RETRY_MILLIS)
                }
            }
        }
    }

    private fun retainFailedRestoreCleanup(
        record: RuntimeSessionRecord,
        resources: RuntimeResourceScope,
        process: RuntimeSessionProcess?,
    ) {
        pendingCleanup.add(record.sessionId)
        scope.launch {
            try {
                while (true) {
                    try {
                        if (process != null) {
                            process.terminate(graceful = false)
                            process.awaitExit()
                            process.close()
                        } else if (!processFactory.terminateOrphan(record)) {
                            error("Orphan process-group termination is not yet confirmed")
                        }
                        resources.close()
                        val latest = recordStore.get(RuntimeSessionId(record.sessionId)) ?: record
                        persist(
                            latest.copy(
                                phase = TerminalSessionPhase.TERMINATED,
                                updatedAtEpochMillis = clock(),
                                revision = latest.revision + 1L,
                                errorCode = "SESSION_REATTACH_FAILED",
                                errorMessage = record.errorMessage,
                            ),
                        )
                        publish()
                        return@launch
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        delay(PROCESS_WAIT_RETRY_MILLIS)
                    }
                }
            } finally {
                pendingCleanup.remove(record.sessionId)
            }
        }
    }

    /**
     * A launch can fail after forkpty has succeeded. Keep its Rootfs lease until
     * the process group, PTY descriptors and backend cleanup are all confirmed.
     */
    private fun retainFailedCreationCleanup(
        record: RuntimeSessionRecord,
        process: RuntimeSessionProcess,
        resources: RuntimeResourceScope,
        errorCode: String,
        errorMessage: String,
    ) {
        val identity = process.identity
        val orphaned = record.copy(
            phase = TerminalSessionPhase.ORPHANED,
            processId = identity.processId,
            processGroupId = identity.processGroupId,
            processStartTimeTicks = identity.startTimeTicks,
            updatedAtEpochMillis = clock(),
            revision = record.revision + 1L,
            errorCode = "SESSION_CLEANUP_PENDING",
            errorMessage = errorMessage,
        )
        pendingCleanup.add(record.sessionId)
        runCatching { persist(orphaned) }
        runCatching { publish() }
        scope.launch {
            try {
                while (true) {
                    try {
                        process.terminate(graceful = false)
                        val exitCode = process.awaitExit()
                        process.close()
                        resources.close()
                        val latest = recordStore.get(RuntimeSessionId(record.sessionId)) ?: orphaned
                        persist(
                            latest.copy(
                                phase = TerminalSessionPhase.TERMINATED,
                                updatedAtEpochMillis = clock(),
                                revision = latest.revision + 1L,
                                exitStatus = exitCode,
                                errorCode = errorCode,
                                errorMessage = errorMessage,
                            ),
                        )
                        publish()
                        return@launch
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        delay(PROCESS_WAIT_RETRY_MILLIS)
                    }
                }
            } finally {
                pendingCleanup.remove(record.sessionId)
            }
        }
    }

    private fun transition(
        record: RuntimeSessionRecord,
        machine: TerminalSessionStateMachine,
        phase: TerminalSessionPhase,
        message: String,
    ): RuntimeSessionRecord {
        machine.transition(record.sessionId, phase, message)
        return record.copy(
            phase = phase,
            updatedAtEpochMillis = clock(),
            revision = record.revision + 1L,
        ).also(::persist)
    }

    private fun failCreation(
        record: RuntimeSessionRecord,
        machine: TerminalSessionStateMachine,
        code: String,
        message: String,
    ) {
        val current = machine.snapshot.value
        if (current.isActive) {
            runCatching { machine.fail(record.sessionId, code, message) }
        }
        val snapshot = machine.snapshot.value
        persist(
            record.copy(
                phase = snapshot.phase,
                updatedAtEpochMillis = clock(),
                revision = record.revision + 1L,
                errorCode = code,
                errorMessage = message,
            ),
        )
        publish()
    }

    private fun updateFromMachine(
        session: ActiveSession,
        exitStatus: Int? = null,
        errorCode: String? = null,
        errorMessage: String? = null,
    ) {
        val snapshot = session.machine.snapshot.value
        session.record = session.record.copy(
            phase = snapshot.phase,
            processId = snapshot.processId ?: session.record.processId,
            processGroupId = snapshot.processGroupId ?: session.record.processGroupId,
            updatedAtEpochMillis = clock(),
            revision = session.record.revision + 1L,
            exitStatus = exitStatus,
            errorCode = errorCode ?: snapshot.errorCode,
            errorMessage = errorMessage ?: snapshot.errorMessage,
        )
        persist(session.record)
        publish()
    }

    private fun restoredMachine(record: RuntimeSessionRecord): TerminalSessionStateMachine {
        val machine = TerminalSessionStateMachine(clock)
        machine.begin(record.sessionId, record.rootfsId)
        machine.transition(record.sessionId, TerminalSessionPhase.ACQUIRING_ROOTFS, "Restoring Rootfs lease")
        machine.transition(record.sessionId, TerminalSessionPhase.PREPARING_RUNTIME, "Revalidating runtime backend")
        machine.transition(record.sessionId, TerminalSessionPhase.STARTING_PTY, "Reattaching PTY process")
        machine.attachProcess(
            record.sessionId,
            requireNotNull(record.processId),
            requireNotNull(record.processGroupId),
        )
        return machine
    }

    private fun requireRootfs(rootfsId: String): InstalledRootfs =
        rootfsRegistry.findInstalled(rootfsId)
            ?: error("Verified Rootfs is not installed: $rootfsId")

    private fun persist(record: RuntimeSessionRecord) {
        recordStore.put(record)
    }

    private fun publish() {
        mutableSessions.value = recordStore.list().map(RuntimeSessionRecord::toSnapshot)
    }

    /**
     * Starts shutdown once and exposes its completion to Android Service owners.
     * The Rootfs lease is retained until every process exit and resource close is confirmed.
     */
    suspend fun closeAndJoin() {
        close()
        shutdownCompletion.await()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        scope.launch {
            try {
                operationMutex.withLock {
                    active.values.toList().forEach { session ->
                        runCatching { stop(session, "Runtime supervisor is shutting down") }
                    }
                }
                // Do not tear down the supervisor while a guest process may still
                // access its Rootfs. Monitors release leases only after confirmed exit.
                while (active.isNotEmpty() || pendingCleanup.isNotEmpty()) {
                    delay(100L)
                }
                shutdownCompletion.complete(Unit)
                scope.cancel()
            } catch (error: Throwable) {
                shutdownCompletion.completeExceptionally(error)
                throw error
            }
        }
    }

    private data class ActiveSession(
        val request: RuntimeSessionRequest?,
        var record: RuntimeSessionRecord,
        val machine: TerminalSessionStateMachine,
        val process: RuntimeSessionProcess,
        val resources: RuntimeResourceScope,
        val commandTimeoutMillis: Long? = null,
        val cleanupCompletion: kotlinx.coroutines.CompletableDeferred<Unit> = kotlinx.coroutines.CompletableDeferred(),
        val cleaned: AtomicBoolean = AtomicBoolean(false),
        var monitorJob: kotlinx.coroutines.Job? = null,
    )

    private data class ProcessExit(val exitCode: Int?)

    private class SupervisorCommandLease(
        override val commandId: RuntimeCommandId,
        private val sessionId: RuntimeSessionId,
        private val session: ActiveSession,
        private val process: RuntimeCommandSessionProcess,
        private val owner: RuntimeSessionSupervisor,
    ) : RuntimeCommandProcessLease {
        override val output: Flow<RuntimeCommandProcessOutput> =
            process.commandEvents.mapNotNull { event ->
                when (event) {
                    is RuntimeCommandProcessEvent.Output -> RuntimeCommandProcessOutput(event.stream, event.bytes)
                    is RuntimeCommandProcessEvent.Error -> RuntimeCommandProcessOutput(null, ByteArray(0), event.message)
                }
            }

        override suspend fun writeStdin(bytes: ByteArray) = process.writeStdin(bytes)
        override suspend fun closeStdin() = process.closeStdin()
        override suspend fun awaitExit(): Int =
            process.awaitExit() ?: throw IllegalStateException("Command process exited without an exit status")
        override suspend fun terminate(graceful: Boolean) = process.terminate(graceful)
        override suspend fun close() {
            if (session.machine.snapshot.value.isActive) {
                owner.cancel(commandId)
            }
            session.cleanupCompletion.await()
        }
    }

    private class Handle(
        override val sessionId: RuntimeSessionId,
        private val session: ActiveSession,
        private val owner: RuntimeSessionSupervisor,
    ) : RuntimeSessionHandle {
        override val snapshots: Flow<RuntimeSessionSnapshot> =
            session.machine.snapshot.map { snapshot ->
                RuntimeSessionSnapshot(
                    sessionId = sessionId,
                    rootfsId = com.zerostudio.idea.terminal.runtime.api.RootfsId(session.record.rootfsId),
                    purpose = session.record.purpose,
                    lifecycle = session.record.lifecycle,
                    phase = snapshot.phase,
                    backendId = session.record.backendId,
                    processId = snapshot.processId,
                    processGroupId = snapshot.processGroupId,
                    createdAtEpochMillis = snapshot.createdAtEpochMillis ?: session.record.createdAtEpochMillis,
                    updatedAtEpochMillis = snapshot.updatedAtEpochMillis,
                    exitStatus = snapshot.exitCode,
                    errorCode = snapshot.errorCode,
                    errorMessage = snapshot.errorMessage,
                    revision = snapshot.revision,
                )
            }

        override suspend fun attach(lastOutputSequence: Long): RuntimePtyHandle {
            require(lastOutputSequence >= 0L)
            return owner.attachFromHandle(sessionId, lastOutputSequence)
        }

        override suspend fun detach() = owner.detachFromHandle(sessionId)
        override suspend fun cancel() = owner.cancelFromHandle(sessionId)
        override suspend fun close() = detach()
    }

    private fun TerminalSessionSnapshot.toRuntimeSnapshot(record: RuntimeSessionRecord) =
        RuntimeSessionSnapshot(
            sessionId = RuntimeSessionId(record.sessionId),
            rootfsId = com.zerostudio.idea.terminal.runtime.api.RootfsId(record.rootfsId),
            purpose = record.purpose,
            lifecycle = record.lifecycle,
            phase = phase,
            backendId = record.backendId,
            processId = processId,
            processGroupId = processGroupId,
            createdAtEpochMillis = createdAtEpochMillis ?: record.createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
            exitStatus = exitCode,
            errorCode = errorCode,
            errorMessage = errorMessage,
            revision = revision,
        )

    private companion object {
        const val STOP_GRACE_MILLIS = 2_000L
        const val PROCESS_WAIT_RETRY_MILLIS = 1_000L
    }
}
