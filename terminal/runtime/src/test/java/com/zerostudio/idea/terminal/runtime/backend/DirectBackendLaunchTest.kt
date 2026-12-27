package com.zerostudio.idea.terminal.runtime.backend

import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DirectBackendLaunchTest {
    @Test
    fun prootUsesLinkerAndDoesNotStartAndroidShell() {
        val root = Files.createTempDirectory("zerostudio-proot-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            val proot = File(native, "libproot.so").apply { writeBytes(byteArrayOf(1)); setReadable(true) }
            File(native, "libloader.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }
            val linker = File(root, "linker64").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProotBackend(linker64 = linker, linker32 = linker).createLaunchPlan(
                request(files, rootfs, native, guestCommand = listOf("/bin/bash", "-lc", "printf ok")),
            )

            assertEquals(linker.canonicalFile, plan.executable.canonicalFile)
            assertEquals(proot.canonicalFile.path, plan.arguments.first())
            assertFalse(plan.executable.absolutePath.endsWith("/system/bin/sh"))
            assertTrue(plan.arguments.contains("--link2symlink"))
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun prorootExecutesItsRuntimeDirectly() {
        val root = Files.createTempDirectory("zerostudio-proroot-test").toFile()
        try {
            val files = File(root, "app/files").apply { mkdirs() }
            val rootfs = File(files, "LinuxSystem/test-rootfs").apply { mkdirs() }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh"); setExecutable(true) }
            File(rootfs, "tmp").mkdirs()
            val native = File(root, "native").apply { mkdirs() }
            val runtime = File(files, "runtime/proroot/v1.2.8").apply { mkdirs() }
            val executable = File(runtime, "libproroot.so").apply { writeBytes(byteArrayOf(1)); setExecutable(true) }

            val plan = ProrootBackend().createLaunchPlan(
                request(files, rootfs, native, guestCommand = listOf("/bin/bash", "-lc", "printf ok")),
            )

            assertEquals(executable.canonicalFile, plan.executable.canonicalFile)
            assertTrue(plan.arguments.contains("--link2symlink"))
            assertFalse(plan.executable.absolutePath.endsWith("/system/bin/sh"))
            plan.cleanupResources()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun request(
        files: File,
        rootfs: File,
        native: File,
        guestCommand: List<String>,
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
