package com.zerostudio.idea.terminal.runtime.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledRootfsTest {
    @Test
    fun installedRootfsMustBeVerified() {
        assertThrows(IllegalArgumentException::class.java) {
            InstalledRootfs(
                rootfsId = "ubuntu-noble-arm64",
                distribution = "ubuntu",
                release = "noble",
                architecture = "arm64",
                absolutePath = "/data/user/0/example/files/LinuxSystem/ubuntu",
                backendId = "proot",
                status = RootfsInstallStatus.INSTALLED,
                verified = false,
                installedAtEpochMillis = 1L,
            )
        }
    }

    @Test
    fun installingRootfsMayBeUnverified() {
        val rootfs = InstalledRootfs(
            rootfsId = "ubuntu-noble-arm64",
            distribution = "ubuntu",
            release = "noble",
            architecture = "arm64",
            absolutePath = "/data/user/0/example/files/LinuxSystem/ubuntu",
            backendId = "proot",
            status = RootfsInstallStatus.INSTALLING,
            verified = false,
            installedAtEpochMillis = 1L,
        )

        assertEquals(RootfsInstallStatus.INSTALLING, rootfs.status)
        assertFalse(rootfs.verified)
    }

    @Test
    fun failedRootfsIsNotAnInstalledRootfs() {
        val rootfs = InstalledRootfs(
            rootfsId = "ubuntu-noble-arm64",
            distribution = "ubuntu",
            release = "noble",
            architecture = "arm64",
            absolutePath = "/data/user/0/example/files/LinuxSystem/ubuntu",
            backendId = "proot",
            status = RootfsInstallStatus.FAILED,
            verified = false,
            installedAtEpochMillis = 1L,
        )

        assertTrue(rootfs.status != RootfsInstallStatus.INSTALLED)
    }
}
