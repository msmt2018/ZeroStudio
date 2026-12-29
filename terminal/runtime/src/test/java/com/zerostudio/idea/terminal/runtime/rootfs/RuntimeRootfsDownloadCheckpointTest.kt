package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsDownloadCheckpointTest {

    @Test
    fun completedArchiveIsReusableOnlyForMatchingSourceAndLength() {
        val workspace = Files.createTempDirectory("rootfs-download-checkpoint").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val marker = File(workspace, "rootfs.tar.gz.complete")
            archive.writeBytes(ByteArray(4096) { (it % 251).toByte() })

            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = workspace,
                deploymentWorkspaceDirectory = workspace,
                initializeRootfs = { _, _, _, _, _, _ -> },
            )

            assertFalse(installer.isDownloadComplete(archive, marker, "source-a"))
            installer.writeDownloadComplete(archive, marker, "source-a")
            assertTrue(installer.isDownloadComplete(archive, marker, "source-a"))
            assertFalse(installer.isDownloadComplete(archive, marker, "source-b"))

            archive.appendBytes(byteArrayOf(1))
            assertFalse(installer.isDownloadComplete(archive, marker, "source-a"))
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun emptyArchiveCannotBeMarkedComplete() {
        val workspace = Files.createTempDirectory("rootfs-empty-checkpoint").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val marker = File(workspace, "rootfs.tar.gz.complete")
            archive.createNewFile()

            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = workspace,
                deploymentWorkspaceDirectory = workspace,
                initializeRootfs = { _, _, _, _, _, _ -> },
            )

            val failure = runCatching {
                installer.writeDownloadComplete(archive, marker, "source")
            }.exceptionOrNull()

            assertTrue(failure is IllegalArgumentException)
            assertFalse(marker.exists())
        } finally {
            workspace.deleteRecursively()
        }
    }
}
