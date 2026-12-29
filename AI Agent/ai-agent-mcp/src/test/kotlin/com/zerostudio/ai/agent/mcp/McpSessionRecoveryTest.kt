package com.zerostudio.ai.agent.mcp

import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class McpSessionRecoveryTest {
    @Test
    fun retriesTransientIoFailuresWithBoundedExponentialBackoff() = runTest {
        val delays = mutableListOf<Long>()
        var attempts = 0
        val recovery = McpSessionRecovery(
            maxAttempts = 4,
            initialDelayMillis = 100,
            maxDelayMillis = 500,
            delayStrategy = { delays += it },
            jitterFactor = { 1.0 },
        )

        val result = recovery.execute {
            attempts++
            if (attempts < 4) throw IOException("temporary network failure")
            "connected"
        }

        assertEquals("connected", result)
        assertEquals(4, attempts)
        assertEquals(listOf(100L, 200L, 400L), delays)
    }

    @Test
    fun doesNotRetryAuthenticationOrInvalidEndpointFailures() = runTest {
        val recovery = McpSessionRecovery(
            maxAttempts = 5,
            delayStrategy = { error("must not delay") },
            jitterFactor = { 1.0 },
        )
        for (status in listOf(400, 401, 403, 404)) {
            var attempts = 0
            assertThrows(StreamableHttpError::class.java) {
                kotlinx.coroutines.runBlocking {
                    recovery.execute {
                        attempts++
                        throw StreamableHttpError(status, "rejected")
                    }
                }
            }
            assertEquals(1, attempts)
        }
    }

    @Test
    fun retriesRateLimitAndServerErrorsButStopsAtAttemptLimit() = runTest {
        var attempts = 0
        val recovery = McpSessionRecovery(
            maxAttempts = 3,
            initialDelayMillis = 1,
            maxDelayMillis = 1,
            delayStrategy = {},
            jitterFactor = { 1.0 },
        )

        assertThrows(StreamableHttpError::class.java) {
            kotlinx.coroutines.runBlocking {
                recovery.execute {
                    attempts++
                    throw StreamableHttpError(503, "unavailable")
                }
            }
        }
        assertEquals(3, attempts)
    }

    @Test
    fun sessionExpiredAndTransientEventsAreRecoverableButAuthEventsAreNot() {
        val recovery = McpSessionRecovery()
        assertTrue(recovery.shouldRecover(McpProtocolEvent.SessionExpired))
        assertTrue(recovery.shouldRecover(
            McpProtocolEvent.TransportFailure(503, "io.ktor.ServerError", "server unavailable")
        ))
        assertTrue(recovery.shouldRecover(
            McpProtocolEvent.TransportFailure(null, IOException::class.java.name, "network failure")
        ))
        assertFalse(recovery.shouldRecover(
            McpProtocolEvent.TransportFailure(401, "io.ktor.client.plugins.ClientRequestException", "unauthorized")
        ))
        assertFalse(recovery.shouldRecover(
            McpProtocolEvent.TransportFailure(404, "io.ktor.client.plugins.ClientRequestException", "not found")
        ))
    }

    @Test
    fun cancellationIsNeverRetried() = runTest {
        var attempts = 0
        val recovery = McpSessionRecovery(
            maxAttempts = 4,
            delayStrategy = { error("must not delay") },
        )
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                recovery.execute {
                    attempts++
                    throw CancellationException("cancelled")
                }
            }
        }
        assertEquals(1, attempts)
    }
}
