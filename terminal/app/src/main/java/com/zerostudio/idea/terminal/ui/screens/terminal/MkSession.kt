package com.zerostudio.idea.terminal.ui.screens.terminal

import android.os.Build
import com.zerostudio.idea.terminal.libcommons.alpineDir
import com.zerostudio.idea.terminal.libcommons.alpineHomeDir
import com.zerostudio.idea.terminal.libcommons.archHomeDir
import com.zerostudio.idea.terminal.libcommons.application
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.libcommons.localBinDir
import com.zerostudio.idea.terminal.libcommons.localDir
import com.zerostudio.idea.terminal.libcommons.localLibDir
import com.zerostudio.idea.terminal.libcommons.pendingCommand
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.App
import com.zerostudio.idea.terminal.App.Companion.getTempDir
import com.zerostudio.idea.terminal.core.BuildConfig
import com.zerostudio.idea.terminal.ui.activities.terminal.MainActivity
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.UbuntuRootfsArtifact
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.terminal.service.PulseAudioServer
import com.zerostudio.idea.terminal.ui.screens.settings.ShellType
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.io.File
import java.io.FileOutputStream

object MkSession {
    fun createSession(
        activity: MainActivity, sessionClient: TerminalSessionClient, session_id: String,workingMode:Int
    ): TerminalSession {
        with(activity) {
            // Make the same IDE toolchain environment available to every terminal
            // session. Rootfs-specific values are layered on top below so guest HOME,
            // PATH and loader paths remain isolated from the Android host.
            Environment.init(applicationContext)
            Rootfs.ensureDevelopmentEnvironment()
            val envVariables = mapOf(
                "ANDROID_ART_ROOT" to System.getenv("ANDROID_ART_ROOT"),
                "ANDROID_DATA" to System.getenv("ANDROID_DATA"),
                "ANDROID_I18N_ROOT" to System.getenv("ANDROID_I18N_ROOT"),
                "ANDROID_ROOT" to System.getenv("ANDROID_ROOT"),
                "ANDROID_RUNTIME_ROOT" to System.getenv("ANDROID_RUNTIME_ROOT"),
                "ANDROID_TZDATA_ROOT" to System.getenv("ANDROID_TZDATA_ROOT"),
                "BOOTCLASSPATH" to System.getenv("BOOTCLASSPATH"),
                "DEX2OATBOOTCLASSPATH" to System.getenv("DEX2OATBOOTCLASSPATH"),
                "EXTERNAL_STORAGE" to System.getenv("EXTERNAL_STORAGE")
            )

            val ubuntuArtifact: UbuntuRootfsArtifact? = if (
                workingMode == WorkingMode.UBUNTU || workingMode == WorkingMode.UBUNTU_ROOT
            ) {
                Rootfs.ubuntuArtifact(workingMode)
                    ?: throw IllegalStateException(
                        "Ubuntu ${Settings.linux_distribution_version} is not supported for device ABIs: ${Build.SUPPORTED_ABIS.joinToString()}"
                    )
            } else {
                null
            }
            val defaultWorkingDir = when (workingMode) {
                WorkingMode.ARCH,
                WorkingMode.ARCH_ROOT -> archHomeDir().path
                WorkingMode.UBUNTU,
                WorkingMode.UBUNTU_ROOT -> filesDir.path
                else -> alpineHomeDir().path
            }
            val workingDir = pendingCommand?.workingDir ?: defaultWorkingDir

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

            localBinDir().child("init-ubuntu-host").apply {
                createFileIfNot()
                writeText(assets.open("init-ubuntu-host.sh").bufferedReader().use { it.readText() })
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

                // Android host / PRoot runtime variables. These deliberately override
                // colliding core defaults without discarding the remaining toolchain map.
                val hostPath = listOf(
                    System.getenv("PATH") ?: "/system/bin:/system/xbin",
                    "/sbin",
                    localBinDir().absolutePath,
                    File(Environment.JAVA_HOME, "bin").absolutePath,
                    File(Environment.ANDROID_HOME, "cmdline-tools/latest/bin").absolutePath,
                    File(Environment.ANDROID_HOME, "platform-tools").absolutePath,
                    Environment.CMAKE_BIN.absolutePath,
                    Environment.PROTOC_BIN.absolutePath,
                ).joinToString(":")
                put("PATH", hostPath)
                put("HOME", "/sdcard")
                put("PUBLIC_HOME", getExternalFilesDir(null)?.absolutePath.orEmpty())
                put("COLORTERM", "truecolor")
                put("TERM", "xterm-256color")
                put("LANG", "C.UTF-8")
                put("BIN", localBinDir().absolutePath)
                put("DEBUG", BuildConfig.DEBUG.toString())
                put("PREFIX", filesDir.parentFile!!.path)
                // Do not leak the IDE's host LD_LIBRARY_PATH into a Linux guest.
                // PRoot's Android-side helper libraries remain the only loader path.
                put("LD_LIBRARY_PATH", localLibDir().absolutePath)
                put("LINKER", if (File("/system/bin/linker64").exists()) "/system/bin/linker64" else "/system/bin/linker")
                put("NATIVE_LIB_DIR", applicationInfo.nativeLibraryDir)
                put("PKG", packageName)
                put("RISH_APPLICATION_ID", packageName)
                put("PKG_PATH", applicationInfo.sourceDir)
                put("PROOT_TMP_DIR", sessionTmpDir.absolutePath)
                put("TMPDIR", getTempDir().absolutePath)
            }

            ubuntuArtifact?.let { artifact ->
                env["TERMIX_ROOTFS_ID"] = artifact.rootfsId
                env["TERMIX_ROOTFS_ARCHIVE"] = artifact.localArchiveFileName
            }

            // Do NOT set PROOT_LOADER/PROOT_LOADER32 — let proot use its embedded loader.
            // External loaders from jniLibs conflict with proot's ashmem_memfd extension
            // and fail on Android 10+ due to W^X (Write XOR Execute) policy.

            val shellPath = when (Settings.default_shell) {
                ShellType.BASH -> "/bin/bash"
                ShellType.ZSH -> "/bin/zsh"
                ShellType.ASH -> "/bin/ash"
                else -> "/bin/ash"
            }
            env["TERMIX_SHELL"] = shellPath

            // Preserve only Android variables that actually exist on this device.
            envVariables.forEach { (name, value) -> value?.let { env[name] = it } }

            localDir().child("stat").apply {
                if (exists().not()){
                    writeText(stat)
                }
            }

            localDir().child("vmstat").apply {
                if (exists().not()){
                    writeText(vmstat)
                }
            }

            pendingCommand?.env?.forEach { entry ->
                val separator = entry.indexOf('=')
                if (separator > 0) {
                    env[entry.substring(0, separator)] = entry.substring(separator + 1)
                }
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
                appendLine("ZEROSTUDIO_GUEST_PATH=\${PATH:-/bin:/usr/bin:/sbin:/usr/sbin}")
                env.forEach { (name, value) ->
                    if (name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                        append("export ").append(name).append("='")
                        append(value.replace("'", "'\"'\"'"))
                        appendLine("\'")
                    }
                }
                append("export ZEROSTUDIO_HOST_HOME=\'").append(Environment.HOME.absolutePath).appendLine("\'")
                append("export ZEROSTUDIO_HOST_TMPDIR=\'").append(Environment.TMP_DIR.absolutePath).appendLine("\'")
                append("export ZEROSTUDIO_HOST_LD_LIBRARY_PATH=\'")
                    .append(Environment.LIB_DIR.absolutePath)
                    .append(":").append(File(Environment.JAVA_HOME, "lib").absolutePath)
                    .appendLine("\'")
                appendLine("# Restore Linux guest defaults after importing every core variable.")
                appendLine("export HOME=/root")
                appendLine("export TMPDIR=/tmp")
                appendLine("unset LD_LIBRARY_PATH")
                appendLine("PATH=\$ZEROSTUDIO_GUEST_PATH")
                appendLine("[ -n \"\${JAVA_HOME:-}\" ] && PATH=\"\$JAVA_HOME/bin:\$PATH\"")
                appendLine("[ -n \"\${ANDROID_HOME:-}\" ] && PATH=\"\$ANDROID_HOME/cmdline-tools/latest/bin:\$PATH\"")
                appendLine("[ -n \"\${ANDROID_HOME:-}\" ] && PATH=\"\$ANDROID_HOME/platform-tools:\$PATH\"")
                appendLine("[ -n \"\${CMAKE_HOME:-}\" ] && PATH=\"\$CMAKE_HOME/bin:\$PATH\"")
                appendLine("[ -n \"\${KOTLINC_HOME:-}\" ] && PATH=\"\$KOTLINC_HOME/bin:\$PATH\"")
                appendLine("[ -n \"\${KOTLIN_LSP_HOME:-}\" ] && PATH=\"\$KOTLIN_LSP_HOME/bin:\$PATH\"")
                appendLine("[ -n \"\${ANDROIDIDE_BIN_DIR:-}\" ] && PATH=\"\$ANDROIDIDE_BIN_DIR:\$PATH\"")
                appendLine("[ -n \"\${PROTOC_HOME:-}\" ] && PATH=\"\$PROTOC_HOME:\$PATH\"")
                appendLine("export PATH")
                appendLine("unset ZEROSTUDIO_GUEST_PATH")
            })

            val args: Array<String>

            val shell = if (pendingCommand == null) {
                val init = when (workingMode) {
                    WorkingMode.ALPINE -> initFile
                    WorkingMode.ALPINE_ROOT -> localBinDir().child("init-root")
                    WorkingMode.ARCH -> localBinDir().child("init-arch-host")
                    WorkingMode.ARCH_ROOT -> localBinDir().child("init-arch-root")
                    WorkingMode.UBUNTU,
                    WorkingMode.UBUNTU_ROOT -> localBinDir().child("init-ubuntu-host")
                    else -> null
                }
                val readyFile = sessionTmpDir.resolve("pulse-ready-${System.nanoTime()}")
                val pulseServer = if (PulseAudioServer.supportsMode(workingMode)) {
                    PulseAudioServer.start(activity, readyFile)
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
                args = pendingCommand!!.args
                pendingCommand!!.shell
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
