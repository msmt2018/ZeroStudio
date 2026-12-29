package com.zerostudio.idea.terminal.settings

import com.zerostudio.idea.terminal.ui.screens.settings.CloseLastSessionBehavior
import com.zerostudio.idea.terminal.ui.screens.settings.InputMode
import com.zerostudio.idea.terminal.ui.screens.settings.LayoutMode
import com.zerostudio.idea.terminal.ui.screens.settings.ShellType

/**
 * Repository for settings consumed by the standalone terminal screens.
 *
 * It deliberately uses the existing Settings preference namespace and keys so
 * upgrading from the legacy terminal UI does not reset user configuration.
 */
class TerminalSettingsRepository {
    fun snapshot(): TerminalSettingsState = TerminalSettingsState(
        workingMode = Settings.working_Mode,
        defaultShell = Settings.default_shell,
        rootfsExecutionBackend = Settings.rootfs_execution_backend,
        closeLastSessionBehavior = Settings.close_last_session_behavior,
        scrollbackLines = Settings.scrollback_lines,
        linuxDistributionVersion = Settings.linux_distribution_version,
        debianDistributionVersion = Settings.debian_distribution_version,
        useCustomRootfsUrl = Settings.use_custom_rootfs_url,
        customRootfsUrl = Settings.custom_rootfs_url,
        terminalFontSize = Settings.terminal_font_size,
        wallTransparency = Settings.wallTransparency,
        layoutMode = Settings.layout_mode,
        customBackgroundName = Settings.custom_background_name,
        customFontName = Settings.custom_font_name,
        blackTextColor = Settings.blackTextColor,
        statusBar = Settings.statusBar,
        horizontalStatusBar = Settings.horizontal_statusBar,
        toolbar = Settings.toolbar,
        toolbarInHorizontal = Settings.toolbar_in_horizontal,
        inputMode = Settings.input_mode,
        virtualKeys = Settings.virtualKeys,
        hideSoftKeyboardIfHardware = Settings.hide_soft_keyboard_if_hwd,
        bell = Settings.bell,
        vibrate = Settings.vibrate,
        shortcutsEnabled = Settings.shortcuts_enabled,
    )

    fun setWorkingMode(value: Int) {
        Settings.working_Mode = value
    }

    fun setDefaultShell(value: Int) {
        require(value in ShellType.BASH..ShellType.ZSH)
        Settings.default_shell = value
    }

    fun setRootfsExecutionBackend(value: String) {
        require(value == "proot" || value == "proroot")
        Settings.rootfs_execution_backend = value
    }

    fun setCloseLastSessionBehavior(value: Int) {
        require(value == CloseLastSessionBehavior.EXIT_APP || value == CloseLastSessionBehavior.NEW_SESSION)
        Settings.close_last_session_behavior = value
    }

    fun setScrollbackLines(value: Int) {
        require(value in MIN_SCROLLBACK_LINES..MAX_SCROLLBACK_LINES)
        Settings.scrollback_lines = value
    }

    fun setLinuxDistributionVersion(value: String) {
        Settings.linux_distribution_version = value
    }

    fun setDebianDistributionVersion(value: String) {
        Settings.debian_distribution_version = value
    }

    fun setUseCustomRootfsUrl(value: Boolean) {
        Settings.use_custom_rootfs_url = value
    }

    fun setCustomRootfsUrl(value: String) {
        Settings.custom_rootfs_url = value
    }

    fun setTerminalFontSize(value: Int) {
        require(value in MIN_FONT_SIZE..MAX_FONT_SIZE)
        Settings.terminal_font_size = value
    }

    fun setWallTransparency(value: Float) {
        require(value.isFinite() && value in 0f..1f)
        Settings.wallTransparency = value
    }

    fun setLayoutMode(value: Int) {
        require(value == LayoutMode.CLASSIC || value == LayoutMode.TAB_BAR)
        Settings.layout_mode = value
    }

    fun setCustomBackgroundName(value: String) {
        Settings.custom_background_name = value
    }

    fun setCustomFontName(value: String) {
        Settings.custom_font_name = value
    }

    fun setBlackTextColor(value: Boolean) {
        Settings.blackTextColor = value
    }

    fun setStatusBar(value: Boolean) {
        Settings.statusBar = value
    }

    fun setHorizontalStatusBar(value: Boolean) {
        Settings.horizontal_statusBar = value
    }

    fun setToolbar(value: Boolean) {
        Settings.toolbar = value
    }

    fun setToolbarInHorizontal(value: Boolean) {
        Settings.toolbar_in_horizontal = value
    }

    fun setInputMode(value: Int) {
        require(value in InputMode.DEFAULT..InputMode.VISIBLE_PASSWORD)
        Settings.input_mode = value
    }

    fun setVirtualKeys(value: Boolean) {
        Settings.virtualKeys = value
    }

    fun setHideSoftKeyboardIfHardware(value: Boolean) {
        Settings.hide_soft_keyboard_if_hwd = value
    }

    fun setBell(value: Boolean) {
        Settings.bell = value
    }

    fun setVibrate(value: Boolean) {
        Settings.vibrate = value
    }

    fun setShortcutsEnabled(value: Boolean) {
        Settings.shortcuts_enabled = value
    }

    private companion object {
        const val MIN_SCROLLBACK_LINES = 100
        const val MAX_SCROLLBACK_LINES = 100_000
        const val MIN_FONT_SIZE = 10
        const val MAX_FONT_SIZE = 20
    }
}

data class TerminalSettingsState(
    val workingMode: Int,
    val defaultShell: Int,
    val rootfsExecutionBackend: String,
    val closeLastSessionBehavior: Int,
    val scrollbackLines: Int,
    val linuxDistributionVersion: String,
    val debianDistributionVersion: String,
    val useCustomRootfsUrl: Boolean,
    val customRootfsUrl: String,
    val terminalFontSize: Int,
    val wallTransparency: Float,
    val layoutMode: Int,
    val customBackgroundName: String,
    val customFontName: String,
    val blackTextColor: Boolean,
    val statusBar: Boolean,
    val horizontalStatusBar: Boolean,
    val toolbar: Boolean,
    val toolbarInHorizontal: Boolean,
    val inputMode: Int,
    val virtualKeys: Boolean,
    val hideSoftKeyboardIfHardware: Boolean,
    val bell: Boolean,
    val vibrate: Boolean,
    val shortcutsEnabled: Boolean,
)
