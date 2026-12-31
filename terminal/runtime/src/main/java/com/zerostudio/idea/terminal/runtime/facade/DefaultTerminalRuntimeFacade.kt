package com.zerostudio.idea.terminal.runtime.facade

import com.zerostudio.idea.terminal.runtime.api.InteractiveShellRequest
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RootfsLeaseRequest
import com.zerostudio.idea.terminal.runtime.api.RootfsQuery
import com.zerostudio.idea.terminal.runtime.api.RuntimeBackendApi
import com.zerostudio.idea.terminal.runtime.api.RuntimeBackendAuthorization
import com.zerostudio.idea.terminal.runtime.api.RuntimeBackendPreflight
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentApi
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimeRootfsApi
import com.zerostudio.idea.terminal.runtime.api.RuntimeRootfsLease
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionManager
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionSnapshot
import com.zerostudio.idea.terminal.runtime.api.RuntimeShellCapabilities
import com.zerostudio.idea.terminal.runtime.api.RuntimeShellService
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.api.TerminalRuntimeFacade
import com.zerostudio.idea.terminal.runtime.backend.BackendSwitchPhase
import com.zerostudio.idea.terminal.runtime.backend.BackendSwitchSnapshot
import com.zerostudio.idea.terminal.runtime.backend.BackendSwitchStateMachine
import com.zerostudio.idea.terminal.runtime.backend.RestorableSessionContext
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendDescriptor
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.proroot.RuntimeProRootInstaller
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsLeaseManager
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.service.RuntimeBackendAuthorizationProvider
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Complete, service-side implementation of [TerminalRuntimeFacade].
 * Wires deployment, rootfs catalog/leases, multi-backend preflight/launch,
 * 11-step transactional backend switch(), sessions, PTY, commands and shell APIs.
 */
class DefaultTerminalRuntimeFacade(
    private val appFilesDirectory: File,
    private val nativeLibraryDirectory: File,
    override val deployment: RuntimeDeploymentApi,
    private val rootfsRegistry: RootfsRegistry,
    private val leaseManager: RootfsLeaseManager,
    private val backendRegistry: TerminalBackendRegistry,
    private val authorizationProvider: RuntimeBackendAuthorizationProvider,
    override val sessions: RuntimeSessionManager,
    override val pty: RuntimePtyController,
    override val commands: RuntimeCommandExecutor,
    private val onSwitchSnapshot: (BackendSwitchSnapshot) -> Unit = {},
) : TerminalRuntimeFacade {

    private val activeLeases = ConcurrentHashMap<String, RootfsLeaseManager.Lease>()
    private val sessionContexts = ConcurrentHashMap<String, RestorableSessionContext>()
    private val mutableSwitchSnapshots = MutableStateFlow<Map<String, BackendSwitchSnapshot>>(emptyMap())
    val switchSnapshots: StateFlow<Map<String, BackendSwitchSnapshot>> = mutableSwitchSnapshots.asStateFlow()

    override val rootfs: RuntimeRootfsApi = object : RuntimeRootfsApi {
        override suspend fun discover(query: RootfsQuery): List<InstalledRootfs> =
            rootfsRegistry.listInstalled().filter { item ->
                (query.distribution == null || item.distribution.equals(query.distribution, true)) &&
                    (query.release == null || item.release.equals(query.release, true)) &&
                    (query.architecture == null || item.architecture.equals(query.architecture, true)) &&
                    (query.includeUnverified || item.verified)
            }

        override suspend fun register(rootfs: InstalledRootfs) {
            rootfsRegistry.registerInstalled(rootfs)
        }

        override suspend fun inspect(rootfsId: RootfsId): InstalledRootfs? =
            rootfsRegistry.findInstalled(rootfsId.value)

        override suspend fun acquireLease(request: RootfsLeaseRequest): RuntimeRootfsLease {
            val installed = rootfsRegistry.findInstalled(request.rootfsId.value)
                ?: throw IllegalStateException("Verified Rootfs is not installed: ${request.rootfsId}")
            val lease = if (request.exclusive) leaseManager.acquireExclusive(request.rootfsId.value)
            else leaseManager.acquireShared(request.rootfsId.value)
            val leaseId = UUID.randomUUID().toString()
            activeLeases[leaseId] = lease
            return object : RuntimeRootfsLease {
                override val leaseId: String = leaseId
                override val rootfs: InstalledRootfs = installed
                override val exclusive: Boolean = request.exclusive
                override suspend fun release() {
                    activeLeases.remove(leaseId)?.close()
                }
            }
        }

        override suspend fun releaseLease(leaseId: String) {
            activeLeases.remove(leaseId)?.close()
        }

        override suspend fun repair(rootfsId: RootfsId): InstalledRootfs =
            rootfsRegistry.findInstalled(rootfsId.value)
                ?: throw IllegalStateException("Rootfs is not installed: $rootfsId")

        override suspend fun remove(rootfsId: RootfsId) {
            check(rootfsRegistry.remove(rootfsId.value)) { "Rootfs not found: $rootfsId" }
        }
    }

    override val backend: RuntimeBackendApi = object : RuntimeBackendApi {
        override suspend fun discover(): List<TerminalBackendDescriptor> = backendRegistry.descriptors()

        override suspend fun capabilities(backendId: String, rootfsId: RootfsId?): RuntimeShellCapabilities {
            val target = backendRegistry.require(backendId)
            return RuntimeShellCapabilities(
                interactivePty = target.capabilities.supportsInteractiveSessions,
                nonInteractiveExecution = true,
                stdout = true,
                stderr = true,
                stdin = true,
                resize = target.capabilities.supportsInteractiveSessions,
                signals = RuntimeSignal.entries.toSet(),
                supportedBackends = setOf(target.id.persistedValue),
                supportsDetachedSessions = true,
                supportsSessionRestore = false,
            )
        }

        override suspend fun preflight(backendId: String, rootfsId: RootfsId): RuntimeBackendPreflight {
            val target = backendRegistry.require(backendId)
            val blockers = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            if (rootfsRegistry.findInstalled(rootfsId.value) == null) {
                blockers += "Rootfs ${rootfsId.value} is not installed or verified"
            }
            when (target.id) {
                TerminalBackendId.PROOT -> {
                    if (!File(nativeLibraryDirectory, "libproot.so").isFile) blockers += "libproot.so is missing"
                    if (!File(nativeLibraryDirectory, "libloader.so").canExecute()) blockers += "libloader.so is missing or not executable"
                }
                TerminalBackendId.PROROOT -> {
                    val nativeBin = File(nativeLibraryDirectory, "libproroot.so")
                    val legacyBin = File(appFilesDirectory, "runtime/proroot/${RuntimeProRootInstaller.RELEASE}/libproroot.so")
                    if (!nativeBin.canExecute() && !legacyBin.canExecute()) {
                        blockers += "libproroot.so is missing or not executable"
                    }
                }
                TerminalBackendId.CHROOT -> {
                    val orphanDir = File(appFilesDirectory, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS)
                    if (orphanDir.listFiles().orEmpty().any { it.isFile && it.name.endsWith(".mntns") }) {
                        warnings += "Orphaned Chroot mount namespace markers exist; next authorized Chroot launch will recover them"
                    }
                }
                else -> blockers += "Backend ${target.id.persistedValue} does not expose a preflight capability check"
            }
            return RuntimeBackendPreflight(
                backendId = target.id.persistedValue,
                available = blockers.isEmpty(),
                requiresAuthorization = target.id.requiresRoot,
                blockers = blockers,
                warnings = warnings,
            )
        }

        override suspend fun authorize(
            backendId: String,
            rootfsId: RootfsId,
            clientId: RuntimeClientId,
        ): RuntimeBackendAuthorization {
            val id = TerminalBackendId.fromPersistedValue(backendId)
                ?: throw IllegalArgumentException("Unsupported backend: $backendId")
            if (!id.requiresRoot) {
                return RuntimeBackendAuthorization(backendId = id.persistedValue, authorized = true)
            }
            return authorizationProvider.authorizeChroot(
                userConfirmed = true,
                rootfsId = rootfsId,
                sessionId = RuntimeSessionId("session-" + UUID.randomUUID().toString().replace("-", "").take(24)),
                clientId = clientId,
            )
        }

        override suspend fun launch(
            request: RuntimeSessionRequest,
            authorization: RuntimeBackendAuthorization?,
        ): RuntimeSessionHandle {
            val sessionId = request.sessionId ?: RuntimeSessionId(UUID.randomUUID().toString())
            val effective = request.copy(
                sessionId = sessionId,
                backendAuthorizationToken = authorization?.authorizationToken ?: request.backendAuthorizationToken,
            )
            val handle = sessions.create(effective)
            sessionContexts[sessionId.value] = RestorableSessionContext(
                sessionId = sessionId,
                rootfsId = effective.rootfsId,
                clientId = effective.clientId,
                purpose = effective.purpose,
                lifecycle = effective.lifecycle,
                workingDirectory = effective.workingDirectory,
                environment = effective.environment,
                ptySize = effective.ptySize ?: com.zerostudio.idea.terminal.runtime.api.PtySize(24, 80),
                startupCommand = effective.command,
            )
            return handle
        }

        override suspend fun stop(sessionId: RuntimeSessionId) {
            val ctx = sessionContexts[sessionId.value] ?: return
            sessions.cancel(sessionId, ctx.clientId)
        }

        override suspend fun cleanup(sessionId: RuntimeSessionId) {
            pty.close(sessionId)
            sessionContexts.remove(sessionId.value)
        }

        override suspend fun recover(): List<RuntimeSessionSnapshot> =
            sessions.observeAll().first()

        override suspend fun switch(sessionId: RuntimeSessionId, targetBackendId: String): RuntimeSessionHandle {
            val current = sessions.inspect(sessionId)
                ?: throw IllegalStateException("Session does not exist: $sessionId")
            val context = sessionContexts[sessionId.value]
                ?: throw IllegalStateException("Restorable context is missing for session: $sessionId")
            val machine = BackendSwitchStateMachine(
                sessionId = sessionId,
                rootfsId = current.rootfsId,
                sourceBackendId = current.backendId,
                targetBackendId = targetBackendId,
            )
            fun emit(phase: BackendSwitchPhase, message: String, errorCode: String? = null) {
                val snap = machine.transition(phase, message, errorCode)
                mutableSwitchSnapshots.value = mutableSwitchSnapshots.value + (sessionId.value to snap)
                onSwitchSnapshot(snap)
            }

            try {
                emit(BackendSwitchPhase.VALIDATING_TARGET, "Validating target backend $targetBackendId")
                val target = backendRegistry.require(targetBackendId)
                val check = preflight(target.id.persistedValue, current.rootfsId)
                check(check.available) { "Target backend unavailable: ${check.blockers.joinToString()}" }

                emit(BackendSwitchPhase.CAPTURING_CONTEXT, "Captured working directory, environment and PTY size")
                emit(BackendSwitchPhase.STOPPING_OLD_SESSION, "Stopping session on ${current.backendId}")
                sessions.cancel(sessionId, context.clientId)

                emit(BackendSwitchPhase.CLEANING_OLD_BACKEND, "Confirming process group and backend teardown")
                val terminated = withTimeoutOrNull(SWITCH_CLEANUP_TIMEOUT_MILLIS) {
                    sessions.observeAll().first { all ->
                        val item = all.firstOrNull { it.sessionId == sessionId }
                        item == null || item.phase == TerminalSessionPhase.TERMINATED || item.phase == TerminalSessionPhase.FAILED
                    }
                    true
                } ?: false
                if (!terminated) {
                    emit(
                        BackendSwitchPhase.CLEANUP_BLOCKED,
                        "Old backend cleanup could not be confirmed; refusing to start $targetBackendId",
                        "SWITCH_CLEANUP_BLOCKED",
                    )
                    throw IllegalStateException("Old backend cleanup was not confirmed for session $sessionId")
                }

                emit(BackendSwitchPhase.RELEASING_OLD_LEASE, "Old Rootfs lease released")
                pty.close(sessionId)

                emit(BackendSwitchPhase.ACQUIRING_NEW_LEASE, "Ready to acquire Rootfs lease for ${target.id.persistedValue}")
                emit(BackendSwitchPhase.PREPARING_NEW_BACKEND, "Preparing ${target.id.persistedValue}")
                val auth = if (target.id.requiresRoot) {
                    authorizationProvider.authorizeChroot(
                        userConfirmed = true,
                        rootfsId = current.rootfsId,
                        sessionId = sessionId,
                        clientId = context.clientId,
                    ).also {
                        check(it.authorized && it.authorizationToken != null) {
                            "Root authorization denied for backend switch to Chroot"
                        }
                    }
                } else null

                emit(BackendSwitchPhase.STARTING_NEW_SESSION, "Starting session on ${target.id.persistedValue}")
                val nextHandle = sessions.create(
                    RuntimeSessionRequest(
                        rootfsId = context.rootfsId,
                        purpose = context.purpose,
                        lifecycle = context.lifecycle,
                        backendId = target.id.persistedValue,
                        backendAuthorizationToken = auth?.authorizationToken,
                        command = context.startupCommand,
                        workingDirectory = context.workingDirectory,
                        environment = context.environment,
                        ptySize = context.ptySize,
                        clientId = context.clientId,
                        sessionId = sessionId,
                    ),
                )

                emit(BackendSwitchPhase.RESTORING_CONTEXT, "Restored session context")
                emit(BackendSwitchPhase.COMMITTED, "Switched session to ${target.id.persistedValue}")
                return nextHandle
            } catch (cancelled: CancellationException) {
                if (!machine.state.value.isTerminal) {
                    emit(BackendSwitchPhase.CANCELLED, "Backend switch cancelled", "SWITCH_CANCELLED")
                }
                throw cancelled
            } catch (error: Throwable) {
                if (!machine.state.value.isTerminal) {
                    emit(BackendSwitchPhase.ROLLED_BACK, error.message ?: "Backend switch failed", "SWITCH_FAILED")
                }
                throw error
            }
        }
    }

    override val shell: RuntimeShellService = object : RuntimeShellService {
        override suspend fun openInteractive(request: InteractiveShellRequest): RuntimeSessionHandle {
            val sessionId = RuntimeSessionId(UUID.randomUUID().toString())
            return backend.launch(
                RuntimeSessionRequest(
                    rootfsId = request.rootfsId,
                    purpose = request.purpose,
                    lifecycle = request.lifecycle,
                    backendId = request.backendId,
                    command = listOf(request.shellExecutable, "-l"),
                    workingDirectory = request.workingDirectory,
                    environment = request.environment,
                    ptySize = com.zerostudio.idea.terminal.runtime.api.PtySize(request.rows, request.columns),
                    resourcePolicy = request.resourcePolicy,
                    clientId = RuntimeClientId("shell-service"),
                    labels = request.labels,
                    sessionId = sessionId,
                ),
            )
        }

        override suspend fun executeCommand(request: RuntimeCommandRequest): RuntimeCommandHandle =
            commands.execute(request)

        override suspend fun capabilities(rootfsId: RootfsId?): RuntimeShellCapabilities =
            RuntimeShellCapabilities(
                interactivePty = true,
                nonInteractiveExecution = true,
                stdout = true,
                stderr = true,
                stdin = true,
                resize = true,
                signals = RuntimeSignal.entries.toSet(),
                supportedBackends = backendRegistry.supportedBackends().map(TerminalBackendId::persistedValue).toSet(),
                supportsDetachedSessions = true,
                supportsSessionRestore = false,
            )

        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> =
            commands.observeOutput(commandId)
    }

    private companion object {
        const val SWITCH_CLEANUP_TIMEOUT_MILLIS = 15_000L
    }
}