package com.zerostudio.idea.terminal.rootfs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootfsEnvironmentSnapshotTest {

    @Test
    fun keepsAndroidHostLoaderAndPathOutOfGuestSnapshot() {
        val script = RootfsEnvironmentSnapshot.render(
            mapOf(
                "HOME" to "/data/user/0/example/files/home",
                "PATH" to "/system/bin:/system/xbin",
                "LD_LIBRARY_PATH" to "/system/lib64:/data/app/lib",
                "PREFIX" to "/data/user/0/example/files/usr",
                "ANDROIDIDE_TOOLCHAIN_PATH" to "/data/user/0/example/files/usr/opt/openjdk/bin",
            ),
        )

        assertFalse(script.contains("export HOME='/data/user/0/example/files/home'"))
        assertFalse(script.contains("export PATH='/system/bin:/system/xbin'"))
        assertFalse(script.contains("export LD_LIBRARY_PATH="))
        assertTrue(script.contains("unset LD_LIBRARY_PATH"))
        assertTrue(script.contains("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\""))
        assertTrue(script.contains("ANDROIDIDE_TOOLCHAIN_PATH"))
        assertFalse(script.contains("/system/bin"))
    }

    @Test
    fun shellEscapesValuesBeforeWritingExportAssignments() {
        val script = RootfsEnvironmentSnapshot.render(
            mapOf("CUSTOM_VALUE" to "one'two=three"),
        )

        assertTrue(script.contains("export CUSTOM_VALUE='one'\"'\"'two=three'"))
    }
}
