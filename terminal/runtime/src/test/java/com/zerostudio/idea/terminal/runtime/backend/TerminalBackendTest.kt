package com.zerostudio.idea.terminal.runtime.backend

import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.api.NoOpGuestMountProvider
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessRequester
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessResult
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessStatus
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TerminalBackendTest {
    @Test
    fun registryResolvesOnlyExplicitBackendIds() {
        val registry = TerminalBackendRegistry(listOf(ProotBackend(), ProrootBackend(), ChrootBackend()))
        assertEquals(TerminalBackendId.PROOT, registry.require("proot").id)
        assertEquals(TerminalBackendId.PROROOT, registry.require("proroot").id)
        try {
            registry.require("android-shell")
            fail("Unknown backends must fail closed")
        } catch (expected: TerminalBackendException.UnsupportedBackend) {
            assertEquals("UNSUPPORTED_BACKEND", expected.code)
        }
    }

    @Test
    fun backendCleanupCanBeRetriedAfterFailure() {
        var attempts = 0
        val plan = BackendLaunchPlan(
            backendId = TerminalBackendId.PROOT,
            executable = File("/system/bin/linker64"),
            arguments = emptyList(),
            environment = emptyList(),
            workingDirectory = File("/"),
            cleanupAction = {
                attempts += 1
                if (attempts == 1) error("transient cleanup failure")
            },
        )
        try {
            plan.cleanupResources()
            fail("First cleanup attempt should fail")
        } catch (_: IllegalStateException) {
            assertEquals(1, attempts)
        }
        plan.cleanupResources()
        plan.cleanupResources()
        assertEquals(2, attempts)
    }

    @Test
    fun chrootRunsExplicitBootstrapCommandWithoutLoginProfiles() {
        val fixture = Fixture()
        val su = fixture.executable(File(fixture.root, "system/su"))
        val requester = RootAccessRequester { confirmed, _ ->
            assertTrue(confirmed)
            RootAccessResult(RootAccessStatus.GRANTED, su, 0, "uid=0")
        }
        val request = fixture.request(
            native = fixture.directory("native"),
            rootConfirmed = true,
        ).copy(guestCommand = listOf("/bin/sh", "-c", "printf bootstrap"))
        val plan = ChrootBackend(requester, deviceArchitectures = listOf("aarch64"))
            .createLaunchPlan(request)
        val helper = File(plan.arguments[1].removePrefix("exec '").removeSuffix("'"))
        val script = helper.readText()

        assertTrue(script.contains("'/bin/sh' '-c'"))
        assertFalse(script.contains("'/bin/bash' '-lc'"))
        plan.cleanupResources()
    }

    @Test
    fun chrootDetectsUnrecoveredNamespaceMarkers() {
        val fixture = Fixture()
        val backend = ChrootBackend(
            RootAccessRequester { _, _ -> RootAccessResult(RootAccessStatus.DENIED) },
            deviceArchitectures = listOf("aarch64"),
        )
        val directory = File(fixture.appFiles, "runtime/chroot/namespaces").apply { mkdirs() }
        File(directory, "previous-session.mntns").writeText("mnt:[4026534000]")
        assertTrue(backend.hasOrphanedNamespaces(fixture.appFiles))
    }

    @Test
    fun prootUsesOnlyItsBundledRuntimeAndTrustedLauncher() {
        val fixture = Fixture()
        val native = fixture.directory("native")
        fixture.elfExecutable(File(native, "libproot.so"), elfClass = 2)
        fixture.executable(File(native, "libloader.so"))
        val shell = fixture.executable(File(fixture.root, "system/sh"))
        val linker = fixture.executable(File(fixture.root, "system/linker64"))
        val launcher = fixture.executable(File(fixture.directory("files/runtime/backend/proot"), "start-rootfs.sh"))

        val plan = ProotBackend(
            linker64 = linker,
            linker32 = linker,
            mountProvider = NoOpGuestMountProvider,
        ).createLaunchPlan(fixture.request(native = native, launcher = launcher))

        assertEquals(TerminalBackendId.PROOT, plan.backendId)
        assertEquals(linker.canonicalFile, plan.executable.canonicalFile)
        assertEquals(File(native, "libproot.so").canonicalFile.path, plan.arguments.first())
        assertTrue(plan.arguments.contains("--link2symlink"))
        assertFalse(plan.executable.canonicalFile == shell.canonicalFile)
        assertTrue(plan.environment.any { it == "TERMIX_ROOTFS_RUNTIME=proot" })
        assertTrue(plan.environment.any { it == "PROOT_LOADER=${File(native, "libloader.so").canonicalPath}" })
        val temporaryPath = plan.environment.first { it.startsWith("PROOT_TMP_DIR=") }.substringAfter('=')
        assertTrue(File(temporaryPath).isDirectory)
        plan.cleanupResources()
        assertFalse(File(temporaryPath).exists())
    }

    @Test
    fun prootEnablesVerboseTraceOnlyForBootstrapSessions() {
        val fixture = Fixture()
        val native = fixture.directory("native")
        fixture.elfExecutable(File(native, "libproot.so"), elfClass = 2)
        fixture.executable(File(native, "libloader.so"))
        val linker = fixture.executable(File(fixture.root, "system/linker64"))
        val backend = ProotBackend(
            linker64 = linker,
            linker32 = linker,
            mountProvider = NoOpGuestMountProvider,
        )

        val bootstrapPlan = backend.createLaunchPlan(
            fixture.request(native = native).copy(sessionId = "bootstrap-diagnostic"),
        )
        val interactivePlan = backend.createLaunchPlan(
            fixture.request(native = native).copy(sessionId = "interactive-session"),
        )

        val verboseIndex = bootstrapPlan.arguments.indexOf("-v")
        assertTrue("Bootstrap PRoot launch must enable verbose diagnostics", verboseIndex >= 0)
        assertEquals("3", bootstrapPlan.arguments.getOrNull(verboseIndex + 1))
        assertFalse("Interactive sessions must not inherit bootstrap trace verbosity", interactivePlan.arguments.contains("-v"))

        bootstrapPlan.cleanupResources()
        interactivePlan.cleanupResources()
    }

    @Test
    fun prorootUsesItsOwnRuntimeAndLauncherWithoutProotFallback() {
        val fixture = Fixture()
        val runtime = fixture.executable(File(fixture.directory("files/runtime/proroot/v1.2.8"), "libproroot.so"))
        val launcher = fixture.executable(File(fixture.directory("files/runtime/backend/proroot"), "start-rootfs.sh"))

        val plan = ProrootBackend(mountProvider = NoOpGuestMountProvider).createLaunchPlan(
            fixture.request(native = fixture.directory("native"), launcher = launcher),
        )

        assertEquals(TerminalBackendId.PROROOT, plan.backendId)
        assertTrue(plan.environment.any { it == "TERMIX_ROOTFS_RUNTIME=proroot" })
        assertTrue(plan.environment.any { it.startsWith("PROROOT_TMP_DIR=") })
        assertTrue(runtime.isFile)
        assertFalse(plan.arguments.any { it.contains("libproot.so") })
        val temporaryPath = plan.environment.first { it.startsWith("PROROOT_TMP_DIR=") }.substringAfter('=')
        assertTrue(File(temporaryPath).isDirectory)
        plan.cleanupResources()
        assertFalse(File(temporaryPath).exists())
    }

    @Test
    fun chrootRequiresConsentBeforeInvokingRootManager() {
        val fixture = Fixture()
        var requested = false
        val requester = RootAccessRequester { confirmed, _ ->
            requested = true
            RootAccessResult(
                status = if (confirmed) RootAccessStatus.GRANTED else RootAccessStatus.CONSENT_REQUIRED,
                suExecutable = File("/system/bin/su"),
                effectiveUid = if (confirmed) 0 else null,
            )
        }
        val backend = ChrootBackend(requester, deviceArchitectures = listOf("aarch64"))
        try {
            backend.createLaunchPlan(fixture.request(native = fixture.directory("native"), rootConfirmed = false))
            fail("Chroot must require explicit consent")
        } catch (expected: TerminalBackendException.PermissionRequired) {
            assertFalse(requested)
        }
    }

    @Test
    fun chrootRejectsUnsupportedArchitectureBeforeRootPrompt() {
        val fixture = Fixture()
        var requested = false
        val requester = RootAccessRequester { _, _ ->
            requested = true
            RootAccessResult(RootAccessStatus.GRANTED, File("/system/bin/su"), 0)
        }
        try {
            ChrootBackend(requester, deviceArchitectures = listOf("x86_64")).createLaunchPlan(
                fixture.request(native = fixture.directory("native"), rootConfirmed = true),
            )
            fail("Chroot must reject an incompatible Rootfs architecture")
        } catch (expected: TerminalBackendException.InvalidRootfs) {
            assertFalse(requested)
        }
    }

    @Test
    fun chrootCreatesPrivateNamespaceAndReverseMountCleanupHelper() {
        val fixture = Fixture()
        val su = fixture.executable(File(fixture.root, "system/su"))
        val requester = RootAccessRequester { confirmed, _ ->
            assertTrue(confirmed)
            RootAccessResult(RootAccessStatus.GRANTED, su, 0, "uid=0")
        }
        val plan = ChrootBackend(requester, deviceArchitectures = listOf("aarch64")).createLaunchPlan(
            fixture.request(native = fixture.directory("native"), rootConfirmed = true),
        )
        val helperPath = plan.arguments[1].removePrefix("exec '").removeSuffix("'")
        val helper = File(helperPath)
        val script = helper.readText()
        assertShellSyntax(helper)

        assertEquals(su.canonicalFile, plan.executable.canonicalFile)
        assertTrue(script.contains("unshare"))
        assertTrue(script.contains("--make-rprivate /"))
        assertTrue(script.contains("-t proc -o nosuid,nodev,noexec"))
        assertTrue(script.contains("-t sysfs -o ro,nosuid,nodev,noexec"))
        assertTrue(script.contains("-t tmpfs -o nosuid,nodev,mode=0755,size=32m"))
        assertTrue(script.contains("-t tmpfs -o nosuid,nodev,mode=1777,size=128m"))
        assertTrue(script.contains("-t tmpfs -o nosuid,nodev,mode=1777,size=64m"))
        assertTrue(script.contains("CHROOT_BIN") && script.contains("\"\$ROOTFS\""))
        assertTrue(script.contains("'/bin/sh' '-c'"))
        assertFalse(script.contains("'/bin/bash' '-lc'"))
        assertTrue(script.contains("trap cleanup EXIT"))
        assertTrue(script.contains("terminate_namespace_processes"))
        assertTrue(script.contains("--make-rprivate /"))
        assertTrue(script.contains("umount"))
        plan.cleanupResources()
        assertFalse(helper.exists())
        assertFalse(script.contains("mount --bind /data "))
    }

    private fun assertShellSyntax(scriptFile: File) {
        val process = ProcessBuilder("/bin/sh", "-n", scriptFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue("Generated chroot helper has invalid shell syntax: $output", process.waitFor() == 0)
    }

    private class Fixture {
        val root: File = Files.createTempDirectory("zerostudio-backend-test").toFile()
        val appFiles: File = directory("files")
        val rootfs: File = directory("files/LinuxSystem/ubuntu-noble-arm64")
        val workingDirectory: File = directory("work")

        init {
            directory("files/LinuxSystem/ubuntu-noble-arm64/etc")
            directory("files/LinuxSystem/ubuntu-noble-arm64/bin")
            directory("files/LinuxSystem/ubuntu-noble-arm64/tmp")
            directory("files/LinuxSystem/ubuntu-noble-arm64/dev")
            File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
            executable(File(rootfs, "bin/sh"))
            executable(File(rootfs, "bin/bash"))
        }

        fun directory(relative: String): File =
            File(root, relative).apply { mkdirs() }

        fun elfExecutable(file: File, elfClass: Int): File {
            file.parentFile?.mkdirs()
            file.writeBytes(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), elfClass.toByte()))
            file.setReadable(true, true)
            file.setExecutable(true, true)
            return file
        }

        fun executable(file: File): File {
            file.parentFile?.mkdirs()
            if (!file.exists()) file.writeText("#!/system/bin/sh\n")
            file.setReadable(true, true)
            file.setExecutable(true, true)
            return file
        }

        fun request(
            native: File,
            launcher: File? = null,
            rootConfirmed: Boolean = false,
        ) = RootfsBackendLaunchRequest(
            sessionId = "test-session",
            rootfsId = "ubuntu-noble-arm64",
            rootfsDirectory = rootfs,
            appFilesDirectory = appFiles,
            nativeLibraryDirectory = native,
            workingDirectory = workingDirectory,
            arguments = emptyList(),
            environment = listOf("TERM=xterm-256color", "LANG=C.UTF-8"),
            rows = 24,
            columns = 80,
            architecture = "arm64",
            rootAccessConfirmed = rootConfirmed,
            launcherScript = launcher,
        )
    }
}
