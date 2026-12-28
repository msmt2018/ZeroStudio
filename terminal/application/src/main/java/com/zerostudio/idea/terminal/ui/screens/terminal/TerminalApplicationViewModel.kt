package com.zerostudio.idea.terminal.ui.screens.terminal

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import com.zerostudio.idea.terminal.runtime.ui.RuntimeEmbeddedTerminalClient
import com.zerostudio.idea.terminal.terminal.TerminalSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
    val error: String? = null,
) {
    val selectedRootfs: InstalledRootfs?
        get() = rootfsItems.firstOrNull { it.rootfsId == selectedRootfsId }

    val selectedSession: TerminalUiSession?
        get() = sessions.firstOrNull { it.id == selectedSessionId }

    val requiresRootConsent: Boolean
        get() = selectedRootfs?.backendId.equals("chroot", ignoreCase = true)
}

class TerminalApplicationViewModel(application: Application) : AndroidViewModel(application) {
    private val clients = ConcurrentHashMap<String, RuntimeEmbeddedTerminalClient>()
    private val finishedBeforeRegistration = ConcurrentHashMap<String, Int>()
    private var nextSessionNumber = 1

    private val _state = MutableStateFlow(TerminalScreenState())
    val state: StateFlow<TerminalScreenState> = _state.asStateFlow()

    init {
        refreshRootfs()
    }

    fun refreshRootfs() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    RootfsRegistry(getApplication()).listInstalled()
                }
            }.onSuccess { entries ->
                _state.update { current ->
                    val retained = current.selectedRootfsId?.takeIf { id ->
                        entries.any { it.rootfsId == id }
                    }
                    current.copy(
                        rootfsItems = entries,
                        selectedRootfsId = retained ?: entries.firstOrNull()?.rootfsId,
                        loading = false,
                        error = if (entries.isEmpty()) {
                            "No verified Rootfs is installed. Complete Rootfs setup first."
                        } else null,
                    )
                }
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        loading = false,
                        error = failure.message ?: "Unable to read installed Rootfs entries",
                    )
                }
            }
        }
    }

    fun selectRootfs(rootfsId: String) {
        _state.update { current ->
            if (current.starting || current.rootfsItems.none { it.rootfsId == rootfsId }) current
            else current.copy(
                selectedRootfsId = rootfsId,
                rootAccessConfirmed = false,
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

    fun startSession() {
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
        val client = RuntimeEmbeddedTerminalClient(getApplication()) { exitCode ->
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

        clients[sessionKey] = client
        _state.update { it.copy(starting = true, error = null) }

        viewModelScope.launch {
            runCatching {
                client.startSession(
                    rootfsId = rootfs.rootfsId,
                    backendId = rootfs.backendId,
                    rootAccessConfirmed = requiresConsent && current.rootAccessConfirmed,
                    environment = emptyMap(),
                    workingDirectory = "/",
                )
            }.onSuccess { session ->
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
            }.onFailure { failure ->
                clients.remove(sessionKey)
                client.close()
                _state.update {
                    it.copy(
                        starting = false,
                        error = failure.message ?: "Unable to start the terminal session",
                    )
                }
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

    fun closeSession(sessionId: String) {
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
        clients.values.forEach(RuntimeEmbeddedTerminalClient::close)
        clients.clear()
        finishedBeforeRegistration.clear()
        super.onCleared()
    }
}
