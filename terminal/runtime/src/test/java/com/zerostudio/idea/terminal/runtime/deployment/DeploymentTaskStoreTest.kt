package com.zerostudio.idea.terminal.runtime.deployment

import android.content.Context
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DeploymentTaskStoreTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @Test
    fun persistedRequestCanBeRestoredAfterStoreRecreation() {
        val store = DeploymentTaskStore(context)
        store.clearRequest()
        val request = DeploymentRequest(
            taskId = "deployment-recovery-test",
            rootfsId = "ubuntu-noble",
            distribution = "Ubuntu",
            release = "noble",
            architecture = "arm64",
            archiveUrl = "https://example.invalid/rootfs.tar.xz",
            expectedSha256 = "a".repeat(64),
            checksumUrl = "https://example.invalid/SHA256SUMS",
            installationDirectory = File(context.filesDir, "LinuxSystem/ubuntu-noble"),
            backendId = "proot",
            rootAccessConfirmed = false,
        )

        store.writeRequest(request)
        val restored = DeploymentTaskStore(context).readRequest()

        assertEquals(request, restored)
        store.clearRequest()
    }

    @Test
    fun clearingRequestRemovesOnlyReplayInput() {
        val store = DeploymentTaskStore(context)
        store.clearRequest()
        val snapshot = DeploymentSnapshot(
            taskId = "deployment-state-test",
            revision = store.read().revision + 1L,
            phase = DeploymentPhase.PREPARING,
            message = "Preparing",
        )
        store.write(snapshot)
        val request = DeploymentRequest(
            taskId = "deployment-state-test",
            rootfsId = "debian-bookworm",
            distribution = "Debian",
            release = "bookworm",
            architecture = "arm64",
            archiveUrl = "https://example.invalid/rootfs.tar.xz",
            expectedSha256 = null,
            installationDirectory = File(context.filesDir, "LinuxSystem/debian-bookworm"),
            backendId = "proot",
        )

        store.writeRequest(request)
        store.clearRequest()

        assertNull(store.readRequest())
        assertEquals(snapshot.taskId, store.read().taskId)
        assertFalse(store.read().isTerminal)
    }
}
