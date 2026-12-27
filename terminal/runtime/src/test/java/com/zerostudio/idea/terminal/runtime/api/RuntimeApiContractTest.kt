package com.zerostudio.idea.terminal.runtime.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeApiContractTest {
    @Test
    fun rootfsAndSessionIdentifiersRejectUnsafeValues() {
        assertThrows(IllegalArgumentException::class.java) { RootfsId("../root") }
        assertThrows(IllegalArgumentException::class.java) { RuntimeSessionId("session/one") }
        assertThrows(IllegalArgumentException::class.java) { RuntimeCommandId("") }
        assertEquals("ubuntu-noble-arm64", RootfsId("ubuntu-noble-arm64").value)
    }

    @Test
    fun commandRequestRequiresGuestAbsoluteWorkingDirectoryAndValidEnvironment() {
        val rootfsId = RootfsId("ubuntu-noble-arm64")
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeCommandRequest(rootfsId, "apt", workingDirectory = "relative")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeCommandRequest(rootfsId, "apt", environment = mapOf("BAD-NAME" to "value"))
        }
        val request = RuntimeCommandRequest(
            rootfsId = rootfsId,
            executable = "/usr/bin/apt",
            arguments = listOf("update"),
            workingDirectory = "/root",
            environment = mapOf("LANG" to "C.UTF-8"),
            timeoutMillis = 30_000L,
            outputQuotaBytes = 1024L,
        )
        assertEquals("/root", request.workingDirectory)
        assertEquals(30_000L, request.timeoutMillis)
    }

    @Test
    fun resourcePolicyRejectsUnboundedOrInvalidLimits() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeResourcePolicy(maxConcurrentProcesses = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeResourcePolicy(maxOutputBytes = 0L)
        }
        assertTrue(RuntimeResourcePolicy().killProcessTreeOnCancellation)
    }

    @Test
    fun onboardingSessionCannotBePersistent() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeSessionRequest(
                rootfsId = RootfsId("ubuntu-noble-arm64"),
                purpose = RuntimeSessionPurpose.ONBOARDING,
                lifecycle = RuntimeLifecyclePolicy.Persistent,
                clientId = RuntimeClientId("onboarding-ui"),
            )
        }
    }

    @Test
    fun deploymentRequiresHttpsAndValidChecksum() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeDeploymentRequest(
                rootfsId = RootfsId("ubuntu-noble-arm64"),
                distribution = "ubuntu",
                release = "noble",
                architecture = "arm64",
                archiveUrl = "http://example.invalid/rootfs.tar.xz",
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeDeploymentRequest(
                rootfsId = RootfsId("ubuntu-noble-arm64"),
                distribution = "ubuntu",
                release = "noble",
                architecture = "arm64",
                archiveUrl = "https://example.invalid/rootfs.tar.xz",
                expectedSha256 = "not-a-checksum",
            )
        }
    }
}
