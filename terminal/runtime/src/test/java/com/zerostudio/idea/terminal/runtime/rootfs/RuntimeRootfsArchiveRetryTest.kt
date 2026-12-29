package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsArchiveRetryTest {
    @Test
    fun finalIntegrityFailureRollsBackPreviousRootfsAndKeepsArchive() {
        val workspace = Files.createTempDirectory("rootfs-integrity-rollback").toFile()
        try {
            val rootfsBase = File(workspace, "LinuxSystem")
            val deploymentWorkspace = File(workspace, "deployment")
            val previousRootfs = File(rootfsBase, "ubuntu")
            File(previousRootfs, "etc").mkdirs()
            File(previousRootfs, "etc/previous-install").writeText("preserve")
            val archiveFile = File(workspace, "cache/rootfs.tar.gz")
            archiveFile.parentFile?.mkdirs()
            writeValidRootfsArchive(archiveFile)
            var transferCount = 0
            val transfer = object : RootfsArchiveTransfer {
                override fun downloadAndVerify(
                    archiveUrl: String,
                    checksumUrl: String?,
                    archiveFileName: String,
                    expectedSha256: String?,
                    onProgress: (RootfsArchiveTransferProgress) -> Unit,
                ): RootfsArchiveDownload {
                    transferCount++
                    return RootfsArchiveDownload(
                        archive = archiveFile,
                        archiveSha256 = "e".repeat(64),
                        checksumManifest = null,
                        checksumState = RootfsChecksumState.SKIPPED_MISSING,
                    )
                }
            }
            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = rootfsBase,
                deploymentWorkspaceDirectory = deploymentWorkspace,
                initializeRootfs = { _, _, _, _, _, _ -> },
                archiveDownloaderFactory = { transfer },
            )

            val failure = runCatching {
                installer.install(
                    root = "ubuntu",
                    url = "https://downloads.example.invalid/ubuntu-rootfs.tar.gz",
                    backendId = "proot",
                    architecture = "arm64-v8a",
                    rootAccessConfirmed = false,
                    verifyRootfs = { throw IllegalStateException("dynamic loader verification failed") },
                )
            }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals("preserve", File(previousRootfs, "etc/previous-install").readText())
            assertTrue("Downloaded archive must survive integrity rollback", archiveFile.isFile)
            assertEquals(1, transferCount)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun writeValidRootfsArchive(file: File) {
        val entries = org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(
            org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream(file.outputStream()),
        )
        entries.use { tar ->
            val osRelease = "ID=ubuntu\\nVERSION_ID=24.04\\n".toByteArray(Charsets.UTF_8)
            val osReleaseEntry = org.apache.commons.compress.archivers.tar.TarArchiveEntry("etc/os-release").apply {
                size = osRelease.size.toLong()
                mode = 0x1a4
            }
            tar.putArchiveEntry(osReleaseEntry)
            tar.write(osRelease)
            tar.closeArchiveEntry()

            val shell = "guest-shell".toByteArray(Charsets.UTF_8)
            val shellEntry = org.apache.commons.compress.archivers.tar.TarArchiveEntry("usr/bin/sh").apply {
                size = shell.size.toLong()
                mode = 0x1ed
            }
            tar.putArchiveEntry(shellEntry)
            tar.write(shell)
            tar.closeArchiveEntry()
            tar.finish()
        }
    }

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
