package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsActivationRecoveryTest {

    @Test
    fun preparedActivationRestoresPreviousRootfsAfterProcessDeath() {
        val workspace = Files.createTempDirectory("rootfs-activation-rollback").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            File(active, "etc").mkdirs()
            File(active, "etc/os-release").writeText("ID=partial")
            File(backup, "etc").mkdirs()
            File(backup, "etc/os-release").writeText("ID=stable")
            marker.parentFile?.mkdirs()
            marker.writeText("PREPARED")

            installer(workspace).recoverInterruptedActivation(active, backup, marker)

            assertEquals("ID=stable", File(active, "etc/os-release").readText())
            assertFalse(backup.exists())
            assertFalse(marker.exists())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun preparedActivationWithoutPreviousRootfsRemovesUncommittedDirectory() {
        val workspace = Files.createTempDirectory("rootfs-activation-no-previous").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            File(active, "etc").mkdirs()
            File(active, "etc/os-release").writeText("ID=partial")
            marker.parentFile?.mkdirs()
            marker.writeText("PREPARED:0")

            installer(workspace).recoverInterruptedActivation(active, backup, marker)

            assertFalse(active.exists())
            assertFalse(backup.exists())
            assertFalse(marker.exists())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun committedActivationKeepsNewRootfsAndCleansPreviousBackup() {
        val workspace = Files.createTempDirectory("rootfs-activation-commit").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            File(active, "etc").mkdirs()
            File(active, "etc/os-release").writeText("ID=new")
            File(backup, "etc").mkdirs()
            File(backup, "etc/os-release").writeText("ID=old")
            marker.parentFile?.mkdirs()
            marker.writeText("COMMITTED")

            installer(workspace).recoverInterruptedActivation(active, backup, marker)

            assertEquals("ID=new", File(active, "etc/os-release").readText())
            assertFalse(backup.exists())
            assertFalse(marker.exists())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun preparedJournalWithoutBackupPreservesExistingRootfs() {
        val workspace = Files.createTempDirectory("rootfs-activation-before-rename").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            File(active, "etc").mkdirs()
            File(active, "etc/os-release").writeText("ID=stable")
            marker.parentFile?.mkdirs()
            marker.writeText("PREPARED")

            installer(workspace).recoverInterruptedActivation(active, backup, marker)

            assertEquals("ID=stable", File(active, "etc/os-release").readText())
            assertFalse(backup.exists())
            assertFalse(marker.exists())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun committedJournalWithNoActiveOrBackupRootfsFailsClosed() {
        val workspace = Files.createTempDirectory("rootfs-activation-missing").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            marker.parentFile?.mkdirs()
            marker.writeText("COMMITTED")

            val failure = runCatching {
                installer(workspace).recoverInterruptedActivation(active, backup, marker)
            }.exceptionOrNull()

            assertTrue(failure is java.io.IOException)
            assertTrue(marker.isFile)
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun activationJournalTransitionsByReplacingExistingState() {
        val workspace = Files.createTempDirectory("rootfs-activation-journal").toFile()
        try {
            val marker = File(workspace, "rootfs-activation.state")
            val installer = installer(workspace)

            installer.writeActivationState(marker, "PREPARED")
            assertEquals("PREPARED", marker.readText())

            installer.writeActivationState(marker, "COMMITTED")
            assertEquals("COMMITTED", marker.readText())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun refusesToGuessWhenBackupExistsWithoutJournal() {
        val workspace = Files.createTempDirectory("rootfs-activation-orphan").toFile()
        try {
            val active = File(workspace, "LinuxSystem/ubuntu")
            val backup = File(workspace, "workspace/rootfs-previous")
            val marker = File(workspace, "workspace/rootfs-activation.state")
            active.mkdirs()
            backup.mkdirs()
            File(active, "active.txt").writeText("active")
            File(backup, "backup.txt").writeText("backup")

            val failure = runCatching {
                installer(workspace).recoverInterruptedActivation(active, backup, marker)
            }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertTrue(File(active, "active.txt").isFile)
            assertTrue(File(backup, "backup.txt").isFile)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun installer(workspace: File) = RuntimeRootfsArchiveInstaller(
        rootfsBaseDirectory = File(workspace, "LinuxSystem"),
        deploymentWorkspaceDirectory = File(workspace, "workspace"),
        initializeRootfs = { _, _, _, _, _, _ -> },
    )
}
