package com.zerostudio.idea.terminal.ui.screens.terminal

import com.zerostudio.idea.terminal.model.WorkingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSessionEnvironmentFactoryTest {
    @Test
    fun rootModeIsScopedToTheSelectedDistribution() {
        assertTrue(
            TerminalSessionEnvironmentFactory.isRootModeFor(
                "ubuntu",
                WorkingMode.UBUNTU_ROOT,
            ),
        )
        assertFalse(
            TerminalSessionEnvironmentFactory.isRootModeFor(
                "ubuntu",
                WorkingMode.DEBIAN_ROOT,
            ),
        )
        assertTrue(
            TerminalSessionEnvironmentFactory.isRootModeFor(
                "debian",
                WorkingMode.DEBIAN_ROOT,
            ),
        )
        assertFalse(
            TerminalSessionEnvironmentFactory.isRootModeFor(
                "debian",
                WorkingMode.DEBIAN,
            ),
        )
    }

    @Test
    fun rootModeSelectionPersistsTheMatchingDistributionWorkingMode() {
        assertEquals(
            WorkingMode.UBUNTU_ROOT,
            TerminalSessionEnvironmentFactory.workingModeFor("ubuntu", rootMode = true),
        )
        assertEquals(
            WorkingMode.UBUNTU,
            TerminalSessionEnvironmentFactory.workingModeFor("ubuntu", rootMode = false),
        )
        assertEquals(
            WorkingMode.DEBIAN_ROOT,
            TerminalSessionEnvironmentFactory.workingModeFor("debian", rootMode = true),
        )
        assertEquals(
            WorkingMode.DEBIAN,
            TerminalSessionEnvironmentFactory.workingModeFor("debian", rootMode = false),
        )
    }
}
