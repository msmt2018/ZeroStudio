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
    fun extractsGuestAbsoluteSymlinksInsideRootfsAndExcludesDevArchiveEntries() {
        val workspace = java.nio.file.Files.createTempDirectory("rootfs-tar-test").toFile()
        try {
            val archive = java.io.File(workspace, "rootfs.tar.gz")
            val rootfs = java.io.File(workspace, "staging")
            assertEquals(true, rootfs.mkdirs())
            writeTarGzip(
                archive,
                listOf(
                    TarTestEntry("bin", 0x1ed, '2', "/usr/bin"),
                    TarTestEntry("usr/", 0x1ed, '5'),
                    TarTestEntry("usr/bin/", 0x1ed, '5'),
                    TarTestEntry("usr/bin/sh-hardlink", 0x1ed, '1', linkName = "usr/bin/sh"),
                    TarTestEntry("usr/bin/sh", 0x1ed, '0', data = "guest-shell"),
                    TarTestEntry("etc/", 0x1ed, '5'),
                    TarTestEntry("etc/os-release", 0x1a4, '0', data = "ID=ubuntu\n"),
                    TarTestEntry("dev/", 0x1ed, '5'),
                    TarTestEntry("././dev/console", 0x1a4, '3'),
                ),
            )
            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = workspace,
                deploymentWorkspaceDirectory = workspace,
                initializeRootfs = { _, _, _, _, _, _ -> },
            )

            installer.extractTar(
                archive = archive,
                targetDir = rootfs,
                onProgress = {},
            )

            val bin = java.io.File(rootfs, "bin")
            assertEquals(true, java.nio.file.Files.isSymbolicLink(bin.toPath()))
            assertEquals(
                java.nio.file.Paths.get("usr/bin"),
                java.nio.file.Files.readSymbolicLink(bin.toPath()),
            )
            assertEquals("guest-shell", java.io.File(rootfs, "bin/sh").readText())
            assertEquals(
                true,
                java.nio.file.Files.isSameFile(
                    java.io.File(rootfs, "usr/bin/sh").toPath(),
                    java.io.File(rootfs, "usr/bin/sh-hardlink").toPath(),
                ),
            )
            assertEquals(false, java.io.File(rootfs, "dev/console").exists())
            assertEquals(true, java.io.File(rootfs, "dev/pts").isDirectory)
            assertEquals(true, java.io.File(rootfs, "dev/shm").isDirectory)
        } finally {
            workspace.deleteRecursively()
        }
    }

    private data class TarTestEntry(
        val name: String,
        val mode: Int,
        val type: Char,
        val linkName: String = "",
        val data: String = "",
    )

    private fun writeTarGzip(file: java.io.File, entries: List<TarTestEntry>) {
        java.util.zip.GZIPOutputStream(file.outputStream().buffered()).use { output ->
            entries.forEach { entry ->
                val data = entry.data.toByteArray(Charsets.UTF_8)
                val header = ByteArray(512)
                putTarString(header, 0, 100, entry.name)
                putTarOctal(header, 100, 8, entry.mode.toLong())
                putTarOctal(header, 108, 8, 0)
                putTarOctal(header, 116, 8, 0)
                putTarOctal(header, 124, 12, data.size.toLong())
                putTarOctal(header, 136, 12, 1)
                for (index in 148 until 156) header[index] = 0x20
                header[156] = entry.type.code.toByte()
                putTarString(header, 157, 100, entry.linkName)
                putTarString(header, 257, 6, "ustar")
                putTarString(header, 263, 2, "00")
                val checksum = header.sumOf { it.toInt() and 0xff }
                putTarChecksum(header, checksum)
                output.write(header)
                output.write(data)
                val padding = (512 - data.size % 512) % 512
                if (padding > 0) output.write(ByteArray(padding))
            }
            output.write(ByteArray(1024))
        }
    }

    private fun putTarString(header: ByteArray, offset: Int, length: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= length)
        bytes.copyInto(header, offset)
    }

    private fun putTarOctal(header: ByteArray, offset: Int, length: Int, value: Long) {
        val encoded = value.toString(8).padStart(length - 1, '0') + "\u0000"
        putTarString(header, offset, length, encoded)
    }

    private fun putTarChecksum(header: ByteArray, checksum: Int) {
        val encoded = checksum.toString(8).padStart(6, '0') + "\u0000 "
        putTarString(header, 148, 8, encoded)
    }

    @Test
    fun rejectsArchiveEntriesThatEscapeRootfs() {
        val workspace = java.nio.file.Files.createTempDirectory("rootfs-tar-traversal-test").toFile()
        try {
            val archive = java.io.File(workspace, "rootfs.tar.gz")
            val rootfs = java.io.File(workspace, "staging")
            assertEquals(true, rootfs.mkdirs())
            writeTarGzip(
                archive,
                listOf(TarTestEntry("../outside", 0x1a4, '0', data = "escape")),
            )
            val installer = RuntimeRootfsArchiveInstaller(
                rootfsBaseDirectory = workspace,
                deploymentWorkspaceDirectory = workspace,
                initializeRootfs = { _, _, _, _, _, _ -> },
            )
            assertThrows(IllegalArgumentException::class.java) {
                installer.extractTar(archive = archive, targetDir = rootfs, onProgress = {})
            }
            assertEquals(false, java.io.File(workspace.parentFile, "outside").exists())
        } finally {
            workspace.deleteRecursively()
        }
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
