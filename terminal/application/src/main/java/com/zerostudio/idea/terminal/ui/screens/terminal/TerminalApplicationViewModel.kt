package com.zerostudio.idea.terminal.ui.screens.terminal

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalClient
import com.zerostudio.idea.terminal.settings.TerminalSettingsRepository
import com.zerostudio.idea.terminal.ui.screens.settings.CloseLastSessionBehavior
import com.zerostudio.idea.terminal.terminal.TerminalSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import android.content.Context
import android.content.ClipboardManager

sealed interface TerminalUiEffect {
    data object ExitRequested : TerminalUiEffect
}

data class TerminalUiSession(
    val id: String,
    val title: String,
    val rootfsId: String,
    val distribution: String,
    val release: String,
    val architecture: String,
    val backendId: String,
    val session: TerminalSession,
    val client: RuntimeEmbeddedTerminalClient,
    val exitStatus: Int? = null,
)

data class TerminalScreenState(
    val rootfsItems: List<InstalledRootfs> = emptyList(),
    val selectedRootfsId: String? = null,
    val sessions: List<TerminalUiSession> = emptyList(),
    val selectedSessionId: String? = null,
    val loading: Boolean = true,
    val starting: Boolean = false,
    val rootAccessConfirmed: Boolean = false,
    val rootMode: Boolean = false,
    val error: String? = null,
) {
    val selectedRootfs: InstalledRootfs?
        get() = rootfsItems.firstOrNull { it.rootfsId == selectedRootfsId }

    val selectedSession: TerminalUiSession?
        get() = sessions.firstOrNull { it.id == selectedSessionId }

    val requiresRootConsent: Boolean
        get() = selectedRootfs?.backendId.equals("chroot", ignoreCase = true)
}

class TerminalApplicationViewModel(application: Application) :
    AndroidViewModel(application),
    TerminalShortcutActions {
    private val settingsRepository = TerminalSettingsRepository()
    private val clients = ConcurrentHashMap<String, RuntimeEmbeddedTerminalClient>()
    private val finishedBeforeRegistration = ConcurrentHashMap<String, Int>()
    private var nextSessionNumber = 1
    private var startJob: Job? = null
    @Volatile
    private var cleared = false

    private val _state = MutableStateFlow(TerminalScreenState())
    val state: StateFlow<TerminalScreenState> = _state.asStateFlow()
    private val _effects = MutableSharedFlow<TerminalUiEffect>(extraBufferCapacity = 1)
    val effects: SharedFlow<TerminalUiEffect> = _effects.asSharedFlow()

    init {
        refreshRootfs()
    }

    fun refreshRootfs() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val entries = withContext(Dispatchers.IO) {
                    RootfsRegistry(getApplication()).listInstalled()
                }
                if (cleared) return@launch
                _state.update { current ->
                    val retained = current.selectedRootfsId?.takeIf { id ->
                        entries.any { it.rootfsId == id }
                    }
                    val selectedRootfs = entries.firstOrNull { it.rootfsId == retained }
                        ?: entries.firstOrNull()
                    val savedWorkingMode = settingsRepository.snapshot().workingMode
                    current.copy(
                        rootfsItems = entries,
                        selectedRootfsId = selectedRootfs?.rootfsId,
                        rootMode = selectedRootfs?.let { rootfs ->
                            rootfs.backendId.equals("chroot", ignoreCase = true) ||
                                TerminalSessionEnvironmentFactory.isRootModeFor(
                                    rootfs.distribution,
                                    savedWorkingMode,
                                )
                        } ?: false,
                        loading = false,
                        error = if (entries.isEmpty()) {
                            "No verified Rootfs is installed. Complete Rootfs setup first."
                        } else null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (!cleared) {
                    _state.update {
                        it.copy(
                            loading = false,
                            error = failure.message ?: "Unable to read installed Rootfs entries",
                        )
                    }
                }
            }
        }
    }

    fun selectRootfs(rootfsId: String) {
        _state.update { current ->
            val selected = current.rootfsItems.firstOrNull { it.rootfsId == rootfsId }
            if (current.starting || selected == null) current
            else current.copy(
                selectedRootfsId = rootfsId,
                rootAccessConfirmed = false,
                rootMode = selected.backendId.equals("chroot", ignoreCase = true) ||
                    TerminalSessionEnvironmentFactory.isRootModeFor(
                        selected.distribution,
                        settingsRepository.snapshot().workingMode,
                    ),
                error = null,
            )
        }
    }

    fun selectSession(sessionId: String) {
        _state.update { current ->
            if (current.sessions.none { it.id == sessionId }) current
            else current.copy(selectedSessionId = sessionId, error = null)
        }
    }

    fun setRootAccessConfirmed(confirmed: Boolean) {
        _state.update { it.copy(rootAccessConfirmed = confirmed, error = null) }
    }
    
    fun setRootMode(enabled: Boolean) {
        val selected = _state.value.selectedRootfs ?: return
        if (selected.backendId.equals("chroot", ignoreCase = true)) return
        val workingMode = TerminalSessionEnvironmentFactory.workingModeFor(
            selected.distribution,
            enabled,
        )
        settingsRepository.setWorkingMode(workingMode)
        _state.update { it.copy(rootMode = enabled, error = null) }
    }

    fun startSession() {
        startSession(afterStarted = {})
    }

    private fun startSession(afterStarted: () -> Unit) {
        if (cleared) return
        val current = _state.value
        val rootfs = current.selectedRootfs ?: return
        if (current.loading || current.starting) return

        val requiresConsent = rootfs.backendId.equals("chroot", ignoreCase = true)
        if (requiresConsent && !current.rootAccessConfirmed) {
            _state.update { it.copy(error = "Explicit Chroot root-access consent is required.") }
            return
        }

        val sessionKey = UUID.randomUUID().toString()
        val sessionTitle = "Session ${nextSessionNumber++}"
        val client = RuntimeEmbeddedTerminalClient(
            getApplication(),
            onHardwareKey = { keyCode, event, _ ->
                KeyShortcutHandler.handle(keyCode, event, this)
            },
        ) { exitCode ->
            if (!cleared) {
                _state.update { value ->
                    val index = value.sessions.indexOfFirst { it.id == sessionKey }
                    if (index < 0) {
                        if (clients.containsKey(sessionKey)) {
                            finishedBeforeRegistration[sessionKey] = exitCode
                        }
                        value
                    } else {
                        value.copy(
                            sessions = value.sessions.map { session ->
                                if (session.id == sessionKey) session.copy(exitStatus = exitCode) else session
                            },
                        )
                    }
                }
            }
        }

        clients[sessionKey] = client
        _state.update { it.copy(starting = true, error = null) }

        startJob = viewModelScope.launch {
            var sessionEnvironment: TerminalSessionEnvironment? = null
            try {
                sessionEnvironment = TerminalSessionEnvironmentFactory(getApplication()).create(
                    sessionId = sessionKey,
                    rootfs = rootfs,
                    rootMode = current.rootMode || requiresConsent,
                    defaultShell = settingsRepository.snapshot().defaultShell,
                )
                val session = client.startSession(
                    rootfsId = rootfs.rootfsId,
                    backendId = rootfs.backendId,
                    rootAccessConfirmed = requiresConsent && current.rootAccessConfirmed,
                    environment = sessionEnvironment.variables,
                    workingDirectory = sessionEnvironment.workingDirectory,
                )
                if (cleared) {
                    clients.remove(sessionKey, client)
                    client.close()
                    return@launch
                }
                val exitStatus = finishedBeforeRegistration.remove(sessionKey)
                val uiSession = TerminalUiSession(
                    id = sessionKey,
                    title = sessionTitle,
                    rootfsId = rootfs.rootfsId,
                    distribution = rootfs.distribution,
                    release = rootfs.release,
                    architecture = rootfs.architecture,
                    backendId = rootfs.backendId,
                    session = session,
                    client = client,
                    exitStatus = exitStatus,
                )
                _state.update { value ->
                    value.copy(
                        sessions = value.sessions + uiSession,
                        selectedSessionId = sessionKey,
                        starting = false,
                        error = null,
                    )
                }
                afterStarted()
            } catch (cancelled: CancellationException) {
                sessionEnvironment?.environmentFile?.let { file ->
                    if (file.exists()) file.delete()
                }
                clients.remove(sessionKey, client)
                finishedBeforeRegistration.remove(sessionKey)
                client.close()
                throw cancelled
            } catch (failure: Throwable) {
                sessionEnvironment?.environmentFile?.let { file ->
                    if (file.exists()) file.delete()
                }
                clients.remove(sessionKey, client)
                finishedBeforeRegistration.remove(sessionKey)
                client.close()
                if (!cleared) {
                    _state.update {
                        it.copy(
                            starting = false,
                            error = failure.message ?: "Unable to start the terminal session",
                        )
                    }
                }
            } finally {
                if (!cleared) {
                    _state.update { it.copy(starting = false) }
                }
                startJob = null
            }
        }
    }

    fun renameSession(sessionId: String, title: String) {
        val normalized = title.trim().take(64)
        if (normalized.isBlank()) return
        _state.update { current ->
            current.copy(
                sessions = current.sessions.map { session ->
                    if (session.id == sessionId) session.copy(title = normalized) else session
                },
            )
        }
    }

    override fun dispatch(action: ShortcutAction): Boolean {
        return when (action) {
            ShortcutAction.PASTE -> {
                val clipboard = getApplication<Application>()
                    .getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val text = clipboard?.primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(getApplication())
                    ?.toString()
                    .orEmpty()
                val target = _state.value.selectedSession?.session
                if (text.isNotEmpty() && target != null) {
                    val bytes = text.toByteArray(Charsets.UTF_8)
                    target.write(bytes, 0, bytes.size)
                }
                true
            }
            ShortcutAction.NEW_SESSION -> {
                startSession()
                true
            }
            ShortcutAction.CLOSE_SESSION -> {
                closeSelectedSession()
                true
            }
            ShortcutAction.SWITCH_SESSION_PREV -> switchSelectedSession(forward = false)
            ShortcutAction.SWITCH_SESSION_NEXT -> switchSelectedSession(forward = true)
        }
    }

    override fun switchToSession(index: Int): Boolean {
        val sessions = _state.value.sessions
        if (index !in sessions.indices) return true
        selectSession(sessions[index].id)
        return true
    }

    private fun switchSelectedSession(forward: Boolean): Boolean {
        val current = _state.value
        val sessions = current.sessions
        if (sessions.size <= 1) return true
        val index = sessions.indexOfFirst { it.id == current.selectedSessionId }
        val next = if (forward) (index + 1) % sessions.size
        else (index - 1 + sessions.size) % sessions.size
        selectSession(sessions[next].id)
        return true
    }

    private fun closeSelectedSession() {
        val selectedId = _state.value.selectedSessionId ?: return
        closeSession(selectedId)
    }

    fun closeSession(sessionId: String) {
        val current = _state.value
        val isSelected = current.selectedSessionId == sessionId
        if (isSelected && current.sessions.size <= 1) {
            if (settingsRepository.snapshot().closeLastSessionBehavior == CloseLastSessionBehavior.NEW_SESSION) {
                startSession(afterStarted = { removeSession(sessionId) })
            } else {
                removeSession(sessionId)
                _effects.tryEmit(TerminalUiEffect.ExitRequested)
            }
            return
        }

        if (isSelected) {
            val index = current.sessions.indexOfFirst { it.id == sessionId }
            if (index >= 0 && current.sessions.size > 1) {
                val next = if (index < current.sessions.lastIndex) {
                    current.sessions[index + 1]
                } else {
                    current.sessions[index - 1]
                }
                selectSession(next.id)
            }
        }
        removeSession(sessionId)
    }

    private fun removeSession(sessionId: String) {
        val client = clients.remove(sessionId)
        client?.close()
        _state.update { current ->
            val remaining = current.sessions.filterNot { it.id == sessionId }
            val nextSelected = if (current.selectedSessionId == sessionId) {
                remaining.lastOrNull()?.id
            } else {
                current.selectedSessionId?.takeIf { id -> remaining.any { it.id == id } }
            }
            current.copy(
                sessions = remaining,
                selectedSessionId = nextSelected,
                error = null,
            )
        }
    }

    override fun onCleared() {
        cleared = true
        startJob?.cancel()
        startJob = null
        clients.values.forEach(RuntimeEmbeddedTerminalClient::close)
        clients.clear()
        finishedBeforeRegistration.clear()
        super.onCleared()
    }
}
