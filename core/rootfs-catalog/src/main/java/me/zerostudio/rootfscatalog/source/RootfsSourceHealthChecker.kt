package me.zerostudio.rootfscatalog.source

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Duration

data class RootfsSourceHealth(
    val uri: URI,
    val available: Boolean,
    val statusCode: Int?,
    val latencyMillis: Long,
    val checkedAtEpochMillis: Long,
    val error: String? = null,
)

fun interface RootfsHeadRequest {
    fun execute(uri: URI, timeoutMillis: Int): Int
}

/** Performs bounded HEAD checks. Invoke from an IO dispatcher, never the UI thread. */
class RootfsSourceHealthChecker(
    private val request: RootfsHeadRequest = RootfsHeadRequest { uri, timeout ->
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "HEAD"
            connection.connectTimeout = timeout
            connection.readTimeout = timeout
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "ZeroStudio-Rootfs/1")
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    },
    private val timeout: Duration = Duration.ofSeconds(8),
) {
    fun check(uri: URI): RootfsSourceHealth {
        require(uri.scheme == "https") { "Only HTTPS sources can be checked" }
        val start = System.nanoTime()
        val now = System.currentTimeMillis()
        return try {
            val status = request.execute(uri, timeout.toMillis().coerceIn(1, Int.MAX_VALUE.toLong()).toInt())
            RootfsSourceHealth(uri, status in 200..399, status,
                (System.nanoTime() - start) / 1_000_000, now,
                if (status in 200..399) null else "HTTP $status")
        } catch (error: Exception) {
            RootfsSourceHealth(uri, false, null, (System.nanoTime() - start) / 1_000_000,
                now, error.message ?: error.javaClass.simpleName)
        }
    }
}
