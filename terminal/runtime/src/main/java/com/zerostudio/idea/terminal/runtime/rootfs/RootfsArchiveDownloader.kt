package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Properties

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

/**
 * Durable HTTP transfer and optional SHA256SUMS handling for Rootfs archives.
 *
 * A completed archive is stored independently from extraction staging. Partial
 * transfers are resumed only when the previous response supplied a validator;
 * If-Range prevents bytes from different remote representations being joined.
 */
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

class RootfsArchiveDownloader private constructor(
    private val workspaceDirectory: File,
    private val connectTimeoutMillis: Int,
    private val readTimeoutMillis: Int,
    private val allowHttpForTests: Boolean,
) : RootfsArchiveTransfer {
    constructor(
        workspaceDirectory: File,
        connectTimeoutMillis: Int = DEFAULT_CONNECT_TIMEOUT_MILLIS,
        readTimeoutMillis: Int = DEFAULT_READ_TIMEOUT_MILLIS,
    ) : this(
        workspaceDirectory,
        connectTimeoutMillis,
        readTimeoutMillis,
        false,
    )

    internal constructor(
        workspaceDirectory: File,
        allowHttpForTests: Boolean,
    ) : this(
        workspaceDirectory,
        DEFAULT_CONNECT_TIMEOUT_MILLIS,
        DEFAULT_READ_TIMEOUT_MILLIS,
        allowHttpForTests,
    )
    override fun downloadAndVerify(
        archiveUrl: String,
        checksumUrl: String?,
        archiveFileName: String,
        expectedSha256: String?,
        onProgress: (RootfsArchiveTransferProgress) -> Unit,
    ): RootfsArchiveDownload {
        validateHttpsUrl(archiveUrl, "Rootfs archive")
        require(archiveFileName.isNotBlank() && '/' !in archiveFileName && '\\' !in archiveFileName) {
            "Rootfs archive file name is invalid"
        }
        expectedSha256?.let {
            require(SHA256_PATTERN.matches(it)) { "Invalid expected Rootfs SHA-256 value" }
        }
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
            downloadFile(
                url = archiveUrl,
                sourceKey = sourceKey,
                partial = archivePartial,
                metadataFile = archiveMetadata,
                destination = archive,
                onProgress = { bytes, total ->
                    onProgress(
                        RootfsArchiveTransferProgress(
                            stage = RootfsArchiveTransferStage.DOWNLOADING_ARCHIVE,
                            bytesRead = bytes,
                            totalBytes = total,
                        ),
                    )
                },
            )
        }

        val resolvedChecksumUrl = checksumUrl?.takeIf(String::isNotBlank)
            ?: deriveChecksumUrl(archiveUrl)
        validateHttpsUrl(resolvedChecksumUrl, "Rootfs checksum manifest")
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

        val manifestDigest = manifest?.let { RootfsChecksumManifest.parseDigest(it.readText(Charsets.UTF_8), archiveFileName) }
        if (manifest != null && manifestDigest == null) {
            throw IOException(
                "SHA256SUMS was downloaded but does not contain the selected archive: $archiveFileName",
            )
        }
        val checksumDecision = RootfsChecksumPolicy.resolve(expectedSha256, manifestDigest)
        val trustedDigest = checksumDecision.digest
        if (trustedDigest != null && !archiveDigest.equals(trustedDigest, ignoreCase = true)) {
            if (archiveIsReusable) {
                // A previously cached archive may belong to an older catalog representation.
                // Invalidate it and perform one fresh transfer in this same deployment attempt.
                if (archive.exists() && !archive.delete()) {
                    throw IOException("Unable to invalidate stale cached Rootfs archive: $archive")
                }
                archiveComplete.delete()
                archiveDigest = downloadFile(
                    url = archiveUrl,
                    sourceKey = sourceKey,
                    partial = archivePartial,
                    metadataFile = archiveMetadata,
                    destination = archive,
                    onProgress = { bytes, total ->
                        onProgress(
                            RootfsArchiveTransferProgress(
                                stage = RootfsArchiveTransferStage.DOWNLOADING_ARCHIVE,
                                bytesRead = bytes,
                                totalBytes = total,
                                message = "Refreshing stale cached Rootfs archive",
                            ),
                        )
                    },
                )
            }
            if (!archiveDigest.equals(trustedDigest, ignoreCase = true)) {
                archive.delete()
                archiveComplete.delete()
                throw IOException(
                    "Rootfs SHA-256 mismatch: expected $trustedDigest, got $archiveDigest",
                )
            }
        }
        val checksumState = checksumDecision.state
        val message = when (checksumState) {
            RootfsChecksumState.VERIFIED -> "Rootfs archive checksum verified using SHA256SUMS"
            RootfsChecksumState.VERIFIED_FROM_CATALOG -> "Rootfs archive checksum verified using catalog digest"
            RootfsChecksumState.SKIPPED_MISSING ->
                "SHA256SUMS is unavailable; checksum verification skipped as configured"
        }
        onProgress(
            RootfsArchiveTransferProgress(
                stage = RootfsArchiveTransferStage.VERIFYING_ARCHIVE,
                bytesRead = archive.length(),
                totalBytes = archive.length(),
                message = message,
            ),
        )
        return RootfsArchiveDownload(
            archive = archive,
            archiveSha256 = archiveDigest,
            checksumManifest = manifest,
            checksumState = checksumState,
        )
    }

    override fun cleanup(archiveUrl: String, checksumUrl: String?) {
        val sourceKey = sha256(archiveUrl.toByteArray(Charsets.UTF_8)).take(32)
        val checksumSource = checksumUrl?.takeIf(String::isNotBlank) ?: deriveChecksumUrl(archiveUrl)
        val checksumKey = sha256(checksumSource.toByteArray(Charsets.UTF_8)).take(32)
        listOf(
            "rootfs-$sourceKey.archive",
            "rootfs-$sourceKey.archive.part",
            "rootfs-$sourceKey.archive.properties",
            "rootfs-$sourceKey.archive.complete",
            "rootfs-$sourceKey.archive.properties.tmp",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS.part",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS.missing",
            "rootfs-$sourceKey-$checksumKey.SHA256SUMS.missing.tmp",
        ).forEach { File(workspaceDirectory, it).delete() }
    }

    private fun downloadFile(
        url: String,
        sourceKey: String,
        partial: File,
        metadataFile: File,
        destination: File,
        onProgress: (Long, Long?) -> Unit,
    ): String {
        var attempt = 0
        var delayMillis = INITIAL_RETRY_DELAY_MILLIS
        var lastFailure: IOException? = null
        while (attempt < MAX_TRANSFER_ATTEMPTS) {
            checkInterrupted()
            try {
                transferOnce(url, sourceKey, partial, metadataFile, onProgress)
                val actualDigest = partial.sha256()
                try {
                    // Both files live in the same workspace filesystem. POSIX rename
                    // atomically replaces an existing destination without a delete gap.
                    Files.move(
                    partial.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                } catch (failure: Exception) {
                    throw IOException("Unable to atomically finalize Rootfs archive: $destination", failure)
                }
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

    private fun transferOnce(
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
            partial.delete()
            metadataFile.delete()
            existingBytes = 0L
            metadata = Properties()
        }
        val validator = metadata.getProperty("etag")?.takeIf(String::isNotBlank)
            ?: metadata.getProperty("lastModified")?.takeIf(String::isNotBlank)
        if (existingBytes > 0L && validator == null) {
            partial.delete()
            metadataFile.delete()
            existingBytes = 0L
            metadata = Properties()
        }

        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        connection.instanceFollowRedirects = true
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
                if (existingBytes > 0L && total == existingBytes) {
                    return
                }
                resetPartial(partial, metadataFile)
                throw IOException("Rootfs resume range is no longer valid; restarting transfer")
            }
            if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                throw IOException("Transient Rootfs download failure: HTTP $responseCode")
            }
            if (responseCode != HttpURLConnection.HTTP_OK &&
                responseCode != HttpURLConnection.HTTP_PARTIAL
            ) {
                throw IllegalStateException("Rootfs archive download failed: HTTP $responseCode")
            }

            val append = responseCode == HttpURLConnection.HTTP_PARTIAL
            val responseEtag = connection.getHeaderField("ETag")?.takeIf(String::isNotBlank)
            val responseLastModified = connection.getHeaderField("Last-Modified")?.takeIf(String::isNotBlank)
            if (append) {
                val range = CONTENT_RANGE.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: run {
                        resetPartial(partial, metadataFile)
                        throw IOException("Rootfs resume response has an invalid Content-Range")
                    }
                val start = range.groupValues[1].toLong()
                val end = range.groupValues[2].toLong()
                val total = range.groupValues[3].takeIf { it != "*" }?.toLongOrNull()
                if (start != existingBytes || end < start || (total != null && end >= total)) {
                    resetPartial(partial, metadataFile)
                    throw IOException("Rootfs resume Content-Range does not match the saved partial file")
                }
                val previousEtag = metadata.getProperty("etag")
                val previousModified = metadata.getProperty("lastModified")
                if (previousEtag != null && previousEtag != responseEtag ||
                    previousModified != null && previousModified != responseLastModified
                ) {
                    resetPartial(partial, metadataFile)
                    throw IOException("Rootfs remote resource changed during resumed download")
                }
                if (total == null) {
                    resetPartial(partial, metadataFile)
                    throw IOException("Rootfs resumed response does not disclose the complete resource length")
                }
                val previousTotal = metadata.getProperty("totalBytes")?.toLongOrNull()
                if (previousTotal != null && previousTotal != total) {
                    resetPartial(partial, metadataFile)
                    throw IOException("Rootfs remote resource length changed during resumed download")
                }
                val responseLength = connection.contentLengthLong
                val rangeLength = end - start + 1L
                if (responseLength >= 0L && responseLength != rangeLength) {
                    resetPartial(partial, metadataFile)
                    throw IOException("Rootfs resume Content-Length does not match Content-Range")
                }
                val expectedTotal = total
                val props = Properties().apply {
                    setProperty("sourceKey", sourceKey)
                    responseEtag?.let { setProperty("etag", it) }
                    responseLastModified?.let { setProperty("lastModified", it) }
                    expectedTotal?.let { setProperty("totalBytes", it.toString()) }
                }
                writePropertiesAtomically(metadataFile, props)
            } else {
                // A 200 response to a Range request means the server ignored If-Range
                // or the resource changed. Truncate rather than append the new entity.
                existingBytes = 0L
                val props = Properties().apply {
                    setProperty("sourceKey", sourceKey)
                    responseEtag?.let { setProperty("etag", it) }
                    responseLastModified?.let { setProperty("lastModified", it) }
                    connection.contentLengthLong.takeIf { it >= 0L }
                        ?.let { setProperty("totalBytes", it.toString()) }
                }
                writePropertiesAtomically(metadataFile, props)
            }

            val offset = if (append) existingBytes else 0L
            val rangeTotal = if (append) {
                CONTENT_RANGE.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?.groupValues?.getOrNull(3)?.takeIf { it != "*" }?.toLongOrNull()
            } else null
            val contentLength = connection.contentLengthLong.takeIf { it >= 0L }
            if (append && rangeTotal == null) {
                resetPartial(partial, metadataFile)
                throw IOException("Rootfs resumed response has an unknown total length")
            }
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
            if (append && rangeTotal != null && received != rangeTotal) {
                throw IOException("Rootfs resumed download did not reach the advertised total length")
            }
            if (received <= 0L) throw IOException("Rootfs server returned an empty archive")
            // Persist the observed final byte count even when the server omitted
            // Content-Length. This is the recovery proof if the process dies after
            // the partial file is atomically renamed but before its completion marker.
            val completedMetadata = readProperties(metadataFile).apply {
                setProperty("sourceKey", sourceKey)
                setProperty("totalBytes", received.toString())
            }
            writePropertiesAtomically(metadataFile, completedMetadata)
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadOptionalManifest(
        checksumUrl: String,
        sourceKey: String,
        archiveFileName: String,
    ): File? {
        val checksumKey = sha256(checksumUrl.toByteArray(Charsets.UTF_8)).take(32)
        val manifest = File(workspaceDirectory, "rootfs-$sourceKey-$checksumKey.SHA256SUMS")
        val missingMarker = File(workspaceDirectory, "rootfs-$sourceKey-$checksumKey.SHA256SUMS.missing")
        if (manifest.isFile && manifest.length() > 0L) {
            val manifestAgeMillis = System.currentTimeMillis() - manifest.lastModified()
            val cacheIsFresh = manifestAgeMillis in 0 until MANIFEST_CACHE_TTL_MILLIS
            val cachedDigest = if (cacheIsFresh) {
                runCatching {
                    RootfsChecksumManifest.parseDigest(
                        manifest.readText(Charsets.UTF_8),
                        archiveFileName,
                    )
                }.getOrNull()
            } else {
                null
            }
            if (cachedDigest != null) return manifest
            if (!manifest.delete()) {
                throw IOException("Unable to discard stale or malformed cached SHA256SUMS")
            }
        }
        if (missingMarker.isFile) {
            val markerAgeMillis = System.currentTimeMillis() - missingMarker.lastModified()
            if (markerAgeMillis in 0 until MISSING_MANIFEST_TTL_MILLIS) return null
            if (!missingMarker.delete()) {
                throw IOException("Unable to refresh expired missing SHA256SUMS marker")
            }
        }

        var attempt = 0
        var delayMillis = INITIAL_RETRY_DELAY_MILLIS
        var lastFailure: IOException? = null
        while (attempt < MAX_TRANSFER_ATTEMPTS) {
            checkInterrupted()
            val connection = URL(checksumUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = true
            try {
                val responseCode = connection.responseCode
                if (!allowHttpForTests && !connection.url.protocol.equals("https", ignoreCase = true)) {
                    throw IOException("SHA256SUMS redirect downgraded HTTPS")
                }
                if (responseCode == HttpURLConnection.HTTP_NOT_FOUND ||
                    responseCode == HttpURLConnection.HTTP_GONE
                ) {
                    writeTextAtomically(missingMarker, checksumUrl)
                    return null
                }
                if (responseCode == 408 || responseCode == 429 || responseCode in 500..599) {
                    throw IOException("Transient SHA256SUMS download failure: HTTP $responseCode")
                }
                if (responseCode !in 200..299) {
                    throw IOException("Unable to download SHA256SUMS: HTTP $responseCode")
                }
                val temporary = File(workspaceDirectory, manifest.name + ".part")
                val expectedLength = connection.contentLengthLong
                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var received = 0L
                        while (true) {
                            checkInterrupted()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > MAX_MANIFEST_BYTES) {
                                throw IOException("SHA256SUMS exceeds the supported size limit")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                        if (expectedLength >= 0L && received != expectedLength) {
                            throw IOException("SHA256SUMS download is incomplete")
                        }
                    }
                }
                if (temporary.length() == 0L) throw IOException("SHA256SUMS response is empty")
                try {
                    Files.move(
                    temporary.toPath(),
                    manifest.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                } catch (failure: Exception) {
                    throw IOException("Unable to atomically persist downloaded SHA256SUMS", failure)
                }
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
        val path = uri.path.substringBeforeLast('/') + "/SHA256SUMS"
        return URI(uri.scheme, uri.authority, path, null, null).toASCIIString()
    }

    private fun validateHttpsUrl(value: String, label: String) {
        val uri = URI(value)
        val isHttps = uri.scheme.equals("https", ignoreCase = true)
        val isTestHttp = allowHttpForTests && uri.scheme.equals("http", ignoreCase = true)
        require((isHttps || isTestHttp) && !uri.host.isNullOrBlank()) {
            "$label URL must use HTTPS"
        }
        require(
            uri.userInfo == null && uri.fragment == null &&
                (isTestHttp || uri.port == -1 || uri.port == 443)
        ) {
            "$label URL contains unsupported authority components"
        }
    }

    private fun recoverCompletedTransfer(
        archive: File,
        partial: File,
        metadataFile: File,
        marker: File,
        sourceKey: String,
    ): Boolean {
        if (marker.exists() || !archive.isFile || archive.length() <= 0L ||
            partial.exists() || !metadataFile.isFile
        ) return false
        val metadata = readProperties(metadataFile)
        if (metadata.getProperty("sourceKey") != sourceKey) return false
        val expectedLength = metadata.getProperty("totalBytes")?.toLongOrNull()
            ?: return false
        if (expectedLength <= 0L || expectedLength != archive.length()) return false
        val digest = archive.sha256()
        writeCompletedMarker(archive, sourceKey, digest)
        metadataFile.delete()
        return true
    }

    private fun isCompletedArchiveValid(archive: File, marker: File, sourceKey: String): Boolean {
        if (!archive.isFile || archive.length() <= 0L || !marker.isFile) return false
        val values = readProperties(marker)
        if (values.getProperty("sourceKey") != sourceKey ||
            values.getProperty("length")?.toLongOrNull() != archive.length()
        ) return false
        val expectedDigest = values.getProperty("sha256") ?: return false
        return archive.sha256().equals(expectedDigest, ignoreCase = true)
    }

    private fun readCompletedDigest(marker: File): String =
        readProperties(marker).getProperty("sha256")
            ?: throw IOException("Completed Rootfs archive marker is malformed")

    private fun writeCompletedMarker(archive: File, sourceKey: String, digest: String) {
        val values = Properties().apply {
            setProperty("sourceKey", sourceKey)
            setProperty("length", archive.length().toString())
            setProperty("sha256", digest)
        }
        writePropertiesAtomically(File(workspaceDirectory, "rootfs-$sourceKey.archive.complete"), values)
    }

    private fun readProperties(file: File): Properties = Properties().apply {
        if (file.isFile) {
            runCatching { file.inputStream().buffered().use(::load) }
                .onFailure { file.delete() }
        }
    }

    private fun writePropertiesAtomically(file: File, properties: Properties) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                properties.store(output, null)
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (failure: Exception) {
                throw IOException("Unable to atomically persist metadata file: $file", failure)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun writeTextAtomically(file: File, value: String) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(value.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (failure: Exception) {
                throw IOException("Unable to atomically persist marker file: $file", failure)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun resetPartial(partial: File, metadata: File) {
        if (partial.exists() && !partial.delete()) throw IOException("Unable to reset partial Rootfs archive")
        metadata.delete()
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

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) {
            throw InterruptedException("Rootfs archive transfer was cancelled")
        }
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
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
