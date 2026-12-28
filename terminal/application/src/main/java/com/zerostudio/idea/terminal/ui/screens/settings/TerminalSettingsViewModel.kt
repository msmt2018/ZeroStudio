package com.zerostudio.idea.terminal.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.zerostudio.idea.terminal.settings.TerminalSettingsRepository
import com.zerostudio.idea.terminal.settings.TerminalSettingsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UDF state holder for terminal startup, backend and session preferences.
 * Compose screens render [state] and route every edit through this ViewModel.
 */
class TerminalSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TerminalSettingsRepository()
    private val _state = MutableStateFlow(repository.snapshot())
    val state: StateFlow<TerminalSettingsState> = _state.asStateFlow()

    fun setWorkingMode(value: Int) = update { repository.setWorkingMode(value) }
    fun setDefaultShell(value: Int) = update { repository.setDefaultShell(value) }
    fun setRootfsExecutionBackend(value: String) = update {
        repository.setRootfsExecutionBackend(value)
    }
    fun setCloseLastSessionBehavior(value: Int) = update {
        repository.setCloseLastSessionBehavior(value)
    }
    fun setScrollbackLines(value: Int) = update { repository.setScrollbackLines(value) }
    fun setLinuxDistributionVersion(value: String) = update {
        repository.setLinuxDistributionVersion(value)
    }
    fun setDebianDistributionVersion(value: String) = update {
        repository.setDebianDistributionVersion(value)
    }
    fun setUseCustomRootfsUrl(value: Boolean) = update {
        repository.setUseCustomRootfsUrl(value)
    }
    fun setCustomRootfsUrl(value: String) = update {
        repository.setCustomRootfsUrl(value)
    }

    private inline fun update(write: () -> Unit) {
        write()
        _state.value = repository.snapshot()
    }
}
