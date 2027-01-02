package com.zerostudio.idea.terminal.ui

import android.content.Context
import android.os.Build
import com.zerostudio.idea.terminal.emulator.adapter.AttachedRuntimeTerminalSession
import com.zerostudio.idea.terminal.emulator.adapter.RuntimeExternalTerminalSessionAdapter
import com.zerostudio.idea.terminal.emulator.adapter.RuntimeTerminalViewClient
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import java.io.Closeable
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zerostudio.rootfscatalog.RootfsCatalog
import me.zerostudio.rootfscatalog.RootfsCatalogEntry
import me.zerostudio.rootfscatalog.catalog.RootfsArchiveResolver

data class TerminalInstallOption(
    val rootfsId: String,
    val sourceId: String,
    val title: String,
    val distribution: String,
    val release: String,
    val architecture: String,
    val profile: String,
    val archiveUrl: String,
    val checksumUrl: String,
    val recommended: Boolean,
)

data class TerminalUiSession(
    val id: String,
    val rootfsId: String,
    val backendId: String,
    val label: String,
    val attachment: AttachedRuntimeTerminalSession,
    val viewClient: RuntimeTerminalViewClient,
)

data class TerminalUiState(
    val isLoading: Boolean = true,
    val installedRootfs: List<InstalledRootfs> = emptyList(),
    val installOptions: List<TerminalInstallOption> = emptyList(),
    val backends: List<String> = listOf("proot"),
    val selectedRootfsId: String? = null,
    val selectedInstallRootfsId: String? = null,
    val selectedBackendId: String = "proot",
    val deployment: DeploymentSnapshot? = null,
    val sessions: List<TerminalUiSession> = emptyList(),
    val selectedSessionId: String? = null,
    val isStartingSession: Boolean = false,
    val error: String? = null,
    val lastExitCode: Int? = null,
) {
    val selectedSession: TerminalUiSession?
        get() = sessions.firstOrNull { it.id == selectedSessionId }

    val activeDeployment: Boolean
        get() = deployment?.isActive == true
}

class TerminalUiController(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtime = TerminalRuntimeClient(appContext)
    private val deploymentClient = TerminalDeploymentClient(appContext)
    private val adapter = RuntimeExternalTerminalSessionAdapter(runtime)
    private val registry = RootfsRegistry(appContext)
    private val sessionPreferences = appContext.getSharedPreferences("terminal-ui-sessions", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(TerminalUiState())
    val state: StateFlow<TerminalUiState> = mutableState.asStateFlow()

    @Volatile private var closed = false
    private var deploymentObserver: Job? = null
    private val sessionClients = LinkedHashMap<String, RuntimeTerminalViewClient>()

    fun load(
        initialRootfsId: String? = null,
        initialBackendId: String? = null,
        autoStartSession: Boolean = false,
        rootAccessConfirmed: Boolean = false,
    ) {
        if (closed || mutableState.value.isLoading.not()) return
        scope.launch {
            try {
                withTimeout(30_000L) {
                val data = withContext(Dispatchers.IO) {
                    val installed = registry.listInstalled().filter {
                        it.status == RootfsInstallStatus.INSTALLED && it.verified
                    }
                    val entries = RootfsCatalog.load(appContext)
                    val latestEntries = RootfsCatalog.sources.flatMap { source ->
                        RootfsCatalog.versions(entries, source.id, Build.SUPPORTED_ABIS).map { it.latest }
                    }
                    val options = latestEntries.mapNotNull { entry -> entry.toInstallOption() }
                        .distinctBy { it.rootfsId }
                        .sortedWith(compareByDescending<TerminalInstallOption> { it.recommended }
                            .thenBy { it.distribution }
                            .thenByDescending { it.release })
                    installed to options
                }
                runtime.connect()
                val backends = runtime.listBackends().map { it.id.persistedValue }.ifEmpty { listOf("proot") }
                val requestedRootfsAvailable = initialRootfsId == null ||
                    data.first.any { it.rootfsId == initialRootfsId }
                val requestedBackendAvailable = initialBackendId == null || initialBackendId in backends
                val launchError = when {
                    !requestedRootfsAvailable ->
                        "The Rootfs selected during onboarding is not registered as installed."
                    !requestedBackendAvailable ->
                        "The execution backend selected during onboarding is unavailable."
                    else -> null
                }
                mutableState.value = mutableState.value.copy(
                    installedRootfs = data.first,
                    installOptions = data.second,
                    backends = backends,
                    selectedRootfsId = if (initialRootfsId != null) {
                        initialRootfsId.takeIf { requestedRootfsAvailable }
                    } else {
                        data.first.firstOrNull()?.rootfsId
                    },
                    selectedInstallRootfsId = data.second.firstOrNull()?.rootfsId,
                    selectedBackendId = initialBackendId?.takeIf { requestedBackendAvailable }
                        ?: data.first.firstOrNull()?.backendId?.takeIf { it in backends }
                        ?: backends.firstOrNull()
                        ?: "proot",
                    error = launchError,
                )
                recoverDeployment()
                restoreSessions()
                mutableState.value = mutableState.value.copy(isLoading = false)
                if (autoStartSession && launchError == null) {
                    val existingSession = mutableState.value.sessions.lastOrNull { session ->
                        (initialRootfsId == null || session.rootfsId == initialRootfsId) &&
                            (initialBackendId == null || session.backendId == initialBackendId)
                    }
                    if (existingSession != null) {
                        mutableState.value = mutableState.value.copy(
                            selectedSessionId = existingSession.id,
                            selectedRootfsId = existingSession.rootfsId,
                            selectedBackendId = existingSession.backendId,
                        )
                    } else {
                        startSession(rootAccessConfirmed = rootAccessConfirmed)
                    }
                }
                mutableState.value = mutableState.value.copy(isLoading = false)
                }
            } catch (timeout: TimeoutCancellationException) {
                mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    error = "Terminal Runtime initialization timed out after 30 seconds. Retry by reopening Terminal.",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    error = failure.message ?: "Unable to initialize Terminal Runtime",
                )
            }
        }
    }

    fun selectInstalledRootfs(rootfsId: String) {
        if (mutableState.value.installedRootfs.none { it.rootfsId == rootfsId }) return
        mutableState.value = mutableState.value.copy(selectedRootfsId = rootfsId, error = null)
    }

    fun selectInstallOption(rootfsId: String) {
        if (mutableState.value.installOptions.none { it.rootfsId == rootfsId }) return
        mutableState.value = mutableState.value.copy(selectedInstallRootfsId = rootfsId, error = null)
    }

    fun selectBackend(backendId: String) {
        if (backendId !in mutableState.value.backends) return
        mutableState.value = mutableState.value.copy(selectedBackendId = backendId, error = null)
    }

    fun installSelectedRootfs() {
        if (closed || mutableState.value.activeDeployment) return
        val option = mutableState.value.installOptions.firstOrNull {
            it.rootfsId == mutableState.value.selectedInstallRootfsId
        } ?: return
        scope.launch {
            try {
                deploymentClient.connect(startForeground = true)
                val taskId = deploymentClient.start(
                    RuntimeDeploymentRequest(
                        rootfsId = RootfsId(option.rootfsId),
                        distribution = option.distribution,
                        release = option.release,
                        architecture = option.architecture,
                        archiveUrl = option.archiveUrl,
                        checksumUrl = option.checksumUrl,
                        backendId = "proot",
                        labels = mapOf(
                            "owner" to "terminal-ui",
                            "profile" to option.profile,
                            "source" to option.sourceId,
                        ),
                    ),
                )
                deploymentObserver?.cancel()
                deploymentObserver = launch {
                    var startedLinuxSession = false
                    deploymentClient.observe(taskId).collect { snapshot ->
                        mutableState.value = mutableState.value.copy(deployment = snapshot, error = null)
                        if (snapshot.phase == DeploymentPhase.COMPLETED && !startedLinuxSession) {
                            startedLinuxSession = true
                            refreshInstalledRootfs(option.rootfsId)
                            startSession()
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                mutableState.value = mutableState.value.copy(
                    error = failure.message ?: "Unable to start Rootfs deployment",
                )
            }
        }
    }

    fun cancelDeployment() {
        val snapshot = mutableState.value.deployment ?: return
        val taskId = snapshot.taskId ?: return
        if (!snapshot.isActive) return
        scope.launch {
            runCatching {
                deploymentClient.cancel(com.zerostudio.idea.terminal.runtime.api.DeploymentTaskId(taskId))
            }.onFailure {
                mutableState.value = mutableState.value.copy(error = it.message ?: "Unable to cancel deployment")
            }
        }
    }

    fun startSession(rootAccessConfirmed: Boolean = false) {
        if (closed || mutableState.value.isStartingSession) return
        val rootfs = mutableState.value.installedRootfs.firstOrNull {
            it.rootfsId == mutableState.value.selectedRootfsId
        } ?: return
        val backendId = mutableState.value.selectedBackendId
        if (backendId == "chroot" && !rootAccessConfirmed) {
            mutableState.value = mutableState.value.copy(error = "Chroot requires explicit root-access confirmation.")
            return
        }

        mutableState.value = mutableState.value.copy(isStartingSession = true, error = null)
        scope.launch {
            val sessionId = "terminal-" + UUID.randomUUID().toString().replace("-", "")
            val bridge = RuntimeTerminalViewClient(appContext) { exitCode ->
                mutableState.value = mutableState.value.copy(lastExitCode = exitCode)
            }
            var attachedSession: AttachedRuntimeTerminalSession? = null
            try {
                runtime.connect()
                val attached = adapter.startAndAttach(
                    TerminalSessionStartRequest(
                        sessionId = sessionId,
                        rootfsId = rootfs.rootfsId,
                        arguments = emptyList(),
                        environment = listOf(
                            "TERM=xterm-256color",
                            "COLORTERM=truecolor",
                            "HOME=/root",
                            "USER=root",
                            "LOGNAME=root",
                            "SHELL=/bin/bash",
                            "LANG=C.UTF-8",
                            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                        ),
                        workingDirectory = "/",
                        rows = 24,
                        columns = 80,
                        backendId = backendId,
                        rootAccessConfirmed = rootAccessConfirmed,
                    ),
                    sessionClient = bridge,
                )
                attachedSession = attached
                if (closed) {
                    withContext(NonCancellable) { attached.terminateAndJoin() }
                    bridge.close()
                    return@launch
                }
                sessionClients[sessionId] = bridge
                val tab = TerminalUiSession(
                    id = sessionId,
                    rootfsId = rootfs.rootfsId,
                    backendId = backendId,
                    label = "${rootfs.distribution} ${rootfs.release} · ${backendId}",
                    attachment = attached,
                    viewClient = bridge,
                )
                val updatedSessions = mutableState.value.sessions + tab
                mutableState.value = mutableState.value.copy(
                    sessions = updatedSessions,
                    selectedSessionId = sessionId,
                    isStartingSession = false,
                    error = null,
                )
                persistSessions(updatedSessions)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    attachedSession?.let { attachment ->
                        runCatching { attachment.terminateAndJoin() }
                    }
                    bridge.close()
                    if (!closed) {
                        mutableState.value = mutableState.value.copy(isStartingSession = false)
                    }
                }
                throw cancelled
            } catch (failure: Throwable) {
                withContext(NonCancellable) {
                    attachedSession?.let { attachment ->
                        runCatching { attachment.terminateAndJoin() }
                    }
                    bridge.close()
                    if (!closed) {
                        mutableState.value = mutableState.value.copy(
                            isStartingSession = false,
                            error = failure.message ?: "Unable to start Linux session",
                        )
                    }
                }
            }
        }
    }

    fun selectSession(sessionId: String) {
        if (mutableState.value.sessions.none { it.id == sessionId }) return
        mutableState.value = mutableState.value.copy(selectedSessionId = sessionId)
    }

    fun selectAdjacentSession(direction: Int) {
        val sessions = mutableState.value.sessions
        if (sessions.size < 2) return
        val currentIndex = sessions.indexOfFirst { it.id == mutableState.value.selectedSessionId }
            .takeIf { it >= 0 } ?: 0
        val nextIndex = Math.floorMod(currentIndex + direction, sessions.size)
        mutableState.value = mutableState.value.copy(selectedSessionId = sessions[nextIndex].id)
    }

    fun closeSession(sessionId: String) {
        val current = mutableState.value.sessions.firstOrNull { it.id == sessionId } ?: return
        scope.launch {
            withContext(NonCancellable) { runCatching { current.attachment.terminateAndJoin() } }
            sessionClients.remove(sessionId)?.close()
            val remaining = mutableState.value.sessions.filterNot { it.id == sessionId }
            mutableState.value = mutableState.value.copy(
                sessions = remaining,
                selectedSessionId = remaining.lastOrNull()?.id,
            )
            persistSessions(remaining)
        }
    }

    fun newSession(rootAccessConfirmed: Boolean = false) = startSession(rootAccessConfirmed)

    private data class PersistedSession(
        val sessionId: String,
        val rootfsId: String,
        val backendId: String,
        val processId: Int,
        val processGroupId: Int,
        val label: String,
    )

    private suspend fun restoreSessions() {
        val stored = readPersistedSessions()
        if (stored.isEmpty()) return
        val installedIds = mutableState.value.installedRootfs.mapTo(hashSetOf()) { it.rootfsId }
        val restored = mutableListOf<TerminalUiSession>()
        for (record in stored) {
            if (closed) break
            if (record.rootfsId !in installedIds || record.processId <= 0) continue
            val bridge = RuntimeTerminalViewClient(appContext) { exitCode ->
                mutableState.value = mutableState.value.copy(lastExitCode = exitCode)
            }
            var attachedSession: AttachedRuntimeTerminalSession? = null
            try {
                val attached = adapter.attachToRunningSession(
                    sessionId = record.sessionId,
                    processId = record.processId,
                    processGroupId = record.processGroupId,
                    columns = 80,
                    rows = 24,
                    sessionClient = bridge,
                )
                attachedSession = attached
                if (closed) {
                    withContext(NonCancellable) { attached.detachAndJoin() }
                    bridge.close()
                    break
                }
                sessionClients[record.sessionId] = bridge
                restored += TerminalUiSession(
                    id = record.sessionId,
                    rootfsId = record.rootfsId,
                    backendId = record.backendId,
                    label = record.label,
                    attachment = attached,
                    viewClient = bridge,
                )
            } catch (cancelled: CancellationException) {
                attachedSession?.let { attachment ->
                    withContext(NonCancellable) { runCatching { attachment.detachAndJoin() } }
                }
                bridge.close()
                throw cancelled
            } catch (_: Throwable) {
                bridge.close()
            }
        }
        val activeSession = restored.lastOrNull()
        mutableState.value = mutableState.value.copy(
            sessions = restored,
            selectedSessionId = activeSession?.id,
            selectedRootfsId = activeSession?.rootfsId ?: mutableState.value.selectedRootfsId,
            selectedBackendId = activeSession?.backendId?.takeIf { it in mutableState.value.backends }
                ?: mutableState.value.selectedBackendId,
        )
        persistSessions(restored)
    }

    private fun readPersistedSessions(): List<PersistedSession> {
        val raw = sessionPreferences.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val sessionId = item.optString("sessionId").takeIf(String::isNotBlank) ?: continue
                    val rootfsId = item.optString("rootfsId").takeIf(String::isNotBlank) ?: continue
                    val backendId = item.optString("backendId").takeIf(String::isNotBlank) ?: continue
                    val processId = item.optInt("processId", 0)
                    if (processId <= 0) continue
                    add(
                        PersistedSession(
                            sessionId = sessionId,
                            rootfsId = rootfsId,
                            backendId = backendId,
                            processId = processId,
                            processGroupId = item.optInt("processGroupId", processId),
                            label = item.optString("label", "Linux session"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSessions(sessions: List<TerminalUiSession>) {
        val array = JSONArray()
        sessions.forEach { session ->
            array.put(
                JSONObject()
                    .put("sessionId", session.id)
                    .put("rootfsId", session.rootfsId)
                    .put("backendId", session.backendId)
                    .put("processId", session.attachment.processId)
                    .put("processGroupId", session.attachment.processGroupId)
                    .put("label", session.label),
            )
        }
        sessionPreferences.edit().putString(KEY_SESSIONS, array.toString()).apply()
    }

    private suspend fun recoverDeployment() {
        deploymentClient.connect()
        val active = deploymentClient.recover().firstOrNull { it.isActive } ?: return
        mutableState.value = mutableState.value.copy(deployment = active)
        val taskId = active.taskId ?: return
        deploymentObserver?.cancel()
        deploymentObserver = scope.launch {
            deploymentClient.observe(com.zerostudio.idea.terminal.runtime.api.DeploymentTaskId(taskId)).collect { snapshot ->
                mutableState.value = mutableState.value.copy(deployment = snapshot)
                if (snapshot.phase == DeploymentPhase.COMPLETED) refreshInstalledRootfs(null)
            }
        }
    }

    private suspend fun refreshInstalledRootfs(preferredId: String?) {
        val installed = withContext(Dispatchers.IO) {
            registry.listInstalled().filter {
                it.status == RootfsInstallStatus.INSTALLED && it.verified
            }
        }
        mutableState.value = mutableState.value.copy(
            installedRootfs = installed,
            selectedRootfsId = preferredId?.takeIf { id -> installed.any { it.rootfsId == id } }
                ?: mutableState.value.selectedRootfsId?.takeIf { id -> installed.any { it.rootfsId == id } }
                ?: installed.firstOrNull()?.rootfsId,
            selectedBackendId = if (preferredId != null && installed.any { it.rootfsId == preferredId }) {
                "proot".takeIf { it in mutableState.value.backends }
                    ?: mutableState.value.backends.firstOrNull()
                    ?: "proot"
            } else {
                mutableState.value.selectedBackendId.takeIf { it in mutableState.value.backends }
                    ?: mutableState.value.backends.firstOrNull()
                    ?: "proot"
            },
        )
    }

    private companion object {
        const val KEY_SESSIONS = "active_sessions"
    }

    private fun RootfsCatalogEntry.toInstallOption(): TerminalInstallOption? {
        val descriptor = RootfsArchiveResolver.resolve(url, Build.SUPPORTED_ABIS) ?: return null
        if (descriptor.distribution != distribution ||
            descriptor.release != release ||
            descriptor.architecture != architecture ||
            descriptor.profile != profile
        ) return null
        return TerminalInstallOption(
            rootfsId = descriptor.rootfsId,
            sourceId = sourceId,
            title = "${releaseLabel} · ${distribution.replaceFirstChar(Char::uppercase)} · ${profile}",
            distribution = descriptor.distribution,
            release = descriptor.release,
            architecture = descriptor.architecture,
            profile = descriptor.profile,
            archiveUrl = descriptor.archiveUrl,
            checksumUrl = descriptor.checksumUrl,
            recommended = isRecommendedRelease,
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        deploymentObserver?.cancel()
        val sessions = mutableState.value.sessions.toList()
        persistSessions(sessions)
        scope.launch {
            sessions.forEach { session ->
                sessionClients.remove(session.id)?.close()
                runCatching { session.attachment.detachAndJoin() }
            }
            sessionClients.clear()
            runtime.close()
            deploymentClient.close()
            scope.cancel()
        }
    }
}

