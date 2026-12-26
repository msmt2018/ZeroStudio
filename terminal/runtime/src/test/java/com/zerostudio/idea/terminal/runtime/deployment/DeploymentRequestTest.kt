package com.zerostudio.idea.terminal.runtime.deployment

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeploymentRequestTest {
    @Test
    fun acceptsHttpsArchiveAndValidDigest() {
        val request = DeploymentRequest(
            taskId = "task-1",
            rootfsId = "ubuntu-noble-arm64",
            distribution = "ubuntu",
            release = "noble",
            architecture = "arm64",
            archiveUrl = "https://example.invalid/rootfs.tar.zst",
            expectedSha256 = "a".repeat(64),
            archiveFile = File("/data/user/0/example/files/rootfs.tar.zst"),
            installationDirectory = File("/data/user/0/example/files/LinuxSystem/ubuntu"),
            backendId = "proot",
        )

        assertEquals("ubuntu-noble-arm64", request.rootfsId)
    }

    @Test
    fun rejectsInsecureRemoteArchiveUrl() {
        assertThrows(IllegalArgumentException::class.java) {
            DeploymentRequest(
                taskId = "task-1",
                rootfsId = "ubuntu-noble-arm64",
                distribution = "ubuntu",
                release = "noble",
                architecture = "arm64",
                archiveUrl = "http://example.invalid/rootfs.tar.zst",
                expectedSha256 = null,
                archiveFile = File("/tmp/rootfs.tar.zst"),
                installationDirectory = File("/tmp/rootfs"),
                backendId = "proot",
            )
        }
    }

    @Test
    fun rejectsMalformedSha256() {
        assertThrows(IllegalArgumentException::class.java) {
            DeploymentRequest(
                taskId = "task-1",
                rootfsId = "ubuntu-noble-arm64",
                distribution = "ubuntu",
                release = "noble",
                architecture = "arm64",
                archiveUrl = "https://example.invalid/rootfs.tar.zst",
                expectedSha256 = "not-a-sha256",
                archiveFile = File("/tmp/rootfs.tar.zst"),
                installationDirectory = File("/tmp/rootfs"),
                backendId = "proot",
            )
        }
    }
}
