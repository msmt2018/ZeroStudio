package com.zerostudio.idea.terminal.rootfs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UbuntuRootfsDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
)

data class UbuntuRootfsDownloadResult(
    val file: File,
    val bytes: Long,
    val reusedExistingFile: Boolean,
)

/**
 * Downloads Ubuntu and Debian RootFS archives independently from Compose UI.
 *
 * Runtime PRoot binaries keep using the terminal's pinned-asset downloader;
 * Ubuntu and Debian archives are verified against their source-specific SHA256SUMS.
 */
object RootfsDownloader {
    private const val MAX_DOWNLOAD_ATTEMPTS = 3
    private const val BUFFER_SIZE = 64 * 1024

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES)
            .build()
    }

    suspend fun download(
        artifact: RootfsArtifact,
        destination: File,
        onProgress: (UbuntuRootfsDownloadProgress) -> Unit = {},
    ): UbuntuRootfsDownloadResult = withContext(Dispatchers.IO) {
        val parent = destination.parentFile
            ?: throw IllegalArgumentException("Ubuntu archive destination has no parent directory")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Unable to create Ubuntu archive directory: ${parent.absolutePath}")
        }

        val coroutineContext = currentCoroutineContext()
        val expectedSha256 = resolveExpectedSha256(artifact, parent)
        if (destination.isFile) {
            if (expectedSha256 != null &&
                destination.sha256().equals(expectedSha256, ignoreCase = true)
            ) {
                return@withContext UbuntuRootfsDownloadResult(
                    file = destination,
                    bytes = destination.length(),
                    reusedExistingFile = true,
                )
            }
            if (!destination.delete()) {
                throw IllegalStateException("Unable to delete stale Rootfs archive: ${destination.absolutePath}")
            }
        }

        val partial = File(parent, "${destination.name}.part")
        var lastError: Exception? = null
        for (attempt in 1..MAX_DOWNLOAD_ATTEMPTS) {
            if (partial.exists()) partial.delete()
            try {
                httpClient.newCall(Request.Builder().url(artifact.downloadUrl).build())
                    .execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException(
                                "Ubuntu archive download failed: HTTP ${response.code} from ${artifact.downloadUrl}"
                            )
                        }
                        val body = response.body
                            ?: throw IllegalStateException("Ubuntu archive response has no body")
                        val totalBytes = body.contentLength().takeIf { it > 0L } ?: -1L
                        var downloadedBytes = 0L
                        partial.outputStream().buffered().use { output ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(BUFFER_SIZE)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    downloadedBytes += count
                                    onProgress(
                                        UbuntuRootfsDownloadProgress(
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = totalBytes,
                                        )
                                    )
                                }
                            }
                        }
                    }

                if (expectedSha256 != null) {
                    val actualSha256 = partial.sha256()
                    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        throw IllegalStateException(
                            "Rootfs archive SHA-256 mismatch: expected $expectedSha256, got $actualSha256"
                        )
                    }
                }
                if (destination.exists() && !destination.delete()) {
                    throw IllegalStateException("Unable to replace Ubuntu archive: ${destination.absolutePath}")
                }
                if (!partial.renameTo(destination)) {
                    throw IllegalStateException("Unable to finalize Ubuntu archive: ${destination.absolutePath}")
                }
                return@withContext UbuntuRootfsDownloadResult(
                    file = destination,
                    bytes = destination.length(),
                    reusedExistingFile = false,
                )
            } catch (cancelled: CancellationException) {
                partial.delete()
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                partial.delete()
                if (attempt == MAX_DOWNLOAD_ATTEMPTS) break
                delay(attempt * 1_000L)
            }
        }

        throw IllegalStateException(
            "Ubuntu archive download failed after $MAX_DOWNLOAD_ATTEMPTS attempts",
            lastError,
        )
    }

    private fun resolveExpectedSha256(
        artifact: RootfsArtifact,
        archiveDirectory: File,
    ): String? {
        val checksumDirectory = File(archiveDirectory, ".checksums")
        if (!checksumDirectory.exists() && !checksumDirectory.mkdirs()) {
            throw IllegalStateException("Unable to create Rootfs checksum cache")
        }
        val checksumFile = File(checksumDirectory, "${artifact.rootfsId}-SHA256SUMS")
        if (checksumFile.isFile) {
            parseSha256Sums(checksumFile.readText(), artifact.archiveFileName)?.let { return it }
            if (!artifact.checksumRequired) return null
        }

        val sums = try {
            httpClient.newCall(Request.Builder().url(artifact.checksumUrl).build())
                .execute().use { response ->
                    if (!response.isSuccessful) {
                        if (!artifact.checksumRequired) return null
                        throw IllegalStateException(
                            "Unable to fetch Rootfs SHA256SUMS: HTTP ${response.code} from ${artifact.checksumUrl}"
                        )
                    }
                    response.body?.string()
                        ?: if (artifact.checksumRequired) {
                            throw IllegalStateException("Rootfs SHA256SUMS response is empty")
                        } else {
                            return null
                        }
                }
        } catch (error: Exception) {
            if (!artifact.checksumRequired) return null
            throw error
        }

        val expected = parseSha256Sums(sums, artifact.archiveFileName)
        if (expected == null && !artifact.checksumRequired) return null
        if (expected == null) {
            throw IllegalStateException("Rootfs SHA256SUMS does not contain ${artifact.archiveFileName}")
        }
        val temporaryChecksum = File(checksumDirectory, "${checksumFile.name}.part")
        temporaryChecksum.writeText(sums)
        if (checksumFile.exists()) checksumFile.delete()
        if (!temporaryChecksum.renameTo(checksumFile)) {
            temporaryChecksum.delete()
            throw IllegalStateException("Unable to cache Rootfs SHA256SUMS")
        }
        return expected
    }

    private fun parseSha256Sums(content: String, archiveFileName: String): String? =
        content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstNotNullOfOrNull { line ->
                val parts = line.split(Regex("\\s+"), limit = 2)
                if (parts.size != 2) return@firstNotNullOfOrNull null
                val listedFile = parts[1].removePrefix("*").substringAfterLast('/')
                parts[0].takeIf {
                    listedFile == archiveFileName && it.matches(Regex("[a-fA-F0-9]{64}"))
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
}

/** Compatibility facade for the former Ubuntu-only downloader name. */
@Deprecated("Use RootfsDownloader")
object UbuntuRootfsDownloader {
    suspend fun download(
        artifact: RootfsArtifact,
        destination: File,
        onProgress: (UbuntuRootfsDownloadProgress) -> Unit = {},
    ): UbuntuRootfsDownloadResult =
        RootfsDownloader.download(artifact, destination, onProgress)
}
