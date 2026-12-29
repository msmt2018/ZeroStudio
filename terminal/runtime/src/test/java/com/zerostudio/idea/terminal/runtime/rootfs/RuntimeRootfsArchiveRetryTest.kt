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
            val archiveFile = File(workspace, "cached-rootfs.archive")
            val transfer = object : RootfsArchiveTransfer {
                override fun downloadAndVerify(
                    archiveUrl: String,
                    checksumUrl: String?,
                    archiveFileName: String,
                    expectedSha256: String?,
                    onProgress: (RootfsArchiveTransferProgress) -> Unit,
                ): RootfsArchiveDownload {
                    if (!archiveFile.exists()) {
                        downloadCount++
                        archiveFile.writeBytes(byteArrayOf(0x1f, 0x8b.toByte(), 0x00, 0x01, 0x02))
                    }
                    return RootfsArchiveDownload(
                        archive = archiveFile,
                        archiveSha256 = "0".repeat(64),
                        checksumManifest = null,
                        checksumState = RootfsChecksumState.SKIPPED_MISSING,
                    )
                }
            }
            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = File(workspace, "LinuxSystem"),
                deploymentWorkspaceDirectory = File(workspace, "deployment"),
                initializeRootfs = { _, _, _, _, _, _ -> },
                archiveDownloaderFactory = { transfer },
            )

            repeat(2) {
                val failure = runCatching {
                    installer.install(
                        root = "ubuntu",
                        url = "https://downloads.example.invalid/ubuntu-rootfs.tar.gz",
                        backendId = "proot",
                        architecture = "arm64-v8a",
                        rootAccessConfirmed = false,
                    )
                }.exceptionOrNull()
                assertTrue("Corrupt test archive must fail extraction", failure != null)
            }

            assertEquals(1, downloadCount)
            assertTrue("Completed archive must survive extraction failures", archiveFile.isFile)
            assertTrue("Completed archive must remain non-empty", archiveFile.length() > 0L)
        } finally {
            workspace.deleteRecursively()
        }
    }
}
