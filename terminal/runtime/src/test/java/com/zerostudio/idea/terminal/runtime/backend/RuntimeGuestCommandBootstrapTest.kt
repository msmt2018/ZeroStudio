package com.zerostudio.idea.terminal.runtime.backend

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeGuestCommandBootstrapTest {
    @Test
    fun oneShotCommandRunsBeforeInteractiveShellAndPreservesFailureStatus() {
        val script = RuntimeGuestCommandBootstrap.script

        assertTrue(script.contains("TERMIX_ROOTFS_COMMAND"))
        assertTrue(script.contains("/bin/bash -lc"))
        assertTrue(script.indexOf("Onboarding command completed") < script.indexOf("unset TERMIX_ROOTFS_COMMAND"))
        assertTrue(script.contains("_zs_status=\u0024?"))
        assertTrue(script.contains("exit \"\u0024_zs_status\""))
    }

    @Test
    fun emptyCommandDoesNotRunAnOnboardingScript() {
        val script = RuntimeGuestCommandBootstrap.script
        assertTrue(script.startsWith("if [ -n"))
        assertFalse(script.contains("exec /bin/bash"))
    }
}
