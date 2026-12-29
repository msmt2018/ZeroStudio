package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File

data class RuntimeRootfsIntegrityResult(
    val distribution: String,
    val architecture: String,
    val shellPath: String,
    val loaderPath: String?,
)

class RootfsIntegrityVerifier {
    fun verify(rootfsDirectory: File, request: DeploymentRequest): RuntimeRootfsIntegrityResult {
        require(rootfsDirectory.isDirectory) {
            "Installed Rootfs directory is missing: ${rootfsDirectory.absolutePath}"
        }
        val osRelease = File(rootfsDirectory, "etc/os-release")
        require(osRelease.isFile) { "Rootfs is missing /etc/os-release" }
        val metadata = osRelease.readLines()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null
                else line.substring(0, separator).trim() to line.substring(separator + 1).trim().trim('"', '\'')
            }.toMap()
        val actualDistro = metadata["ID"].orEmpty().lowercase()
        val expectedDistro = request.distribution.lowercase()
        val matchesDistro = expectedDistro in setOf("custom", "generic") ||
            actualDistro == expectedDistro ||
            (expectedDistro == "arch" && actualDistro == "archarm")
        require(matchesDistro && actualDistro.isNotBlank()) {
            "Rootfs distribution mismatch: expected $expectedDistro, got $actualDistro"
        }

        val root = rootfsDirectory.canonicalFile
        val shellCandidates = listOf("bin/sh", "usr/bin/sh")
        val shell = shellCandidates
            .mapNotNull { relative ->
                val candidate = File(root, relative).canonicalFile
                candidate.takeIf {
                    it.path.startsWith(root.path + File.separator) && it.isFile && it.canExecute()
                }?.let { relative to it }
            }
            .firstOrNull()
            ?: throw IllegalStateException("Rootfs does not contain an executable /bin/sh")
        val shellHeader = readElfHeader(shell.second)
        val expectedMachine = when (request.architecture.lowercase()) {
            "arm64", "aarch64", "arm64-v8a" -> 183
            "arm", "armhf", "armv7", "armv7l", "armeabi-v7a" -> 40
            "x86_64", "amd64" -> 62
            "x86", "i386", "i686" -> 3
            else -> throw IllegalArgumentException("Unsupported Rootfs architecture: ${request.architecture}")
        }
        verifyElfArchitecture(shellHeader, expectedMachine, "Rootfs shell")

        val loaderCandidates = when (expectedMachine) {
            183 -> listOf(
                "lib/ld-linux-aarch64.so.1",
                "lib64/ld-linux-aarch64.so.1",
                "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                "lib/ld-musl-aarch64.so.1",
                "usr/lib/ld-musl-aarch64.so.1",
            )
            40 -> listOf(
                "lib/ld-linux-armhf.so.3",
                "lib/arm-linux-gnueabihf/ld-linux-armhf.so.3",
                "usr/lib/arm-linux-gnueabihf/ld-linux-armhf.so.3",
                "lib/ld-linux.so.3",
                "lib/ld-musl-armhf.so.1",
                "lib/ld-musl-arm.so.1",
                "usr/lib/ld-musl-armhf.so.1",
            )
            62 -> listOf(
                "lib64/ld-linux-x86-64.so.2",
                "lib/x86_64-linux-gnu/ld-linux-x86-64.so.2",
                "usr/lib/x86_64-linux-gnu/ld-linux-x86-64.so.2",
                "lib/ld-musl-x86_64.so.1",
                "usr/lib/ld-musl-x86_64.so.1",
            )
            else -> listOf(
                "lib/ld-linux.so.2",
                "lib/i386-linux-gnu/ld-linux.so.2",
                "usr/lib/i386-linux-gnu/ld-linux.so.2",
                "lib/ld-musl-i386.so.1",
                "usr/lib/ld-musl-i386.so.1",
            )
        }
        val loader = loaderCandidates.firstNotNullOfOrNull { relative ->
            val candidate = File(root, relative).canonicalFile
            if (candidate.path.startsWith(root.path + File.separator) && candidate.isFile) {
                relative to candidate
            } else null
        }
        require(loader != null) {
            "Rootfs is missing an architecture-compatible dynamic loader: ${loaderCandidates.joinToString()}"
        }
        verifyElfArchitecture(readElfHeader(loader.second), expectedMachine, "Rootfs dynamic loader")
        return RuntimeRootfsIntegrityResult(
            distribution = actualDistro,
            architecture = request.architecture,
            shellPath = "/" + shell.first,
            loaderPath = "/" + loader.first,
        )
    }

    private fun readElfHeader(file: File): ByteArray {
        val header = file.inputStream().use { input ->
            ByteArray(20).also { buffer ->
                var offset = 0
                while (offset < buffer.size) {
                    val count = input.read(buffer, offset, buffer.size - offset)
                    if (count < 0) break
                    offset += count
                }
            }
        }
        require(
            header.size >= 20 &&
                header[0] == 0x7f.toByte() &&
                header[1] == 'E'.code.toByte() &&
                header[2] == 'L'.code.toByte() &&
                header[3] == 'F'.code.toByte(),
        ) { "Rootfs executable is not a valid ELF file: ${file.absolutePath}" }
        return header
    }

    private fun verifyElfArchitecture(header: ByteArray, expectedMachine: Int, label: String) {
        val expectedClass = if (expectedMachine == 183 || expectedMachine == 62) 2 else 1
        val elfClass = header[4].toInt() and 0xff
        val dataEncoding = header[5].toInt() and 0xff
        val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
        require(elfClass == expectedClass && dataEncoding == 1 && machine == expectedMachine) {
            "$label architecture mismatch: expected ELF class=$expectedClass e_machine=$expectedMachine little-endian, " +
                "got class=$elfClass e_machine=$machine data=$dataEncoding"
        }
    }
}