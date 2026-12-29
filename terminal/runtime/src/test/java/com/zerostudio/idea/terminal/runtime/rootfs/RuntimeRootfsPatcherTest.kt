package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsPatcherTest {

    @Test
    fun preparesRequiredRuntimeDirectoriesAndHome() {
        val rootfs = Files.createTempDirectory("rootfs-patcher-runtime").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")

            RuntimeRootfsPatcher().patch(rootfs)

            listOf(
                "tmp", "var/tmp", "root", "home/zerostudio", "run",
                "proc", "sys", "dev/pts", "dev/shm", "opt/zerostudio",
                "sdcard", "storage",
            ).forEach { relative ->
                assertTrue("Missing Rootfs runtime directory: /$relative", File(rootfs, relative).isDirectory)
            }
        } finally {
            rootfs.deleteRecursively()
        }
    }

    @Test
    fun refusesSymlinkRuntimeMountPoint() {
        val rootfs = Files.createTempDirectory("rootfs-patcher-mount-symlink").toFile()
        val outside = Files.createTempDirectory("rootfs-patcher-outside").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
            File(outside, "sentinel").writeText("preserve")
            Files.createSymbolicLink(File(rootfs, "proc").toPath(), outside.toPath())

            val failure = runCatching { RuntimeRootfsPatcher().patch(rootfs) }.exceptionOrNull()

            assertTrue(failure is IllegalArgumentException)
            assertEquals("preserve", File(outside, "sentinel").readText())
            assertFalse(File(rootfs, "proc/status").exists())
        } finally {
            rootfs.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun hostsSymlinkIsReplacedWithoutWritingOutsideRootfs() {
        val temporaryDirectory = Files.createTempDirectory("rootfs-patcher-test").toFile()
        try {
            val rootfs = File(temporaryDirectory, "rootfs")
            val etc = File(rootfs, "etc")
            assertTrue(etc.mkdirs())

            val externalHosts = File(temporaryDirectory, "external-hosts")
            externalHosts.writeText("external-sentinel\n")
            val rootfsHosts = File(etc, "hosts")
            Files.createSymbolicLink(rootfsHosts.toPath(), externalHosts.toPath())

            RuntimeRootfsPatcher().patch(rootfs)

            assertEquals("external-sentinel\n", externalHosts.readText())
            assertFalse(Files.isSymbolicLink(rootfsHosts.toPath()))
            assertTrue(rootfsHosts.isFile)
            assertTrue(rootfsHosts.readText().contains("127.0.0.1 localhost"))
            assertTrue(rootfsHosts.readText().contains("::1 localhost"))
        } finally {
            temporaryDirectory.deleteRecursively()
        }
    }
}
