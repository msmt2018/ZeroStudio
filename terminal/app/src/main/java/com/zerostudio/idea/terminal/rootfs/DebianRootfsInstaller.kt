package com.zerostudio.idea.terminal.rootfs

import com.zerostudio.idea.terminal.runtime.api.RootfsRuntimeBackend

import android.content.Context
import com.zerostudio.idea.utils.Environment
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Installs Debian by streaming XZ decompression into the PRoot-hosted tar process.
 * No second, uncompressed tar archive is written to device storage.
 */
object DebianRootfsInstaller {
    private const val INSTALL_TIMEOUT_MINUTES = 45L
    private const val BUFFER_SIZE = 64 * 1024

    fun install(
        context: Context,
        artifact: DebianRootfsArtifact,
        archive: File,
        runtimeBackend: String = RootfsRuntimeBackend.PROOT.id,
        onStage: (String) -> Unit = {},
        onLog: (String) -> Unit = {},
    ) {
        require(archive.isFile) { "Debian rootfs archive not found: ${archive.absolutePath}" }
        val actualSha256 = archive.sha256()
        require(actualSha256.equals(artifact.sha256, ignoreCase = true)) {
            "Debian rootfs SHA-256 mismatch: expected ${artifact.sha256}, got $actualSha256"
        }
        val filesDir = context.filesDir
        Environment.init(context.applicationContext)
        val runtimeEnvironment = linkedMapOf<String, String>().apply {
            Environment.putEnvironment(this, false)
        }
        val prefix = File(requireNotNull(runtimeEnvironment["ANDROIDIDE_TERMINAL_PREFIX"]))
        val rootfsDir = File(filesDir, artifact.rootfsRelativePath)
        val stagingDir = File(filesDir, "${artifact.rootfsId}.installing")
        val backupDir = File(filesDir, "${artifact.rootfsId}.previous")
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val proot = File(nativeLibDir, "libproot.so")
        val prootLoader = File(nativeLibDir, "libloader.so")
        val runtimeExecutable = if (runtimeBackend == RootfsRuntimeBackend.PROROOT.id) {
            ProRootRuntime.installFromPackage(context)
        } else {
            check(proot.isFile && proot.canRead()) {
                "terminal:proot executable is missing: ${proot.absolutePath}"
            }
            check(prootLoader.isFile && prootLoader.canRead()) {
                "terminal:proot static loader is missing: ${prootLoader.absolutePath}"
            }
            proot
        }

        val tempDir = File(prefix, "tmp/debian-install").apply {
            if (!exists() && !mkdirs()) {
                throw IllegalStateException("Unable to create Debian install temp directory")
            }
        }
        val linker = if (File("/system/bin/linker64").isFile) {
            "/system/bin/linker64"
        } else {
            "/system/bin/linker"
        }

        if (stagingDir.exists()) stagingDir.deleteRecursively()
        if (!stagingDir.mkdirs()) {
            throw IllegalStateException("Unable to create Debian staging directory")
        }

        val command = "mkdir -p ${shellQuote(stagingDir.absolutePath)} && " +
            "cd ${shellQuote(stagingDir.absolutePath)} && " +
            "tar -xpf - --strip-components=1 && chmod 1777 ${shellQuote(File(stagingDir, "tmp").absolutePath)}"
        val runtimeCommand = buildList {
            if (runtimeBackend == RootfsRuntimeBackend.PROOT.id) {
                add(linker)
                add(runtimeExecutable.absolutePath)
                add("--kill-on-exit")
            } else {
                add(runtimeExecutable.absolutePath)
            }
            addAll(
                listOf(
                    "-0",
                    "--link2symlink",
                    "-r", "/",
                    "-w", "/",
                    "-b", "/proc",
                    "-b", "/sys",
                    "-b", "/dev",
                    "-b", "/data",
                    "-b", "/storage",
                    "-b", "/sdcard",
                    "-b", prefix.absolutePath,
                    "/system/bin/sh",
                    "-c",
                    command,
                )
            )
        }
        val processBuilder = ProcessBuilder(runtimeCommand)
            .directory(prefix)
            .redirectErrorStream(true)

        processBuilder.environment().putAll(runtimeEnvironment)
        processBuilder.environment().apply {
            put("PREFIX", prefix.absolutePath)
            put("PROOT_TMP_DIR", tempDir.absolutePath)
            put("TMPDIR", tempDir.absolutePath)
            put("NATIVE_LIB_DIR", nativeLibDir.absolutePath)
            if (runtimeBackend == RootfsRuntimeBackend.PROROOT.id) {
                put("PROROOT_TMP_DIR", tempDir.absolutePath)
            }
            put("LD_LIBRARY_PATH", requireNotNull(runtimeEnvironment["ANDROIDIDE_TERMINAL_INSTALLER_LD_LIBRARY_PATH"]))
            if (runtimeBackend == RootfsRuntimeBackend.PROOT.id) {
                remove("LD_LIBRARY_PATH")
                put("PROOT_LOADER", prootLoader.absolutePath)
                val prootLoader32 = File(context.applicationInfo.nativeLibraryDir, "libloader32.so")
                if (prootLoader32.isFile && prootLoader32.canExecute()) {
                    put("PROOT_LOADER_32", prootLoader32.absolutePath)
                }
            }
        }

        onLog("Installing Debian ${artifact.release} (${artifact.architecture.upstreamArch})")
        onLog("Streaming XZ archive into staging rootfs: ${stagingDir.absolutePath}")

        val process = processBuilder.start()
        val output = StringBuilder()
        val reader = Thread({
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    synchronized(output) { output.appendLine(line) }
                    onLog(line)
                }
            }
        }, "DebianRootfsInstaller-output").apply {
            isDaemon = true
            start()
        }

        val writerFailure = AtomicReference<Exception?>(null)
        val writer = Thread({
            try {
                XZInputStream(FileInputStream(archive)).use { input ->
                    process.outputStream.buffered().use { outputStream ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            outputStream.write(buffer, 0, count)
                        }
                        outputStream.flush()
                    }
                }
            } catch (error: Exception) {
                writerFailure.set(error)
                runCatching { process.outputStream.close() }
            }
        }, "DebianRootfsInstaller-xz").apply {
            isDaemon = true
            start()
        }

        try {
            val finished = process.waitFor(INSTALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            if (!finished) {
                process.destroy()
                if (process.isAlive) process.destroyForcibly()
                throw IllegalStateException(
                    "Debian rootfs extraction timed out after $INSTALL_TIMEOUT_MINUTES minutes"
                )
            }
            writer.join(5_000)
            reader.join(2_000)

            writerFailure.get()?.let {
                throw IllegalStateException("Unable to decompress Debian XZ archive", it)
            }
            if (process.exitValue() != 0) {
                val detail = synchronized(output) { output.toString().trim() }
                throw IllegalStateException(
                    "Debian rootfs extraction failed (exit ${process.exitValue()})" +
                        if (detail.isBlank()) "" else ":\n$detail"
                )
            }

            validateRootfs(stagingDir)
            prepareRootfs(stagingDir)

            if (backupDir.exists()) backupDir.deleteRecursively()
            if (rootfsDir.exists() && !rootfsDir.renameTo(backupDir)) {
                throw IllegalStateException("Unable to preserve previous Debian rootfs")
            }
            if (!stagingDir.renameTo(rootfsDir)) {
                if (backupDir.exists()) backupDir.renameTo(rootfsDir)
                throw IllegalStateException("Unable to activate Debian rootfs")
            }
            File(rootfsDir, artifact.readyMarkerName).writeText("installed\n")
            if (backupDir.exists()) backupDir.deleteRecursively()
            onLog("Debian ${artifact.release} archive extracted and filesystem activated")
            initialize(context, artifact, runtimeBackend, onStage, onLog)
        } catch (error: Exception) {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            throw error
        } finally {
            if (tempDir.exists()) tempDir.deleteRecursively()
        }
    }

    fun initialize(
        context: Context,
        artifact: DebianRootfsArtifact,
        runtimeBackend: String = RootfsRuntimeBackend.PROOT.id,
        onStage: (String) -> Unit = {},
        onLog: (String) -> Unit = {},
    ) {
        require(isInstalled(context, artifact)) {
            "Cannot initialize Debian before its verified extraction is complete"
        }
        Environment.init(context.applicationContext)
        val filesDir = context.filesDir
        val prefix = filesDir.parentFile
            ?: throw IllegalStateException("Unable to resolve terminal PREFIX directory")
        val localBin = File(prefix, "local/bin").apply { mkdirs() }
        val localLib = File(prefix, "local/lib").apply { mkdirs() }
        val tempDir = File(prefix, "tmp/debian-rootfs-init").apply { mkdirs() }
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val prootBinary = File(nativeLibDir, "libproot.so")
        val prootLoader = File(nativeLibDir, "libloader.so")
        if (runtimeBackend == RootfsRuntimeBackend.PROOT.id) {
            check(prootBinary.isFile && prootBinary.canRead()) {
                "terminal:proot executable is missing: ${prootBinary.absolutePath}"
            }
            check(prootLoader.isFile && prootLoader.canRead()) {
                "terminal:proot static loader is missing: ${prootLoader.absolutePath}"
            }
        }
        if (runtimeBackend == RootfsRuntimeBackend.PROROOT.id) {
            ProRootRuntime.installFromPackage(context)
        }
        val script = File(localBin, "init-glibc-host")
        context.assets.open("init-glibc-host.sh").use { input ->
            script.outputStream().use { output -> input.copyTo(output) }
        }
        check(script.setExecutable(true, false) || script.canExecute()) {
            "Unable to make shared Rootfs initializer executable"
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
            put("TERMIX_ROOTFS_DISTRIBUTION", "debian")
            put("TERMIX_ROOTFS_ARCHIVE", artifact.localArchiveFileName)
            put("TERMIX_ROOTFS_RUNTIME", runtimeBackend)
            put("TERMIX_BOOTSTRAP_APT", "1")
            put("TERMIX_INSTALL_ONLY", "1")
            put("LINKER", linker)
            put("NATIVE_LIB_DIR", nativeLibDir.absolutePath)
            if (runtimeBackend == RootfsRuntimeBackend.PROOT.id) {
                put("PROOT_LOADER", prootLoader.absolutePath)
                val prootLoader32 = File(context.applicationInfo.nativeLibraryDir, "libloader32.so")
                if (prootLoader32.isFile && prootLoader32.canExecute()) {
                    put("PROOT_LOADER_32", prootLoader32.absolutePath)
                }
            }
            put("PROOT_TMP_DIR", tempDir.absolutePath)
            if (runtimeBackend == RootfsRuntimeBackend.PROROOT.id) {
                put("PROROOT_TMP_DIR", tempDir.absolutePath)
            }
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
        onStage("ACTIVATING_ROOTFS")
        try {
            val process = processBuilder.start()
            val output = StringBuilder()
            val reader = Thread({
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) { output.appendLine(line) }
                        if (line.startsWith("[stage] ")) {
                            onStage(line.removePrefix("[stage] ").trim())
                        }
                        onLog(line)
                    }
                }
            }, "DebianRootfsInitializer-output").apply {
                isDaemon = true
                start()
            }
            val finished = process.waitFor(INSTALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            if (!finished) {
                process.destroy()
                if (process.isAlive) process.destroyForcibly()
                reader.join(1_000)
                throw IllegalStateException("Debian Rootfs initialization timed out")
            }
            reader.join(2_000)
            if (process.exitValue() != 0) {
                val detail = synchronized(output) { output.toString().trim() }
                throw IllegalStateException(
                    "Debian Rootfs initialization failed (exit ${process.exitValue()})" +
                        if (detail.isBlank()) "" else ":\\n$detail"
                )
            }
            check(isInitialized(context, artifact)) {
                "Debian Rootfs initialization exited successfully without its APT readiness marker"
            }
            onLog("Debian ${artifact.release} Rootfs APT and runtime initialization completed")
        } finally {
            if (tempDir.exists()) tempDir.deleteRecursively()
        }
    }

    fun isInitialized(context: Context, artifact: DebianRootfsArtifact): Boolean {
        return isInstalled(context, artifact) &&
            File(context.filesDir, artifact.rootfsRelativePath)
                .resolve(".zerostudio-apt-bootstrap-ready").isFile
    }

    fun isInstalled(context: Context, artifact: DebianRootfsArtifact): Boolean {
        val rootfs = File(context.filesDir, artifact.rootfsRelativePath)
        return File(rootfs, artifact.readyMarkerName).isFile &&
            File(rootfs, "etc").isDirectory &&
            File(rootfs, "usr/bin").isDirectory &&
            (File(rootfs, "bin/sh").canExecute() || File(rootfs, "usr/bin/sh").canExecute())
    }

    private fun validateRootfs(rootfs: File) {
        val hasShell = File(rootfs, "bin/sh").canExecute() ||
            File(rootfs, "usr/bin/sh").canExecute()
        if (!File(rootfs, "etc").isDirectory || !File(rootfs, "usr/bin").isDirectory || !hasShell) {
            throw IllegalStateException(
                "Debian archive extraction is incomplete: expected /etc, /usr/bin and /bin/sh"
            )
        }
    }

    private fun prepareRootfs(rootfs: File) {
        listOf("tmp", "root", "proc", "sys", "dev").forEach { name ->
            val dir = File(rootfs, name)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("Unable to create Debian /$name")
            }
        }
        File(rootfs, "tmp").setWritable(true, false)
        File(rootfs, "tmp").setExecutable(true, false)
        File(rootfs, "tmp").setReadable(true, false)

        val etc = File(rootfs, "etc")
        File(etc, "resolv.conf").apply {
            parentFile?.mkdirs()
            delete()
            writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        }
        File(etc, "hostname").apply { delete(); writeText("zerostudio\n") }
        File(etc, "hosts").apply {
            delete()
            writeText(
                "127.0.0.1 localhost.localdomain localhost zerostudio\n" +
                    "::1 localhost.localdomain localhost ip6-localhost ip6-loopback\n"
            )
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
