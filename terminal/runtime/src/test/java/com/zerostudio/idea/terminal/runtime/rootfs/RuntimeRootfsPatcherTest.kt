package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsPatcherTest {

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
