package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
    downloadArchive: ((String, File, (RuntimeRootfsInstallProgress) -> Unit) -> Unit)? = null,
    verifyArchive: ((String, File, String?) -> Unit)? = null,
) {
    private val archiveDownloader: (String, File, (RuntimeRootfsInstallProgress) -> Unit) -> Unit =
        downloadArchive ?: { sourceUrl, target, progress -> download(sourceUrl, target, progress) }
    private val archiveVerifier: (String, File, String?) -> Unit =
        verifyArchive ?: { sourceUrl, archiveFile, digest ->
            verifyChecksumIfAvailable(sourceUrl, archiveFile, digest)
        }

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
        val completionMarker = File(tempDir, "rootfs.${format.extension}.$sourceKey.complete")
        val stagingDir = File(tempDir, "rootfs-staging")
        val backupDir = File(tempDir, "rootfs-previous")
        val activationMarker = File(tempDir, "rootfs-activation.state")
        val linuxDir = File(rootfsBaseDirectory, root)

        var installationCommitted = false
        try {
            recoverInterruptedActivation(linuxDir, backupDir, activationMarker)
            stagingDir.deleteRecursively()
            check(stagingDir.mkdirs()) { "Unable to create Rootfs staging directory" }

            // A completed archive is durable input, independent from the disposable
            // extraction directory. Keep it across process death and extraction retries.
            if (isDownloadComplete(archive, completionMarker, sourceKey)) {
                onProgress(
                    RuntimeRootfsInstallProgress(
                        stage = RuntimeRootfsInstallStage.DOWNLOADING,
                        bytesRead = archive.length(),
                        totalBytes = archive.length(),
                    ),
                )
            } else {
                completionMarker.delete()
                archiveDownloader(archiveUrl, archive, onProgress)
                writeDownloadComplete(archive, completionMarker, sourceKey)
            }

            try {
                verifyArchiveWithRetry(archiveUrl, archive, expectedSha256)
            } catch (failure: IllegalStateException) {
                if (failure.message.orEmpty().contains("SHA-256 mismatch")) {
                    archive.delete()
                    completionMarker.delete()
                }
                throw failure
            }

            // Extraction failures must never discard a checksum-verified archive.
            // Only staging is disposable; a retry starts extraction from the same bytes.
            extractTar(archive, stagingDir, format, onProgress)
            validateRootfsLayout(stagingDir)

            check(!backupDir.exists()) {
                "An unrecovered Rootfs backup exists at ${backupDir.absolutePath}"
            }
            writeActivationState(activationMarker, "PREPARED")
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
                writeActivationState(activationMarker, "COMMITTED")
                installationCommitted = true
            } catch (failure: Throwable) {
                if (!installationCommitted) {
                    linuxDir.deleteRecursively()
                    if (backupDir.exists()) {
                        check(backupDir.renameTo(linuxDir)) {
                            "Rootfs activation failed and the previous Rootfs could not be restored; backup retained at ${backupDir.absolutePath}"
                        }
                    }
                    check(activationMarker.delete() || !activationMarker.exists()) {
                        "Rootfs activation failed; recovery marker retained at ${activationMarker.absolutePath}"
                    }
                }
                throw failure
            }
            onProgress(RuntimeRootfsInstallProgress(stage = RuntimeRootfsInstallStage.INSTALLED))
        } finally {
            if (installationCommitted) {
                archive.delete()
                completionMarker.delete()
            }
            stagingDir.deleteRecursively()
            if (installationCommitted) {
                if (backupDir.exists()) backupDir.deleteRecursively()
                if (!backupDir.exists()) activationMarker.delete()
            }
        }
    }

    internal fun recoverInterruptedActivation(
        linuxDirectory: File,
        backupDirectory: File,
        marker: File,
    ) {
        if (!marker.isFile) {
            if (backupDirectory.exists() && !linuxDirectory.exists()) {
                check(backupDirectory.renameTo(linuxDirectory)) {
                    "Unable to restore interrupted Rootfs backup: ${backupDirectory.absolutePath}"
                }
            } else {
                check(!backupDirectory.exists()) {
                    "Rootfs backup exists without an activation journal; refusing to delete either copy"
                }
            }
            return
        }

        val state = runCatching { marker.readText(Charsets.UTF_8).trim() }
            .getOrElse { throw IOException("Unable to read Rootfs activation journal", it) }
        when (state) {
            "COMMITTED" -> {
                if (!linuxDirectory.exists() && backupDirectory.exists()) {
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Committed Rootfs is missing and the previous Rootfs could not be restored"
                    }
                } else if (!linuxDirectory.exists()) {
                    throw IOException(
                        "Committed Rootfs and its previous backup are both missing; activation journal retained"
                    )
                } else if (backupDirectory.exists()) {
                    check(backupDirectory.deleteRecursively() || !backupDirectory.exists()) {
                        "Committed Rootfs is active but its previous backup could not be cleaned"
                    }
                }
            }

            "PREPARED" -> {
                if (backupDirectory.exists()) {
                    linuxDirectory.deleteRecursively()
                    check(backupDirectory.renameTo(linuxDirectory)) {
                        "Unable to roll back interrupted Rootfs activation"
                    }
                }
            }

            else -> throw IOException(
                "Unknown Rootfs activation journal state '$state'; preserving all files for manual recovery"
            )
        }
        check(marker.delete() || !marker.exists()) {
            "Unable to clear recovered Rootfs activation journal"
        }
    }

    internal fun writeActivationState(marker: File, state: String) {
        require(state == "PREPARED" || state == "COMMITTED")
        val temporary = File(marker.parentFile, marker.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(state.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            // Replace the journal atomically so a crash observes either the old
            // PREPARED state or the new COMMITTED state, never an absent journal.
            check(temporary.renameTo(marker)) {
                "Unable to persist Rootfs activation journal"
            }
        } finally {
            temporary.delete()
        }
    }

    internal fun isDownloadComplete(archive: File, marker: File, sourceKey: String): Boolean {
        if (!archive.isFile || archive.length() <= 0L || !marker.isFile) return false
        val expected = "$sourceKey:${archive.length()}"
        return runCatching { marker.readText(Charsets.UTF_8).trim() == expected }.getOrDefault(false)
    }

    internal fun writeDownloadComplete(archive: File, marker: File, sourceKey: String) {
        require(archive.isFile && archive.length() > 0L) {
            "Rootfs download produced an empty archive"
        }
        val temporary = File(marker.parentFile, marker.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write("$sourceKey:${archive.length()}".toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            // renameTo maps to an atomic same-filesystem rename on Android/Linux;
            // do not delete the previous marker first, or a process death would leave a gap.
            check(temporary.renameTo(marker)) {
                "Unable to persist Rootfs download completion marker"
            }
        } finally {
            temporary.delete()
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
     * Rootfs archives must be authenticated by an explicitly supplied digest
     * or by the source-published SHA256SUMS manifest. A missing manifest is
     * treated as an integrity failure.
     */
    private fun verifyArchiveWithRetry(
        archiveUrl: String,
        archive: File,
        expectedSha256: String?,
    ) {
        var retry = 0
        var delayMillis = INITIAL_RETRY_DELAY_MS
        while (true) {
            checkInterrupted()
            try {
                archiveVerifier(archiveUrl, archive, expectedSha256)
                return
            } catch (failure: IOException) {
                if (retry >= MAX_DOWNLOAD_RETRIES) throw failure
                retry++
                Thread.sleep(delayMillis)
                delayMillis = (delayMillis * 2L).coerceAtMost(MAX_RETRY_DELAY_MS)
            }
        }
    }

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
            check(actual.equals(expectedSha256, ignoreCase = true)) {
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
            if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                throw IOException("Transient Rootfs checksum-manifest failure: HTTP $responseCode")
            }
            if (responseCode !in 200..299) {
                throw IllegalStateException("Unable to retrieve Rootfs SHA256SUMS: HTTP $responseCode")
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
        var retry = 0
        var delayMillis = INITIAL_RETRY_DELAY_MS
        while (true) {
            checkInterrupted()
            try {
                downloadOnce(url, target, onProgress)
                return
            } catch (failure: IOException) {
                if (retry >= MAX_DOWNLOAD_RETRIES) throw failure
                retry++
                Thread.sleep(delayMillis)
                delayMillis = (delayMillis * 2L).coerceAtMost(MAX_RETRY_DELAY_MS)
            }
        }
    }

    private fun downloadOnce(
        url: String,
        target: File,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        target.parentFile?.let { parent ->
            check(parent.isDirectory || parent.mkdirs()) {
                "Unable to create Rootfs download directory: ${parent.absolutePath}"
            }
        }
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
            if (code == 408 || code == 429 || code in 500..599) {
                throw IOException("Transient Rootfs download failure: HTTP $code")
            }
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("Rootfs download failed: HTTP $code")
            }

            val append = code == HttpURLConnection.HTTP_PARTIAL
            var rangeEnd: Long? = null
            var rangeTotal: Long? = null
            val offset = if (append) {
                val range = Regex("""^bytes (\d+)-(\d+)/(\d+|\*)$""")
                    .matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: rejectResumeRange(target, "Server returned an invalid Content-Range for Rootfs resume")
                val rangeStart = range.groupValues[1].toLong()
                rangeEnd = range.groupValues[2].toLong()
                rangeTotal = range.groupValues[3].takeIf { it != "*" }?.toLong()
                if (rangeStart != existingBytes) {
                    rejectResumeRange(
                        target,
                        "Rootfs resume offset mismatch: expected $existingBytes, got $rangeStart",
                    )
                }
                if (rangeEnd!! < rangeStart) {
                    rejectResumeRange(target, "Server returned an invalid Rootfs resume byte range")
                }
                if (rangeTotal != null && rangeEnd!! >= rangeTotal!!) {
                    rejectResumeRange(target, "Server returned an invalid Rootfs resume total")
                }
                if (rangeTotal != null && rangeEnd != rangeTotal!! - 1L) {
                    rejectResumeRange(target, "Server returned an incomplete Rootfs resume range")
                }
                existingBytes
            } else {
                0L // The server ignored Range; restart safely instead of appending a full body.
            }
            val responseBytes = connection.contentLengthLong.takeIf { it >= 0L }
            if (append && responseBytes != null && responseBytes != rangeEnd!! - offset + 1L) {
                rejectResumeRange(target, "Rootfs resume Content-Length does not match Content-Range")
            }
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
                    if (totalBytes != null && bytesRead != totalBytes) {
                        throw IOException(
                            "Rootfs download is incomplete: expected $totalBytes bytes, received $bytesRead"
                        )
                    }
                    if (append && rangeEnd != null && bytesRead != rangeEnd!! + 1L) {
                        throw IOException("Rootfs resume ended before the advertised Content-Range boundary")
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

    private fun rejectResumeRange(target: File, message: String): Nothing {
        target.delete()
        throw IOException(message)
    }

    internal fun extractTar(
        archive: File,
        targetDir: File,
        format: ArchiveFormat = ArchiveFormat.fromFile(archive),
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        RuntimeRootfsArchiveExtractor().extract(
            archive = archive,
            targetDirectory = targetDir,
            format = format,
            onEntry = { count, name ->
                onProgress(
                    RuntimeRootfsInstallProgress(
                        stage = RuntimeRootfsInstallStage.EXTRACTING,
                        entriesExtracted = count,
                        currentEntry = name,
                    ),
                )
            },
        )
    }

    // 协程取消时调用方通过 runInterruptible 将取消转成线程中断, 这里在阻塞循环中检测并尽早退出,
    // 避免离开页面后仍继续下载/解压并向已清空的 StateFlow 推送进度
    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Rootfs install cancelled")
        }
    }

    enum class ArchiveFormat(val extension: String) {
        TAR_GZ("tar.gz") {
            override fun wrapStream(input: InputStream): InputStream =
                org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream(input)
        },
        TAR_XZ("tar.xz") {
            override fun wrapStream(input: InputStream): InputStream =
                org.apache.commons.compress.compressors.xz.XZCompressorInputStream.builder()
                    .setInputStream(input)
                    .setMemoryLimitKiB(XZ_MEMORY_LIMIT_KIB)
                    .get()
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
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 512 * 1024
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_DOWNLOAD_RETRIES = 3
        private const val INITIAL_RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRY_DELAY_MS = 8_000L
        private const val XZ_MEMORY_LIMIT_KIB = 128 * 1024
    }
}
