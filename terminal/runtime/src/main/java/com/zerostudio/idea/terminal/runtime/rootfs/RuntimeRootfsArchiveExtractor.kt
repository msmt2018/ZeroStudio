package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermission
import java.util.EnumSet
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/**
 * Extracts TAR payloads using Apache Commons Compress.
 *
 * TAR framing, GNU long-name records and PAX metadata are parsed by the library.
 * This class contains only Rootfs-specific filesystem policy: path confinement,
 * guest-absolute symlink translation, hard-link resolution and /dev exclusion.
 */
internal class RuntimeRootfsArchiveExtractor {

    fun extract(
        archive: File,
        targetDirectory: File,
        format: RuntimeRootfsArchiveInstaller.ArchiveFormat,
        onEntry: (count: Int, name: String) -> Unit,
    ) {
        val root = targetDirectory.canonicalFile
        check(root.isDirectory || root.mkdirs()) {
            "Unable to create Rootfs extraction directory: ${root.absolutePath}"
        }

        val directoryModes = linkedMapOf<File, Int>()
        val pendingHardLinks = mutableListOf<PendingHardLink>()
        format.wrapStream(archive.inputStream().buffered()).use { decoded ->
            TarArchiveInputStream(decoded).use { tar ->
                var count = 0
                while (true) {
                    checkInterrupted()
                    val entry = tar.nextEntry ?: break
                    require(tar.canReadEntryData(entry)) {
                        "Unsupported TAR entry encoding: ${entry.name}"
                    }

                    val entryPath = normalizeArchivePath(entry.name)
                    if (entryPath.isEmpty()) {
                        drainEntry(tar)
                        continue
                    }

                    if (entryPath == "dev" || entryPath.startsWith("dev/")) {
                        drainEntry(tar)
                        count++
                        onEntry(count, entryPath)
                        continue
                    }

                    val target = safeResolve(root, entryPath)
                    when {
                        entry.isDirectory -> {
                            check(target.isDirectory || target.mkdirs()) {
                                "Unable to create Rootfs directory: ${target.absolutePath}"
                            }
                            directoryModes[target] = entry.mode
                        }

                        entry.isSymbolicLink -> {
                            createGuestSymlink(root, target, entry.linkName)
                        }

                        entry.isLink -> {
                            val linkPath = normalizeArchivePath(entry.linkName)
                            require(linkPath.isNotEmpty()) {
                                "Rootfs hard-link target is blank: ${entry.name}"
                            }
                            pendingHardLinks += PendingHardLink(target, linkPath)
                        }

                        entry.isFile -> {
                            target.parentFile?.let { parent ->
                                check(parent.isDirectory || parent.mkdirs()) {
                                    "Unable to create Rootfs parent directory: ${parent.absolutePath}"
                                }
                            }
                            val availableBytes = target.parentFile?.usableSpace ?: root.usableSpace
                            if (entry.size < 0L || availableBytes <= MIN_FREE_SPACE_RESERVE_BYTES ||
                                entry.size > availableBytes - MIN_FREE_SPACE_RESERVE_BYTES
                            ) {
                                throw IOException(
                                    "Insufficient storage to extract ${entry.name}: " +
                                        "${entry.size} bytes required, ${availableBytes} bytes available " +
                                        "with a ${MIN_FREE_SPACE_RESERVE_BYTES}-byte safety reserve"
                                )
                            }
                            target.outputStream().use { output ->
                                copyCurrentEntry(tar, output)
                            }
                            applyMode(target, entry.mode)
                        }

                        else -> {
                            // Device nodes, FIFOs and unsupported special entries are
                            // intentionally not materialized inside Android app storage.
                            drainEntry(tar)
                        }
                    }

                    count++
                    onEntry(count, entryPath)
                }
            }
        }

        resolvePendingHardLinks(root, pendingHardLinks)
        directoryModes.forEach { (directory, mode) -> applyMode(directory, mode) }

        // The selected terminal backend provides /dev at session startup.
        listOf("dev/pts", "dev/shm").forEach { relative ->
            val mountPoint = File(root, relative)
            check(mountPoint.isDirectory || mountPoint.mkdirs()) {
                "Unable to create Rootfs device mount point: ${mountPoint.absolutePath}"
            }
        }
    }

    private fun copyCurrentEntry(
        input: TarArchiveInputStream,
        output: java.io.OutputStream,
    ) {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun drainEntry(input: TarArchiveInputStream) {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            if (input.read(buffer) < 0) return
        }
    }

    private fun createGuestSymlink(root: File, link: File, linkName: String) {
        require(linkName.isNotBlank()) { "Rootfs symlink target is blank: ${link.path}" }
        require(!linkName.contains('\u0000')) {
            "Rootfs symlink target contains an invalid character"
        }

        val rootPath = root.toPath().toAbsolutePath().normalize()
        val linkPath = link.toPath().toAbsolutePath().normalize()
        val parent = requireNotNull(linkPath.parent) {
            "Rootfs symlink has no parent directory: ${link.path}"
        }
        val resolved = if (linkName.startsWith('/')) {
            rootPath.resolve(linkName.removePrefix("/")).normalize()
        } else {
            parent.resolve(linkName).normalize()
        }
        require(resolved.startsWith(rootPath)) {
            "Symlink escapes Rootfs: ${link.name} -> $linkName"
        }

        Files.deleteIfExists(link.toPath())
        Files.createSymbolicLink(link.toPath(), parent.relativize(resolved))
    }

    private fun resolvePendingHardLinks(
        root: File,
        links: MutableList<PendingHardLink>,
    ) {
        if (links.isEmpty()) return

        val pendingBySource = links
            .groupBy(PendingHardLink::sourcePath)
            .mapValuesTo(linkedMapOf()) { (_, pending) -> pending.toMutableList() }
        val resolvableSources = java.util.ArrayDeque<String>()

        pendingBySource.keys.forEach { sourcePath ->
            checkInterrupted()
            val source = safeResolve(root, sourcePath)
            if (Files.exists(source.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                resolvableSources.addLast(sourcePath)
            }
        }

        while (resolvableSources.isNotEmpty()) {
            checkInterrupted()
            val sourcePath = resolvableSources.removeFirst()
            val dependents = pendingBySource.remove(sourcePath) ?: continue
            val source = safeResolve(root, sourcePath)

            dependents.forEach { hardLink ->
                checkInterrupted()
                hardLink.target.parentFile?.let { parent ->
                    check(parent.isDirectory || parent.mkdirs()) {
                        "Unable to create Rootfs hard-link parent: ${parent.absolutePath}"
                    }
                }
                Files.deleteIfExists(hardLink.target.toPath())
                try {
                    Files.createLink(hardLink.target.toPath(), source.toPath())
                } catch (_: IOException) {
                    copyHardLinkFallback(source, hardLink.target)
                } catch (_: UnsupportedOperationException) {
                    copyHardLinkFallback(source, hardLink.target)
                } catch (_: SecurityException) {
                    copyHardLinkFallback(source, hardLink.target)
                }

                val targetRelativePath = root.toPath()
                    .relativize(hardLink.target.toPath())
                    .toString()
                    .replace(File.separatorChar, '/')
                if (pendingBySource.containsKey(targetRelativePath)) {
                    resolvableSources.addLast(targetRelativePath)
                }
            }
        }

        if (pendingBySource.isNotEmpty()) {
            val unresolvedNames = pendingBySource.entries
                .asSequence()
                .flatMap { (sourcePath, pending) ->
                    pending.asSequence().map { "${it.target.name} -> $sourcePath" }
                }
                .take(MAX_UNRESOLVED_HARD_LINK_DETAILS)
                .joinToString()
            val remainingCount = pendingBySource.values.sumOf(List<PendingHardLink>::size)
            throw IOException(
                "Rootfs archive contains $remainingCount unresolved hard links: $unresolvedNames"
            )
        }
        links.clear()
    }

    // Android filesystems and providers may not support hard links. In that case
    // preserve file contents and basic access flags without swallowing fatal Errors.
    private fun copyHardLinkFallback(source: File, target: File) {
        target.parentFile?.let { parent ->
            check(parent.isDirectory || parent.mkdirs()) {
                "Unable to create Rootfs hard-link fallback directory: $parent"
            }
        }
        try {
            Files.copy(
                source.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.COPY_ATTRIBUTES,
            )
        } catch (failure: UnsupportedOperationException) {
            source.copyTo(target, overwrite = true)
            preserveFallbackAccessBits(source, target)
        } catch (failure: IOException) {
            source.copyTo(target, overwrite = true)
            preserveFallbackAccessBits(source, target)
        }
    }

    private fun preserveFallbackAccessBits(source: File, target: File) {
        val sourcePermissions = try {
            Files.getPosixFilePermissions(source.toPath())
        } catch (failure: Exception) {
            throw IOException("Unable to read exact permissions for Rootfs hard-link fallback: $source", failure)
        }
        try {
            Files.setPosixFilePermissions(target.toPath(), sourcePermissions)
        } catch (failure: Exception) {
            throw IOException("Unable to preserve exact permissions for Rootfs hard-link fallback: $target", failure)
        }
    }

    private fun safeResolve(root: File, path: String): File {
        val normalized = normalizeArchivePath(path)
        val target = File(root, normalized).canonicalFile
        val rootPath = root.canonicalPath
        require(target.path == rootPath || target.path.startsWith(rootPath + File.separator)) {
            "Rootfs entry escapes target directory: $path"
        }
        return target
    }

    private fun normalizeArchivePath(path: String): String {
        require(path.isNotBlank()) { "Rootfs archive entry path is blank" }
        require(!path.contains('\u0000')) { "Rootfs archive entry path contains NUL" }
        val portable = path.replace('\\', '/')
        require(!portable.startsWith('/')) {
            "Absolute Rootfs archive entry is not allowed: $path"
        }
        val segments = portable.split('/').filter { it.isNotEmpty() && it != "." }
        require(segments.none { it == ".." }) {
            "Rootfs archive entry escapes target directory: $path"
        }
        return segments.joinToString("/")
    }

    private fun applyMode(file: File, mode: Int) {
        val permissions = EnumSet.noneOf(PosixFilePermission::class.java)
        if (mode and 0b100_000_000 != 0) permissions += PosixFilePermission.OWNER_READ
        if (mode and 0b010_000_000 != 0) permissions += PosixFilePermission.OWNER_WRITE
        if (mode and 0b001_000_000 != 0) permissions += PosixFilePermission.OWNER_EXECUTE
        if (mode and 0b000_100_000 != 0) permissions += PosixFilePermission.GROUP_READ
        if (mode and 0b000_010_000 != 0) permissions += PosixFilePermission.GROUP_WRITE
        if (mode and 0b000_001_000 != 0) permissions += PosixFilePermission.GROUP_EXECUTE
        if (mode and 0b000_000_100 != 0) permissions += PosixFilePermission.OTHERS_READ
        if (mode and 0b000_000_010 != 0) permissions += PosixFilePermission.OTHERS_WRITE
        if (mode and 0b000_000_001 != 0) permissions += PosixFilePermission.OTHERS_EXECUTE
        runCatching { Files.setPosixFilePermissions(file.toPath(), permissions) }
            .recoverCatching {
                file.setReadable(mode and 0b100_000_000 != 0, false)
                file.setWritable(mode and 0b010_000_000 != 0, true)
                file.setExecutable(mode and 0b001_000_000 != 0, false)
            }.getOrThrow()
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Rootfs extraction cancelled")
        }
    }

    private data class PendingHardLink(
        val target: File,
        val sourcePath: String,
    )

    private companion object {
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val MIN_FREE_SPACE_RESERVE_BYTES = 128L * 1024L * 1024L
        const val MAX_UNRESOLVED_HARD_LINK_DETAILS = 32
    }
}
