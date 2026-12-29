package com.zerostudio.idea.terminal.runtime.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RuntimeRootfsArchiveInstallerTest {
    @Test
    fun recognizesGzipArchivesAndQueryParameters() {
        assertEquals(
            RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
            RuntimeRootfsArchiveInstaller.ArchiveFormat.fromUrl(
                "https://downloads.example.invalid/ubuntu-rootfs.tar.gz?token=abc",
            ),
        )
        assertEquals(
            RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
            RuntimeRootfsArchiveInstaller.ArchiveFormat.fromUrl(
                "https://downloads.example.invalid/debian-rootfs.tgz",
            ),
        )
    }

    @Test
    fun recognizesXzArchivesAndQueryParameters() {
        assertEquals(
            RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_XZ,
            RuntimeRootfsArchiveInstaller.ArchiveFormat.fromUrl(
                "https://downloads.example.invalid/rootfs.tar.xz?mirror=1",
            ),
        )
        assertEquals(
            RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_XZ,
            RuntimeRootfsArchiveInstaller.ArchiveFormat.fromUrl(
                "https://downloads.example.invalid/rootfs.txz",
            ),
        )
    }

    @Test
    fun rejectsUnknownArchiveFormats() {
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeRootfsArchiveInstaller.ArchiveFormat.fromUrl(
                "https://downloads.example.invalid/rootfs.zip",
            )
        }
    }
}
