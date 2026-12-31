package com.zerostudio.idea.terminal.runtime.backend.uproot

import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.RuntimeGuestEnvironmentMount
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UprootBackendTest {
    @Test
    fun registersAsUnprivilegedInteractiveBackend() {
        val backend = UprootBackend(hostMounts = { emptyList() })
        assertEquals(TerminalBackendId.UPROOT, backend.id)
        assertFalse(backend.capabilities.requiresRoot)
        assertTrue(backend.capabilities.supportsInteractiveSessions)
        assertTrue(backend.capabilities.supportsRootfsMounts)
    }

    @Test
    fun createsDirectStaticElfLaunchPlanAndCleansTemporaryResources() {
        val fixture = Fixture()
        val backend = UprootBackend(hostMounts = { emptyList() })
        val plan = backend.createLaunchPlan(fixture.request(arguments = listOf("--fake-cpus=4", "--cpu-pin=0-3")))

        assertEquals(TerminalBackendId.UPROOT, plan.backendId)
        assertEquals(fixture.native.resolve("libuproot.so").canonicalFile, plan.executable.canonicalFile)
        assertTrue(plan.arguments.containsAll(listOf("--rootfs", fixture.rootfs.canonicalPath)))
        assertTrue(plan.arguments.contains("--workdir"))
        assertTrue(plan.arguments.contains("--root-id"))
        assertTrue(plan.arguments.contains("--kill-on-exit"))
        assertTrue(plan.arguments.contains("--fake-cpus=4"))
        assertTrue(plan.arguments.contains("--cpu-pin=0-3"))
        assertEquals("--", plan.arguments[plan.arguments.indexOf("--")])
        assertEquals(listOf("/bin/sh", "-l"), plan.arguments.drop(plan.arguments.indexOf("--") + 1))
        val temp = File(fixture.appFiles, "runtime/tmp/uproot/test-session")
        assertTrue(temp.isDirectory)
        plan.cleanupResources()
        assertFalse(temp.exists())
    }

    @Test
    fun preservesEveryDocumentedUprootOptionFamily() {
        val options = listOf(
            "-0lLHn", "-p", "80:8080", "-v", "2", "-k", "6.1.0", "-i", "1000:1000",
            "-e", "FOO=bar", "-b", "/storage/emulated/0:/mnt/shared:ro", "-m", "/data:/host-data",
            "--root-id", "--change-id=1000:1000", "--kernel-release=6.1.0", "--bind=/storage:/mnt/storage:ro", "--mount=/data:/host-data",
            "--hostname=zerostudio", "--env=LANG=C.UTF-8", "--keep-env",
            "--link2symlink", "--no-link2symlink", "--sysvipc", "--no-sysvipc",
            "--kill-on-exit", "--ashmem-memfd", "--port=8080:80", "--port-offset=10000",
            "--netcoop", "--no-host-abstract", "--pid1", "--upper=/data/upper",
            "--lower=/data/lower:/data/base", "--ephemeral", "--diff", "--export-diff=-",
            "--anti-lmkd", "--oom-adj=500", "--fake-ram=2G", "--hard-ram=1G",
            "--fake-cpus=4", "--cpu-pin=0-3", "--max-procs=64", "--bg", "--low-prio",
            "--gpu=auto", "--gpu-sock=/data/local/tmp/uproot.sock",
            "--gpu-lib=/data/local/tmp/libEGL_uproot.so.0",
            "--gpu-vk-icd=/data/local/tmp/libvulkan_uproot.so",
            "--no-recvmsg-trap", "--no-fast-svc", "--host-abstract", "--shm-helper", "--verbose=2",
            "-V", "-h", "--version", "--about", "--help", "--usage",
            "-0b/storage:/storage", "-0eFOO=bar", "-0k6.1.0", "-0i1000:1000",
            "-0p8080:80", "-0v2",
        )
        val normalized = UprootArguments.validate(options)
        assertTrue(normalized.contains("--port=80:8080"))
        assertTrue(normalized.contains("--verbose=2"))
        assertTrue(normalized.contains("--bind=/storage:/storage"))
        assertTrue(normalized.contains("--env=FOO=bar"))
        assertTrue(normalized.contains("--kernel-release=6.1.0"))
        assertTrue(normalized.contains("--change-id=1000:1000"))
        assertTrue(normalized.contains("--port=8080:80"))
        assertTrue(normalized.contains("--bind=/storage:/mnt/storage:ro"))
        assertTrue(normalized.contains("--mount=/data:/host-data"))
        assertFalse(normalized.contains("-p"))
    }

    @Test
    fun rejectsRuntimeOwnedRootfsAndWorkdirOverrides() {
        listOf("--rootfs=/tmp/other", "--workdir=/tmp", "--cwd=/tmp", "--pwd=/tmp", "-r/tmp", "-w/tmp").forEach {
            try {
                UprootArguments.validate(listOf(it))
                fail("Runtime-owned option should be rejected: $it")
            } catch (expected: TerminalBackendException.InvalidArguments) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
        }
    }

    @Test
    fun bindsGlibcGpuMediaCodecAndVaapiLibrariesIntoGuest() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc")
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=auto")),
        )

        assertTrue(plan.arguments.contains("--gpu=auto"))
        assertTrue(plan.arguments.contains(
            fixture.native.resolve("libuproot_mediacodec.so").canonicalPath +
                ":/usr/lib/libuproot_mediacodec.so:ro",
        ))
        assertTrue(plan.arguments.contains(
            fixture.native.resolve("uproot_drv_video.so").canonicalPath +
                ":/usr/lib/.uproot/uproot_drv_video.so:ro",
        ))
        plan.cleanupResources()
    }

    @Test
    fun selectsMuslGpuArtifactsForMuslRootfs() {
        val fixture = Fixture()
        File(fixture.rootfs, "lib/ld-musl-aarch64.so.1").apply {
            parentFile?.mkdirs()
            writeText("musl")
        }
        fixture.createGpuAssets("musl")
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=gles")),
        )
        assertTrue(plan.arguments.contains(
            fixture.native.resolve("libuproot_mediacodec_musl.so").canonicalPath +
                ":/usr/lib/libuproot_mediacodec.so:ro",
        ))
        assertTrue(plan.arguments.contains(
            fixture.native.resolve("uproot_drv_video_musl.so").canonicalPath +
                ":/usr/lib/.uproot/uproot_drv_video.so:ro",
        ))
        plan.cleanupResources()
    }

    @Test
    fun selectsBionicGpuArtifactsWithoutOvermountingGuestSystem() {
        val fixture = Fixture()
        File(fixture.rootfs, "system/bin/linker64").apply {
            parentFile?.mkdirs()
            writeText("linker")
        }
        fixture.createGpuAssets("bionic")
        val hostSystem = File(fixture.root, "host-system").apply { mkdirs() }
        val hostStorage = File(fixture.root, "host-storage").apply { mkdirs() }
        val plan = UprootBackend(
            hostMounts = {
                listOf(
                    RuntimeGuestEnvironmentMount(hostSystem, "/system"),
                    RuntimeGuestEnvironmentMount(hostStorage, "/storage"),
                )
            },
        ).createLaunchPlan(fixture.request(arguments = listOf("--gpu=auto")))
        assertTrue(plan.arguments.contains(
            fixture.native.resolve("libuproot_mediacodec_bionic.so").canonicalPath +
                ":/system/lib64/libuproot_mediacodec.so:ro",
        ))
        assertFalse(plan.arguments.any { it.startsWith(hostSystem.canonicalPath + ":") })
        assertTrue(plan.arguments.any { it.startsWith(hostStorage.canonicalPath + ":/storage") })
        plan.cleanupResources()
    }

    @Test
    fun resolvesRelativeCustomGpuPathsAgainstTheSessionWorkingDirectory() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc")
        File(fixture.appFiles, "external-gpu.sock").writeText("socket placeholder")
        File(fixture.appFiles, "custom-egl.so").writeText("egl")
        File(fixture.appFiles, "custom-vulkan.so").writeText("vulkan")
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(
                arguments = listOf(
                    "--gpu=auto",
                    "--gpu-sock", "external-gpu.sock",
                    "--gpu-lib", "custom-egl.so",
                    "--gpu-vk-icd", "custom-vulkan.so",
                ),
            ),
        )
        assertTrue(plan.arguments.contains("--gpu-sock=" + File(fixture.appFiles, "external-gpu.sock").canonicalPath))
        assertTrue(plan.arguments.contains("--gpu-lib=" + File(fixture.appFiles, "custom-egl.so").canonicalPath))
        assertTrue(plan.arguments.contains("--gpu-vk-icd=" + File(fixture.appFiles, "custom-vulkan.so").canonicalPath))
        plan.cleanupResources()
    }

    @Test
    fun gpuSocketAloneActivatesAutomaticGpuAndGuestLibraries() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc")
        File(fixture.appFiles, "external-gpu.sock").writeText("socket placeholder")
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu-sock", "external-gpu.sock")),
        )
        assertTrue(plan.arguments.any { it == "--gpu-sock" })
        assertTrue(plan.arguments.any { it == File(fixture.appFiles, "external-gpu.sock").canonicalPath })
        assertTrue(plan.arguments.any { it.contains(":/usr/lib/libuproot_mediacodec.so:ro") })
        plan.cleanupResources()
    }

    @Test
    fun gpuSocketActivationFollowsUpstreamOptionOrder() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc")
        File(fixture.appFiles, "external-gpu.sock").writeText("socket placeholder")
        val disabledPlan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu-sock=external-gpu.sock", "--gpu=off")),
        )
        assertFalse(disabledPlan.arguments.any { it.contains("libuproot_mediacodec.so") })
        disabledPlan.cleanupResources()

        val enabledPlan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=off", "--gpu-sock=external-gpu.sock")),
        )
        assertTrue(enabledPlan.arguments.any { it.contains("libuproot_mediacodec.so") })
        enabledPlan.cleanupResources()
    }

    @Test
    fun gpuNoneAliasDoesNotRequireGpuArtifacts() {
        val fixture = Fixture()
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=none")),
        )
        assertTrue(plan.arguments.contains("--gpu=none"))
        plan.cleanupResources()
    }

    @Test
    fun vdrmAliasDoesNotRequireGuestEglIcd() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc", includeEgl = false)
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=vdrm")),
        )
        assertTrue(plan.arguments.contains("--gpu=vdrm"))
        plan.cleanupResources()
    }

    @Test
    fun drmGpuModeDoesNotRequireGuestEglIcd() {
        val fixture = Fixture()
        fixture.createGpuAssets("glibc", includeEgl = false)
        val plan = UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
            fixture.request(arguments = listOf("--gpu=drm")),
        )
        assertTrue(plan.arguments.contains("--gpu=drm"))
        plan.cleanupResources()
    }

    @Test
    fun acceptsRuntimeOwnedPathsOnlyWhenTheyMatchTheSelectedSession() {
        val fixture = Fixture()
        val selectedWorkdir = "/"
        val accepted = UprootArguments.validate(
            listOf("--rootfs", fixture.rootfs.canonicalPath, "-w", selectedWorkdir, "-0"),
            fixture.rootfs,
            selectedWorkdir,
        )
        assertEquals(listOf("-0"), accepted)

        try {
            UprootArguments.validate(
                listOf("--rootfs=/tmp/other"),
                fixture.rootfs,
                selectedWorkdir,
            )
            fail("A different Rootfs must not replace the selected Rootfs")
        } catch (expected: TerminalBackendException.InvalidArguments) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
    }

    @Test
    fun rejectsEnvironmentCountBeyondNativeCapacity() {
        val fixture = Fixture()
        val environment = List(65) { "UPROOT_TEST_$it=value" }
        val failure = runCatching {
            UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
                fixture.request(environment = environment),
            )
        }.exceptionOrNull()
        assertTrue(failure is TerminalBackendException.InvalidArguments)
    }

    @Test
    fun rejectsBindMountCountBeyondNativeCapacity() {
        val fixture = Fixture()
        val arguments = (0..64).map { "--bind=/host/$it:/guest/$it" }
        val failure = runCatching {
            UprootBackend(hostMounts = { emptyList() }).createLaunchPlan(
                fixture.request(arguments = arguments),
            )
        }.exceptionOrNull()
        assertTrue(failure is TerminalBackendException.InvalidArguments)
    }

    @Test
    fun rejectsUnknownOptionsAndOptionDelimiterInjection() {
        listOf(listOf("--not-a-real-option"), listOf("--"), listOf("guest-command")).forEach { options ->
            try {
                UprootArguments.validate(options)
                fail("Invalid options should be rejected: $options")
            } catch (expected: TerminalBackendException.InvalidArguments) {
                assertTrue(expected.message.orEmpty().isNotBlank())
            }
        }
    }

    private class Fixture {
        val root = Files.createTempDirectory("zerostudio-uproot-test").toFile()
        val appFiles = File(root, "files").apply { mkdirs() }
        val rootfs = File(appFiles, "LinuxSystem/ubuntu-arm64").apply { mkdirs() }
        val native = File(root, "native").apply { mkdirs() }

        init {
            File(rootfs, "bin").mkdirs()
            File(rootfs, "bin/sh").writeText("#!/bin/sh\n")
            File(rootfs, "bin/sh").setExecutable(true)
            File(native, "libuproot.so").writeBytes(
                byteArrayOf(
                    0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(),
                    2, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 183.toByte(), 0,
                ),
            )
            File(native, "libuproot.so").setExecutable(true)
        }

        private fun executable(file: File) {
            file.writeText("#!/system/bin/sh\n")
            check(file.setExecutable(true, false))
        }

        fun createGpuAssets(libc: String, includeEgl: Boolean = true) {
            executable(File(native, "libuproot-gpud.so"))
            val suffix = when (libc) {
                "musl" -> "_musl"
                "bionic" -> "_bionic"
                else -> ""
            }
            if (includeEgl) File(native, "libEGL_uproot" + suffix + ".so").writeText("egl")
            File(native, "libvulkan_uproot" + suffix + ".so").writeText("vulkan")
            File(native, "libuproot_mediacodec" + suffix + ".so").writeText("mediacodec")
            File(native, "uproot_drv_video" + suffix + ".so").writeText("vaapi")
        }

        fun request(
            arguments: List<String> = emptyList(),
            environment: List<String> = listOf("TERM=xterm-256color", "LANG=C.UTF-8"),
        ) = RootfsBackendLaunchRequest(
            sessionId = "test-session",
            rootfsId = "ubuntu-arm64",
            rootfsDirectory = rootfs,
            appFilesDirectory = appFiles,
            nativeLibraryDirectory = native,
            workingDirectory = appFiles,
            guestWorkingDirectory = "/",
            arguments = arguments,
            environment = environment,
            rows = 24,
            columns = 80,
            architecture = "arm64",
        )
    }
}
