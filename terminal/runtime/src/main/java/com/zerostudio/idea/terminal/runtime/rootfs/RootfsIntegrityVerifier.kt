package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File

/**
 * Runtime-owned post-install validation. This deliberately has no dependency
 * on the legacy Workspace installer or its validation model.
 */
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
        require(actualDistro == expectedDistro) {
            "Rootfs distribution mismatch: expected $expectedDistro, got $actualDistro"
        }

        val shellCandidates = listOf("bin/sh", "usr/bin/sh")
        val shell = shellCandidates
            .map { it to File(rootfsDirectory, it) }
            .firstOrNull { (_, file) -> file.exists() && file.canExecute() }
            ?: throw IllegalStateException("Rootfs does not contain an executable /bin/sh")
        val shellHeader = shell.second.canonicalFile.takeIf { it.isFile }?.inputStream()?.use { input ->
            ByteArray(20).also { buffer ->
                var offset = 0
                while (offset < buffer.size) {
                    val count = input.read(buffer, offset, buffer.size - offset)
                    if (count < 0) break
                    offset += count
                }
            }
        }
        require(shellHeader != null && shellHeader.size >= 20 &&
            shellHeader[0] == 0x7f.toByte() &&
            shellHeader[1] == 'E'.code.toByte() &&
            shellHeader[2] == 'L'.code.toByte() &&
            shellHeader[3] == 'F'.code.toByte()
        ) { "Rootfs /bin/sh is not a valid ELF executable" }

        val expectedMachine = when (request.architecture.lowercase()) {
            "arm64", "aarch64", "arm64-v8a" -> 183
            "arm", "armhf", "armeabi-v7a" -> 40
            "x86_64", "amd64" -> 62
            "x86", "i386", "i686" -> 3
            else -> throw IllegalArgumentException("Unsupported Rootfs architecture: ${request.architecture}")
        }
        val machine = (shellHeader[18].toInt() and 0xff) or
            ((shellHeader[19].toInt() and 0xff) shl 8)
        require(machine == expectedMachine) {
            "Rootfs ELF architecture mismatch: expected e_machine=$expectedMachine, got $machine"
        }

        val loaderCandidates = when (expectedMachine) {
            183 -> listOf(
                "lib/ld-linux-aarch64.so.1",
                "lib64/ld-linux-aarch64.so.1",
                "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                "lib/ld-musl-aarch64.so.1",
            )
            40 -> listOf(
                "lib/ld-linux-armhf.so.3",
                "lib/arm-linux-gnueabihf/ld-linux-armhf.so.3",
                "usr/lib/arm-linux-gnueabihf/ld-linux-armhf.so.3",
                "lib/ld-linux.so.3",
                "lib/ld-musl-armhf.so.1",
            )
            62 -> listOf(
                "lib64/ld-linux-x86-64.so.2",
                "lib/x86_64-linux-gnu/ld-linux-x86-64.so.2",
                "usr/lib/x86_64-linux-gnu/ld-linux-x86-64.so.2",
                "lib/ld-musl-x86_64.so.1",
            )
            else -> listOf(
                "lib/ld-linux.so.2",
                "lib/i386-linux-gnu/ld-linux.so.2",
                "usr/lib/i386-linux-gnu/ld-linux.so.2",
                "lib/ld-musl-i386.so.1",
            )
        }
        val root = rootfsDirectory.canonicalFile
        val loader = loaderCandidates.firstOrNull { relative ->
            val candidate = File(root, relative).canonicalFile
            candidate.path.startsWith(root.path + File.separator) && candidate.isFile
        }
        require(loader != null) {
            "Rootfs is missing an architecture-compatible dynamic loader: ${loaderCandidates.joinToString()}"
        }
        return RuntimeRootfsIntegrityResult(
            distribution = actualDistro,
            architecture = request.architecture,
            shellPath = "/" + shell.first,
            loaderPath = "/" + loader,
        )
    }
}
