package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.api.AgentRunId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AgentRuntimeRecoveryStartupTest {
    @Test
    fun concurrentStartupCallsExecuteRecoveryOnlyOnce() = runBlocking {
        val calls = AtomicInteger()
        val expected = listOf(
            AgentRunRecoveryCoordinatorResult(
                runId = AgentRunId("startup-run"),
                status = AgentRunRecoveryCoordinatorStatus.RESUMED,
            ),
        )
        val startup = AgentRuntimeRecoveryStartup {
            calls.incrementAndGet()
            expected
        }

        val results = (1..8).map {
            async { startup.recoverAfterToolRegistration() }
        }.awaitAll()

        assertEquals(1, calls.get())
        results.forEach { assertEquals(expected, it) }
        assertEquals(expected, startup.recoverAfterToolRegistration())
        assertEquals(1, calls.get())
        startup.close()
    }

    @Test
    fun failedRecoveryCanBeRetried() = runBlocking {
        val calls = AtomicInteger()
        val expected = emptyList<AgentRunRecoveryCoordinatorResult>()
        val startup = AgentRuntimeRecoveryStartup {
            if (calls.incrementAndGet() == 1) error("temporary startup failure")
            expected
        }

        assertThrows(IllegalStateException::class.java) {
            runBlocking { startup.recoverAfterToolRegistration() }
        }
        assertEquals(expected, startup.recoverAfterToolRegistration())
        assertEquals(2, calls.get())
        startup.close()
    }

    @Test
    fun closeRejectsFurtherRecoveryCalls() = runBlocking {
        val startup = AgentRuntimeRecoveryStartup { emptyList() }
        startup.close()

        assertThrows(IllegalStateException::class.java) {
            runBlocking { startup.recoverAfterToolRegistration() }
        }
        Unit
    }
}
