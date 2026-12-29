package com.zerostudio.idea.terminal.ui.screens.terminal

import com.zerostudio.idea.terminal.model.WorkingMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSessionEnvironmentFactoryTest {
    @Test
    fun mapsOnlyMountedHostPathsIntoTheGuestEnvironment() {
        val appPrefix = File("/data/user/0/com.zerostudio")
        val files = File(appPrefix, "files")
        val devEnvironment = File(appPrefix, "dev-environment")
        val local = File(appPrefix, "local")
        val mapped = mapTerminalGuestEnvironmentPaths(
            environment = mapOf(
                "ANDROIDIDE_TOOLCHAIN_PATH" to
                    "${files.path}/usr/bin:${files.path}/home/android-sdk/platform-tools:${local.path}/bin",
                "ANDROIDIDE_DEV_ENV_HOME" to devEnvironment.path,
                "TERMIX_PREFIX" to appPrefix.path,
                "PROJECTS_DIR" to "/storage/emulated/0/AndroidIDEProjects",
            ),
            appFilesDirectory = files,
            appPrefixDirectory = appPrefix,
            developmentEnvironmentDirectory = devEnvironment,
            localDirectory = local,
        )

        assertEquals(
            "/opt/zerostudio/prefix/usr/bin:/opt/zerostudio/prefix/home/android-sdk/platform-tools:/opt/zerostudio/local/bin",
            mapped["ANDROIDIDE_TOOLCHAIN_PATH"],
        )
        assertEquals("/opt/zerostudio", mapped["ANDROIDIDE_DEV_ENV_HOME"])
        assertEquals("/opt/zerostudio", mapped["TERMIX_PREFIX"])
        assertEquals("/storage/emulated/0/AndroidIDEProjects", mapped["PROJECTS_DIR"])
    }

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
