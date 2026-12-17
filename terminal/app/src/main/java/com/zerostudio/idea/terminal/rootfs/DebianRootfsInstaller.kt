package com.zerostudio.idea.terminal.rootfs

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
        val proot = File(filesDir, "proot")
        require(proot.isFile) { "Missing PRoot runtime: ${proot.absolutePath}" }

        val localLib = File(requireNotNull(runtimeEnvironment["ANDROIDIDE_TERMINAL_LIB_DIR"]))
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
        val processBuilder = ProcessBuilder(
            linker,
            proot.absolutePath,
            "--kill-on-exit",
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
        ).directory(prefix).redirectErrorStream(true)

        processBuilder.environment().putAll(runtimeEnvironment)
        processBuilder.environment().apply {
            put("PREFIX", prefix.absolutePath)
            put("PROOT_TMP_DIR", tempDir.absolutePath)
            put("TMPDIR", tempDir.absolutePath)
            put("LD_LIBRARY_PATH", requireNotNull(runtimeEnvironment["ANDROIDIDE_TERMINAL_INSTALLER_LD_LIBRARY_PATH"]))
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
            onLog("Debian ${artifact.release} rootfs installed and validated")
        } catch (error: Exception) {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            throw error
        } finally {
            if (tempDir.exists()) tempDir.deleteRecursively()
        }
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
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
