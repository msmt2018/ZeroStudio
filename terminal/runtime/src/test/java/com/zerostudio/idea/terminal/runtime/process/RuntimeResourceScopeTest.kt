package com.zerostudio.idea.terminal.runtime.process

import java.io.Closeable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeResourceScopeTest {
    @Test
    fun closesResourcesInReverseRegistrationOrder() {
        val events = mutableListOf<String>()
        val scope = RuntimeResourceScope()

        scope.own(Closeable { events += "pty" })
        scope.own(Closeable { events += "reader" })
        scope.own(Closeable { events += "process" })
        scope.close()

        assertEquals(listOf("process", "reader", "pty"), events)
        assertTrue(scope.isClosed)
    }

    @Test
    fun closeIsIdempotent() {
        var closeCount = 0
        val scope = RuntimeResourceScope()
        scope.own(Closeable { closeCount++ })

        scope.close()
        scope.close()

        assertEquals(1, closeCount)
    }

    @Test
    fun resourceRegisteredAfterCloseIsClosedImmediately() {
        var closeCount = 0
        val scope = RuntimeResourceScope()
        scope.close()

        scope.own(Closeable { closeCount++ })

        assertEquals(1, closeCount)
    }

    @Test
    fun allResourcesAreClosedWhenOneCloseFails() {
        val events = mutableListOf<String>()
        val scope = RuntimeResourceScope()
        scope.own(Closeable { events += "first" })
        scope.own(Closeable {
            events += "second"
            throw IllegalStateException("close failed")
        })
        scope.own(Closeable { events += "third" })

        val failure = assertThrows(IllegalStateException::class.java) {
            scope.close()
        }

        assertEquals(listOf("third", "second", "first"), events)
        assertTrue(failure.cause is IllegalStateException)
        assertFalse(!scope.isClosed)
    }
}
