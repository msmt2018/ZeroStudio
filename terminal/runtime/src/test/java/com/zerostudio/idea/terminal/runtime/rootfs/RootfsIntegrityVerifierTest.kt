package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RootfsIntegrityVerifierTest {
    @Test
    fun acceptsDebianArm64MultiarchLoaderLayout() {
        val rootfs = Files.createTempDirectory("debian-arm64-integrity").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=debian\nVERSION_ID=13\n")
            writeElf(File(rootfs, "bin/sh"), machine = 183, elfClass = 2)
            writeElf(
                File(rootfs, "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1"),
                machine = 183,
                elfClass = 2,
            )

            val result = RootfsIntegrityVerifier().verify(rootfs, request(rootfs, "arm64-v8a"))

            assertEquals("/bin/sh", result.shellPath)
            assertEquals("/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", result.loaderPath)
        } finally {
            rootfs.deleteRecursively()
        }
    }

    @Test
    fun rejectsShellWithWrongElfMachine() {
        val rootfs = Files.createTempDirectory("rootfs-wrong-machine").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
            writeElf(File(rootfs, "bin/sh"), machine = 62, elfClass = 2)
            writeElf(File(rootfs, "lib/ld-linux-aarch64.so.1"), machine = 183, elfClass = 2)

            assertThrows(IllegalArgumentException::class.java) {
                RootfsIntegrityVerifier().verify(rootfs, request(rootfs, "arm64-v8a"))
            }
        } finally {
            rootfs.deleteRecursively()
        }
    }

    @Test
    fun rejectsDynamicLoaderWithWrongElfMachine() {
        val rootfs = Files.createTempDirectory("rootfs-wrong-loader").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
            writeElf(File(rootfs, "bin/sh"), machine = 183, elfClass = 2)
            writeElf(File(rootfs, "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1"), machine = 62, elfClass = 2)

            assertThrows(IllegalArgumentException::class.java) {
                RootfsIntegrityVerifier().verify(rootfs, request(rootfs, "arm64-v8a"))
            }
        } finally {
            rootfs.deleteRecursively()
        }
    }

    private fun request(rootfs: File, architecture: String) = DeploymentRequest(
        taskId = "integrity-test",
        rootfsId = "rootfs-integrity-test",
        distribution = if (File(rootfs, "etc/os-release").readText().contains("debian")) "debian" else "ubuntu",
        release = "test",
        architecture = architecture,
        archiveUrl = "https://downloads.example.invalid/rootfs.tar.gz",
        expectedSha256 = null,
        installationDirectory = rootfs.absoluteFile,
        backendId = "proot",
    )

    private fun writeElf(file: File, machine: Int, elfClass: Int) {
        file.parentFile?.mkdirs()
        val header = ByteArray(20)
        header[0] = 0x7f
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = elfClass.toByte()
        header[5] = 1
        header[18] = (machine and 0xff).toByte()
        header[19] = ((machine shr 8) and 0xff).toByte()
        file.writeBytes(header)
        file.setExecutable(true, false)
    }
}
