package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidHostMountsTest {
    @Test
    fun doesNotExposeAndroidRootAndMapsSystemPathsToTheirOriginalGuestPaths() {
        val appPrefix = Files.createTempDirectory("android-host-mount-test").toFile()
        try {
            val files = File(appPrefix, "files").apply { mkdirs() }
            val mounts = AndroidHostMounts.prepare(files)
            val byTarget = mounts.associateBy { it.guestPath }

            assertFalse(byTarget.containsKey("/"))
            assertFalse(byTarget.containsKey("/android-host"))
            assertTrue(byTarget.containsKey("/system"))
            assertEquals(File("/system").absolutePath, byTarget.getValue("/system").source.absolutePath)
            assertTrue(byTarget.getValue("/system").required)
            assertTrue(listOf("/storage", "/sdcard", "/apex", "/product", "/vendor").all {
                byTarget[it]?.required == false
            })
            assertFalse(byTarget.containsKey("/proc"))
            assertFalse(byTarget.containsKey("/sys"))
            assertFalse(byTarget.containsKey("/dev"))
        } finally {
            appPrefix.deleteRecursively()
        }
    }

    @Test
    fun mapsOnlyNonRootfsAppPrivateChildrenAtTheirOriginalAbsolutePaths() {
        val appData = Files.createTempDirectory("android-app-data").toFile()
        try {
            val files = File(appData, "files").apply { mkdirs() }
            val usr = File(files, "usr").apply { mkdirs() }
            val home = File(files, "home").apply { mkdirs() }
            val rootfsContainer = File(files, "LinuxSystem/ubuntu").apply { mkdirs() }
            val databases = File(appData, "databases").apply { mkdirs() }

            val mounts = AndroidHostMounts.prepare(files)
            val byTarget = mounts.associateBy { it.guestPath }

            assertEquals(usr.absolutePath, byTarget.getValue(usr.absolutePath).source.absolutePath)
            assertEquals(home.absolutePath, byTarget.getValue(home.absolutePath).source.absolutePath)
            assertEquals(databases.absolutePath, byTarget.getValue(databases.absolutePath).source.absolutePath)
            assertFalse(byTarget.containsKey(rootfsContainer.parentFile.parentFile.absolutePath))
            assertFalse(mounts.any { it.source == files })
            assertEquals(appData.canonicalFile, byTarget.getValue("/opt/zerostudio/app").source)
        } finally {
            appData.deleteRecursively()
        }
    }

    @Test
    fun createsRootfsContainedTargetsAndAppendsUserSpaceBindArguments() {
        val root = Files.createTempDirectory("guest-mount-target-test").toFile()
        try {
            val rootfs = File(root, "rootfs").apply { mkdirs() }
            val source = File(root, "host-source").apply { mkdirs() }
            val args = mutableListOf<String>()
            val report = RuntimeGuestMountArguments.append(
                rootfs,
                args,
                listOf(RuntimeGuestEnvironmentMount(source, "/storage")),
            )

            assertEquals(listOf("-b", "${source.absolutePath}:/storage"), args)
            assertEquals(listOf("/storage"), report.mountedGuestPaths)
            assertTrue(report.skippedMounts.isEmpty())
            assertTrue(File(rootfs, "storage").isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun skipsUnavailableOptionalMountAndReturnsStructuredReason() {
        val root = Files.createTempDirectory("guest-mount-optional-test").toFile()
        try {
            val rootfs = File(root, "rootfs").apply { mkdirs() }
            val missing = File(root, "missing-storage")
            val args = mutableListOf<String>()

            val report = RuntimeGuestMountArguments.append(
                rootfs,
                args,
                listOf(RuntimeGuestEnvironmentMount(missing, "/storage", required = false)),
            )

            assertTrue(args.isEmpty())
            assertTrue(report.mountedGuestPaths.isEmpty())
            assertEquals(1, report.skippedMounts.size)
            assertEquals("/storage", report.skippedMounts.single().guestPath)
            assertEquals("source does not exist", report.skippedMounts.single().reason)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failsFastForUnavailableRequiredMount() {
        val root = Files.createTempDirectory("guest-mount-required-test").toFile()
        try {
            val rootfs = File(root, "rootfs").apply { mkdirs() }
            val missing = File(root, "missing-system")

            val error = runCatching {
                RuntimeGuestMountArguments.append(
                    rootfs,
                    mutableListOf(),
                    listOf(RuntimeGuestEnvironmentMount(missing, "/system")),
                )
            }.exceptionOrNull()

            assertTrue(error is IllegalArgumentException)
            assertTrue(error?.message.orEmpty().contains("Required host mount source is unavailable"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsGuestRootAndPathTraversal() {
        val root = Files.createTempDirectory("guest-mount-path-test").toFile()
        try {
            val rootfs = File(root, "rootfs").apply { mkdirs() }
            val source = File(root, "source").apply { mkdirs() }

            listOf("/", "/../../outside").forEach { guestPath ->
                val error = runCatching {
                    RuntimeGuestMountArguments.append(
                        rootfs,
                        mutableListOf(),
                        listOf(RuntimeGuestEnvironmentMount(source, guestPath)),
                    )
                }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
