package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.tukaani.xz.XZInputStream

enum class RuntimeRootfsInstallStage { DOWNLOADING, EXTRACTING, INITIALIZING, INSTALLED }

data class RuntimeRootfsInstallProgress(
    val stage: RuntimeRootfsInstallStage,
    val bytesRead: Long = 0L,
    val totalBytes: Long? = null,
    val entriesExtracted: Int = 0,
    val currentEntry: String? = null,
)

class RuntimeRootfsArchiveInstaller(
    private val rootfsBaseDirectory: File,
    private val deploymentWorkspaceDirectory: File,
    private val patcher: RuntimeRootfsPatcher = RuntimeRootfsPatcher(),
    private val initializeRootfs: (String, File, String, String, Boolean, (RuntimeRootfsInstallProgress) -> Unit) -> Unit,
) {

    fun install(
        root: String,
        url: String,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit = {},
        expectedSha256: String? = null,
        backendId: String,
        architecture: String,
        rootAccessConfirmed: Boolean,
    ) {
        val archiveUrl = validateArchiveUrl(url)
        val workspace = File(deploymentWorkspaceDirectory, root)
        val tempDirectory = File(workspace, "tmp")
        check(tempDirectory.isDirectory || tempDirectory.mkdirs()) { "Unable to create Rootfs deployment workspace" }
        val format = ArchiveFormat.fromUrl(archiveUrl)
        val tempDir = tempDirectory
        // A partial archive is scoped to its exact source URL. Changing the selected
        // distro/build must never append bytes from a different archive.
        val sourceKey = MessageDigest.getInstance("SHA-256")
            .digest(archiveUrl.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        // Keep an incomplete download across retries; it is promoted to an installed
        // Rootfs only after checksum verification, extraction and layout validation.
        val archive = File(tempDir, "rootfs.${format.extension}.$sourceKey.part")
        val stagingDir = File(tempDir, "rootfs-staging")
        val backupDir = File(tempDir, "rootfs-previous")
        val linuxDir = File(rootfsBaseDirectory, root)

        var installationCommitted = false
        try {
            stagingDir.deleteRecursively()
            stagingDir.mkdirs()
            download(archiveUrl, archive, onProgress)
            try {
                verifyChecksumIfAvailable(archiveUrl, archive, expectedSha256)
            } catch (failure: IllegalStateException) {
                if (failure.message.orEmpty().let {
                    it.contains("SHA-256 mismatch") || it.contains("does not contain")
                }) {
                    archive.delete()
                }
                throw failure
            }
            try {
                extractTar(archive, stagingDir, format, onProgress)
                validateRootfsLayout(stagingDir)
            } catch (failure: Throwable) {
                if (failure !is InterruptedException) archive.delete()
                throw failure
            }

            backupDir.deleteRecursively()
            if (linuxDir.exists()) {
                require(linuxDir.renameTo(backupDir)) {
                    "Failed to preserve the currently installed Rootfs"
                }
            }

            try {
                require(stagingDir.renameTo(linuxDir)) {
                    "Failed to activate staged Rootfs"
                }
                patcher.patch(linuxDir)
                validateRootfsLayout(linuxDir)
                initializeRootfs(root, linuxDir, backendId, architecture, rootAccessConfirmed, onProgress)
                validateRootfsLayout(linuxDir)
                installationCommitted = true
                backupDir.deleteRecursively()
                onProgress(RuntimeRootfsInstallProgress(stage = RuntimeRootfsInstallStage.INSTALLED))
            } catch (failure: Throwable) {
                linuxDir.deleteRecursively()
                if (backupDir.exists()) {
                    check(backupDir.renameTo(linuxDir)) {
                        "Rootfs activation failed and the previous Rootfs could not be restored; backup retained at ${backupDir.absolutePath}"
                    }
                }
                throw failure
            }
        } finally {
            if (installationCommitted) archive.delete()
            stagingDir.deleteRecursively()
            if (installationCommitted && backupDir.exists()) {
                backupDir.deleteRecursively()
            }
        }
    }

    private fun validateArchiveUrl(value: String): String {
        val uri = java.net.URI(value)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Rootfs archive URL must use HTTPS"
        }
        require(uri.userInfo == null && uri.fragment == null && (uri.port == -1 || uri.port == 443)) {
            "Rootfs archive URL contains unsupported authority components"
        }
        return uri.toASCIIString()
    }

    private fun validateRootfsLayout(rootfs: File) {
        require(File(rootfs, "etc/os-release").isFile) {
            "Archive is not a Linux Rootfs: missing etc/os-release"
        }
        require(File(rootfs, "usr").isDirectory || File(rootfs, "bin").isDirectory) {
            "Archive is not a Linux Rootfs: missing usr/ or bin/"
        }
        val shellCandidates = listOf("bin/sh", "usr/bin/sh")
        require(shellCandidates.any { File(rootfs, it).canExecute() }) {
            "Rootfs does not contain an executable /bin/sh"
        }
    }

    /**
     * Official Ubuntu, WSL and Linux Containers directories publish a
     * SHA256SUMS file beside the archive. Verify it when available; custom
     * HTTPS mirrors without a checksum manifest remain importable.
     */
    private fun verifyChecksumIfAvailable(
        archiveUrl: String,
        archive: File,
        expectedSha256: String?,
    ) {
        if (expectedSha256 != null) {
            require(expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
                "Invalid expected Rootfs SHA-256 value"
            }
            val actual = archive.sha256()
            require(actual.equals(expectedSha256, ignoreCase = true)) {
                "Rootfs SHA-256 mismatch: expected $expectedSha256, got $actual"
            }
            return
        }
        val cleanUrl = archiveUrl.substringBefore('?').substringBefore('#')
        val checksumUrl = cleanUrl.substringBeforeLast('/') + "/SHA256SUMS"
        val connection = URL(checksumUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.instanceFollowRedirects = true
        try {
            val responseCode = connection.responseCode
            // Every archive exposed by the bundled Rootfs catalogue is expected
            // to have a source-published checksum manifest. Missing manifests are
            // integrity failures, not permission to install an unverified archive.
            if (responseCode == HttpURLConnection.HTTP_NOT_FOUND ||
                responseCode == HttpURLConnection.HTTP_GONE
            ) {
                throw IllegalStateException(
                    "Required Rootfs SHA256SUMS manifest is missing: $checksumUrl"
                )
            }
            require(responseCode in 200..299) {
                "Unable to retrieve Rootfs SHA256SUMS: HTTP $responseCode"
            }
            val manifest = connection.inputStream.bufferedReader().use { it.readText() }
            val archiveName = URL(cleanUrl).path.substringAfterLast('/')
            val expected = manifest.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .firstNotNullOfOrNull { line ->
                    val parts = line.split(Regex("\\s+"), limit = 2)
                    if (parts.size != 2) return@firstNotNullOfOrNull null
                    val listedName = parts[1].removePrefix("*").substringAfterLast('/')
                    parts[0].takeIf {
                        listedName == archiveName && it.matches(Regex("[a-fA-F0-9]{64}"))
                    }
                } ?: throw IllegalStateException(
                    "SHA256SUMS is available but does not contain $archiveName"
                )
            val actual = archive.sha256()
            if (!actual.equals(expected, ignoreCase = true)) {
                throw IllegalStateException(
                    "Rootfs SHA-256 mismatch: expected $expected, got $actual"
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun download(
        url: String,
        target: File,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        target.parentFile?.mkdirs()
        val existingBytes = target.takeIf(File::isFile)?.length() ?: 0L
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        if (existingBytes > 0L) {
            connection.setRequestProperty("Range", "bytes=$existingBytes-")
        }
        try {
            val code = connection.responseCode
            if (code == 416) {
                val total = Regex("""^bytes \*/(\d+)$""")
                    .matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (total == existingBytes) return // The retained partial is already complete.
                target.delete()
                throw IOException("Rootfs server rejected the resume range; partial download was reset")
            }
            require(code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_PARTIAL) {
                "Rootfs download failed: HTTP $code"
            }

            val append = code == HttpURLConnection.HTTP_PARTIAL
            val offset = if (append) {
                val range = Regex("""^bytes (\d+)-(\d+)/(\d+|\*)$""")
                    .matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: throw IOException("Server returned an invalid Content-Range for Rootfs resume")
                val rangeStart = range.groupValues[1].toLong()
                require(rangeStart == existingBytes) {
                    "Rootfs resume offset mismatch: expected $existingBytes, got $rangeStart"
                }
                existingBytes
            } else {
                0L // The server ignored Range; restart safely instead of appending a full body.
            }
            val responseBytes = connection.contentLengthLong.takeIf { it >= 0L }
            val rangeTotal = connection.getHeaderField("Content-Range")
                ?.let { Regex("""^bytes \d+-\d+/(\d+)$""").matchEntire(it)?.groupValues?.get(1)?.toLongOrNull() }
            val totalBytes = rangeTotal ?: responseBytes?.let { offset + it }

            connection.inputStream.use { input ->
                FileOutputStream(target, append).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var bytesRead = offset
                    var lastReportBytes = offset
                    while (true) {
                        checkInterrupted()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        bytesRead += read
                        if (bytesRead - lastReportBytes >= PROGRESS_STEP_BYTES || bytesRead == totalBytes) {
                            lastReportBytes = bytesRead
                            onProgress(
                                RuntimeRootfsInstallProgress(
                                    stage = RuntimeRootfsInstallStage.DOWNLOADING,
                                    bytesRead = bytesRead,
                                    totalBytes = totalBytes,
                                )
                            )
                        }
                    }
                    output.fd.sync()
                    require(totalBytes == null || bytesRead == totalBytes) {
                        "Rootfs download is incomplete: expected $totalBytes bytes, received $bytesRead"
                    }
                    if (bytesRead == offset) {
                        onProgress(
                            RuntimeRootfsInstallProgress(
                                stage = RuntimeRootfsInstallStage.DOWNLOADING,
                                bytesRead = bytesRead,
                                totalBytes = totalBytes,
                            )
                        )
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    internal fun extractTar(
        archive: File,
        targetDir: File,
        format: ArchiveFormat = ArchiveFormat.fromFile(archive),
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        val directoryModes = linkedMapOf<File, Int>()
        val pendingHardLinks = mutableListOf<PendingHardLink>()
        format.wrapStream(BufferedInputStream(archive.inputStream())).use { input ->
            var entries = 0
            var pendingName: String? = null
            var pendingLinkName: String? = null
            while (true) {
                checkInterrupted()
                val rawHeader = input.readTarHeader() ?: break
                val header = rawHeader.copy(
                    name = pendingName ?: rawHeader.name,
                    linkName = pendingLinkName ?: rawHeader.linkName,
                )
                pendingName = null
                pendingLinkName = null
                if (header.name.isBlank()) {
                    input.skipFully(header.size.paddedTarSize())
                    continue
                }
                if (header.type == TarEntryType.LONG_NAME) {
                    pendingName = input.readExactly(header.size).toString(Charsets.UTF_8).trimEnd('\u0000', '\n')
                    input.skipFully(header.size.paddingSize())
                    continue
                }
                if (header.type == TarEntryType.LONG_LINK) {
                    pendingLinkName = input.readExactly(header.size).toString(Charsets.UTF_8).trimEnd('\u0000', '\n')
                    input.skipFully(header.size.paddingSize())
                    continue
                }
                if (header.type == TarEntryType.PAX) {
                    val pax = parsePax(input.readExactly(header.size).toString(Charsets.UTF_8))
                    pendingName = pax["path"]
                    pendingLinkName = pax["linkpath"]
                    input.skipFully(header.size.paddingSize())
                    continue
                }
                // Match terminal:app's init-glibc-host.sh: Android app sandboxes
                // cannot restore the device nodes shipped in Ubuntu WSL Rootfs archives.
                // Exclude the complete guest /dev subtree before creating any host paths.
                if (header.name == "dev" || header.name.startsWith("dev/")) {
                    input.skipFully(header.size.paddedTarSize())
                    entries++
                    onProgress(
                        RuntimeRootfsInstallProgress(
                            stage = RuntimeRootfsInstallStage.EXTRACTING,
                            entriesExtracted = entries,
                            currentEntry = header.name,
                        )
                    )
                    continue
                }

                val target = targetDir.safeResolve(header.name)
                target.parentFile?.mkdirs()
                when (header.type) {
                    TarEntryType.DIRECTORY -> {
                        check(target.isDirectory || target.mkdirs()) {
                            "Unable to create Rootfs directory: ${target.absolutePath}"
                        }
                        directoryModes[target] = header.mode
                    }
                    TarEntryType.SYMLINK -> createSymlink(targetDir, target, header.linkName)
                    TarEntryType.HARDLINK -> pendingHardLinks += PendingHardLink(target, header.linkName)
                    TarEntryType.FILE -> {
                        target.outputStream().use { output ->
                            input.copyExactly(output, header.size)
                        }
                        target.applyMode(header.mode)
                    }

                    // LONG_NAME/LONG_LINK/PAX 已在上方 continue, 这里只有 OTHER 可达;
                    // 数据区统一由下方的非 FILE skip 跳过, 这里再 skip 会双重跳过导致后续 header 错位
                    TarEntryType.LONG_NAME,
                    TarEntryType.LONG_LINK,
                    TarEntryType.PAX,
                    TarEntryType.OTHER -> Unit
                }
                if (header.type != TarEntryType.FILE) {
                    input.skipFully(header.size)
                }
                input.skipFully(header.size.paddingSize())
                // terminal:app extracts with tar -m: archive timestamps are not
                // restored because they are meaningless for app-private storage.
                entries++
                onProgress(
                    RuntimeRootfsInstallProgress(
                        stage = RuntimeRootfsInstallStage.EXTRACTING,
                        entriesExtracted = entries,
                        currentEntry = header.name,
                    )
                )
            }
            resolvePendingHardLinks(targetDir, pendingHardLinks)
        }
        // Restore directory permissions only after all children have been
        // created, otherwise restrictive parent modes can break extraction.
        directoryModes.forEach { (directory, mode) -> directory.applyMode(mode) }

        // /dev is provided by the host backend at session startup. Keep only
        // the mount points required by Linux userspace, as terminal:app does.
        listOf("dev/pts", "dev/shm").forEach { path ->
            val directory = File(targetDir, path)
            check(directory.isDirectory || directory.mkdirs()) {
                "Unable to create Rootfs device mount point: ${directory.absolutePath}"
            }
        }
    }

    private fun createSymlink(root: File, target: File, linkName: String) {
        require(linkName.isNotBlank()) { "Rootfs symlink target is blank: ${target.path}" }
        require(!linkName.contains('\u0000')) { "Rootfs symlink target contains an invalid character" }

        // Absolute symlink targets in a Linux archive are guest-root absolute,
        // not Android-host absolute. Store them as relative links inside the
        // extracted tree so canonical path checks never resolve into /system,
        // /usr or another directory on the Android host.
        val rootPath = root.canonicalFile.toPath()
        val linkPath = target.absoluteFile.toPath().normalize()
        val linkParent = requireNotNull(linkPath.parent) {
            "Rootfs symlink has no parent directory: ${target.path}"
        }
        val resolvedTarget = if (File(linkName).isAbsolute) {
            val guestPath = java.nio.file.Paths.get(linkName).normalize()
            rootPath.resolve(guestPath.toString().removePrefix(File.separator)).normalize()
        } else {
            linkParent.resolve(linkName).normalize()
        }
        require(resolvedTarget.startsWith(rootPath)) {
            "Symlink escapes rootfs: ${target.name} -> $linkName"
        }
        val relativeTarget = linkParent.relativize(resolvedTarget)
        Files.deleteIfExists(target.toPath())
        Files.createSymbolicLink(target.toPath(), relativeTarget)
    }

    private fun resolvePendingHardLinks(root: File, pending: MutableList<PendingHardLink>) {
        var unresolved = pending.toMutableList()
        while (unresolved.isNotEmpty()) {
            var resolvedAny = false
            val nextPass = mutableListOf<PendingHardLink>()
            unresolved.forEach { link ->
                val source = root.safeResolve(link.linkName)
                if (Files.exists(source.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    createHardLink(source, link.target)
                    resolvedAny = true
                } else {
                    nextPass += link
                }
            }
            if (!resolvedAny) {
                val missing = nextPass.joinToString { "${it.target.name} -> ${it.linkName}" }
                throw IOException("Rootfs archive contains unresolved hard links: $missing")
            }
            unresolved = nextPass
        }
        pending.clear()
    }

    private fun createHardLink(source: File, target: File) {
        target.parentFile?.mkdirs()
        Files.deleteIfExists(target.toPath())
        runCatching {
            Files.createLink(target.toPath(), source.toPath())
        }.recoverCatching { error ->
            if (error !is IOException &&
                error !is UnsupportedOperationException &&
                error !is SecurityException
            ) {
                throw error
            }
            source.copyTo(target, overwrite = true)
            target.setReadable(source.canRead(), false)
            target.setWritable(source.canWrite(), true)
            target.setExecutable(source.canExecute(), false)
        }.getOrThrow()
    }

    private data class PendingHardLink(
        val target: File,
        val linkName: String,
    )

    private fun InputStream.readTarHeader(): TarHeader? {
        val header = ByteArray(TAR_BLOCK_SIZE)
        val read = readFullyOrEnd(header)
        if (read == 0) return null
        if (read < TAR_BLOCK_SIZE) throw EOFException("Unexpected EOF while reading tar header")
        if (header.all { it == 0.toByte() }) return null

        val expectedChecksum = header.octal(148, 8)
        val actualChecksum = header.indices.sumOf { index ->
            if (index in 148..155) 0x20 else header[index].toInt() and 0xff
        }.toLong()
        require(expectedChecksum == actualChecksum) {
            "Invalid tar header checksum: expected $expectedChecksum, got $actualChecksum"
        }

        val name = header.string(0, 100)
        val prefix = header.string(345, 155)
        val fullName = listOf(prefix, name)
            .filter { it.isNotBlank() }
            .joinToString("/")
        return TarHeader(
            name = normalizeTarPath(fullName),
            mode = header.octal(100, 8).toInt(),
            size = header.octal(124, 12),
            modTime = header.octal(136, 12),
            type = when (header[156].toInt().toChar()) {
                '0', '\u0000' -> TarEntryType.FILE
                '5' -> TarEntryType.DIRECTORY
                '2' -> TarEntryType.SYMLINK
                '1' -> TarEntryType.HARDLINK
                'L' -> TarEntryType.LONG_NAME
                'K' -> TarEntryType.LONG_LINK
                'x' -> TarEntryType.PAX
                else -> TarEntryType.OTHER
            },
            linkName = header.string(157, 100),
        )
    }

    private fun parsePax(text: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var index = 0
        while (index < text.length) {
            val space = text.indexOf(' ', index)
            if (space < 0) break
            val length = text.substring(index, space).toIntOrNull() ?: break
            val end = (index + length).coerceAtMost(text.length)
            val record = text.substring(space + 1, end).trimEnd('\n')
            val equals = record.indexOf('=')
            if (equals > 0) {
                result[record.substring(0, equals)] = record.substring(equals + 1)
            }
            index += length
        }
        return result
    }

    // 协程取消时调用方通过 runInterruptible 将取消转成线程中断, 这里在阻塞循环中检测并尽早退出,
    // 避免离开页面后仍继续下载/解压并向已清空的 StateFlow 推送进度
    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Rootfs install cancelled")
        }
    }

    private fun InputStream.copyExactly(output: java.io.OutputStream, bytes: Long) {
        val buffer = ByteArray(BUFFER_SIZE)
        var remaining = bytes
        while (remaining > 0) {
            checkInterrupted()
            val read = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw EOFException("Unexpected EOF while extracting tar entry")
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun InputStream.readExactly(bytes: Long): ByteArray {
        require(bytes <= Int.MAX_VALUE) { "Tar entry is too large to buffer: $bytes" }
        val buffer = ByteArray(bytes.toInt())
        val read = readFullyOrEnd(buffer)
        if (read != buffer.size) throw EOFException("Unexpected EOF while reading tar entry")
        return buffer
    }

    private fun InputStream.skipFully(bytes: Long) {
        var remaining = bytes
        while (remaining > 0) {
            checkInterrupted()
            val skipped = skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else if (read() >= 0) {
                remaining--
            } else {
                throw EOFException("Unexpected EOF while skipping tar data")
            }
        }
    }

    private fun InputStream.readFullyOrEnd(buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val read = read(buffer, offset, buffer.size - offset)
            if (read < 0) break
            offset += read
        }
        return offset
    }

    private fun File.safeResolve(path: String): File {
        val normalized = normalizeTarPath(path)
        val root = canonicalFile
        val target = File(root, normalized).canonicalFile
        require(target.path == root.path || target.path.startsWith(root.path + File.separator)) {
            "Rootfs entry escapes target directory: $path"
        }
        return target
    }

    private fun File.applyMode(mode: Int) {
        setReadable(mode and 0b100_000_000 != 0, false)
        setWritable(mode and 0b010_000_000 != 0, true)
        setExecutable(mode and 0b001_000_000 != 0, false)
    }

    private fun normalizeTarPath(path: String): String {
        val raw = path.replace('\\', '/').trim()
        require(raw.isNotEmpty()) { "Rootfs entry path is blank" }
        require(!raw.contains('\u0000')) { "Rootfs entry path contains invalid character" }
        require(!raw.startsWith('/')) { "Absolute Rootfs archive entry is not allowed: $path" }
        val segments = raw.split('/').filter { it.isNotEmpty() && it != "." }
        require(segments.none { it == ".." }) {
            "Rootfs entry escapes target directory: $path"
        }
        return segments.joinToString("/")
    }

    private fun ByteArray.string(offset: Int, length: Int): String {
        val end = (offset until offset + length)
            .firstOrNull { this[it] == 0.toByte() }
            ?: (offset + length)
        return copyOfRange(offset, end).toString(Charsets.UTF_8).trim()
    }

    private fun ByteArray.octal(offset: Int, length: Int): Long {
        val value = string(offset, length)
            .trim()
            .lowercase(Locale.US)
            .trimEnd('\u0000')
        return if (value.isBlank()) 0L else value.toLong(8)
    }

    private fun Long.paddingSize(): Long = (TAR_BLOCK_SIZE - (this % TAR_BLOCK_SIZE)).let {
        if (it == TAR_BLOCK_SIZE.toLong()) 0L else it
    }

    private fun Long.paddedTarSize(): Long = this + paddingSize()

    private data class TarHeader(
        val name: String,
        val mode: Int,
        val size: Long,
        val modTime: Long,
        val type: TarEntryType,
        val linkName: String,
    )

    private enum class TarEntryType {
        FILE,
        DIRECTORY,
        SYMLINK,
        HARDLINK,
        LONG_NAME,
        LONG_LINK,
        PAX,
        OTHER,
    }

    enum class ArchiveFormat(val extension: String) {
        TAR_GZ("tar.gz") {
            override fun wrapStream(input: InputStream): InputStream = GZIPInputStream(input)
        },
        TAR_XZ("tar.xz") {
            override fun wrapStream(input: InputStream): InputStream = XZInputStream(input)
        };

        abstract fun wrapStream(input: InputStream): InputStream

        companion object {
            fun fromUrl(url: String): ArchiveFormat {
                val path = url.substringBefore('?').substringBefore('#')
                require(
                    path.endsWith(".tar.gz") || path.endsWith(".tar.xz") ||
                        path.endsWith(".tgz") || path.endsWith(".txz") || path.endsWith(".wsl")
                ) { "Unsupported Rootfs archive format: $path" }
                return when {
                    path.endsWith(".tar.xz") || path.endsWith(".txz") -> TAR_XZ
                    else -> TAR_GZ
                }
            }

            fun fromFile(file: File): ArchiveFormat = fromUrl(file.name)
        }
    }

    companion object {
        private const val TAR_BLOCK_SIZE = 512
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 512 * 1024
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 60_000
    }
}
