package com.zerostudio.idea.terminal.runtime

import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zerostudio.idea.terminal.runtime.backend.api.NoOpGuestMountProvider
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessRequester
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessResult
import com.zerostudio.idea.terminal.runtime.backend.chroot.RootAccessStatus
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsEnvironmentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsLeaseManager
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsRegistry
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test for :terminal:runtime execution backends.
 * Verifies:
 * 1. Bundled :terminal:proot binaries (libproot.so, libloader.so, optional libloader32.so).
 * 2. Real PRoot launch, env isolation, guest command execution, temp cleanup and lease release.
 * 3. Same-Rootfs switch to PRORoot (directly from nativeLibraryDir when packaged).
 * 4. Chroot orphan namespace marker detection without invoking su on unrooted devices.
 */
@RunWith(AndroidJUnit4::class)
class BackendLifecycleInstrumentationTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun bundledProotIsExtractedAndExecutableThroughAndroidLinker() {
        val applicationInfo = context.applicationInfo
        val nativeDir = File(applicationInfo.nativeLibraryDir)
        val proot = File(nativeDir, "libproot.so")
        val loader = File(nativeDir, "libloader.so")
        val diagnostic = "package=${context.packageName}, " +
            "primaryCpuAbi=${applicationInfo.primaryCpuAbi}, " +
            "nativeLibraryDir=${nativeDir.absolutePath}, " +
            "nativeEntries=${nativeDir.list()?.sorted()?.joinToString() ?: "<unreadable>"}, " +
            "sourceDir=${applicationInfo.sourceDir}"

        assertTrue("Bundled libproot.so was not extracted: $diagnostic", proot.isFile)
        assertTrue("Bundled libproot.so is not readable: $diagnostic", proot.canRead())
        assertTrue("Bundled libproot.so is not executable: $diagnostic", proot.canExecute())
        assertTrue("Bundled libloader.so was not extracted: $diagnostic", loader.isFile)
        assertTrue("Bundled libloader.so is not executable: $diagnostic", loader.canExecute())

        val header = ByteArray(20)
        proot.inputStream().use { input ->
            assertEquals("Incomplete PRoot ELF header: $diagnostic", header.size, input.read(header))
        }
        assertEquals("Invalid PRoot ELF magic: $diagnostic", 0x7f, header[0].toInt() and 0xff)
        assertEquals("Invalid PRoot ELF signature: $diagnostic", 'E'.code, header[1].toInt())
        assertEquals("Invalid PRoot ELF signature: $diagnostic", 'L'.code, header[2].toInt())
        assertEquals("Invalid PRoot ELF signature: $diagnostic", 'F'.code, header[3].toInt())

        val expectedMachine = when (applicationInfo.primaryCpuAbi ?: Build.SUPPORTED_ABIS.firstOrNull()) {
            "arm64-v8a" -> 183
            "armeabi-v7a" -> 40
            "x86_64" -> 62
            "x86" -> 3
            else -> -1
        }
        if (expectedMachine >= 0) {
            val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
            assertEquals("PRoot ELF architecture does not match installed ABI: $diagnostic", expectedMachine, machine)
        }

        val linker = if (Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()) {
            File("/system/bin/linker64")
        } else {
            File("/system/bin/linker")
        }
        assertTrue("Android system linker is unavailable: $diagnostic", linker.canExecute())
        val process = ProcessBuilder(linker.absolutePath, proot.absolutePath, "--version")
            .redirectErrorStream(true)
            .start()
        try {
            assertTrue("PRoot did not respond to --version: $diagnostic", process.waitFor(10, TimeUnit.SECONDS))
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals("PRoot failed when invoked by Android linker: $output; $diagnostic", 0, process.exitValue())
            assertTrue("PRoot --version returned no output: $diagnostic", output.isNotBlank())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Test
    fun prootAndProrootRunSameRootfsAndReleaseLeasesCleanly() {
        val installed = RootfsRegistry(context).listInstalled().firstOrNull()
        assumeTrue("No installed Rootfs registered; install one before running this device test", installed != null)
        val rootfs = requireNotNull(installed)
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val linuxDir = File(context.filesDir, "LinuxSystem")
        val leases = RootfsLeaseManager(linuxDir)

        // 1. PRoot run
        assumeTrue("libproot.so missing in $nativeDir", File(nativeDir, "libproot.so").isFile)
        assumeTrue("libloader.so missing in $nativeDir", File(nativeDir, "libloader.so").canExecute())
        val prootOutput = runWithBackend(
            rootfs = rootfs,
            leases = leases,
            sessionId = "e2e-proot",
            backend = ProotBackend(mountProvider = NoOpGuestMountProvider),
            marker = "proot-marker",
        )
        assertEquals("proot-marker", prootOutput["ZS_MARKER"])
        assertEquals("/root", prootOutput["HOME"])
        assertEquals("/tmp", prootOutput["TMPDIR"])
        assertFalse("Host LD_LIBRARY_PATH leaked into PRoot guest", prootOutput.containsKey("LD_LIBRARY_PATH"))
        assertFalse("Android /system/bin leaked into guest PATH", prootOutput["PATH"].orEmpty().split(':').contains("/system/bin"))

        // Verify exclusive lock succeeds immediately after PRoot session cleanup.
        leases.acquireExclusive(rootfs.rootfsId).close()

        // 2. Switch same Rootfs to PRORoot (if arm64 & packaged)
        val hasProroot = Build.VERSION.SDK_INT >= 26 &&
            Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
            (File(nativeDir, "libproroot.so").canExecute() ||
                File(context.filesDir, "runtime/proroot/v1.2.8/libproroot.so").canExecute())
        if (hasProroot) {
            val prorootOutput = runWithBackend(
                rootfs = rootfs,
                leases = leases,
                sessionId = "e2e-proroot",
                backend = ProrootBackend(mountProvider = NoOpGuestMountProvider),
                marker = "proroot-marker",
            )
            assertEquals("proroot-marker", prorootOutput["ZS_MARKER"])
            assertEquals("/root", prorootOutput["HOME"])
            assertFalse("Host LD_LIBRARY_PATH leaked into PRORoot guest", prorootOutput.containsKey("LD_LIBRARY_PATH"))
            leases.acquireExclusive(rootfs.rootfsId).close()
        }
    }

    @Test
    fun chrootOrphanMarkerBlocksUnsafeChangesUntilRecovered() {
        val markerDir = File(context.filesDir, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS).apply { mkdirs() }
        val marker = File(markerDir, "e2e-orphan-test.mntns")
        try {
            marker.writeText("mnt:[4026539999]\n", Charsets.UTF_8)
            val backend = ChrootBackend(
                rootAccessCoordinator = RootAccessRequester { _, _ -> RootAccessResult(RootAccessStatus.DENIED) },
            )
            assertTrue("ChrootBackend must detect stale .mntns markers", backend.hasOrphanedNamespaces(context.filesDir))
        } finally {
            marker.delete()
        }
    }

    private fun runWithBackend(
        rootfs: InstalledRootfs,
        leases: RootfsLeaseManager,
        sessionId: String,
        backend: com.zerostudio.idea.terminal.runtime.backend.api.RootfsExecutionBackend,
        marker: String,
    ): Map<String, String> {
        val lease = leases.acquireShared(rootfs.rootfsId)
        val env = linkedMapOf(
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
            "TERMIX_ROOTFS_ROOT" to "1",
            "TERMIX_ROOTFS_HOME" to "/root",
            "ZS_MARKER" to marker,
        )
        val prefix = context.filesDir.parentFile!!
        val envSnapshot = File(prefix, "dev-environment/env.d/sessions/$sessionId.sh")
        RootfsEnvironmentSnapshot.writeAtomic(envSnapshot, env)

        val plan = backend.createLaunchPlan(
            RootfsBackendLaunchRequest(
                sessionId = sessionId,
                rootfsId = rootfs.rootfsId,
                rootfsDirectory = File(rootfs.absolutePath),
                appFilesDirectory = context.filesDir,
                nativeLibraryDirectory = File(context.applicationInfo.nativeLibraryDir),
                workingDirectory = context.filesDir,
                guestWorkingDirectory = "/",
                arguments = emptyList(),
                environment = env.map { (k, v) -> "$k=$v" },
                rows = 24,
                columns = 80,
                architecture = rootfs.architecture,
                guestCommand = listOf("/bin/sh", "-c", "printf 'ZS_MARKER=%s\\n' \"$marker\"; exec /usr/bin/env"),
            ),
        )
        val process = ProcessBuilder(buildList { add(plan.executable.absolutePath); addAll(plan.arguments) })
            .directory(plan.workingDirectory)
            .redirectErrorStream(true)
            .apply {
                environment().clear()
                plan.environment.forEach { entry ->
                    val sep = entry.indexOf('=')
                    if (sep > 0) environment()[entry.substring(0, sep)] = entry.substring(sep + 1)
                }
            }
            .start()
        try {
            assertTrue("${backend.id} timed out", process.waitFor(45, TimeUnit.SECONDS))
            val text = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals("${backend.id} failed (exit ${process.exitValue()}):\n$text", 0, process.exitValue())
            return text.lineSequence().mapNotNull { line ->
                val sep = line.indexOf('=')
                if (sep <= 0) null else line.substring(0, sep) to line.substring(sep + 1)
            }.toMap()
        } finally {
            if (process.isAlive) process.destroyForcibly()
            plan.cleanupResources()
            envSnapshot.delete()
            lease.close()
        }
    }
}