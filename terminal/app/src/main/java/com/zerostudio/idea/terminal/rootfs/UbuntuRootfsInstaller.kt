package com.zerostudio.idea.terminal.rootfs

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import com.zerostudio.idea.terminal.settings.Settings
import com.zerostudio.idea.utils.Environment
import org.tukaani.xz.XZInputStream

/**
 * Installs and initializes a verified Linux Rootfs before the interactive PTY
 * is opened. Extraction, APT configuration, base packages and runtime validation
 * are performed by the shared host bootstrap script.
 */
object RootfsInstaller {
    private const val INSTALL_TIMEOUT_MINUTES = 45L

    fun install(
        context: Context,
        artifact: RootfsArtifact,
        runtimeBackend: String = Settings.rootfs_execution_backend,
        initializeOnly: Boolean = false,
        onStage: (String) -> Unit = {},
        onLog: (String) -> Unit = {},
    ) {
        Environment.init(context.applicationContext)
        if (initializeOnly) {
            check(isInstalled(context, artifact)) {
                "Cannot initialize Rootfs before its verified extraction is complete"
            }
        }
        val filesDir = context.filesDir
        val prefix = filesDir.parentFile
            ?: throw IllegalStateException("Unable to resolve terminal PREFIX directory")
        val localBin = File(prefix, "local/bin").apply {
            if (!exists() && !mkdirs()) {
                throw IllegalStateException("Unable to create local binary directory: $absolutePath")
            }
        }
        // One installer owns both Ubuntu and Debian archive extraction. The
        // interactive distro launchers are reserved for opening an installed RootFS.
        val script = File(localBin, "init-glibc-host")
        context.assets.open("init-glibc-host.sh").use { input ->
            script.outputStream().use { output -> input.copyTo(output) }
        }
        check(script.setExecutable(true, false) || script.canExecute()) {
            "Unable to make shared RootFS extraction engine executable"
        }

        val localLib = File(prefix, "local/lib")
        val tempDir = File(prefix, "tmp/rootfs-install").apply { mkdirs() }
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val prootBinary = File(nativeLibDir, "libproot.so")
        val prootLoader = File(nativeLibDir, "libloader.so")
        if (runtimeBackend == "proot") {
            check(prootBinary.isFile && prootBinary.canRead()) {
                "terminal:proot executable is missing: ${prootBinary.absolutePath}"
            }
            check(prootLoader.isFile && prootLoader.canRead()) {
                "terminal:proot loader is missing: ${prootLoader.absolutePath}"
            }
        }
        val downloadedArchive = File(filesDir, artifact.localArchiveFileName)
        val installArchive = if (initializeOnly) {
            downloadedArchive
        } else if (
            downloadedArchive.name.endsWith(".tar.xz", ignoreCase = true) ||
            downloadedArchive.name.endsWith(".txz", ignoreCase = true)
        ) {
            val decompressed = File(filesDir, "${artifact.rootfsId}.tar")
            onLog("Decompressing XZ Rootfs archive")
            try {
                XZInputStream(downloadedArchive.inputStream().buffered()).use { input ->
                    decompressed.outputStream().buffered().use { output -> input.copyTo(output) }
                }
            } catch (error: Exception) {
                decompressed.delete()
                throw error
            }
            decompressed
        } else {
            downloadedArchive
        }
        // Use the selected backend for archive extraction. Base RootFS installation
        // deliberately skips APT/package provisioning; that belongs to explicit
        // development-toolchain setup after the guest shell is available.
        if (runtimeBackend == "proroot") {
            ProRootRuntime.installFromPackage(context)
        }

        val linker = if (File("/system/bin/linker64").isFile) {
            "/system/bin/linker64"
        } else {
            "/system/bin/linker"
        }

        val processBuilder = ProcessBuilder("/system/bin/sh", script.absolutePath)
            .directory(prefix)
            .redirectErrorStream(true)
        processBuilder.environment().apply {
            clear()
            Environment.putEnvironment(this, false)
            put("TERMIX_PREFIX", prefix.absolutePath)
            put("TERMIX_ROOTFS_ID", artifact.rootfsId)
            put("TERMIX_ROOTFS_DISTRIBUTION", artifact.distribution)
            put("TERMIX_ROOTFS_ARCHIVE", installArchive.name)
            put("TERMIX_ROOTFS_RUNTIME", runtimeBackend)
            put("TERMIX_BOOTSTRAP_APT", "1")
            put("TERMIX_INSTALL_ONLY", "1")
            put("LINKER", linker)
            put("NATIVE_LIB_DIR", nativeLibDir.absolutePath)
            if (runtimeBackend == "proot") {
                put("PROOT_LOADER", prootLoader.absolutePath)
                val prootLoader32 = File(context.applicationInfo.nativeLibraryDir, "libloader32.so")
                if (prootLoader32.isFile && prootLoader32.canExecute()) {
                    put("PROOT_LOADER_32", prootLoader32.absolutePath)
                }
            }
            put("PROOT_TMP_DIR", tempDir.absolutePath)
            if (runtimeBackend == "proroot") {
                put("PROROOT_TMP_DIR", tempDir.absolutePath)
            }
            // Keep only the native libraries required by the Android-host
            // installer and PRoot. Never forward core/common's generic
            // LD_LIBRARY_PATH into the guest glibc process.
            put("LD_LIBRARY_PATH", "${filesDir.absolutePath}:${localLib.absolutePath}")
            put(
                "PATH",
                Environment.buildPath(
                    "/system/bin",
                    "/system/xbin",
                    localBin.absolutePath,
                    get("PATH"),
                ),
            )
            put("TERM", "xterm-256color")
            put("LANG", "C.UTF-8")
        }

        onLog("Installing ${artifact.distribution.replaceFirstChar(Char::uppercase)} Rootfs ${artifact.release} (${artifact.architecture.ubuntuArchiveAbi})")
        onLog("Rootfs: ${File(filesDir, artifact.rootfsRelativePath).absolutePath}")

        try {
            val process = processBuilder.start()
            val output = StringBuilder()
            val outputReader = Thread({
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) { output.appendLine(line) }
                        if (line.startsWith("[stage] ")) {
                            onStage(line.removePrefix("[stage] ").trim())
                        }
                        onLog(line)
                    }
                }
            }, "UbuntuRootfsInstaller-output").apply {
                isDaemon = true
                start()
            }

            val finished = process.waitFor(INSTALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            if (!finished) {
                process.destroy()
                if (process.isAlive) process.destroyForcibly()
                outputReader.join(1_000)
                throw IllegalStateException(
                    "${artifact.distribution} rootfs installation timed out after $INSTALL_TIMEOUT_MINUTES minutes"
                )
            }

            outputReader.join(2_000)
            val exitCode = process.exitValue()
            if (exitCode != 0) {
                val detail = synchronized(output) { output.toString().trim() }
                throw IllegalStateException(
                    "${artifact.distribution} rootfs installation failed (exit $exitCode)${if (detail.isBlank()) "" else ":\\n$detail"}"
                )
            }

            if (!isInstalled(context, artifact)) {
                throw IllegalStateException("${artifact.distribution} installer exited successfully but rootfs validation failed")
            }
            onLog("${artifact.distribution.replaceFirstChar(Char::uppercase)} Rootfs ${artifact.release} installed and validated")
        } finally {
            if (!initializeOnly && installArchive != downloadedArchive) installArchive.delete()
            if (tempDir.exists()) tempDir.deleteRecursively()
        }
    }

    fun isInstalled(context: Context, artifact: RootfsArtifact): Boolean {
        val rootfsDir = File(context.filesDir, artifact.rootfsRelativePath)
        val marker = File(rootfsDir, artifact.readyMarkerName)
        val hasEtc = File(rootfsDir, "etc").isDirectory
        val hasUsrBin = File(rootfsDir, "usr/bin").isDirectory
        val hasShell = File(rootfsDir, "bin/sh").canExecute() ||
            File(rootfsDir, "usr/bin/sh").canExecute()
        return marker.isFile && hasEtc && hasUsrBin && hasShell
    }

    fun isInitialized(context: Context, artifact: RootfsArtifact): Boolean {
        val rootfsDir = File(context.filesDir, artifact.rootfsRelativePath)
        return isInstalled(context, artifact) &&
            File(rootfsDir, ".zerostudio-apt-bootstrap-ready").isFile
    }
}

/** Compatibility facade retained for existing Ubuntu-specific call sites. */
@Deprecated("Use RootfsInstaller")
object UbuntuRootfsInstaller {
    fun install(
        context: Context,
        artifact: RootfsArtifact,
        onLog: (String) -> Unit = {},
    ) = RootfsInstaller.install(context, artifact, onLog = onLog)

    fun isInstalled(context: Context, artifact: RootfsArtifact): Boolean =
        RootfsInstaller.isInstalled(context, artifact)
}
