package com.zerostudio.idea.terminal.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalUiStateTest {
    @Test
    fun initialStateHasNoSelectedSessionOrActiveDeployment() {
        val state = TerminalUiState()

        assertNull(state.selectedSession)
        assertFalse(state.activeDeployment)
        assertTrueDefaults(state)
    }

    private fun assertTrueDefaults(state: TerminalUiState) {
        assertEquals(true, state.isLoading)
        assertEquals(emptyList<String>(), state.sessions.map { it.id })
        assertEquals("proot", state.selectedBackendId)
        assertEquals(null, state.selectedRootfsId)
        assertEquals(null, state.selectedInstallRootfsId)
    }
}
