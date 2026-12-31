package com.zerostudio.idea.terminal.runtime.rootfs

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RootfsArchiveDownloaderHttpTest {
    @Test
    fun downloadsArchiveAndVerifiesDownloadedSha256SumsBeforeReturning() {
        val bytes = "verified-rootfs-archive".toByteArray()
        val digest = bytes.sha256()
        val server = LocalHttpServer { request ->
            when (request.path) {
                "/ubuntu.tar.gz" -> HttpResponse(200, body = bytes)
                "/SHA256SUMS" -> HttpResponse(200, body = (digest + "  ubuntu.tar.gz\n").toByteArray())
                else -> HttpResponse(404)
            }
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
                .downloadAndVerify(server.url("/ubuntu.tar.gz"), server.url("/SHA256SUMS"),
                    "ubuntu.tar.gz", null)
            assertArrayEquals(bytes, result.archive.readBytes())
            assertEquals(digest, result.archiveSha256)
            assertEquals(RootfsChecksumState.VERIFIED, result.checksumState)
            assertNotNull(result.checksumManifest)
        } finally {
            server.close()
            workspace.deleteRecursively()
        }
    }

    @Test
    fun skipsChecksumOnlyWhenManifestReturnsNotFound() {
        val bytes = "rootfs-without-manifest".toByteArray()
        val server = LocalHttpServer { request ->
            if (request.path == "/ubuntu.tar.gz") HttpResponse(200, body = bytes)
            else HttpResponse(404)
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
                .downloadAndVerify(server.url("/ubuntu.tar.gz"), server.url("/SHA256SUMS"),
                    "ubuntu.tar.gz", null)
            assertEquals(RootfsChecksumState.SKIPPED_MISSING, result.checksumState)
            assertNull(result.checksumManifest)
            assertArrayEquals(bytes, result.archive.readBytes())
        } finally {
            server.close()
            workspace.deleteRecursively()
        }
    }

    @Test
    fun cleanupRetainsVerifiedArchiveForTheNextInstallationAttempt() {
        val bytes = "cached-rootfs-archive".toByteArray()
        val archiveRequests = AtomicInteger()
        val server = LocalHttpServer { request ->
            when (request.path) {
                "/ubuntu.tar.gz" -> {
                    if (request.method != "HEAD") archiveRequests.incrementAndGet()
                    HttpResponse(200, body = bytes)
                }
                "/SHA256SUMS" -> HttpResponse(404)
                else -> HttpResponse(404)
            }
        }
        val workspace = createWorkspace()
        try {
            val downloader = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
            val archiveUrl = server.url("/ubuntu.tar.gz")
            val checksumUrl = server.url("/SHA256SUMS")
            val first = downloader.downloadAndVerify(
                archiveUrl,
                checksumUrl,
                "ubuntu.tar.gz",
                bytes.sha256(),
            )
            downloader.cleanup(archiveUrl, checksumUrl)

            val second = downloader.downloadAndVerify(
                archiveUrl,
                checksumUrl,
                "ubuntu.tar.gz",
                bytes.sha256(),
            )

            assertEquals(1, archiveRequests.get())
            assertEquals(first.archive.canonicalFile, second.archive.canonicalFile)
            assertArrayEquals(bytes, second.archive.readBytes())
            assertEquals(bytes.sha256(), second.archiveSha256)
        } finally {
            server.close()
            workspace.deleteRecursively()
        }
    }

    @Test
    fun resumesTruncatedTransferUsingRangeAndIfRangeValidator() {
        val bytes = ByteArray(128 * 1024) { index -> (index % 251).toByte() }
        val initialRequests = AtomicInteger()
        val observedRange = AtomicInteger(-1)
        val observedIfRange = AtomicReference<String?>()
        val server = LocalHttpServer { request ->
            if (request.path == "/SHA256SUMS") {
                HttpResponse(404)
            } else if (request.method == "HEAD") {
                HttpResponse(200, mapOf("ETag" to "\"rootfs-v1\""), ByteArray(0), bytes.size.toLong())
            } else {
                val etag = mapOf("ETag" to "\"rootfs-v1\"")
                val range = request.headers["range"]
                if (range == null && initialRequests.getAndIncrement() == 0) {
                    HttpResponse(200, etag, bytes.copyOfRange(0, bytes.size / 2), bytes.size.toLong())
                } else if (range != null) {
                    val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
                    observedRange.set(start)
                    observedIfRange.set(request.headers["if-range"])
                    HttpResponse(206, etag + ("Content-Range" to
                        ("bytes " + start + "-" + bytes.lastIndex + "/" + bytes.size)),
                        bytes.copyOfRange(start, bytes.size))
                } else {
                    HttpResponse(200, etag, bytes)
                }
            }
        }
        val workspace = createWorkspace()
        try {
            val result = RootfsArchiveDownloader(workspace, allowHttpForTests = true)
                .downloadAndVerify(server.url("/ubuntu.tar.gz"), server.url("/SHA256SUMS"),
                    "ubuntu.tar.gz", bytes.sha256())
            assertEquals(bytes.size / 2, observedRange.get())
            assertEquals("\"rootfs-v1\"", observedIfRange.get())
            assertArrayEquals(bytes, result.archive.readBytes())
            assertEquals(RootfsChecksumState.VERIFIED_FROM_CATALOG, result.checksumState)
        } finally {
            server.close()
            workspace.deleteRecursively()
        }
    }

    private data class HttpRequest(val method: String, val path: String, val headers: Map<String, String>)
    private data class HttpResponse(
        val status: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
        val declaredLength: Long = body.size.toLong(),
    )

    /** Loopback HTTP fixture using java.net only; JDK internal server APIs are unavailable on Android. */
    private class LocalHttpServer(
        private val handler: (HttpRequest) -> HttpResponse,
    ) : AutoCloseable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        @Volatile private var closed = false
        private val worker = Thread(::serve).apply {
            name = "rootfs-http-test-server"
            isDaemon = true
            start()
        }

        fun url(path: String) = "http://127.0.0.1:" + socket.localPort + path

        override fun close() {
            closed = true
            socket.close()
            worker.join(2_000)
        }

        private fun serve() {
            while (!closed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    if (closed) return
                    continue
                }
                client.use { runCatching { handle(it) } }
            }
        }

        private fun handle(client: Socket) {
            client.soTimeout = 5_000
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.ISO_8859_1))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val index = line.indexOf(':')
                if (index > 0) headers[line.substring(0, index).trim().lowercase(Locale.ROOT)] =
                    line.substring(index + 1).trim()
            }
            val response = handler(HttpRequest(parts[0], parts[1].substringBefore('?'), headers))
            val reason = when (response.status) {
                200 -> "OK"
                206 -> "Partial Content"
                404 -> "Not Found"
                410 -> "Gone"
                else -> "Test Response"
            }
            val output = client.getOutputStream()
            val responseHead = StringBuilder()
                .append("HTTP/1.1 ").append(response.status).append(' ').append(reason).append("\r\n")
                .append("Content-Length: ").append(response.declaredLength).append("\r\n")
            response.headers.forEach { entry ->
                responseHead.append(entry.key).append(": ").append(entry.value).append("\r\n")
            }
            responseHead.append("Connection: close\r\n\r\n")
            output.write(responseHead.toString().toByteArray(Charsets.ISO_8859_1))
            output.write(response.body)
            output.flush()
        }
    }

    private fun createWorkspace(): File =
        kotlin.io.path.createTempDirectory("rootfs-http-test").toFile()

    private fun ByteArray.sha256(): String =
        MessageDigest.getInstance("SHA-256").digest(this)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
