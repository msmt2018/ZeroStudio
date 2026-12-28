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
    fun doesNotExportAndroidLoaderOrApkPathsIntoGuest() {
        val script = RootfsEnvironmentSnapshot.render(
            mapOf(
                "PREFIX" to "/data/user/0/example",
                "BIN" to "/data/user/0/example/files/local/bin",
                "NATIVE_LIB_DIR" to "/data/app/example/lib/arm64",
                "LINKER" to "/system/bin/linker64",
                "PKG_PATH" to "/data/app/example/base.apk",
                "PROOT_LOADER" to "/data/user/0/example/files/libloader.so",
                "TERMIX_ROOTFS_HOME" to "/home/zerostudio",
            ),
        )

        assertTrue(script.contains("export PREFIX='/data/user/0/example'"))
        assertTrue(script.contains("export BIN='/data/user/0/example/files/local/bin'"))
        assertTrue(script.contains("export TERMIX_ROOTFS_HOME='/home/zerostudio'"))
        assertFalse(script.contains("NATIVE_LIB_DIR"))
        assertFalse(script.contains("LINKER="))
        assertFalse(script.contains("PKG_PATH"))
        assertFalse(script.contains("PROOT_LOADER"))
    }

    @Test
    fun shellEscapesValuesBeforeWritingExportAssignments() {
        val script = RootfsEnvironmentSnapshot.render(
            mapOf("CUSTOM_VALUE" to "one'two=three"),
        )

        assertTrue(script.contains("export CUSTOM_VALUE='one'\"'\"'two=three'"))
    }
}
