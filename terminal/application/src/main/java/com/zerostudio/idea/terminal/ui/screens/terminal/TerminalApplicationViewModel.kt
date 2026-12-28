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

data class TerminalScreenState(
    val rootfsItems: List<InstalledRootfs> = emptyList(),
    val selectedRootfsId: String? = null,
    val session: TerminalSession? = null,
    val loading: Boolean = true,
    val starting: Boolean = false,
    val rootAccessConfirmed: Boolean = false,
    val error: String? = null,
    val exitStatus: Int? = null,
) {
    val selectedRootfs: InstalledRootfs?
        get() = rootfsItems.firstOrNull { it.rootfsId == selectedRootfsId }

    val requiresRootConsent: Boolean
        get() = selectedRootfs?.backendId.equals("chroot", ignoreCase = true)
}

class TerminalApplicationViewModel(application: Application) : AndroidViewModel(application) {
    private val terminalClient = RuntimeEmbeddedTerminalClient(application) { exitCode ->
        _state.update { it.copy(session = null, starting = false, exitStatus = exitCode) }
    }

    private val _state = MutableStateFlow(TerminalScreenState())
    val state: StateFlow<TerminalScreenState> = _state.asStateFlow()

    fun terminalClientForScreen(): RuntimeEmbeddedTerminalClient = terminalClient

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
            if (current.session != null || current.starting) current
            else current.copy(
                selectedRootfsId = rootfsId,
                rootAccessConfirmed = false,
                error = null,
                exitStatus = null,
            )
        }
    }

    fun setRootAccessConfirmed(confirmed: Boolean) {
        _state.update { it.copy(rootAccessConfirmed = confirmed, error = null) }
    }

    fun startSession() {
        val current = _state.value
        val rootfs = current.selectedRootfs ?: return
        val requiresConsent = rootfs.backendId.equals("chroot", ignoreCase = true)
        if (requiresConsent && !current.rootAccessConfirmed) {
            _state.update { it.copy(error = "Explicit Chroot root-access consent is required.") }
            return
        }
        if (current.starting || current.session != null) return

        viewModelScope.launch {
            _state.update { it.copy(starting = true, error = null, exitStatus = null) }
            runCatching {
                terminalClient.startSession(
                    rootfsId = rootfs.rootfsId,
                    backendId = rootfs.backendId,
                    rootAccessConfirmed = requiresConsent && current.rootAccessConfirmed,
                    environment = emptyMap(),
                    workingDirectory = "/",
                )
            }.onSuccess { session ->
                _state.update { it.copy(session = session, starting = false) }
            }.onFailure { failure ->
                _state.update {
                    it.copy(
                        starting = false,
                        error = failure.message ?: "Unable to start the terminal session",
                    )
                }
            }
        }
    }

    override fun onCleared() {
        terminalClient.close()
        super.onCleared()
    }
}
