package com.zerostudio.idea.terminal.ui.screens.terminal

import android.content.Context
import android.os.Build
import com.zerostudio.idea.terminal.libcommons.alpineDir
import com.zerostudio.idea.terminal.libcommons.alpineHomeDir
import com.zerostudio.idea.terminal.libcommons.archHomeDir
import com.zerostudio.idea.terminal.libcommons.application
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.libcommons.createFileIfNot
import com.zerostudio.idea.terminal.libcommons.localBinDir
import com.zerostudio.idea.terminal.libcommons.localDir
import com.zerostudio.idea.terminal.libcommons.pendingCommand
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.App
import com.zerostudio.idea.terminal.App.getTempDir
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.terminal.core.BuildConfig
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.DebianRootfsArtifact
import com.zerostudio.idea.terminal.rootfs.RootfsArtifact
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsArtifact
import com.zerostudio.idea.terminal.service.PulseAudioServer
import com.zerostudio.idea.terminal.ui.screens.settings.ShellType
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.io.File
import java.io.FileOutputStream

object MkSession {
    fun createSession(
        context: Context, sessionClient: TerminalSessionClient,
        session_id: String,
        workingMode: Int,
        initialCommand: String? = null,
        environmentOverrides: Map<String, String> = emptyMap(),
        runInitialCommandOnHost: Boolean = false,
        forceRootfsLauncher: Boolean = false,
    ): TerminalSession {
        with(context) {
            val sessionPendingCommand = if (forceRootfsLauncher) null else pendingCommand
            // Make the same IDE toolchain environment available to every terminal
            // session. Rootfs-specific values are layered on top below so guest HOME,
            // PATH and loader paths remain isolated from the Android host.
            Environment.init(applicationContext)
            Rootfs.ensureDevelopmentEnvironment()
            val isDebianMode = workingMode == WorkingMode.DEBIAN || workingMode == WorkingMode.DEBIAN_ROOT
            val isUbuntuMode = workingMode == WorkingMode.UBUNTU || workingMode == WorkingMode.UBUNTU_ROOT
            val rootfsArtifact: RootfsArtifact? = if (isUbuntuMode || isDebianMode) {
                Rootfs.rootfsArtifact(workingMode)
            } else {
                null
            }
            val debianArtifact: DebianRootfsArtifact? = if (isDebianMode && rootfsArtifact == null) {
                Rootfs.debianArtifact(workingMode)
            } else {
                null
            }
            check(
                (!isUbuntuMode || rootfsArtifact != null) &&
                    (!isDebianMode || rootfsArtifact != null || debianArtifact != null)
            ) {
                "Selected Rootfs is not supported for device ABIs: ${Build.SUPPORTED_ABIS.joinToString()}"
            }
            val defaultWorkingDir = when (workingMode) {
                WorkingMode.ARCH,
                WorkingMode.ARCH_ROOT -> archHomeDir().path
                WorkingMode.UBUNTU,
                WorkingMode.UBUNTU_ROOT,
                WorkingMode.DEBIAN,
                WorkingMode.DEBIAN_ROOT -> filesDir.path
                else -> alpineHomeDir().path
            }
            val workingDir = sessionPendingCommand?.workingDir ?: defaultWorkingDir

            val initFile: File = localBinDir().child("init-host")

            initFile.parentFile?.mkdirs()
            initFile.writeText(assets.open("init-host.sh").bufferedReader().use { it.readText() })


            localBinDir().child("init").apply {
                writeText(assets.open("init.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-root").apply {
                writeText(assets.open("init-root.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-arch").apply {
                createFileIfNot()
                writeText(assets.open("init-arch.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-arch-host").apply {
                createFileIfNot()
                writeText(assets.open("init-arch-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-arch-root").apply {
                createFileIfNot()
                writeText(assets.open("init-arch-root.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-glibc-host").apply {
                writeText(assets.open("init-glibc-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }
            val sessionTmpDir = getTempDir().child(session_id).also {
                if (it.exists()) {
                    it.deleteRecursively()
                }
                it.mkdirs()
            }

            val env = linkedMapOf<String, String>().apply {
                // Core IDE toolchain variables: JAVA_HOME, ANDROID_HOME, NDK_HOME,
                // CMAKE_HOME, KOTLINC_HOME, GRADLE_USER_HOME, PROJECTS, TMPDIR, etc.
                Environment.putEnvironment(this, false)
                // SDKMAN lives outside each distro RootFS and is mounted at this stable guest path.
                put("TERMIX_PREFIX", requireNotNull(this["ANDROIDIDE_TERMINAL_PREFIX"]))
                put("TERMIX_ROOTFS_RUNTIME", Settings.rootfs_execution_backend)
                val rootMode = workingMode == WorkingMode.UBUNTU_ROOT ||
                    workingMode == WorkingMode.DEBIAN_ROOT
                put("TERMIX_ROOTFS_ROOT", if (rootMode) "1" else "0")
                put("TERMIX_ROOTFS_HOME", if (rootMode) "/root" else "/home/zerostudio")
                put("SDKMAN_DIR", "/opt/zerostudio/sdkman")
                put("SDKMAN_INIT_SCRIPT", "/opt/zerostudio/sdkman/bin/sdkman-init.sh")

                // Android host / PRoot runtime variables. These deliberately override
                // colliding core defaults without discarding the remaining toolchain map.
                put("HOME", "/sdcard")
                put("PUBLIC_HOME", getExternalFilesDir(null)?.absolutePath.orEmpty())
                put("COLORTERM", "truecolor")
                put("TERM", "xterm-256color")
                put("LANG", "C.UTF-8")
                put("BIN", requireNotNull(this["ANDROIDIDE_TERMINAL_BIN_DIR"]))
                put("DEBUG", BuildConfig.DEBUG.toString())
                put("PREFIX", requireNotNull(this["ANDROIDIDE_TERMINAL_PREFIX"]))
                // Do not leak the IDE's host LD_LIBRARY_PATH into a Linux guest.
                // PRoot's Android-side helper libraries remain the only loader path.
                put("LD_LIBRARY_PATH", requireNotNull(this["ANDROIDIDE_TERMINAL_LD_LIBRARY_PATH"]))
                put("LINKER", if (File("/system/bin/linker64").exists()) "/system/bin/linker64" else "/system/bin/linker")
                put("NATIVE_LIB_DIR", applicationInfo.nativeLibraryDir)
                put("PKG", packageName)
                put("RISH_APPLICATION_ID", packageName)
                put("PKG_PATH", applicationInfo.sourceDir)
                put("PROOT_TMP_DIR", sessionTmpDir.absolutePath)
                put("TMPDIR", getTempDir().absolutePath)
            }

            rootfsArtifact?.let { artifact ->
                env["TERMIX_ROOTFS_ID"] = artifact.rootfsId
                env["TERMIX_ROOTFS_ARCHIVE"] = artifact.localArchiveFileName
                if (artifact.rootfsId.contains("minimal", ignoreCase = true)) {
                    // Ubuntu Base minimal needs one-time package-index/tool bootstrap.
                    // Standard WSL and Debian images are usable immediately.
                    env["TERMIX_BOOTSTRAP_APT"] = "1"
                } else {
                    env.remove("TERMIX_BOOTSTRAP_APT")
                }
            }

            debianArtifact?.let { artifact ->
                env["TERMIX_ROOTFS_ID"] = artifact.rootfsId
                env["TERMIX_ROOTFS_ARCHIVE"] = artifact.localArchiveFileName
            }

            // The PRoot binary is built with PROOT_UNBUNDLE_LOADER. MkSession
            // supplies the matching static loader from Android's extracted JNI directory.

            val shellPath = when (Settings.default_shell) {
                ShellType.BASH -> "/bin/bash"
                ShellType.ZSH -> "/bin/zsh"
                ShellType.ASH -> "/bin/ash"
                else -> "/bin/ash"
            }
            env["TERMIX_SHELL"] = shellPath

            // Preserve only Android variables that actually exist on this device.
            System.getenv().forEach { (name, value) -> env[name] = value }

            // PRoot is compiled with PROOT_UNBUNDLE_LOADER. The static loader is
            // packaged as libloader.so and extracted by Android into nativeLibraryDir.
            // Ubuntu/Debian may use ProRoot, while all other distro launchers still use PRoot.
            val usesProotRuntime = (!isUbuntuMode && !isDebianMode) ||
                Settings.rootfs_execution_backend == "proot"
            if (usesProotRuntime) {
                val prootLoader = File(applicationInfo.nativeLibraryDir, "libloader.so")
                check(prootLoader.isFile && prootLoader.canExecute()) {
                    "PRoot exec loader is missing or not executable: ${prootLoader.absolutePath}"
                }
                env["PROOT_LOADER"] = prootLoader.absolutePath
                val prootLoader32 = File(applicationInfo.nativeLibraryDir, "libloader32.so")
                if (prootLoader32.isFile && prootLoader32.canExecute()) {
                    env["PROOT_LOADER_32"] = prootLoader32.absolutePath
                }
            }

            localDir().child("stat").apply {
                if (exists().not()){
                    writeText(stat)
                }
            }

            sessionPendingCommand?.rootfsCommand?.let { env["TERMIX_ROOTFS_COMMAND"] = it }
            initialCommand?.takeIf { it.isNotBlank() && !runInitialCommandOnHost }?.let { command ->
                require(sessionPendingCommand?.rootfsCommand == null) {
                    "An initial command cannot be combined with a legacy pending rootfs command"
                }
                env["TERMIX_ROOTFS_COMMAND"] = command
            }
            sessionPendingCommand?.env?.let { Environment.putAssignments(env, it.asList()) }

            sessionPendingCommand?.env?.forEach { entry ->
                val separator = entry.indexOf('=')
                if (separator > 0) {
                    env[entry.substring(0, separator)] = entry.substring(separator + 1)
                }
            }

            environmentOverrides.forEach { (name, value) ->
                require(name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                    "Invalid terminal environment variable name: $name"
                }
                env[name] = value
            }

            // Keep each session's exported environment separate: multiple tabs may
            // start different RootFS instances concurrently with different overrides.
            val safeSessionId = session_id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val guestEnvironmentPath = "/opt/zerostudio/env.d/sessions/$safeSessionId.sh"
            env["TERMIX_ENV_FILE"] = guestEnvironmentPath
            val guestEnvironmentFile = File(
                Rootfs.developmentEnvironmentDir,
                "env.d/sessions/$safeSessionId.sh"
            )
            guestEnvironmentFile.parentFile?.mkdirs()
            guestEnvironmentFile.writeText(buildString {
                appendLine("# Generated by ZeroStudio terminal:app. Do not edit.")
                env.forEach { (name, value) ->
                    if (name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                        append("export ").append(name).append("='")
                        append(value.replace("'", "'\"'\"'"))
                        appendLine("\'")
                    }
                }
                appendLine("# Restore Linux guest defaults after importing every core variable.")
                appendLine("export HOME='\${TERMIX_ROOTFS_HOME:-/root}'")
                appendLine("export TMPDIR=/tmp")
                appendLine("unset LD_LIBRARY_PATH")
                appendLine("PATH=\${ANDROIDIDE_GUEST_SYSTEM_PATH}:\${ANDROIDIDE_TOOLCHAIN_PATH}")
                appendLine("export PATH")
            })

            val args: Array<String>

            // A rootfsCommand is executed by the distro launcher after PRoot has mounted
            // the guest filesystem. Ordinary pending commands keep their legacy host-shell path.
            val shell = if (runInitialCommandOnHost && !initialCommand.isNullOrBlank()) {
                args = arrayOf("-c", initialCommand)
                "/system/bin/sh"
            } else if (sessionPendingCommand == null || sessionPendingCommand?.rootfsCommand != null || initialCommand != null) {
                val init = when (workingMode) {
                    WorkingMode.ALPINE -> initFile
                    WorkingMode.ALPINE_ROOT -> localBinDir().child("init-root")
                    WorkingMode.ARCH -> localBinDir().child("init-arch-host")
                    WorkingMode.ARCH_ROOT -> localBinDir().child("init-arch-root")
                    WorkingMode.UBUNTU,
                    WorkingMode.UBUNTU_ROOT,
                    WorkingMode.DEBIAN,
                    WorkingMode.DEBIAN_ROOT -> localBinDir().child("init-glibc-host")
                    else -> null
                }
                val readyFile = sessionTmpDir.resolve("pulse-ready-${System.nanoTime()}")
                val pulseServer = if (sessionPendingCommand?.rootfsCommand == null && initialCommand == null && PulseAudioServer.supportsMode(workingMode)) {
                    PulseAudioServer.start(context, readyFile)
                } else {
                    null
                }
                args = when {
                    init == null -> emptyArray()
                    pulseServer == null -> arrayOf("-c", init.absolutePath)
                    else -> {
                        // Wait off the UI thread while the service extracts and starts PulseAudio.
                        arrayOf(
                            "sh", "-c",
                            """
                            attempt=0
                            while [ ! -f "${'$'}2" ] && [ "${'$'}attempt" -lt 20 ]; do
                                sleep 0.1
                                attempt=${'$'}((attempt + 1))
                            done
                            [ ! -f "${'$'}2" ] || export PULSE_SERVER="${'$'}3"
                            exec /system/bin/sh "${'$'}1"
                            """.trimIndent(),
                            "sh", init.absolutePath, readyFile.absolutePath, pulseServer,
                        )
                    }
                }
                "/system/bin/sh"
            } else{
                args = sessionPendingCommand!!.args
                sessionPendingCommand!!.shell
            }

            pendingCommand = null
            return TerminalSession(
                shell,
                workingDir,
                args,
                env.map { (name, value) -> "$name=$value" }.toTypedArray(),
                Settings.scrollback_lines,
                sessionClient,
            )
        }

    }
}
