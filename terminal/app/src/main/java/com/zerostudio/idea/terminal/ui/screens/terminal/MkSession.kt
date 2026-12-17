package com.zerostudio.idea.terminal.ui.screens.terminal

import android.os.Build
import com.zerostudio.idea.terminal.libcommons.alpineDir
import com.zerostudio.idea.terminal.libcommons.alpineHomeDir
import com.zerostudio.idea.terminal.libcommons.archHomeDir
import com.zerostudio.idea.terminal.libcommons.application
import com.zerostudio.idea.terminal.libcommons.child
import com.zerostudio.idea.terminal.libcommons.createFileIfNot
import com.zerostudio.idea.terminal.libcommons.localBinDir
import com.zerostudio.idea.terminal.libcommons.localDir
import com.zerostudio.idea.terminal.libcommons.localLibDir
import com.zerostudio.idea.terminal.libcommons.pendingCommand
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.terminal.App
import com.zerostudio.idea.terminal.App.Companion.getTempDir
import com.zerostudio.idea.utils.Environment
import com.zerostudio.idea.terminal.core.BuildConfig
import com.zerostudio.idea.terminal.ui.activities.terminal.MainActivity
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.ProRootRuntime
import com.zerostudio.idea.terminal.rootfs.RootfsRuntimeBackend
import com.zerostudio.idea.terminal.rootfs.RootfsArtifact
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
            Environment.init(applicationContext)
            Rootfs.ensureDevelopmentEnvironment()
            val rootfsArtifact: RootfsArtifact? = if (
                workingMode in setOf(WorkingMode.UBUNTU, WorkingMode.UBUNTU_ROOT, WorkingMode.DEBIAN, WorkingMode.DEBIAN_ROOT)
            ) {
                Rootfs.rootfsArtifact(workingMode)
                    ?: throw IllegalStateException(
                        "Rootfs ${Settings.linux_distribution_version} is not supported for device ABIs: ${Build.SUPPORTED_ABIS.joinToString()}"
                    )
            } else {
                null
            }
            val selectedBackend = RootfsRuntimeBackend.resolve(Settings.rootfs_execution_backend)
            val useProRoot = rootfsArtifact != null &&
                selectedBackend == RootfsRuntimeBackend.PROROOT
            check(!useProRoot || ProRootRuntime.isSupported()) {
                "proroot requires Android 8.0+ and arm64-v8a; switch to PRoot in Terminal settings."
            }
            if (useProRoot) {
                ProRootRuntime.installFromPackage(this)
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

            localBinDir().child("init-glibc-host").apply {
                writeText(assets.open("init-glibc-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }
            localBinDir().child("init-ubuntu-host").apply {
                writeText(assets.open("init-ubuntu-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }

            localBinDir().child("init-debian-host").apply {
                writeText(assets.open("init-debian-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }


            val sessionTmpDir = getTempDir().child(session_id).also {
                if (it.exists()) {
                    it.deleteRecursively()
                }
                it.mkdirs()
            }

            val env = linkedMapOf<String, String>().apply {
                Environment.putEnvironment(this, false)
                put(
                    "PATH",
                    Environment.buildPath(get("PATH"), localBinDir().absolutePath),
                )
                put("PUBLIC_HOME", getExternalFilesDir(null)?.absolutePath.orEmpty())
                put("COLORTERM", "truecolor")
                put("TERM", "xterm-256color")
                put("LANG", "C.UTF-8")
                put("BIN", localBinDir().absolutePath)
                put("DEBUG", BuildConfig.DEBUG.toString())
                put("TERMIX_PREFIX", filesDir.parentFile!!.path)
                // PRoot's Android-host dependencies only. The glibc RootFS launcher
                // explicitly clears this variable before entering the guest runtime.
                put("LD_LIBRARY_PATH", localLibDir().absolutePath)
                put(
                    "LINKER",
                    if (File("/system/bin/linker64").exists()) {
                        "/system/bin/linker64"
                    } else {
                        "/system/bin/linker"
                    },
                )
                put("NATIVE_LIB_DIR", applicationInfo.nativeLibraryDir)
                put("PKG", packageName)
                put("RISH_APPLICATION_ID", packageName)
                put("PKG_PATH", applicationInfo.sourceDir)
                put("PROOT_TMP_DIR", sessionTmpDir.absolutePath)
            }

            rootfsArtifact?.let { artifact ->
                env["TERMIX_ROOTFS_ID"] = artifact.rootfsId
                env["TERMIX_ROOTFS_DISTRIBUTION"] = artifact.distribution
                env["TERMIX_ROOTFS_ARCHIVE"] = artifact.localArchiveFileName
                env["TERMIX_ROOTFS_RUNTIME"] = if (useProRoot) "proroot" else "proot"
                val rootSession = workingMode == WorkingMode.UBUNTU_ROOT || workingMode == WorkingMode.DEBIAN_ROOT
                env["TERMIX_ROOTFS_ROOT"] = if (rootSession) "1" else "0"
                env["TERMIX_ROOTFS_HOME"] = if (rootSession) "/root" else "/home/zerostudio"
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

            pendingCommand?.env?.let { Environment.putAssignments(env, it.asList()) }

            // Each terminal tab gets an immutable Environment snapshot.
            val safeSessionId = session_id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val guestEnvironmentPath = "/opt/zerostudio/env.d/sessions/$safeSessionId.sh"
            env["TERMIX_ENV_FILE"] = guestEnvironmentPath
            val guestEnvironmentFile = File(
                Rootfs.developmentEnvironmentDir,
                "env.d/sessions/$safeSessionId.sh"
            )
            guestEnvironmentFile.parentFile?.mkdirs()
            guestEnvironmentFile.writeText(buildString {
                appendLine("# Generated by ZeroStudio from core/common Environment.")
                env.forEach { (name, value) ->
                    if (!name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) return@forEach
                    when (name) {
                        "HOME", "TMPDIR", "LD_LIBRARY_PATH" -> Unit
                        "PATH" -> Unit
                        else -> {
                            append("export ").append(name).append("='")
                                .append(value.replace("'", "'\"'\"'"))
                                .appendLine("'")
                        }
                    }
                }
                appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
                appendLine("export TMPDIR=/tmp")
                appendLine("unset LD_LIBRARY_PATH")
                appendLine("PATH=\"\${PATH:-/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin}:\${ANDROIDIDE_TOOLCHAIN_PATH:-}\"")
                appendLine("export PATH")
            })

            val args: Array<String>

            val shell = if (pendingCommand == null) {
                val init = when (workingMode) {
                    WorkingMode.ALPINE -> initFile
                    WorkingMode.ALPINE_ROOT -> localBinDir().child("init-root")
                    WorkingMode.ARCH -> localBinDir().child("init-arch-host")
                    WorkingMode.ARCH_ROOT -> localBinDir().child("init-arch-root")
                    WorkingMode.UBUNTU,
                    WorkingMode.UBUNTU_ROOT,
                    WorkingMode.DEBIAN,
                    WorkingMode.DEBIAN_ROOT -> localBinDir().child(
                        if (rootfsArtifact?.isDebian == true) "init-debian-host" else "init-ubuntu-host"
                    )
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
