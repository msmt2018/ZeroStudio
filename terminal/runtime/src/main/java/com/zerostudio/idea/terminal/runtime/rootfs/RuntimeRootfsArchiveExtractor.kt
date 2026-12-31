package com.zerostudio.idea.terminal.runtime.rootfs

import android.system.Os
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission
import java.util.ArrayDeque
import java.util.EnumSet
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream

/**
 * Extracts minimal, standard and .wsl Linux Rootfs TAR archives.
 * - Detects gzip / xz / plain tar by magic bytes (handles .wsl regardless of suffix).
 * - Defers directory permissions and applies them bottom-up (deepest first) so
 *   read-only parent directories never block child extraction or hard-link creation.
 * - Confines guest-absolute symlinks inside Rootfs and resolves hard-link chains.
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

        val directoryModes = linkedMapOf<File, DirectoryMetadata>()
        val pendingHardLinks = mutableListOf<PendingHardLink>()

        openDecodedStream(archive, format).use { decoded ->
            TarArchiveInputStream(decoded).use { tar ->
                var count = 0
                while (true) {
                    checkInterrupted()
                    val entry = tar.nextEntry ?: break
                    require(tar.canReadEntryData(entry)) { "Unsupported TAR entry encoding: ${entry.name}" }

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
                            ensureSafeParent(root, target.parentFile)
                            if (Files.isSymbolicLink(target.toPath()) || (target.exists() && !target.isDirectory)) {
                                deleteEntryTarget(target)
                            }
                            check(target.isDirectory || target.mkdirs()) {
                                "Unable to create Rootfs directory: ${target.absolutePath}"
                            }
                            // Keep writable during extraction; restore exact mode and mtime bottom-up.
                            runCatching {
                                target.setReadable(true, true)
                                target.setWritable(true, true)
                                target.setExecutable(true, true)
                            }
                            directoryModes[target] = DirectoryMetadata(
                                mode = entry.mode,
                                userId = entry.userId.toLong(),
                                groupId = entry.groupId.toLong(),
                                modifiedTimeMillis = entry.lastModifiedDate.time,
                            )
                        }
                        entry.isSymbolicLink -> {
                            createGuestSymlink(root, target, entry.linkName)
                            applyOwnership(target, entry.userId.toLong(), entry.groupId.toLong(), noFollowLinks = true)
                        }
                        entry.isLink -> {
                            val linkPath = normalizeArchivePath(entry.linkName)
                            require(linkPath.isNotEmpty()) { "Rootfs hard-link target is blank: ${entry.name}" }
                            pendingHardLinks += PendingHardLink(target, linkPath)
                        }
                        entry.isFile -> {
                            ensureSafeParent(root, target.parentFile)
                            if (Files.isSymbolicLink(target.toPath()) || target.isDirectory) {
                                deleteEntryTarget(target)
                            }
                            val availableBytes = target.parentFile?.usableSpace ?: root.usableSpace
                            if (entry.size < 0L || availableBytes <= MIN_FREE_SPACE_RESERVE_BYTES ||
                                entry.size > availableBytes - MIN_FREE_SPACE_RESERVE_BYTES
                            ) {
                                throw IOException(
                                    "Insufficient storage to extract ${entry.name}: " +
                                        "${entry.size} bytes required, $availableBytes bytes available",
                                )
                            }
                            target.outputStream().use { output -> copyCurrentEntry(tar, output) }
                            applyOwnership(target, entry.userId.toLong(), entry.groupId.toLong())
                            applyMode(target, entry.mode)
                            Files.setLastModifiedTime(target.toPath(), FileTime.fromMillis(entry.lastModifiedDate.time))
                        }
                        else -> drainEntry(tar)
                    }
                    count++
                    onEntry(count, entryPath)
                }
            }
        }

        resolvePendingHardLinks(root, pendingHardLinks)

        // Runtime mount points are created before restoring parent timestamps and modes.
        listOf("dev/pts", "dev/shm", "proc", "sys", "run", "tmp", "var/tmp", "root", "etc/profile.d").forEach { relative ->
            val dir = File(root, relative)
            if (!Files.isSymbolicLink(dir.toPath())) {
                ensureSafeParent(root, dir.parentFile)
                check(dir.isDirectory || dir.mkdirs()) {
                    "Unable to create Rootfs runtime directory: ${dir.absolutePath}"
                }
            }
        }

        // Apply directory ownership, modes and timestamps deepest-first so read-only parents
        // never block child metadata restoration and parent timestamps remain stable.
        directoryModes.entries
            .sortedByDescending { it.key.path.length }
            .forEach { (directory, metadata) ->
                if (!Files.isSymbolicLink(directory.toPath()) && directory.isDirectory) {
                    applyOwnership(directory, metadata.userId, metadata.groupId)
                    applyMode(directory, metadata.mode)
                    Files.setLastModifiedTime(
                        directory.toPath(),
                        FileTime.fromMillis(metadata.modifiedTimeMillis),
                    )
                }
            }
    }

    /** Detects gzip / xz / plain tar by magic bytes so .wsl packages work regardless of suffix. */
    private fun openDecodedStream(
        archive: File,
        hint: RuntimeRootfsArchiveInstaller.ArchiveFormat,
    ): InputStream {
        val buffered = BufferedInputStream(archive.inputStream(), COPY_BUFFER_SIZE)
        buffered.mark(8)
        val header = ByteArray(6)
        val read = buffered.read(header)
        buffered.reset()
        return when {
            read >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte() ->
                GzipCompressorInputStream(buffered)
            read >= 6 &&
                header[0] == 0xFD.toByte() &&
                header[1] == 0x37.toByte() &&
                header[2] == 0x7A.toByte() &&
                header[3] == 0x58.toByte() &&
                header[4] == 0x5A.toByte() &&
                header[5] == 0x00.toByte() ->
                XZCompressorInputStream.builder()
                    .setInputStream(buffered)
                    .setMemoryLimitKiB(XZ_MEMORY_LIMIT_KIB)
                    .get()
            else -> runCatching { hint.wrapStream(buffered) }.getOrElse {
                buffered.close()
                throw it
            }
        }
    }

    private fun copyCurrentEntry(input: TarArchiveInputStream, output: java.io.OutputStream) {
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
        require(!linkName.contains('\u0000')) { "Rootfs symlink target contains an invalid character" }
        ensureSafeParent(root, link.parentFile)
        val rootPath = root.toPath().toAbsolutePath().normalize()
        val linkPath = link.toPath().toAbsolutePath().normalize()
        val parent = requireNotNull(linkPath.parent) { "Rootfs symlink has no parent directory: ${link.path}" }
        val resolved = if (linkName.startsWith('/')) {
            rootPath.resolve(linkName.removePrefix("/")).normalize()
        } else {
            parent.resolve(linkName).normalize()
        }
        require(resolved.startsWith(rootPath)) { "Symlink escapes Rootfs: ${link.name} -> $linkName" }
        Files.deleteIfExists(link.toPath())
        Files.createSymbolicLink(link.toPath(), parent.relativize(resolved))
    }

    private fun resolvePendingHardLinks(root: File, links: MutableList<PendingHardLink>) {
        if (links.isEmpty()) return
        val pendingBySource = links
            .groupBy(PendingHardLink::sourcePath)
            .mapValuesTo(linkedMapOf()) { (_, pending) -> pending.toMutableList() }
        val resolvableSources = ArrayDeque<String>()
        pendingBySource.keys.forEach { sourcePath ->
            checkInterrupted()
            val source = safeResolve(root, sourcePath)
            ensureSafeParent(root, source.parentFile)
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
                ensureSafeParent(root, hardLink.target.parentFile)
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
                val relative = root.toPath().relativize(hardLink.target.toPath()).toString().replace(File.separatorChar, '/')
                if (pendingBySource.containsKey(relative)) resolvableSources.addLast(relative)
            }
        }
        if (pendingBySource.isNotEmpty()) {
            val details = pendingBySource.entries.asSequence()
                .flatMap { (src, pending) -> pending.asSequence().map { "${it.target.name} -> $src" } }
                .take(MAX_UNRESOLVED_HARD_LINK_DETAILS)
                .joinToString()
            throw IOException("Rootfs archive contains ${pendingBySource.values.sumOf { it.size }} unresolved hard links: $details")
        }
        links.clear()
    }

    private fun copyHardLinkFallback(source: File, target: File) {
        try {
            Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
        } catch (_: Exception) {
            source.copyTo(target, overwrite = true)
            val perms = Files.getPosixFilePermissions(source.toPath())
            Files.setPosixFilePermissions(target.toPath(), perms)
        }
    }

    /**
     * Resolve archive names lexically. canonicalFile is deliberately not used for the leaf:
     * it follows an already-created guest symlink, so deleting/replacing that archive entry
     * would delete its destination rather than the symlink itself (e.g. usr/bin/X11).
     */
    private fun safeResolve(root: File, path: String): File {
        val normalized = normalizeArchivePath(path)
        val rootPath = root.toPath().toAbsolutePath().normalize()
        val targetPath = rootPath.resolve(normalized).normalize()
        require(targetPath.startsWith(rootPath)) {
            "Rootfs entry escapes target directory: $path"
        }
        return targetPath.toFile()
    }

    /**
     * Parent directories may contain guest symlinks, but their resolved destination must
     * remain inside this Rootfs. This permits normal Linux link layouts without allowing
     * an archive entry to write through a symlink into the host application filesystem.
     */
    private fun ensureSafeParent(root: File, parent: File?) {
        if (parent == null) return
        val rootPath = root.canonicalFile.toPath()
        val resolvedBeforeCreation = parent.canonicalFile.toPath()
        require(resolvedBeforeCreation.startsWith(rootPath)) {
            "Rootfs entry parent escapes target directory: ${parent.absolutePath}"
        }
        if (!parent.exists()) {
            check(parent.mkdirs()) {
                "Unable to create Rootfs parent directory: ${parent.absolutePath}"
            }
        }
        require(parent.isDirectory) {
            "Rootfs parent is not a directory: ${parent.absolutePath}"
        }
        val resolvedParent = parent.canonicalFile.toPath()
        require(resolvedParent.startsWith(rootPath)) {
            "Rootfs entry parent escapes target directory: ${parent.absolutePath}"
        }
    }

    private fun deleteEntryTarget(target: File) {
        if (Files.isSymbolicLink(target.toPath())) {
            Files.deleteIfExists(target.toPath())
        } else if (target.isDirectory) {
            check(target.deleteRecursively()) {
                "Unable to replace existing Rootfs directory: ${target.absolutePath}"
            }
        } else {
            Files.deleteIfExists(target.toPath())
        }
    }

    private fun normalizeArchivePath(path: String): String {
        require(path.isNotBlank()) { "Rootfs archive entry path is blank" }
        require(!path.contains('\u0000')) { "Rootfs archive entry path contains NUL" }
        val portable = path.replace('\\', '/')
        require(!portable.startsWith('/')) { "Absolute Rootfs archive entry is not allowed: $path" }
        val segments = portable.split('/').filter { it.isNotEmpty() && it != "." }
        require(segments.none { it == ".." }) { "Rootfs archive entry escapes target directory: $path" }
        return segments.joinToString("/")
    }

    /**
     * Restore numeric archive ownership when the process has CAP_CHOWN (for example on a
     * privileged Chroot device). Ordinary Android app sandboxes reject chown; in that case
     * PRoot's identity virtualization remains responsible for guest-visible ownership.
     */
    private fun applyOwnership(file: File, userId: Long, groupId: Long, noFollowLinks: Boolean = false) {
        if (userId !in 0..Int.MAX_VALUE.toLong() || groupId !in 0..Int.MAX_VALUE.toLong()) return
        // Do not issue one guaranteed-to-fail chown syscall per archive entry in a normal app.
        // Android app sandboxes run with the app UID and do not hold CAP_CHOWN.
        if (runCatching { android.os.Process.myUid() }.getOrNull() != 0) return
        // Privileged deployments can apply the archive's numeric IDs.
        runCatching {
            if (noFollowLinks) {
                Os.lchown(file.absolutePath, userId.toInt(), groupId.toInt())
            } else {
                Os.chown(file.absolutePath, userId.toInt(), groupId.toInt())
            }
        }
    }

    private fun applyMode(file: File, mode: Int) {
        // chmod preserves setuid, setgid and sticky bits; the NIO fallback preserves rwx bits.
        if (runCatching { Os.chmod(file.absolutePath, mode and 0xFFF) }.isSuccess) return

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
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Rootfs extraction cancelled")
    }

    private data class PendingHardLink(val target: File, val sourcePath: String)

    private data class DirectoryMetadata(
        val mode: Int,
        val userId: Long,
        val groupId: Long,
        val modifiedTimeMillis: Long,
    )

    private companion object {
        const val COPY_BUFFER_SIZE = 128 * 1024
        const val XZ_MEMORY_LIMIT_KIB = 128 * 1024
        const val MIN_FREE_SPACE_RESERVE_BYTES = 128L * 1024L * 1024L
        const val MAX_UNRESOLVED_HARD_LINK_DETAILS = 32
    }
}