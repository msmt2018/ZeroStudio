package com.zerostudio.idea.terminal.ui.screens.terminal

import android.os.Environment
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
import com.zerostudio.idea.terminal.core.BuildConfig
import com.zerostudio.idea.terminal.ui.activities.terminal.MainActivity
import com.zerostudio.idea.terminal.model.WorkingMode
import com.zerostudio.idea.terminal.rootfs.ProRootRuntime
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
        activity: MainActivity, sessionClient: TerminalSessionClient, session_id: String,workingMode:Int
    ): TerminalSession {
        with(activity) {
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
            val useProRoot = ubuntuArtifact != null && when (Settings.rootfs_execution_backend) {
                "proot" -> false
                "proroot" -> {
                    check(ProRootRuntime.isSupported()) {
                        "proroot requires Android 8.0+ and arm64-v8a; switch to PRoot in Terminal settings."
                    }
                    true
                }
                "chroot" -> throw IllegalStateException(
                    "The chroot backend is not available yet. Select PRoot or proroot in Terminal settings."
                )
                else -> false
            }
            if (useProRoot) {
                ProRootRuntime.installFromPackage(this)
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

            if (initFile.exists().not()){
                initFile.createFileIfNot()
                initFile.writeText(assets.open("init-host.sh").bufferedReader().use { it.readText() })
            }


            localBinDir().child("init").apply {
                if (exists().not()){
                    createFileIfNot()
                    writeText(assets.open("init.sh").bufferedReader().use { it.readText() })
                }
                setExecutable(true)
            }

            localBinDir().child("init-root").apply {
                if (exists().not()){
                    createFileIfNot()
                    writeText(assets.open("init-root.sh").bufferedReader().use { it.readText() })
                }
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
                writeText(assets.open("init-ubuntu-host.sh").bufferedReader().use { it.readText() })
                setExecutable(true)
            }


            val sessionTmpDir = getTempDir().child(session_id).also {
                if (it.exists()) {
                    it.deleteRecursively()
                }
                it.mkdirs()
            }

            val env = mutableListOf(
                "PATH=${System.getenv("PATH")}:/sbin:${localBinDir().absolutePath}",
                "HOME=/sdcard",
                "PUBLIC_HOME=${getExternalFilesDir(null)?.absolutePath}",
                "COLORTERM=truecolor",
                "TERM=xterm-256color",
                "LANG=C.UTF-8",
                "BIN=${localBinDir()}",
                "DEBUG=${BuildConfig.DEBUG}",
                "PREFIX=${filesDir.parentFile!!.path}",
                "LD_LIBRARY_PATH=${localLibDir().absolutePath}",
                "LINKER=${if(File("/system/bin/linker64").exists()){"/system/bin/linker64"}else{"/system/bin/linker"}}",
                "NATIVE_LIB_DIR=${applicationInfo.nativeLibraryDir}",
                "PKG=${packageName}",
                "RISH_APPLICATION_ID=${packageName}",
                "PKG_PATH=${applicationInfo.sourceDir}",
                "PROOT_TMP_DIR=${sessionTmpDir.absolutePath}",
                "TMPDIR=${getTempDir().absolutePath}"
            )

            ubuntuArtifact?.let { artifact ->
                env += "TERMIX_ROOTFS_ID=${artifact.rootfsId}"
                env += "TERMIX_ROOTFS_ARCHIVE=${artifact.localArchiveFileName}"
            }
            if (ubuntuArtifact != null) {
                env += "TERMIX_ROOTFS_RUNTIME=${if (useProRoot) "proroot" else "proot"}"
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
            env.add("TERMIX_SHELL=$shellPath")

            env.addAll(envVariables.map { "${it.key}=${it.value}" })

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

            pendingCommand?.env?.let {
                env.addAll(it)
            }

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
                env.toTypedArray(),
                Settings.scrollback_lines,
                sessionClient,
            )
        }

    }
}
