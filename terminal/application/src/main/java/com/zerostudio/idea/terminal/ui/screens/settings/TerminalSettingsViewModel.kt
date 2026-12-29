package com.zerostudio.idea.terminal.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.zerostudio.idea.terminal.settings.TerminalSettingsRepository
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.ui.screens.terminal.ShortcutAction
import com.zerostudio.idea.terminal.ui.screens.terminal.ShortcutBinding
import com.zerostudio.idea.terminal.settings.TerminalSettingsState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface TerminalSettingsEffect {
    data class WindowChromeChanged(
        val statusBarVisible: Boolean,
        val horizontalStatusBar: Boolean,
        val forceStatusBarVisible: Boolean,
    ) : TerminalSettingsEffect
    data object TerminalAppearanceChanged : TerminalSettingsEffect
}

/**
 * UDF state holder for terminal, appearance and input preferences.
 * Compose screens render [state] and route preference edits through this class.
 */
class TerminalSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TerminalSettingsRepository()
    private val _state = MutableStateFlow(repository.snapshot())
    val state: StateFlow<TerminalSettingsState> = _state.asStateFlow()
    private val _effects = MutableSharedFlow<TerminalSettingsEffect>(extraBufferCapacity = 8)
    private var settingsPageVisible = false
    val effects: SharedFlow<TerminalSettingsEffect> = _effects.asSharedFlow()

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
    fun setTerminalFontSize(value: Int) {
        update { repository.setTerminalFontSize(value) }
        notifyTerminalAppearanceChanged()
    }
    fun setWallTransparency(value: Float) = update { repository.setWallTransparency(value) }
    fun setLayoutMode(value: Int) = update { repository.setLayoutMode(value) }
    fun setCustomBackgroundName(value: String) {
        update { repository.setCustomBackgroundName(value) }
        notifyTerminalAppearanceChanged()
    }
    fun setCustomFontName(value: String) {
        update { repository.setCustomFontName(value) }
        notifyTerminalAppearanceChanged()
    }
    fun setBlackTextColor(value: Boolean) {
        update { repository.setBlackTextColor(value) }
        notifyTerminalAppearanceChanged()
    }
    fun setStatusBar(value: Boolean) {
        update { repository.setStatusBar(value) }
        emitWindowChromeChanged()
    }
    fun setHorizontalStatusBar(value: Boolean) {
        update { repository.setHorizontalStatusBar(value) }
        emitWindowChromeChanged()
    }
    fun setToolbar(value: Boolean) = update { repository.setToolbar(value) }
    fun setToolbarInHorizontal(value: Boolean) = update {
        repository.setToolbarInHorizontal(value)
    }
    fun setInputMode(value: Int) = update { repository.setInputMode(value) }
    fun setVirtualKeys(value: Boolean) = update { repository.setVirtualKeys(value) }
    fun setHideSoftKeyboardIfHardware(value: Boolean) = update {
        repository.setHideSoftKeyboardIfHardware(value)
    }
    fun setBell(value: Boolean) = update { repository.setBell(value) }
    fun setVibrate(value: Boolean) = update { repository.setVibrate(value) }
    fun setShortcutsEnabled(value: Boolean) = update {
        repository.setShortcutsEnabled(value)
    }

    fun getShortcutBinding(action: ShortcutAction): ShortcutBinding =
        Settings.getShortcutBinding(action)

    fun setShortcutBinding(action: ShortcutAction, binding: ShortcutBinding) {
        Settings.setShortcutBinding(action, binding)
        _state.value = repository.snapshot()
    }

    fun getNumberShortcutBinding(): ShortcutBinding =
        Settings.getNumberShortcutBinding()

    fun setNumberShortcutBinding(binding: ShortcutBinding) {
        Settings.setNumberShortcutBinding(binding)
        _state.value = repository.snapshot()
    }

    fun notifyTerminalAppearanceChanged() {
        _effects.tryEmit(TerminalSettingsEffect.TerminalAppearanceChanged)
    }

    fun setSettingsPageVisible(visible: Boolean) {
        settingsPageVisible = visible
        emitWindowChromeChanged()
    }

    private fun emitWindowChromeChanged() {
        val current = _state.value
        _effects.tryEmit(
            TerminalSettingsEffect.WindowChromeChanged(
                statusBarVisible = current.statusBar,
                horizontalStatusBar = current.horizontalStatusBar,
                forceStatusBarVisible = settingsPageVisible,
            ),
        )
    }

    private inline fun update(write: () -> Unit) {
        write()
        _state.value = repository.snapshot()
    }
}
