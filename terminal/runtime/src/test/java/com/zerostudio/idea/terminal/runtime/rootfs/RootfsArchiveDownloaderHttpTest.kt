package com.zerostudio.idea.terminal.runtime.rootfs

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RootfsArchiveDownloaderHttpTest {
    @Test
    fun downloadsArchiveAndVerifiesDownloadedSha256SumsBeforeReturning() {
        val archiveBytes = "verified-rootfs-archive".toByteArray()
        val expectedDigest = archiveBytes.sha256()
        val server = startServer { exchange ->
            when (exchange.requestURI.path) {
                "/ubuntu.tar.gz" -> exchange.respond(200, archiveBytes)
                "/SHA256SUMS" -> exchange.respond(
                    200,
                    "$expectedDigest  ubuntu.tar.gz\n".toByteArray(),
                )
                else -> exchange.respond(404, ByteArray(0))
            }
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
                .downloadAndVerify(
                    archiveUrl = server.url("/ubuntu.tar.gz"),
                    checksumUrl = server.url("/SHA256SUMS"),
                    archiveFileName = "ubuntu.tar.gz",
                    expectedSha256 = null,
                )

            assertArrayEquals(archiveBytes, result.archive.readBytes())
            assertEquals(expectedDigest, result.archiveSha256)
            assertEquals(RootfsChecksumState.VERIFIED, result.checksumState)
            assertNotNull(result.checksumManifest)
        } finally {
            server.stop(0)
            workspace.deleteRecursively()
        }
    }

    @Test
    fun skipsChecksumOnlyWhenManifestReturnsNotFound() {
        val archiveBytes = "rootfs-without-manifest".toByteArray()
        val server = startServer { exchange ->
            when (exchange.requestURI.path) {
                "/ubuntu.tar.gz" -> exchange.respond(200, archiveBytes)
                "/SHA256SUMS" -> exchange.respond(404, ByteArray(0))
                else -> exchange.respond(404, ByteArray(0))
            }
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
                .downloadAndVerify(
                    archiveUrl = server.url("/ubuntu.tar.gz"),
                    checksumUrl = server.url("/SHA256SUMS"),
                    archiveFileName = "ubuntu.tar.gz",
                    expectedSha256 = null,
                )

            assertEquals(RootfsChecksumState.SKIPPED_MISSING, result.checksumState)
            assertNull(result.checksumManifest)
            assertArrayEquals(archiveBytes, result.archive.readBytes())
        } finally {
            server.stop(0)
            workspace.deleteRecursively()
        }
    }

    @Test
    fun resumesTruncatedTransferUsingRangeAndIfRangeValidator() {
        val archiveBytes = ByteArray(128 * 1024) { index -> (index % 251).toByte() }
        val firstResponseCount = AtomicInteger(0)
        val observedRange = AtomicInteger(-1)
        val server = startServer { exchange ->
            when (exchange.requestURI.path) {
                "/ubuntu.tar.gz" -> {
                    exchange.responseHeaders.add("ETag", "\"rootfs-v1\"")
                    val range = exchange.requestHeaders.getFirst("Range")
                    if (range == null && firstResponseCount.getAndIncrement() == 0) {
                        exchange.sendResponseHeaders(200, archiveBytes.size.toLong())
                        exchange.responseBody.use { output ->
                            output.write(archiveBytes, 0, archiveBytes.size / 2)
                        }
                    } else if (range != null) {
                        val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
                        observedRange.set(start)
                        exchange.responseHeaders.add(
                            "Content-Range",
                            "bytes $start-${archiveBytes.lastIndex}/${archiveBytes.size}",
                        )
                        exchange.sendResponseHeaders(206, (archiveBytes.size - start).toLong())
                        exchange.responseBody.use { output ->
                            output.write(archiveBytes, start, archiveBytes.size - start)
                        }
                    } else {
                        exchange.respond(200, archiveBytes)
                    }
                }
                "/SHA256SUMS" -> exchange.respond(404, ByteArray(0))
                else -> exchange.respond(404, ByteArray(0))
            }
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(
                workspaceDirectory = workspace,
                allowHttpForTests = true,
            ).downloadAndVerify(
                archiveUrl = server.url("/ubuntu.tar.gz"),
                checksumUrl = server.url("/SHA256SUMS"),
                archiveFileName = "ubuntu.tar.gz",
                expectedSha256 = archiveBytes.sha256(),
            )

            assertEquals(archiveBytes.size / 2, observedRange.get())
            assertArrayEquals(archiveBytes, result.archive.readBytes())
            assertEquals(RootfsChecksumState.VERIFIED_FROM_CATALOG, result.checksumState)
        } finally {
            server.stop(0)
            workspace.deleteRecursively()
        }
    }

    private fun startServer(handler: (HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                try {
                    handler(exchange)
                } catch (failure: Throwable) {
                    runCatching { exchange.close() }
                    throw failure
                }
            }
            start()
        }

    private fun HttpServer.url(path: String): String =
        "http://127.0.0.1:${address.port}$path"

    private fun HttpExchange.respond(status: Int, bytes: ByteArray) {
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { output -> output.write(bytes) }
    }

    private fun createWorkspace(): File =
        kotlin.io.path.createTempDirectory("rootfs-http-test").toFile()

    private fun ByteArray.sha256(): String =
        MessageDigest.getInstance("SHA-256").digest(this)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
