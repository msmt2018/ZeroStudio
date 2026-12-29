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
    fun repairsUsrMergeLinksAndNormalizesLegacyProotHardlinkSymlinks() {
        val rootfs = Files.createTempDirectory("rootfs-patcher-usrmerge").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
            File(rootfs, "usr/bin").mkdirs()
            File(rootfs, "usr/sbin").mkdirs()
            File(rootfs, "usr/lib").mkdirs()
            File(rootfs, "usr/lib64").mkdirs()
            val backing = File(rootfs, "usr/bin/.l2s.123")
            backing.writeText("guest-bash")
            val bash = File(rootfs, "usr/bin/bash")
            Files.setPosixFilePermissions(
                backing.toPath(),
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-r-----"),
            )
            Files.createSymbolicLink(bash.toPath(), java.nio.file.Paths.get(".l2s.123"))

            RuntimeRootfsPatcher().patch(rootfs)

            listOf("bin", "sbin", "lib", "lib64").forEach { name ->
                assertTrue("Missing usr-merge symlink /$name", Files.isSymbolicLink(File(rootfs, name).toPath()))
            }
            assertFalse(Files.isSymbolicLink(bash.toPath()))
            assertTrue(bash.isFile)
            assertEquals("guest-bash", bash.readText())
            assertEquals(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-r-----"),
                Files.getPosixFilePermissions(bash.toPath()),
            )
        } finally {
            rootfs.deleteRecursively()
        }
    }

    @Test
    fun restoresSessionEnvironmentProfileHook() {
        val rootfs = Files.createTempDirectory("rootfs-patcher-profile").toFile()
        try {
            File(rootfs, "etc").mkdirs()
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")

            RuntimeRootfsPatcher().patch(rootfs)

            val hook = File(rootfs, "etc/profile.d/zerostudio-environment.sh")
            assertTrue(hook.isFile)
            assertTrue(hook.readText().contains("TERMIX_ENV_FILE"))
            assertTrue(hook.readText().contains(". \"\u0024" + "TERMIX_ENV_FILE\""))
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
