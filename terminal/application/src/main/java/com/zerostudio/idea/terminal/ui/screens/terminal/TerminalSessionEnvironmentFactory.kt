package com.zerostudio.idea.terminal.ui.screens.terminal

import android.content.Context
import android.content.pm.ApplicationInfo
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.RootfsEnvironmentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.ui.screens.settings.ShellType
import com.zerostudio.idea.utils.Environment
import java.io.File
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TerminalSessionEnvironment(
    val variables: Map<String, String>,
    val workingDirectory: String,
    val environmentFile: File,
)

/**
 * Builds the explicit guest environment formerly assembled inside MkSession.
 *
 * The Environment model remains owned by core/common. This adapter only layers
 * Rootfs-specific guest values on top and writes the per-session snapshot that
 * the Runtime backend sources after mounting /opt/zerostudio.
 */
class TerminalSessionEnvironmentFactory(context: Context) {
    private val appContext = context.applicationContext

    suspend fun create(
        sessionId: String,
        rootfs: InstalledRootfs,
        rootMode: Boolean,
        defaultShell: Int,
    ): TerminalSessionEnvironment = withContext(Dispatchers.IO) {
        require(sessionId.isNotBlank()) { "Terminal session id cannot be blank" }
        require(rootfs.verified && rootfs.status == RootfsInstallStatus.INSTALLED) {
            "Only a verified installed Rootfs can receive a terminal environment"
        }

        Environment.init(appContext)
        Environment.prepareDirectoriesAsync().get(ENVIRONMENT_PREPARATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        Rootfs.ensureDevelopmentEnvironment()

        val base = LinkedHashMap<String, String>()
        Environment.putEnvironment(base, false)

        val prefix = requireNotNull(base["ANDROIDIDE_TERMINAL_PREFIX"]) {
            "AndroidIDE terminal prefix is unavailable"
        }
        val terminalBin = requireNotNull(base["ANDROIDIDE_TERMINAL_BIN_DIR"]) {
            "AndroidIDE terminal bin directory is unavailable"
        }
        val terminalLibraryPath = requireNotNull(base["ANDROIDIDE_TERMINAL_LD_LIBRARY_PATH"]) {
            "AndroidIDE terminal library path is unavailable"
        }
        val nativeLibraryDirectory = appContext.applicationInfo.nativeLibraryDir
        val guestHome = if (rootMode) "/root" else "/home/zerostudio"
        val rootfsDirectory = File(rootfs.absolutePath).canonicalFile
        require(rootfsDirectory.isDirectory) { "Installed Rootfs directory is missing: $rootfsDirectory" }

        val homeDirectory = File(rootfsDirectory, guestHome.removePrefix("/")).canonicalFile
        require(homeDirectory.path.startsWith(rootfsDirectory.path + File.separator)) {
            "Guest home path escapes the selected Rootfs"
        }
        if (!homeDirectory.isDirectory) {
            check(homeDirectory.mkdirs() || homeDirectory.isDirectory) {
                "Unable to create guest home directory: $guestHome"
            }
        }
        homeDirectory.setReadable(true, false)
        homeDirectory.setWritable(true, true)
        homeDirectory.setExecutable(true, false)

        val linker = if (File("/system/bin/linker64").isFile) {
            "/system/bin/linker64"
        } else {
            "/system/bin/linker"
        }
        val shell = resolveShell(defaultShell)
        val safeSessionId = sessionId.replace(SESSION_ID_UNSAFE, "_")
        val environmentPath = "/opt/zerostudio/env.d/sessions/$safeSessionId.sh"
        val environmentFile = File(
            Rootfs.developmentEnvironmentDir,
            "env.d/sessions/$safeSessionId.sh",
        )

        base["TERMIX_PREFIX"] = prefix
        base["TERMIX_ROOTFS_ID"] = rootfs.rootfsId
        base["TERMIX_ROOTFS_DISTRIBUTION"] = rootfs.distribution
        base["TERMIX_ROOTFS_RUNTIME"] = rootfs.backendId
        base["TERMIX_ROOTFS_ROOT"] = if (rootMode) "1" else "0"
        base["TERMIX_ROOTFS_HOME"] = guestHome
        base["TERMIX_SHELL"] = shell
        base["TERMIX_ENV_FILE"] = environmentPath
        base["ANDROIDIDE_DEV_ENV_HOME"] = "/opt/zerostudio"
        base["ANDROIDIDE_SDKMAN_DIR"] = "/opt/zerostudio/sdkman"
        base["SDKMAN_DIR"] = "/opt/zerostudio/sdkman"
        base["SDKMAN_INIT_SCRIPT"] = "/opt/zerostudio/sdkman/bin/sdkman-init.sh"

        base["HOME"] = base["HOME"] ?: appContext.filesDir.absolutePath
        base["PUBLIC_HOME"] = appContext.getExternalFilesDir(null)?.absolutePath.orEmpty()
        base["COLORTERM"] = "truecolor"
        base["TERM"] = "xterm-256color"
        base["LANG"] = "C.UTF-8"
        base["BIN"] = terminalBin
        base["DEBUG"] = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0).toString()
        base["PREFIX"] = prefix
        base["LD_LIBRARY_PATH"] = terminalLibraryPath
        base["LINKER"] = linker
        base["NATIVE_LIB_DIR"] = nativeLibraryDirectory
        base["PKG"] = appContext.packageName
        base["RISH_APPLICATION_ID"] = appContext.packageName
        base["PKG_PATH"] = appContext.applicationInfo.sourceDir

        RootfsEnvironmentSnapshot.write(environmentFile, base)

        TerminalSessionEnvironment(
            variables = LinkedHashMap(base),
            workingDirectory = guestHome,
            environmentFile = environmentFile,
        )
    }

    private fun resolveShell(defaultShell: Int): String {
        val path = when (defaultShell) {
            ShellType.BASH -> "/bin/bash"
            ShellType.ASH -> "/bin/ash"
            ShellType.ZSH -> "/bin/zsh"
            else -> "/bin/bash"
        }
        return path
    }

    companion object {
        private const val ENVIRONMENT_PREPARATION_TIMEOUT_SECONDS = 30L
        private val SESSION_ID_UNSAFE = Regex("[^A-Za-z0-9_-]")
        private val ROOT_MODES = setOf(WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN_ROOT)

        fun isRootModeFor(distribution: String, workingMode: Int): Boolean {
            if (workingMode !in ROOT_MODES) return false
            return when (distribution.lowercase()) {
                "ubuntu" -> workingMode == WorkingMode.UBUNTU_ROOT
                "debian" -> workingMode == WorkingMode.DEBIAN_ROOT
                else -> false
            }
        }

        fun workingModeFor(distribution: String, rootMode: Boolean): Int =
            when (distribution.lowercase()) {
                "ubuntu" -> if (rootMode) WorkingMode.UBUNTU_ROOT else WorkingMode.UBUNTU
                "debian" -> if (rootMode) WorkingMode.DEBIAN_ROOT else WorkingMode.DEBIAN
                else -> WorkingMode.ALPINE
            }
    }
}
