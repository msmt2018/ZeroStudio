package com.zerostudio.idea.terminal.runtime.backend

import com.zerostudio.idea.terminal.runtime.backend.api.NoOpGuestMountProvider
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectBackendLaunchTest {
    @Test
    fun prootUsesLinkerGeneratesValidShellScriptAndFallsBackToSh() {
        val root = Files.createTempDirectory("zerostudio-proot-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/bash"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            val proot = File(native, "libproot.so").apply {
                writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2))
                setReadable(true)
                setExecutable(true)
            }
            File(native, "libloader.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker = File(root, "linker64").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker32 = File(root, "linker32").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProotBackend(
                linker64 = linker,
                linker32 = linker32,
                mountProvider = NoOpGuestMountProvider,
            ).createLaunchPlan(
                request(files, rootfs, native, guestCommand = listOf("/bin/sh", "-c", "printf ok")),
            )

            assertEquals(linker.canonicalFile, plan.executable.canonicalFile)
            assertEquals(proot.canonicalFile.path, plan.arguments.first())
            assertFalse(plan.executable.absolutePath.endsWith("/system/bin/sh"))
            assertTrue(plan.arguments.contains("--link2symlink"))
            assertFalse("PRoot must use the complete /dev directory bind, not a fragile device-node alias", plan.arguments.contains("/dev/urandom:/dev/random"))
            assertFalse(
                "PRoot must inherit standard streams instead of binding transient /proc/self/fd paths",
                plan.arguments.any { it.contains("/proc/self/fd") },
            )

            val flagIndex = plan.arguments.indexOf("-c")
            assertTrue("Explicit commands must use a non-login shell", flagIndex >= 0)
            assertEquals("/bin/sh", plan.arguments[flagIndex - 1])
            assertFalse("Explicit commands must not load login profiles", plan.arguments.contains("-lc"))
            val script = plan.arguments[flagIndex + 1]
            assertInlineShellSyntax(script)
            assertFalse("Bootstrap script must not contain literal \${'$'}", script.contains("\${'$'}"))
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prootUsesNonLoginWrapperAndPreservesInteractiveBashLogin() {
        val root = Files.createTempDirectory("zerostudio-proot-interactive-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/bash"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            File(native, "libproot.so").apply {
                writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2))
                setReadable(true)
                setExecutable(true)
            }
            File(native, "libloader.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker = File(root, "linker64").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker32 = File(root, "linker32").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProotBackend(
                linker64 = linker,
                linker32 = linker32,
                mountProvider = NoOpGuestMountProvider,
            ).createLaunchPlan(request(files, rootfs, native))

            val flagIndex = plan.arguments.indexOf("-c")
            assertTrue(flagIndex >= 0)
            assertEquals("/bin/sh", plan.arguments[flagIndex - 1])
            assertFalse(plan.arguments.contains("-lc"))
            assertTrue(plan.environment.contains("TERMIX_GUEST_SHELL=/bin/bash"))
            assertTrue(plan.arguments[flagIndex + 1].contains("exec \"\$TERMIX_GUEST_SHELL\" -l"))
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prootSelectsThe32BitLinkerForA32BitElfPayload() {
        val root = Files.createTempDirectory("zerostudio-proot-32-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/bash"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            val proot = File(native, "libproot.so").apply {
                writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 1))
                setReadable(true)
                setExecutable(true)
            }
            File(native, "libloader.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker64 = File(root, "linker64").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker32 = File(root, "linker32").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProotBackend(
                linker64 = linker64,
                linker32 = linker32,
                mountProvider = NoOpGuestMountProvider,
            ).createLaunchPlan(request(files, rootfs, native, guestCommand = listOf("/bin/sh", "-c", "printf ok")))

            assertEquals(linker32.canonicalFile, plan.executable.canonicalFile)
            assertEquals(proot.canonicalFile.path, plan.arguments.first())
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prorootExecutesDirectlyGeneratesValidShellScriptAndFallsBackToSh() {
        val root = Files.createTempDirectory("zerostudio-proroot-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            val runtime = File(files, "runtime/proroot/v1.2.8").apply { mkdirs() }
            val executable = File(runtime, "libproroot.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProrootBackend(mountProvider = NoOpGuestMountProvider).createLaunchPlan(
                request(files, rootfs, native, guestCommand = listOf("/bin/sh", "-c", "printf ok")),
            )

            assertEquals(executable.canonicalFile, plan.executable.canonicalFile)
            assertTrue(plan.arguments.contains("--link2symlink"))
            assertFalse(plan.executable.absolutePath.endsWith("/system/bin/sh"))

            val flagIndex = plan.arguments.indexOf("-c")
            assertTrue("Expected -c flag for /bin/sh", flagIndex >= 0)
            val script = plan.arguments[flagIndex + 1]
            assertInlineShellSyntax(script)
            assertFalse("Bootstrap script must not contain literal \${'$'}", script.contains("\${'$'}"))
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun assertInlineShellSyntax(script: String) {
        val temp = Files.createTempFile("guest-bootstrap-", ".sh").toFile()
        try {
            temp.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", temp.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("Generated guest bootstrap has invalid shell syntax:\n$output\n---\n$script", process.waitFor() == 0)
        } finally {
            temp.delete()
        }
    }

    private fun request(
        files: File,
        rootfs: File,
        native: File,
        guestCommand: List<String> = emptyList(),
    ) = RootfsBackendLaunchRequest(
        sessionId = "backend-test-session",
        rootfsId = "test-rootfs",
        rootfsDirectory = rootfs,
        appFilesDirectory = files,
        nativeLibraryDirectory = native,
        workingDirectory = files,
        guestWorkingDirectory = "/",
        arguments = emptyList(),
        environment = listOf("TERMIX_ROOTFS_ROOT=1"),
        rows = 24,
        columns = 80,
        architecture = "arm64",
        guestCommand = guestCommand,
    )
}