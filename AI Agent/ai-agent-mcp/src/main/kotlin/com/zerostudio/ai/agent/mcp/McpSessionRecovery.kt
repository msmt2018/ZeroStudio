package com.zerostudio.ai.agent.mcp

import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.random.Random

/**
 * Bounded recovery policy for replacing failed MCP connections.
 *
 * This class never retries an operation that may have side effects. It only retries the
 * connection-establishment block supplied by the manager after the previous transport has
 * been drained and closed.
 */
class McpSessionRecovery(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val initialDelayMillis: Long = DEFAULT_INITIAL_DELAY_MILLIS,
    val maxDelayMillis: Long = DEFAULT_MAX_DELAY_MILLIS,
    private val delayStrategy: suspend (Long) -> Unit = { delay(it) },
    private val jitterFactor: () -> Double = { Random.nextDouble(0.8, 1.2) },
) {
    init {
        require(maxAttempts in 1..10)
        require(initialDelayMillis in 0L..60_000L)
        require(maxDelayMillis >= initialDelayMillis && maxDelayMillis <= 300_000L)
    }

    suspend fun <T> execute(operation: suspend () -> T): T {
        var attempt = 1
        while (true) {
            try {
                return operation()
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                if (attempt >= maxAttempts || !isRetryable(failure)) throw failure
                val delayMillis = nextDelayMillis(attempt)
                delayStrategy(delayMillis)
                attempt++
            }
        }
    }

    fun shouldRecover(event: McpProtocolEvent): Boolean = when (event) {
        McpProtocolEvent.SessionExpired -> true
        is McpProtocolEvent.TransportFailure -> {
            val statusCode = event.statusCode
            if (statusCode != null) {
                statusCode == 408 || statusCode == 425 || statusCode == 429 || statusCode in 500..599
            } else {
                event.failureType == IOException::class.java.name ||
                    event.failureType.endsWith("SocketTimeoutException") ||
                    event.failureType.endsWith("ConnectException") ||
                    event.failureType.endsWith("UnknownHostException") ||
                    event.failureType.endsWith("EOFException")
            }
        }
        else -> false
    }

    private fun isRetryable(failure: Throwable): Boolean {
        val causes = generateSequence(failure) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
        val httpFailure = causes.filterIsInstance<StreamableHttpError>().firstOrNull()
        if (httpFailure != null) {
            return when (httpFailure.code) {
                408, 425, 429 -> true
                else -> httpFailure.code?.let { it in 500..599 } == true
            }
        }
        return causes.any { it is IOException }
    }

    private fun nextDelayMillis(attempt: Int): Long {
        if (initialDelayMillis == 0L) return 0L
        var exponential = initialDelayMillis
        repeat((attempt - 1).coerceAtMost(30)) {
            exponential = (exponential * 2L).coerceAtMost(maxDelayMillis)
        }
        val factor = jitterFactor()
        require(factor.isFinite() && factor in 0.5..1.5) {
            "MCP recovery jitter factor must be finite and between 0.5 and 1.5"
        }
        return (exponential.toDouble() * factor)
            .toLong()
            .coerceIn(0L, maxDelayMillis)
    }

    private companion object {
        const val DEFAULT_MAX_ATTEMPTS = 4
        const val DEFAULT_INITIAL_DELAY_MILLIS = 500L
        const val DEFAULT_MAX_DELAY_MILLIS = 8_000L
        const val MAX_CAUSE_DEPTH = 16
    }
}
