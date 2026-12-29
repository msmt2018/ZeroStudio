package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsArchiveRetryTest {

    @Test
    fun extractionFailureReusesCompletedArchiveInsteadOfDownloadingAgain() {
        val workspace = Files.createTempDirectory("rootfs-extraction-retry").toFile()
        try {
            var downloadCount = 0
            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = File(workspace, "LinuxSystem"),
                deploymentWorkspaceDirectory = File(workspace, "deployment"),
                initializeRootfs = { _, _, _, _, _, _ -> },
                downloadArchive = { _, target, _ ->
                    downloadCount++
                    target.writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 0x00, 0x01, 0x02))
                },
                verifyArchive = { _, _, _ -> },
            )
            val arguments = mapOf(
                "root" to "ubuntu",
                "url" to "https://downloads.example.invalid/ubuntu-rootfs.tar.gz",
                "backendId" to "proot",
                "architecture" to "arm64-v8a",
                "rootAccessConfirmed" to false,
            )

            repeat(2) {
                val failure = runCatching {
                    installer.install(
                        root = arguments.getValue("root"),
                        url = arguments.getValue("url"),
                        backendId = arguments.getValue("backendId"),
                        architecture = arguments.getValue("architecture"),
                        rootAccessConfirmed = arguments.getValue("rootAccessConfirmed"),
                    )
                }.exceptionOrNull()
                assertTrue("Corrupt test archive must fail extraction", failure != null)
            }

            assertEquals(1, downloadCount)
            val archive = File(workspace, "deployment/ubuntu/tmp")
                .listFiles()
                .orEmpty()
                .single { it.name.endsWith(".part") }
            assertTrue("Completed archive must survive extraction failures", archive.isFile)
            assertTrue("Completed archive must remain non-empty", archive.length() > 0L)
        } finally {
            workspace.deleteRecursively()
        }
    }
}
