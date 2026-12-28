package com.zerostudio.idea.terminal.settings

import com.zerostudio.idea.terminal.ui.screens.settings.CloseLastSessionBehavior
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

    private companion object {
        const val MIN_SCROLLBACK_LINES = 100
        const val MAX_SCROLLBACK_LINES = 100_000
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
)
