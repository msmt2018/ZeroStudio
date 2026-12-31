package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.nio.file.Files
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsArchiveExtractorTest {

    @Test
    fun extractsPaxLongPathFromGzipArchive() {
        val workspace = Files.createTempDirectory("rootfs-pax-gzip").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val root = File(workspace, "root")
            val longPath = "usr/share/zerostudio/" + "long-directory-name/".repeat(8) + "metadata.txt"
            writeArchive(archive, RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ, longPath, POSIX_LONG_FILE_MODE)

            RuntimeRootfsArchiveExtractor().extract(
                archive,
                root,
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
            ) { _, _ -> }

            assertEquals("pax-content", File(root, longPath).readText())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun extractsGnuLongNameFromXzArchive() {
        val workspace = Files.createTempDirectory("rootfs-gnu-xz").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.xz")
            val root = File(workspace, "root")
            val longPath = "usr/lib/" + "gnu-long-component-".repeat(9) + "libfixture.so"
            writeArchive(archive, RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_XZ, longPath, GNU_LONG_FILE_MODE)

            RuntimeRootfsArchiveExtractor().extract(
                archive,
                root,
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_XZ,
            ) { _, _ -> }

            assertEquals("gnu-content", File(root, longPath).readText())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun resolvesReverseOrderedHardLinkChainsWithoutRepeatedArchiveScans() {
        val workspace = Files.createTempDirectory("rootfs-hardlink-chain").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val root = File(workspace, "root")
            GzipCompressorOutputStream(archive.outputStream().buffered()).use { compressed ->
                TarArchiveOutputStream(compressed).use { tar ->
                    val firstLink = TarArchiveEntry("usr/bin/tool-chain", TarArchiveEntry.LF_LINK)
                    firstLink.linkName = "usr/bin/tool-link"
                    tar.putArchiveEntry(firstLink)
                    tar.closeArchiveEntry()

                    val secondLink = TarArchiveEntry("usr/bin/tool-link", TarArchiveEntry.LF_LINK)
                    secondLink.linkName = "usr/bin/tool"
                    tar.putArchiveEntry(secondLink)
                    tar.closeArchiveEntry()

                    val content = "rootfs-hardlink-content".toByteArray()
                    val source = TarArchiveEntry("usr/bin/tool")
                    source.mode = 0b111101101
                    source.size = content.size.toLong()
                    tar.putArchiveEntry(source)
                    tar.write(content)
                    tar.closeArchiveEntry()
                }
            }

            RuntimeRootfsArchiveExtractor().extract(
                archive,
                root,
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
            ) { _, _ -> }

            assertEquals("rootfs-hardlink-content", File(root, "usr/bin/tool-chain").readText())
            assertEquals("rootfs-hardlink-content", File(root, "usr/bin/tool-link").readText())
            assertEquals("rootfs-hardlink-content", File(root, "usr/bin/tool").readText())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun replacesExistingGuestSymlinkWithoutFollowingItsTarget() {
        val workspace = Files.createTempDirectory("rootfs-symlink-replacement").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val root = File(workspace, "root")
            GzipCompressorOutputStream(archive.outputStream().buffered()).use { compressed ->
                TarArchiveOutputStream(compressed).use { tar ->
                    val bin = TarArchiveEntry("usr/bin/")
                    bin.mode = 0b111101101
                    tar.putArchiveEntry(bin)
                    tar.closeArchiveEntry()

                    val first = TarArchiveEntry("usr/bin/X11", TarArchiveEntry.LF_SYMLINK)
                    first.linkName = ".."
                    tar.putArchiveEntry(first)
                    tar.closeArchiveEntry()

                    val replacement = TarArchiveEntry("usr/bin/X11", TarArchiveEntry.LF_SYMLINK)
                    replacement.linkName = "../.."
                    tar.putArchiveEntry(replacement)
                    tar.closeArchiveEntry()
                }
            }

            RuntimeRootfsArchiveExtractor().extract(
                archive,
                root,
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
            ) { _, _ -> }

            assertTrue(Files.isSymbolicLink(File(root, "usr/bin/X11").toPath()))
            assertEquals("../..", Files.readSymbolicLink(File(root, "usr/bin/X11").toPath()).toString())
        } finally {
            workspace.deleteRecursively()
        }
    }

    @Test
    fun rejectsGuestSymlinkThatEscapesRootfs() {
        val workspace = Files.createTempDirectory("rootfs-symlink-escape").toFile()
        try {
            val archive = File(workspace, "rootfs.tar.gz")
            val root = File(workspace, "root")
            writeArchive(
                archive,
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
                "etc/escape",
                DEFAULT_LONG_FILE_MODE,
                symlinkTarget = "../../../../outside",
            )

            val failure = runCatching {
                RuntimeRootfsArchiveExtractor().extract(
                    archive,
                    root,
                    RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ,
                ) { _, _ -> }
            }.exceptionOrNull()

            assertTrue(failure is IllegalArgumentException)
            assertFalse(File(workspace.parentFile, "outside").exists())
        } finally {
            workspace.deleteRecursively()
        }
    }

    private fun writeArchive(
        archive: File,
        format: RuntimeRootfsArchiveInstaller.ArchiveFormat,
        entryName: String,
        longFileMode: Int,
        symlinkTarget: String? = null,
    ) {
        archive.parentFile?.mkdirs()
        val compressed = archive.outputStream().buffered().let { output ->
            when (format) {
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_GZ ->
                    GzipCompressorOutputStream(output)
                RuntimeRootfsArchiveInstaller.ArchiveFormat.TAR_XZ ->
                    XZCompressorOutputStream(output)
            }
        }
        TarArchiveOutputStream(compressed).use { tar ->
                tar.setLongFileMode(longFileMode)
                val directory = TarArchiveEntry("etc/")
                directory.mode = 0b111101101
                tar.putArchiveEntry(directory)
                tar.closeArchiveEntry()

                if (symlinkTarget != null) {
                    val link = TarArchiveEntry("etc/escape", TarArchiveEntry.LF_SYMLINK)
                    link.linkName = symlinkTarget
                    tar.putArchiveEntry(link)
                    tar.closeArchiveEntry()
                } else {
                    val bytes = when (longFileMode) {
                        POSIX_LONG_FILE_MODE -> "pax-content".toByteArray()
                        GNU_LONG_FILE_MODE -> "gnu-content".toByteArray()
                        else -> error("Unexpected long file mode")
                    }
                    val file = TarArchiveEntry(entryName)
                    file.mode = 0b110100100
                    file.size = bytes.size.toLong()
                    tar.putArchiveEntry(file)
                    tar.write(bytes)
                    tar.closeArchiveEntry()
                }
        }
    }

    private companion object {
        const val DEFAULT_LONG_FILE_MODE = TarArchiveOutputStream.LONGFILE_ERROR
        const val GNU_LONG_FILE_MODE = TarArchiveOutputStream.LONGFILE_GNU
        const val POSIX_LONG_FILE_MODE = TarArchiveOutputStream.LONGFILE_POSIX
    }
}
