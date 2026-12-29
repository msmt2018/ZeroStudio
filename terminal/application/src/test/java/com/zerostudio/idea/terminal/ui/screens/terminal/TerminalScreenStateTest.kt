package com.zerostudio.idea.terminal.ui.screens.terminal

import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalScreenStateTest {
    @Test
    fun selectedRootfsIsResolvedByStableRootfsId() {
        val rootfs = installedRootfs(rootfsId = "ubuntu-noble", backendId = "proot")
        val state = TerminalScreenState(
            rootfsItems = listOf(rootfs),
            selectedRootfsId = "ubuntu-noble",
            loading = false,
        )

        assertTrue(state.selectedRootfs === rootfs)
        assertFalse(state.requiresRootConsent)
    }

    @Test
    fun chrootRequiresExplicitRootConsent() {
        val rootfs = installedRootfs(rootfsId = "debian-bookworm", backendId = "chroot")
        val state = TerminalScreenState(
            rootfsItems = listOf(rootfs),
            selectedRootfsId = rootfs.rootfsId,
            loading = false,
        )

        assertTrue(state.requiresRootConsent)
    }

    @Test
    fun missingRootfsDoesNotRequestRootConsent() {
        val state = TerminalScreenState(
            rootfsItems = emptyList(),
            selectedRootfsId = null,
            loading = false,
        )

        assertNull(state.selectedRootfs)
        assertFalse(state.requiresRootConsent)
        assertNull(state.selectedSession)
    }

    private fun installedRootfs(
        rootfsId: String,
        backendId: String,
    ) = InstalledRootfs(
        rootfsId = rootfsId,
        distribution = "Test Linux",
        release = "stable",
        architecture = "arm64",
        absolutePath = "/data/local/tmp/$rootfsId",
        backendId = backendId,
        status = RootfsInstallStatus.INSTALLED,
        verified = true,
        installedAtEpochMillis = 1L,
    )
}
