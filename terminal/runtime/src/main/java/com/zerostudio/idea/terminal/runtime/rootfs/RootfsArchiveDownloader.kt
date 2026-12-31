package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong

enum class RootfsArchiveTransferStage {
    DOWNLOADING_ARCHIVE,
    DOWNLOADING_CHECKSUM,
    VERIFYING_ARCHIVE,
}

data class RootfsArchiveTransferProgress(
    val stage: RootfsArchiveTransferStage,
    val bytesRead: Long = 0L,
    val totalBytes: Long? = null,
    val message: String? = null,
    val bytesPerSecond: Long = 0L,
    val etaSeconds: Long? = null,
)

enum class RootfsChecksumState {
    VERIFIED,
    VERIFIED_FROM_CATALOG,
    SKIPPED_MISSING,
}

data class RootfsChecksumDecision(
    val digest: String?,
    val state: RootfsChecksumState,
)

object RootfsChecksumPolicy {
    fun resolve(expectedSha256: String?, manifestSha256: String?): RootfsChecksumDecision {
        expectedSha256?.let {
            require(it.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid catalog SHA-256 value" }
        }
        manifestSha256?.let {
            require(it.matches(Regex("[a-fA-F0-9]{64}"))) { "Invalid manifest SHA-256 value" }
        }
        if (expectedSha256 != null && manifestSha256 != null &&
            !expectedSha256.equals(manifestSha256, ignoreCase = true)
        ) {
            throw IOException("Catalog SHA-256 conflicts with downloaded SHA256SUMS")
        }
        return when {
            manifestSha256 != null -> RootfsChecksumDecision(manifestSha256, RootfsChecksumState.VERIFIED)
            expectedSha256 != null -> RootfsChecksumDecision(expectedSha256, RootfsChecksumState.VERIFIED_FROM_CATALOG)
            else -> RootfsChecksumDecision(null, RootfsChecksumState.SKIPPED_MISSING)
        }
    }
}

data class RootfsArchiveDownload(
    val archive: File,
    val archiveSha256: String,
    val checksumManifest: File?,
    val checksumState: RootfsChecksumState,
)

interface RootfsArchiveTransfer {
    fun cleanup(archiveUrl: String, checksumUrl: String?) = Unit
    fun downloadAndVerify(
        archiveUrl: String,
        checksumUrl: String?,
        archiveFileName: String,
        expectedSha256: String?,
        onProgress: (RootfsArchiveTransferProgress) -> Unit = {},
    ): RootfsArchiveDownload
}

object RootfsChecksumManifest {
    fun parseDigest(content: String, archiveFileName: String): String? =
        content.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (line.length < 66) return@mapNotNull null
            val digest = line.substring(0, 64)
            if (!Regex("[a-fA-F0-9]{64}").matches(digest)) return@mapNotNull null
            val listedName = line.substring(64).trim().removePrefix("*").trim()
                .replace('\\', '/').substringAfterLast('/')
            digest.takeIf { listedName == archiveFileName }
        }.firstOrNull()
}

/**
 * High-speed, resilient Rootfs archive downloader.
 * - Uses Accept-Encoding: identity and 256 KiB buffers for full throughput & valid Range offsets.
 * - Automatically uses 4 parallel Range segments for archives >= 8 MiB when the server supports
 *   Accept-Ranges: bytes and supplies ETag/Last-Modified, with per-segment crash resume.
 * - Falls back seamlessly to single-stream resumable download (Range + If-Range).
 */
class RootfsArchiveDownloader private constructor(
    private val workspaceDirectory: File,
    private val connectTimeoutMillis: Int,
    private val readTimeoutMillis: Int,
    private val allowHttpForTests: Boolean,
    private val parallelSegments: Int,
) : RootfsArchiveTransfer {
    constructor(
        workspaceDirectory: File,
        connectTimeoutMillis: Int = DEFAULT_CONNECT_TIMEOUT_MILLIS,
        readTimeoutMillis: Int = DEFAULT_READ_TIMEOUT_MILLIS,
        parallelSegments: Int = DEFAULT_PARALLEL_SEGMENTS,
    ) : this(workspaceDirectory, connectTimeoutMillis, readTimeoutMillis, false, parallelSegments.coerceIn(1, 8))

    internal constructor(
        workspaceDirectory: File,
        allowHttpForTests: Boolean,
    ) : this(workspaceDirectory, DEFAULT_CONNECT_TIMEOUT_MILLIS, DEFAULT_READ_TIMEOUT_MILLIS, allowHttpForTests, DEFAULT_PARALLEL_SEGMENTS)

    override fun downloadAndVerify(
        archiveUrl: String,
        checksumUrl: String?,
        archiveFileName: String,
        expectedSha256: String?,
        onProgress: (RootfsArchiveTransferProgress) -> Unit,
    ): RootfsArchiveDownload {
        validateUrl(archiveUrl, "Rootfs archive")
        require(archiveFileName.isNotBlank() && '/' !in archiveFileName && '\\' !in archiveFileName) {
            "Rootfs archive file name is invalid"
        }
        expectedSha256?.let { require(SHA256_PATTERN.matches(it)) { "Invalid expected Rootfs SHA-256 value" } }
        check(workspaceDirectory.isDirectory || workspaceDirectory.mkdirs()) {
            "Unable to create Rootfs download workspace: $workspaceDirectory"
        }

        val sourceKey = sha256(archiveUrl.toByteArray(Charsets.UTF_8)).take(32)
        val archive = File(workspaceDirectory, "rootfs-$sourceKey.archive")
        val archivePartial = File(workspaceDirectory, "rootfs-$sourceKey.archive.part")
        val archiveMetadata = File(workspaceDirectory, "rootfs-$sourceKey.archive.properties")
        val archiveComplete = File(workspaceDirectory, "rootfs-$sourceKey.archive.complete")

        val archiveIsReusable = isCompletedArchiveValid(archive, archiveComplete, sourceKey) ||
            recoverCompletedTransfer(archive, archivePartial, archiveMetadata, archiveComplete, sourceKey)
        var archiveDigest = if (archiveIsReusable) {
            onProgress(
                RootfsArchiveTransferProgress(
                    stage = RootfsArchiveTransferStage.DOWNLOADING_ARCHIVE,
                    bytesRead = archive.length(),
                    totalBytes = archive.length(),
                    message = "Reusing completed Rootfs archive",
                ),
            )
            readCompletedDigest(archiveComplete)
        } else {
            archiveComplete.delete()
            archive.delete()
            downloadFile(archiveUrl, sourceKey, archivePartial, archiveMetadata, archive, onProgress)
        }

        val resolvedChecksumUrl = checksumUrl?.takeIf(String::isNotBlank) ?: deriveChecksumUrl(archiveUrl)
        validateUrl(resolvedChecksumUrl, "Rootfs checksum manifest")
        onProgress(
            RootfsArchiveTransferProgress(
                stage = RootfsArchiveTransferStage.DOWNLOADING_CHECKSUM,
                message = "Retrieving optional SHA256SUMS manifest",
            ),
        )
        val manifest = downloadOptionalManifest(resolvedChecksumUrl, sourceKey, archiveFileName)

        onProgress(
            RootfsArchiveTransferProgress(
                stage = RootfsArchiveTransferStage.VERIFYING_ARCHIVE,
                bytesRead = archive.length(),
                totalBytes = archive.length(),
                message = "Verifying Rootfs archive SHA-256",
            ),
        )

        val manifestDigest = manifest?.let {
            RootfsChecksumManifest.parseDigest(it.readText(Charsets.UTF_8), archiveFileName)
        }
        if (manifest != null && manifestDigest == null) {
            throw IOException("SHA256SUMS was downloaded but does not contain the selected archive: $archiveFileName")
        }
        val checksumDecision = RootfsChecksumPolicy.resolve(expectedSha256, manifestDigest)
        val trustedDigest = checksumDecision.digest
        if (trustedDigest != null && !archiveDigest.equals(trustedDigest, ignoreCase = true)) {
            if (archiveIsReusable) {
                if (archive.exists() && !archive.delete()) {
                    throw IOException("Unable to invalidate stale cached Rootfs archive: $archive")
                }
                archiveComplete.delete()
                archiveDigest = downloadFile(archiveUrl, sourceKey, archivePartial, archiveMetadata, archive, onProgress)
            }
            if (!archiveDigest.equals(trustedDigest, ignoreCase = true)) {
                archive.delete()
                archiveComplete.delete()
                throw IOException("Rootfs SHA-256 mismatch: expected $trustedDigest, got $archiveDigest")
            }
        }
        return RootfsArchiveDownload(archive, archiveDigest, manifest, checksumDecision.state)
    }

    override fun cleanup(archiveUrl: String, checksumUrl: String?) {
        val sourceKey = sha256(archiveUrl.toByteArray(Charsets.UTF_8)).take(32)
        val checksumSource = checksumUrl?.takeIf(String::isNotBlank) ?: deriveChecksumUrl(archiveUrl)
        val checksumKey = sha256(checksumSource.toByteArray(Charsets.UTF_8)).take(32)
        for (i in 0 until 8) {
            File(workspaceDirectory, "rootfs-$sourceKey.seg.$i").delete()
        }
        // Keep the verified archive, its completion digest and the optional checksum manifest.
        // A later installation attempt must re-hash this file and extract it without downloading
        // the same multi-hundred-megabyte Rootfs again.
        listOf(
            "rootfs-$sourceKey.archive.part",
            "rootfs-$sourceKey.archive.properties",
            "rootfs-$sourceKey.archive.properties.tmp",
            "rootfs-$sourceKey.archive.assembling",
            "rootfs-$sourceKey.segments.properties",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS.part",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS.missing.tmp",
        ).forEach { File(workspaceDirectory, it).delete() }
    }

    private fun downloadFile(
        url: String,
        sourceKey: String,
        partial: File,
        metadataFile: File,
        destination: File,
        onProgress: (RootfsArchiveTransferProgress) -> Unit,
    ): String {
        val tracker = SpeedTracker()
        val emitProgress: (Long, Long?) -> Unit = { received, total ->
            val (rate, eta) = tracker.sample(received, total)
            onProgress(
                RootfsArchiveTransferProgress(
                    stage = RootfsArchiveTransferStage.DOWNLOADING_ARCHIVE,
                    bytesRead = received,
                    totalBytes = total,
                    bytesPerSecond = rate,
                    etaSeconds = eta,
                ),
            )
        }

        // Attempt parallel ranged download for large files if no single-stream partial exists.
        if (parallelSegments > 1 && !partial.exists()) {
            val probe = probeParallelSupport(url)
            if (probe != null && probe.totalBytes >= PARALLEL_MIN_BYTES && probe.validator != null) {
                val parallelDigest = runCatching {
                    downloadParallel(url, sourceKey, probe, destination, emitProgress)
                }.getOrNull()
                if (parallelDigest != null) {
                    writeCompletedMarker(destination, sourceKey, parallelDigest)
                    metadataFile.delete()
                    return parallelDigest
                }
            }
        }

        var attempt = 0
        var delayMillis = INITIAL_RETRY_DELAY_MILLIS
        var lastFailure: IOException? = null
        while (attempt < MAX_TRANSFER_ATTEMPTS) {
            checkInterrupted()
            try {
                transferSingleStream(url, sourceKey, partial, metadataFile, emitProgress)
                val actualDigest = partial.sha256()
                Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                writeCompletedMarker(destination, sourceKey, actualDigest)
                metadataFile.delete()
                return actualDigest
            } catch (failure: IOException) {
                lastFailure = failure
                attempt++
                if (attempt >= MAX_TRANSFER_ATTEMPTS) break
                Thread.sleep(delayMillis)
                delayMillis = (delayMillis * 2L).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
            }
        }
        throw lastFailure ?: IOException("Unable to download Rootfs archive")
    }

    private data class ParallelProbe(val totalBytes: Long, val validator: String?)

    private fun probeParallelSupport(url: String): ParallelProbe? = runCatching {
        val conn = openConnection(url).apply { requestMethod = "HEAD" }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            if (!allowHttpForTests && !conn.url.protocol.equals("https", true)) return null
            val acceptRanges = conn.getHeaderField("Accept-Ranges").orEmpty()
            val length = conn.contentLengthLong
            val validator = conn.getHeaderField("ETag")?.takeIf(String::isNotBlank)
                ?: conn.getHeaderField("Last-Modified")?.takeIf(String::isNotBlank)
            if (!acceptRanges.equals("bytes", true) || length <= 0L) return null
            ParallelProbe(length, validator)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun downloadParallel(
        url: String,
        sourceKey: String,
        probe: ParallelProbe,
        destination: File,
        onProgress: (Long, Long?) -> Unit,
    ): String {
        val segmentCount = parallelSegments
        val totalBytes = probe.totalBytes
        val chunkSize = (totalBytes + segmentCount - 1L) / segmentCount
        val segMeta = File(workspaceDirectory, "rootfs-$sourceKey.segments.properties")
        val existingMeta = readProperties(segMeta)
        val sameEntity = existingMeta.getProperty("validator") == probe.validator &&
            existingMeta.getProperty("totalBytes")?.toLongOrNull() == totalBytes
        val segmentFiles = List(segmentCount) { File(workspaceDirectory, "rootfs-$sourceKey.seg.$it") }
        if (!sameEntity) {
            segmentFiles.forEach { it.delete() }
            writePropertiesAtomically(
                segMeta,
                Properties().apply {
                    setProperty("sourceKey", sourceKey)
                    setProperty("totalBytes", totalBytes.toString())
                    probe.validator?.let { setProperty("validator", it) }
                },
            )
        }

        val totalReceived = AtomicLong(segmentFiles.sumOf { if (it.isFile) it.length() else 0L })
        val executor = Executors.newFixedThreadPool(segmentCount)
        try {
            val futures = mutableListOf<Future<*>>()
            for (index in 0 until segmentCount) {
                val start = index * chunkSize
                val end = minOf(start + chunkSize - 1L, totalBytes - 1L)
                val expectedSegLen = end - start + 1L
                val segFile = segmentFiles[index]
                if (segFile.isFile && segFile.length() == expectedSegLen) continue
                if (segFile.isFile && segFile.length() > expectedSegLen) segFile.delete()
                futures += executor.submit {
                    var segOffset = if (segFile.isFile) segFile.length() else 0L
                    var segAttempt = 0
                    while (segOffset < expectedSegLen) {
                        checkInterrupted()
                        val conn = openConnection(url)
                        conn.setRequestProperty("Range", "bytes=${start + segOffset}-$end")
                        probe.validator?.let { conn.setRequestProperty("If-Range", it) }
                        try {
                            val code = conn.responseCode
                            if (code != HttpURLConnection.HTTP_PARTIAL) {
                                throw IOException("Segment $index expected HTTP 206, got $code")
                            }
                            if (!allowHttpForTests && !conn.url.protocol.equals("https", true)) {
                                throw IOException("Redirect downgraded HTTPS")
                            }
                            val output = FileOutputStream(segFile, segOffset > 0L)
                            try {
                                conn.inputStream.use { input ->
                                    val buffer = ByteArray(BUFFER_SIZE)
                                    while (true) {
                                        checkInterrupted()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        output.write(buffer, 0, count)
                                        segOffset += count
                                        onProgress(totalReceived.addAndGet(count.toLong()), totalBytes)
                                    }
                                }
                            } finally {
                                try {
                                    output.fd.sync()
                                } finally {
                                    output.close()
                                }
                            }
                        } catch (error: IOException) {
                            segAttempt++
                            if (segAttempt >= MAX_TRANSFER_ATTEMPTS) throw error
                            Thread.sleep(INITIAL_RETRY_DELAY_MILLIS * segAttempt)
                        } finally {
                            conn.disconnect()
                        }
                    }
                    if (segFile.length() != expectedSegLen) {
                        throw IOException("Segment $index size mismatch: ${segFile.length()} != $expectedSegLen")
                    }
                }
            }
            futures.forEach { it.get() }
        } finally {
            executor.shutdownNow()
        }

        // Assemble segments into destination while computing SHA-256 in a single pass.
        val assembling = File(workspaceDirectory, "rootfs-$sourceKey.archive.assembling")
        val md = MessageDigest.getInstance("SHA-256")
        try {
            FileOutputStream(assembling).use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                segmentFiles.forEach { seg ->
                    seg.inputStream().use { input ->
                        while (true) {
                            checkInterrupted()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            md.update(buffer, 0, count)
                        }
                    }
                }
                output.fd.sync()
            }
            if (assembling.length() != totalBytes) {
                throw IOException("Assembled archive length mismatch: ${assembling.length()} != $totalBytes")
            }
            Files.move(assembling.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            segmentFiles.forEach { it.delete() }
            segMeta.delete()
            return md.digest().toHex()
        } finally {
            assembling.delete()
        }
    }

    private fun transferSingleStream(
        url: String,
        sourceKey: String,
        partial: File,
        metadataFile: File,
        onProgress: (Long, Long?) -> Unit,
    ) {
        partial.parentFile?.let {
            if (!it.isDirectory && !it.mkdirs()) throw IOException("Unable to create download directory: $it")
        }
        var existingBytes = if (partial.isFile) partial.length() else 0L
        var metadata = readProperties(metadataFile)
        if (existingBytes > 0L && metadata.getProperty("sourceKey") != sourceKey) {
            partial.delete(); metadataFile.delete(); existingBytes = 0L; metadata = Properties()
        }
        val validator = metadata.getProperty("etag")?.takeIf(String::isNotBlank)
            ?: metadata.getProperty("lastModified")?.takeIf(String::isNotBlank)
        if (existingBytes > 0L && validator == null) {
            partial.delete(); metadataFile.delete(); existingBytes = 0L; metadata = Properties()
        }

        val connection = openConnection(url)
        if (existingBytes > 0L) {
            connection.setRequestProperty("Range", "bytes=$existingBytes-")
            connection.setRequestProperty("If-Range", validator)
        }
        try {
            val responseCode = connection.responseCode
            if (!allowHttpForTests && !connection.url.protocol.equals("https", ignoreCase = true)) {
                throw IOException("Rootfs download redirect downgraded HTTPS")
            }
            if (responseCode == 416) {
                val total = CONTENT_RANGE_UNSATISFIED.matchEntire(
                    connection.getHeaderField("Content-Range").orEmpty(),
                )?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (existingBytes > 0L && total == existingBytes) return
                resetPartial(partial, metadataFile)
                throw IOException("Rootfs resume range is no longer valid; restarting transfer")
            }
            if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                throw IOException("Transient Rootfs download failure: HTTP $responseCode")
            }
            if (responseCode != HttpURLConnection.HTTP_OK && responseCode != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("Rootfs archive download failed: HTTP $responseCode")
            }

            val append = responseCode == HttpURLConnection.HTTP_PARTIAL
            val responseEtag = connection.getHeaderField("ETag")?.takeIf(String::isNotBlank)
            val responseLastModified = connection.getHeaderField("Last-Modified")?.takeIf(String::isNotBlank)
            var rangeTotal: Long? = null
            if (append) {
                val range = CONTENT_RANGE.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: run { resetPartial(partial, metadataFile); throw IOException("Invalid Content-Range") }
                val start = range.groupValues[1].toLong()
                val end = range.groupValues[2].toLong()
                rangeTotal = range.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
                if (start != existingBytes || end < start || rangeTotal == null || end >= rangeTotal) {
                    resetPartial(partial, metadataFile); throw IOException("Mismatched Content-Range")
                }
                val previousEtag = metadata.getProperty("etag")
                val previousModified = metadata.getProperty("lastModified")
                if ((previousEtag != null && previousEtag != responseEtag) ||
                    (previousModified != null && previousModified != responseLastModified)
                ) {
                    resetPartial(partial, metadataFile); throw IOException("Remote resource changed during resume")
                }
                val responseLength = connection.contentLengthLong
                if (responseLength >= 0L && responseLength != end - start + 1L) {
                    resetPartial(partial, metadataFile); throw IOException("Content-Length mismatch")
                }
            } else {
                existingBytes = 0L
            }

            writePropertiesAtomically(
                metadataFile,
                Properties().apply {
                    setProperty("sourceKey", sourceKey)
                    responseEtag?.let { setProperty("etag", it) }
                    responseLastModified?.let { setProperty("lastModified", it) }
                    (rangeTotal ?: connection.contentLengthLong.takeIf { it >= 0L })?.let {
                        setProperty("totalBytes", it.toString())
                    }
                },
            )

            val offset = if (append) existingBytes else 0L
            val contentLength = connection.contentLengthLong.takeIf { it >= 0L }
            val expectedTotal = rangeTotal ?: contentLength?.let { it + offset }
            var received = offset
            val output = FileOutputStream(partial, append)
            try {
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        checkInterrupted()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        onProgress(received, expectedTotal)
                    }
                }
            } finally {
                try {
                    output.fd.sync()
                } finally {
                    output.close()
                }
            }
            if (expectedTotal != null && received != expectedTotal) {
                throw IOException("Rootfs download is incomplete: expected $expectedTotal bytes, received $received")
            }
            if (received <= 0L) throw IOException("Rootfs server returned an empty archive")
            val completedMetadata = readProperties(metadataFile).apply {
                setProperty("sourceKey", sourceKey)
                setProperty("totalBytes", received.toString())
            }
            writePropertiesAtomically(metadataFile, completedMetadata)
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = true
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Connection", "keep-alive")
            setRequestProperty("User-Agent", "ZeroStudio-TerminalRuntime/1")
        }

    private fun downloadOptionalManifest(checksumUrl: String, sourceKey: String, archiveFileName: String): File? {
        val checksumKey = sha256(checksumUrl.toByteArray(Charsets.UTF_8)).take(32)
        val manifest = File(workspaceDirectory, "rootfs-$sourceKey-$checksumKey.SHA256SUMS")
        val missingMarker = File(workspaceDirectory, "rootfs-$sourceKey-$checksumKey.SHA256SUMS.missing")
        if (manifest.isFile && manifest.length() > 0L) {
            val age = System.currentTimeMillis() - manifest.lastModified()
            val cachedDigest = if (age in 0 until MANIFEST_CACHE_TTL_MILLIS) {
                runCatching { RootfsChecksumManifest.parseDigest(manifest.readText(Charsets.UTF_8), archiveFileName) }.getOrNull()
            } else null
            if (cachedDigest != null) return manifest
            manifest.delete()
        }
        if (missingMarker.isFile && System.currentTimeMillis() - missingMarker.lastModified() in 0 until MISSING_MANIFEST_TTL_MILLIS) {
            return null
        }

        var attempt = 0
        var delayMillis = INITIAL_RETRY_DELAY_MILLIS
        var lastFailure: IOException? = null
        while (attempt < MAX_TRANSFER_ATTEMPTS) {
            checkInterrupted()
            val connection = openConnection(checksumUrl)
            try {
                val responseCode = connection.responseCode
                if (!allowHttpForTests && !connection.url.protocol.equals("https", true)) {
                    throw IOException("SHA256SUMS redirect downgraded HTTPS")
                }
                if (responseCode == HttpURLConnection.HTTP_NOT_FOUND || responseCode == HttpURLConnection.HTTP_GONE) {
                    writeTextAtomically(missingMarker, checksumUrl)
                    return null
                }
                if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                    throw IOException("Transient SHA256SUMS download failure: HTTP $responseCode")
                }
                if (responseCode !in 200..299) throw IOException("Unable to download SHA256SUMS: HTTP $responseCode")
                val temporary = File(workspaceDirectory, manifest.name + ".part")
                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var received = 0L
                        while (true) {
                            checkInterrupted()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > MAX_MANIFEST_BYTES) throw IOException("SHA256SUMS exceeds size limit")
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
                if (temporary.length() == 0L) throw IOException("SHA256SUMS response is empty")
                Files.move(temporary.toPath(), manifest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                missingMarker.delete()
                return manifest
            } catch (failure: IOException) {
                lastFailure = failure
                attempt++
                if (attempt >= MAX_TRANSFER_ATTEMPTS) break
                Thread.sleep(delayMillis)
                delayMillis = (delayMillis * 2L).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
            } finally {
                connection.disconnect()
            }
        }
        throw lastFailure ?: IOException("Unable to download SHA256SUMS for $archiveFileName")
    }

    private fun deriveChecksumUrl(archiveUrl: String): String {
        val uri = URI(archiveUrl)
        return URI(uri.scheme, uri.authority, uri.path.substringBeforeLast('/') + "/SHA256SUMS", null, null).toASCIIString()
    }

    private fun validateUrl(value: String, label: String) {
        val uri = URI(value)
        val isHttps = uri.scheme.equals("https", true)
        val isTestHttp = allowHttpForTests && uri.scheme.equals("http", true)
        require((isHttps || isTestHttp) && !uri.host.isNullOrBlank()) { "$label URL must use HTTPS" }
        require(uri.userInfo == null && uri.fragment == null && (isTestHttp || uri.port == -1 || uri.port == 443)) {
            "$label URL contains unsupported authority components"
        }
    }

    private fun recoverCompletedTransfer(archive: File, partial: File, meta: File, marker: File, sourceKey: String): Boolean {
        if (marker.exists() || !archive.isFile || archive.length() <= 0L || partial.exists() || !meta.isFile) return false
        val props = readProperties(meta)
        if (props.getProperty("sourceKey") != sourceKey) return false
        val expectedLength = props.getProperty("totalBytes")?.toLongOrNull() ?: return false
        if (expectedLength <= 0L || expectedLength != archive.length()) return false
        writeCompletedMarker(archive, sourceKey, archive.sha256())
        meta.delete()
        return true
    }

    private fun isCompletedArchiveValid(archive: File, marker: File, sourceKey: String): Boolean {
        if (!archive.isFile || archive.length() <= 0L || !marker.isFile) return false
        val props = readProperties(marker)
        if (props.getProperty("sourceKey") != sourceKey || props.getProperty("length")?.toLongOrNull() != archive.length()) return false
        val expected = props.getProperty("sha256") ?: return false
        return archive.sha256().equals(expected, ignoreCase = true)
    }

    private fun readCompletedDigest(marker: File): String =
        readProperties(marker).getProperty("sha256") ?: throw IOException("Completed archive marker is malformed")

    private fun writeCompletedMarker(archive: File, sourceKey: String, digest: String) {
        writePropertiesAtomically(
            File(workspaceDirectory, "rootfs-$sourceKey.archive.complete"),
            Properties().apply {
                setProperty("sourceKey", sourceKey)
                setProperty("length", archive.length().toString())
                setProperty("sha256", digest)
            },
        )
    }

    private fun readProperties(file: File): Properties = Properties().apply {
        if (file.isFile) runCatching { file.inputStream().buffered().use(::load) }.onFailure { file.delete() }
    }

    private fun writePropertiesAtomically(file: File, properties: Properties) {
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temp).use { out -> properties.store(out, null); out.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun writeTextAtomically(file: File, value: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temp).use { out -> out.write(value.toByteArray(Charsets.UTF_8)); out.fd.sync() }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun resetPartial(partial: File, metadata: File) {
        partial.delete(); metadata.delete()
    }

    private fun File.sha256(): String = inputStream().buffered().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkInterrupted()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun checkInterrupted() { if (Thread.currentThread().isInterrupted) throw InterruptedException("Cancelled") }

    private class SpeedTracker {
        private var lastNanos = System.nanoTime()
        private var lastBytes = 0L
        private var smoothedRate = 0.0

        @Synchronized
        fun sample(bytesRead: Long, totalBytes: Long?): Pair<Long, Long?> {
            val now = System.nanoTime()
            val deltaNanos = now - lastNanos
            if (deltaNanos >= 200_000_000L) {
                val deltaBytes = (bytesRead - lastBytes).coerceAtLeast(0L)
                val instant = (deltaBytes.toDouble() * 1_000_000_000.0) / deltaNanos.toDouble()
                smoothedRate = if (smoothedRate == 0.0) instant else smoothedRate * 0.7 + instant * 0.3
                lastNanos = now
                lastBytes = bytesRead
            }
            val rate = smoothedRate.toLong()
            val eta = if (rate > 0L && totalBytes != null && totalBytes >= bytesRead) {
                (totalBytes - bytesRead) / rate
            } else null
            return rate to eta
        }
    }

    private companion object {
        const val BUFFER_SIZE = 256 * 1024
        const val DEFAULT_PARALLEL_SEGMENTS = 4
        const val PARALLEL_MIN_BYTES = 8L * 1024L * 1024L
        const val MAX_MANIFEST_BYTES = 2L * 1024L * 1024L
        const val DEFAULT_CONNECT_TIMEOUT_MILLIS = 30_000
        const val DEFAULT_READ_TIMEOUT_MILLIS = 60_000
        const val MAX_TRANSFER_ATTEMPTS = 3
        const val INITIAL_RETRY_DELAY_MILLIS = 1_000L
        const val MAX_RETRY_DELAY_MILLIS = 8_000L
        const val MISSING_MANIFEST_TTL_MILLIS = 24L * 60L * 60L * 1000L
        const val MANIFEST_CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L
        val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
        val CONTENT_RANGE = Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$")
        val CONTENT_RANGE_UNSATISFIED = Regex("^bytes \\*/(\\d+)$")
    }
}