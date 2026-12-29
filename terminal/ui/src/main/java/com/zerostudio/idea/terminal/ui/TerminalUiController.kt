package com.zerostudio.idea.terminal.ui

import android.content.Context
import android.os.Build
import com.zerostudio.idea.terminal.emulator.adapter.AttachedRuntimeTerminalSession
import com.zerostudio.idea.terminal.emulator.adapter.RuntimeExternalTerminalSessionAdapter
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeDeploymentRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalDeploymentClient
import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.terminal.TerminalSessionClient
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
    private val mutableState = MutableStateFlow(TerminalUiState())
    val state: StateFlow<TerminalUiState> = mutableState.asStateFlow()

    @Volatile private var closed = false
    private var deploymentObserver: Job? = null
    private val sessionClients = LinkedHashMap<String, TerminalUiSessionClient>()

    fun load() {
        if (closed || mutableState.value.isLoading.not()) return
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val installed = registry.listInstalled()
                    val entries = RootfsCatalog.load(appContext)
                    val options = entries.mapNotNull { entry -> entry.toInstallOption() }
                        .distinctBy { it.rootfsId }
                        .sortedWith(compareByDescending<TerminalInstallOption> { it.recommended }
                            .thenBy { it.distribution }
                            .thenByDescending { it.release })
                    installed to options
                }
                runtime.connect()
                val backends = runtime.listBackends().map { it.id.value }.ifEmpty { listOf("proot") }
                mutableState.value = mutableState.value.copy(
                    isLoading = false,
                    installedRootfs = data.first,
                    installOptions = data.second,
                    backends = backends,
                    selectedRootfsId = data.first.firstOrNull()?.rootfsId,
                    selectedInstallRootfsId = data.second.firstOrNull()?.rootfsId,
                    selectedBackendId = data.first.firstOrNull()?.backendId ?: "proot",
                )
                recoverDeployment()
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
                    ),
                )
                deploymentObserver?.cancel()
                deploymentObserver = launch {
                    deploymentClient.observe(taskId).collect { snapshot ->
                        mutableState.value = mutableState.value.copy(deployment = snapshot, error = null)
                        if (snapshot.phase == DeploymentPhase.COMPLETED) {
                            refreshInstalledRootfs(option.rootfsId)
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

        scope.launch {
            mutableState.value = mutableState.value.copy(isStartingSession = true, error = null)
            val sessionId = "terminal-" + UUID.randomUUID().toString().replace("-", "")
            val bridge = TerminalUiSessionClient(appContext) { exitCode ->
                mutableState.value = mutableState.value.copy(lastExitCode = exitCode)
            }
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
                sessionClients[sessionId] = bridge
                val tab = TerminalUiSession(
                    id = sessionId,
                    rootfsId = rootfs.rootfsId,
                    backendId = backendId,
                    label = "${rootfs.distribution} ${rootfs.release} · ${backendId}",
                    attachment = attached,
                )
                mutableState.value = mutableState.value.copy(
                    sessions = mutableState.value.sessions + tab,
                    selectedSessionId = sessionId,
                    isStartingSession = false,
                    error = null,
                )
            } catch (cancelled: CancellationException) {
                bridge.close()
                throw cancelled
            } catch (failure: Throwable) {
                bridge.close()
                mutableState.value = mutableState.value.copy(
                    isStartingSession = false,
                    error = failure.message ?: "Unable to start Linux session",
                )
            }
        }
    }

    fun selectSession(sessionId: String) {
        if (mutableState.value.sessions.none { it.id == sessionId }) return
        mutableState.value = mutableState.value.copy(selectedSessionId = sessionId)
    }

    fun closeSession(sessionId: String) {
        val current = mutableState.value.sessions.firstOrNull { it.id == sessionId } ?: return
        current.attachment.terminate()
        sessionClients.remove(sessionId)?.close()
        val remaining = mutableState.value.sessions.filterNot { it.id == sessionId }
        mutableState.value = mutableState.value.copy(
            sessions = remaining,
            selectedSessionId = remaining.lastOrNull()?.id,
        )
    }

    fun newSession() = startSession(rootAccessConfirmed = mutableState.value.selectedBackendId != "chroot")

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
        val installed = withContext(Dispatchers.IO) { registry.listInstalled() }
        mutableState.value = mutableState.value.copy(
            installedRootfs = installed,
            selectedRootfsId = preferredId?.takeIf { id -> installed.any { it.rootfsId == id } }
                ?: mutableState.value.selectedRootfsId?.takeIf { id -> installed.any { it.rootfsId == id } }
                ?: installed.firstOrNull()?.rootfsId,
        )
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
        mutableState.value.sessions.forEach { session ->
            session.attachment.terminate()
            sessionClients.remove(session.id)?.close()
        }
        sessionClients.clear()
        runtime.close()
        deploymentClient.close()
        scope.cancel()
    }
}

private class TerminalUiSessionClient(
    private val context: Context,
    private val onExit: (Int) -> Unit,
) : TerminalSessionClient, Closeable {
    @Volatile private var closed = false

    override fun onTextChanged(changedSession: com.zerostudio.idea.terminal.terminal.TerminalSession) = Unit
    override fun onTitleChanged(changedSession: com.zerostudio.idea.terminal.terminal.TerminalSession) = Unit
    override fun onSessionFinished(finishedSession: com.zerostudio.idea.terminal.terminal.TerminalSession) {
        if (!closed) onExit(finishedSession.exitStatus)
    }
    override fun onCopyTextToClipboard(session: com.zerostudio.idea.terminal.terminal.TerminalSession, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Terminal", text))
    }
    override fun onPasteTextFromClipboard(session: com.zerostudio.idea.terminal.terminal.TerminalSession?) {
        val target = session ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(context)?.toString() ?: return
        val bytes = text.toByteArray(Charsets.UTF_8)
        target.write(bytes, 0, bytes.size)
    }
    override fun onBell(session: com.zerostudio.idea.terminal.terminal.TerminalSession) = Unit
    override fun onColorsChanged(session: com.zerostudio.idea.terminal.terminal.TerminalSession) = Unit
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun setTerminalShellPid(session: com.zerostudio.idea.terminal.terminal.TerminalSession, pid: Int) = Unit
    override fun getTerminalCursorStyle(): Int = com.zerostudio.idea.terminal.terminal.TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE
    override fun logError(tag: String, message: String) = android.util.Log.e(tag, message)
    override fun logWarn(tag: String, message: String) = android.util.Log.w(tag, message)
    override fun logInfo(tag: String, message: String) = android.util.Log.i(tag, message)
    override fun logDebug(tag: String, message: String) = android.util.Log.d(tag, message)
    override fun logVerbose(tag: String, message: String) = android.util.Log.v(tag, message)
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) = android.util.Log.e(tag, message, e)
    override fun logStackTrace(tag: String, e: Exception) = android.util.Log.e(tag, "Terminal session error", e)

    override fun close() {
        closed = true
    }
}
