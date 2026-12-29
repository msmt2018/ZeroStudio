package com.zerostudio.idea.ai.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class IdeAgentRuntimeSessionManagerTest {

    @Test
    fun sessionDatabaseNamesAreStableIsolatedAndDoNotExposeSessionId() {
        val first = agentSessionDatabaseName("zerostudio-agent-runs.db", "editor/session/one")
        val sameSession = agentSessionDatabaseName("zerostudio-agent-runs.db", "editor/session/one")
        val second = agentSessionDatabaseName("zerostudio-agent-runs.db", "editor/session/two")

        assertEquals(first, sameSession)
        assertFalse(first == second)
        assertFalse(first.contains("editor"))
        assertTrue(first.startsWith("zerostudio-agent-runs-"))
        assertTrue(first.endsWith(".db"))
    }


    @Test
    fun openStoresCreatedSessionAndRejectsDuplicateIdentity() = runBlocking {
        val registry = RuntimeSessionRegistry<FakeSession>()
        val created = FakeSession()
        val first = registry.open("editor-session-1") { created }

        assertSame(created, first)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { registry.open("editor-session-1") { FakeSession() } }
        }
        assertEquals(0, created.closeCount)
    }

    @Test
    fun closeSessionIsIdempotentAndDoesNotCloseOtherSessions() = runBlocking {
        val registry = RuntimeSessionRegistry<FakeSession>()
        val first = FakeSession()
        val second = FakeSession()
        registry.open("first") { first }
        registry.open("second") { second }

        assertTrue(registry.close("first"))
        assertFalse(registry.close("first"))
        assertEquals(1, first.closeCount)
        assertEquals(0, second.closeCount)

        assertTrue(registry.close("second"))
        assertEquals(1, second.closeCount)
    }

    @Test
    fun closeAllClosesEverySessionAndRejectsNewOnes() = runBlocking {
        val registry = RuntimeSessionRegistry<FakeSession>()
        val first = FakeSession()
        val second = FakeSession()
        registry.open("first") { first }
        registry.open("second") { second }

        registry.closeAll()
        registry.closeAll()

        assertEquals(1, first.closeCount)
        assertEquals(1, second.closeCount)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { registry.open("after-close") { FakeSession() } }
        }
    }

    @Test
    fun failedFactoryDoesNotLeaveAnOrphanedSessionEntry() = runBlocking {
        val registry = RuntimeSessionRegistry<FakeSession>()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                registry.open("retryable") {
                    throw IllegalArgumentException("factory failed")
                }
            }
        }

        val recovered = FakeSession()
        assertSame(recovered, registry.open("retryable") { recovered })
    }

    @Test
    fun concurrentOpenForSameIdCreatesAtMostOneSession() = runBlocking {
        val registry = RuntimeSessionRegistry<FakeSession>()
        val createCount = AtomicInteger()
        val first = async {
            registry.open("single-owner") {
                createCount.incrementAndGet()
                yield()
                FakeSession()
            }
        }
        val second = async {
            runCatching {
                registry.open("single-owner") {
                    createCount.incrementAndGet()
                    FakeSession()
                }
            }
        }

        val firstSession = first.await()
        val secondResult = second.await()
        assertTrue(secondResult.isFailure)
        assertEquals(1, createCount.get())
        assertEquals(0, firstSession.closeCount)
        registry.closeAll()
        assertEquals(1, firstSession.closeCount)
    }

    private class FakeSession : AutoCloseable {
        var closeCount: Int = 0
            private set

        override fun close() {
            closeCount += 1
        }
    }
}
