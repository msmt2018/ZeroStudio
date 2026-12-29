package com.zerostudio.idea.terminal.runtime.backend.api

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeGuestEnvironmentMountsTest {
    @Test
    fun preparesOnlyToolchainDirectoriesAndNeverBindsRootfsContainer() {
        val appPrefix = Files.createTempDirectory("zerostudio-prefix").toFile()
        val files = appPrefix.resolve("files").apply { mkdirs() }
        files.resolve("LinuxSystem/ubuntu-rootfs").mkdirs()

        val mounts = RuntimeGuestEnvironmentMounts.prepare(files)

        assertEquals(
            listOf(
                "/opt/zerostudio/prefix/usr",
                "/opt/zerostudio/prefix/home",
                "/opt/zerostudio/prefix/realm-dbs",
                "/opt/zerostudio/local",
            ),
            mounts.map(RuntimeGuestEnvironmentMount::guestPath),
        )
        assertTrue(mounts.all { it.source.isDirectory })
        assertTrue(mounts.none { it.source == appPrefix })
        assertTrue(mounts.none { it.source == files })
        assertTrue(appPrefix.resolve("dev-environment/prefix/usr").isDirectory)
        assertTrue(appPrefix.resolve("dev-environment/prefix/home").isDirectory)
        listOf("bin", "android-sdk", "sdkman", "rustup", "cargo", "env.d").forEach { name ->
            assertTrue(appPrefix.resolve("dev-environment/$name").isDirectory)
        }
        assertTrue(appPrefix.resolve("dev-environment/activate.sh").isFile)
        val activation = appPrefix.resolve("dev-environment/activate.sh")
        assertTrue(activation.readText().contains("ANDROID_HOME"))
        assertTrue(activation.readText().contains("/opt/zerostudio/env.d"))
        activation.writeText("# user-managed activation\\n")
        RuntimeGuestEnvironmentMounts.prepare(files)
        assertEquals("# user-managed activation\\n", activation.readText())
    }
}
