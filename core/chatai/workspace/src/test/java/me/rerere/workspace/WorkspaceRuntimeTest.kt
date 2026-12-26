package me.rerere.workspace

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceRuntimeTest {
    @Test
    fun workspaceCanUseTheExistingTerminalRootfsCatalogDirectory() {
        val base = Files.createTempDirectory("workspace-deployment").toFile()
        val linuxSystem = File(base, "LinuxSystem")
        val deploymentWorkspaces = File(linuxSystem, ".deployment-workspaces")
        val manager = WorkspaceManager(
            baseDir = deploymentWorkspaces,
            linuxRootProvider = { rootfsId, _ -> File(linuxSystem, rootfsId) },
        )

        val rootfsId = "ubuntu-noble-arm64"
        manager.ensureWorkspace(rootfsId)

        assertEquals(
            File(linuxSystem, rootfsId).canonicalFile,
            manager.linuxDir(rootfsId).canonicalFile,
        )
        assertEquals(
            File(deploymentWorkspaces, "$rootfsId/files").canonicalFile,
            manager.filesDir(rootfsId).canonicalFile,
        )
        assertEquals(
            File(deploymentWorkspaces, "$rootfsId/tmp").canonicalFile,
            manager.tempDir(rootfsId).canonicalFile,
        )
    }

    @Test
    fun defaultWorkspaceKeepsTheNestedLinuxDirectory() {
        val base = Files.createTempDirectory("workspace-default").toFile()
        val manager = WorkspaceManager(baseDir = base)

        assertEquals(
            File(base, "ubuntu-noble-arm64/linux").canonicalFile,
            manager.linuxDir("ubuntu-noble-arm64").canonicalFile,
        )
    }

    @Test
    fun chrootLaunchContainsSharedMountsEnvironmentAndCleanup() {
        val temp = Files.createTempDirectory("workspace-runtime").toFile()
        try {
            val su = File(temp, "su").apply { writeText("#!/system/bin/sh\n"); setExecutable(true) }
            val rootfs = File(temp, "rootfs").apply { mkdirs() }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("mock"); setExecutable(true) }
            val workspace = File(temp, "workspace").apply { mkdirs() }
            val skills = File(temp, "skills").apply { mkdirs() }
            val plan = ChrootLaunchCommandBuilder().build(
                suBinary = su,
                rootfs = rootfs,
                hostWorkingDirectory = workspace,
                mounts = emptyList(),
                config = WorkspaceRuntimeConfig(
                    backend = WorkspaceRuntimeBackend.CHROOT,
                    workingDirectory = "/workspace",
                    mounts = listOf(
                        WorkspaceRuntimeMount(workspace, "/workspace"),
                        WorkspaceRuntimeMount(skills, "/skills"),
                    ),
                    environment = mapOf("ANDROID_HOME" to "/opt/android-sdk"),
                ),
            )
            val script = plan.arguments.last()
            assertEquals(su, plan.executable)
            assertTrue(script.contains("trap cleanup EXIT HUP INT TERM"))
            assertTrue(script.contains("mount -o bind"))
            assertTrue(script.contains("/workspace"))
            assertTrue(script.contains("/skills"))
            assertTrue(script.contains("ANDROID_HOME=/opt/android-sdk"))
            assertTrue(script.contains("chroot"))
            assertTrue(script.contains("umount"))
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun runtimeConfigRejectsPathTraversal() {
        WorkspaceRuntimeConfig(workingDirectory = "/workspace/../etc")
    }

    @Test(expected = IllegalArgumentException::class)
    fun runtimeConfigRejectsInvalidEnvironmentNames() {
        WorkspaceRuntimeConfig(environment = mapOf("BAD-NAME" to "value"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun mountRejectsGuestPathTraversal() {
        WorkspaceRuntimeMount(File("/tmp"), "/workspace/../../etc")
    }
}
