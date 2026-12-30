package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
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

        val activation = appPrefix.resolve("dev-environment/activate.sh")
        assertTrue(activation.isFile)
        assertTrue(activation.readText().contains("ANDROID_HOME"))
        assertTrue(activation.readText().contains("if [ -f \"\u0024env_file\" ]; then"))

        activation.writeText("# user-managed activation\\n")
        RuntimeGuestEnvironmentMounts.prepare(files)
        assertEquals("# user-managed activation\\n", activation.readText())
    }

    @Test
    fun emptyEnvDefinitionsDirectoryDoesNotAbortDashBootstrap() {
        val appPrefix = Files.createTempDirectory("zerostudio-empty-env").toFile()
        val files = appPrefix.resolve("files").apply { mkdirs() }
        val environment = appPrefix.resolve("dev-environment")
        val envDefinitions = environment.resolve("env.d")
        envDefinitions.resolve("sessions").mkdirs()

        RuntimeGuestEnvironmentMounts.prepare(files)

        val activation = environment.resolve("activate.sh")
        val isolatedActivation = File(appPrefix, "activation-test.sh")
        isolatedActivation.writeText(
            activation.readText().replace(
                "/opt/zerostudio/env.d",
                envDefinitions.absolutePath,
            ),
        )

        val process = ProcessBuilder(
            "sh",
            "-eu",
            "-c",
            ". \"\u00241\"; test \"\u0024ZEROSTUDIO_DEV_HOME\" = /opt/zerostudio",
            "zerostudio-activation-test",
            isolatedActivation.absolutePath,
        ).redirectErrorStream(true).start()

        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue("Dash activation failed: $output", process.waitFor(10, TimeUnit.SECONDS))
        assertEquals("Dash activation exited unsuccessfully: $output", 0, process.exitValue())
    }

    @Test
    fun legacyGeneratedActivationScriptIsUpgradedButUserScriptIsPreserved() {
        val appPrefix = Files.createTempDirectory("zerostudio-activation-upgrade").toFile()
        val files = appPrefix.resolve("files").apply { mkdirs() }
        val environment = appPrefix.resolve("dev-environment").apply { mkdirs() }
        val activation = environment.resolve("activate.sh")
        activation.writeText(
            "# Shared ZeroStudio development environment mounted at /opt/zerostudio.\\n" +
                "exit 99\\n",
        )

        RuntimeGuestEnvironmentMounts.prepare(files)

        val upgraded = activation.readText()
        assertTrue(upgraded.startsWith("# ZeroStudio-managed activation script; schema=2"))
        assertTrue(upgraded.contains("if [ -f \"\u0024env_file\" ]; then"))
        assertTrue(upgraded.contains(". \"\u0024env_file\""))
    }
}
