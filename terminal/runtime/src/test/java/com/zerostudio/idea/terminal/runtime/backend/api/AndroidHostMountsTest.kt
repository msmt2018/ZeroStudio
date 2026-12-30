package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidHostMountsTest {
    @Test
    fun exposesHostRootAndApplicationPrivateDataWithoutReplacingGuestRoot() {
        val root = Files.createTempDirectory("android-host-mount-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val mounts = AndroidHostMounts.prepare(files)
            val byTarget = mounts.associateBy { it.guestPath }

            assertEquals(File("/").canonicalFile, byTarget.getValue("/android-host").source)
            assertEquals(File(root, "app").canonicalFile, byTarget.getValue("/opt/zerostudio/app").source)
            assertTrue(mounts.none { it.guestPath == "/" })
            assertTrue(mounts.any { it.guestPath == "/system" } || !File("/system").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun createsOnlyRootfsContainedMountTargetsAndAppendsBindArguments() {
        val root = Files.createTempDirectory("guest-mount-target-test").toFile()
        try {
            val rootfs = File(root, "rootfs").apply { mkdirs() }
            val source = File(root, "host-source").apply { mkdirs() }
            val args = mutableListOf<String>()
            RuntimeGuestMountArguments.append(
                rootfs,
                args,
                listOf(RuntimeGuestEnvironmentMount(source, "/android-host")),
            )
            assertEquals(listOf("-b", "${source.canonicalPath}:/android-host"), args)
            assertTrue(File(rootfs, "android-host").isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }
}
